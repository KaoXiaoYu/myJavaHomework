package cn.openlims.platform.equipment.service;

import cn.openlims.platform.common.error.ApiException;
import cn.openlims.platform.equipment.api.EquipmentModels;
import cn.openlims.platform.equipment.model.ConsumableEntity;
import cn.openlims.platform.equipment.model.ConsumableStockLogEntity;
import cn.openlims.platform.equipment.model.EquipmentBorrowEntity;
import cn.openlims.platform.equipment.model.EquipmentEntity;
import cn.openlims.platform.equipment.model.EquipmentEnums.BorrowStatus;
import cn.openlims.platform.equipment.model.EquipmentEnums.EquipmentCategory;
import cn.openlims.platform.equipment.model.EquipmentEnums.EquipmentStatus;
import cn.openlims.platform.equipment.model.EquipmentEnums.MaintenanceStatus;
import cn.openlims.platform.equipment.model.EquipmentEnums.MaintenanceUrgency;
import cn.openlims.platform.equipment.model.EquipmentEnums.ReturnCondition;
import cn.openlims.platform.equipment.model.EquipmentEnums.StockLogType;
import cn.openlims.platform.equipment.model.EquipmentOperationLogEntity;
import cn.openlims.platform.equipment.model.MaintenanceTicketEntity;
import cn.openlims.platform.equipment.repository.ConsumableRepository;
import cn.openlims.platform.equipment.repository.ConsumableStockLogRepository;
import cn.openlims.platform.equipment.repository.EquipmentBorrowRepository;
import cn.openlims.platform.equipment.repository.EquipmentOperationLogRepository;
import cn.openlims.platform.equipment.repository.EquipmentRepository;
import cn.openlims.platform.equipment.repository.MaintenanceTicketRepository;
import cn.openlims.platform.identity.model.AccountEntity;
import cn.openlims.platform.identity.model.MemberProfileEntity;
import cn.openlims.platform.identity.repository.AccountRepository;
import cn.openlims.platform.identity.repository.MemberProfileRepository;
import cn.openlims.platform.identity.service.AuthService;
import cn.openlims.platform.notification.service.NotificationService;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class EquipmentService {

    private static final String EQUIPMENT_CENTER_PATH = "/ruoyi/openlims/equipment";
    private static final ZoneId LAB_TIME_ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter NO_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final Set<BorrowStatus> ACTIVE_BORROW_STATUSES =
            EnumSet.of(BorrowStatus.APPROVED, BorrowStatus.BORROWED);
    private static final Set<MaintenanceStatus> ACTIVE_TICKET_STATUSES =
            EnumSet.of(MaintenanceStatus.OPEN, MaintenanceStatus.IN_PROGRESS, MaintenanceStatus.RESOLVED);

    private final EquipmentRepository equipments;
    private final EquipmentBorrowRepository borrows;
    private final MaintenanceTicketRepository tickets;
    private final ConsumableRepository consumables;
    private final ConsumableStockLogRepository stockLogs;
    private final EquipmentOperationLogRepository operationLogs;
    private final AuthService authService;
    private final AccountRepository accounts;
    private final MemberProfileRepository profiles;
    private final NotificationService notifications;

    public EquipmentService(
            EquipmentRepository equipments,
            EquipmentBorrowRepository borrows,
            MaintenanceTicketRepository tickets,
            ConsumableRepository consumables,
            ConsumableStockLogRepository stockLogs,
            EquipmentOperationLogRepository operationLogs,
            AuthService authService,
            AccountRepository accounts,
            MemberProfileRepository profiles,
            NotificationService notifications
    ) {
        this.equipments = equipments;
        this.borrows = borrows;
        this.tickets = tickets;
        this.consumables = consumables;
        this.stockLogs = stockLogs;
        this.operationLogs = operationLogs;
        this.authService = authService;
        this.accounts = accounts;
        this.profiles = profiles;
        this.notifications = notifications;
    }

    // ---------- 设备台账 ----------

    @PreAuthorize("hasAuthority('EQUIPMENT_ACCESS')")
    @Transactional(readOnly = true)
    public List<EquipmentModels.EquipmentView> listEquipments(String keyword, EquipmentStatus status, EquipmentCategory category) {
        String cleanKeyword = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        return equipments.findAllByOrderByAssetCodeAsc().stream()
                .filter(item -> status == null || item.getStatus() == status)
                .filter(item -> category == null || item.getCategory() == category)
                .filter(item -> cleanKeyword.isEmpty()
                        || item.getAssetCode().toLowerCase(Locale.ROOT).contains(cleanKeyword)
                        || item.getName().toLowerCase(Locale.ROOT).contains(cleanKeyword)
                        || (item.getModel() != null && item.getModel().toLowerCase(Locale.ROOT).contains(cleanKeyword))
                        || item.getLocation().toLowerCase(Locale.ROOT).contains(cleanKeyword))
                .map(this::toEquipmentView)
                .toList();
    }

    @PreAuthorize("hasAuthority('EQUIPMENT_ACCESS')")
    @Transactional(readOnly = true)
    public EquipmentModels.EquipmentDetailView getEquipmentDetail(Authentication authentication, UUID equipmentId) {
        EquipmentEntity entity = requireEquipment(equipmentId);
        return toEquipmentDetail(entity, authService.requireAccount(authentication));
    }

    @Transactional(readOnly = true)
    public EquipmentModels.EquipmentDetailView findEquipmentDetailByCodeOrId(String codeOrId) {
        if (codeOrId == null || codeOrId.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "请提供设备 ID 或编号");
        }
        String trimmed = codeOrId.trim();
        EquipmentEntity entity = null;
        try {
            entity = equipments.findById(UUID.fromString(trimmed)).orElse(null);
        } catch (IllegalArgumentException ignored) {
            // Fall through to asset code lookup.
        }
        if (entity == null) {
            entity = equipments.findByAssetCodeIgnoreCase(trimmed)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "未找到对应设备：" + trimmed));
        }
        return toEquipmentDetail(entity, null);
    }

    @PreAuthorize("hasAuthority('EQUIPMENT_MANAGE')")
    @Transactional
    public EquipmentModels.EquipmentView createEquipment(Authentication authentication, EquipmentModels.EquipmentRequest request) {
        AccountEntity operator = authService.requireAccount(authentication);
        String code = request.assetCode().trim().toUpperCase(Locale.ROOT);
        if (equipments.existsByAssetCodeIgnoreCase(code)) {
            throw new ApiException(HttpStatus.CONFLICT, "设备编号已存在：" + code);
        }
        EquipmentEntity saved = equipments.save(new EquipmentEntity(
                code,
                request.name().trim(),
                trimOrNull(request.model()),
                request.category(),
                request.location().trim(),
                trimOrNull(request.custodianName()),
                request.purchaseDate(),
                request.warrantyUntil(),
                trimOrNull(request.manualHint()),
                trimOrNull(request.specs())
        ));
        recordOp("EQUIPMENT", saved.getId(), "CREATE", "新增设备台账：" + saved.getAssetCode() + " " + saved.getName(), displayName(operator));
        return toEquipmentView(saved);
    }

    @PreAuthorize("hasAuthority('EQUIPMENT_MANAGE')")
    @Transactional
    public EquipmentModels.EquipmentView updateEquipment(Authentication authentication, UUID equipmentId, EquipmentModels.EquipmentRequest request) {
        AccountEntity operator = authService.requireAccount(authentication);
        EquipmentEntity entity = requireLockedEquipment(equipmentId);
        entity.updateInfo(
                request.name().trim(),
                trimOrNull(request.model()),
                request.category(),
                request.location().trim(),
                trimOrNull(request.custodianName()),
                request.purchaseDate(),
                request.warrantyUntil(),
                trimOrNull(request.manualHint()),
                trimOrNull(request.specs())
        );
        EquipmentEntity saved = equipments.save(entity);
        recordOp("EQUIPMENT", saved.getId(), "UPDATE", "更新设备信息：" + saved.getName(), displayName(operator));
        return toEquipmentView(saved);
    }

    @PreAuthorize("hasAuthority('EQUIPMENT_MANAGE')")
    @Transactional
    public EquipmentModels.EquipmentView scrapEquipment(Authentication authentication, UUID equipmentId, String reason) {
        AccountEntity operator = authService.requireAccount(authentication);
        EquipmentEntity entity = requireLockedEquipment(equipmentId);
        if (entity.getStatus() == EquipmentStatus.BORROWED) {
            throw new ApiException(HttpStatus.CONFLICT, "借出中的设备不能直接报废，请先归还");
        }
        entity.changeStatus(EquipmentStatus.SCRAPPED);
        EquipmentEntity saved = equipments.save(entity);
        recordOp("EQUIPMENT", saved.getId(), "SCRAP", "设备报废" + (reason == null || reason.isBlank() ? "" : "：" + reason.trim()), displayName(operator));
        return toEquipmentView(saved);
    }

    // ---------- 借用申请与审批 ----------

    @PreAuthorize("hasAuthority('EQUIPMENT_ACCESS')")
    @Transactional(readOnly = true)
    public List<EquipmentModels.BorrowView> listBorrows(Authentication authentication, boolean all) {
        AccountEntity account = authService.requireAccount(authentication);
        boolean admin = account.getRole().isSystemAdmin();
        List<EquipmentBorrowEntity> rows = (all && admin)
                ? borrows.findAllByOrderByCreatedAtDesc()
                : borrows.findByBorrower_IdOrderByCreatedAtDesc(account.getId());
        return rows.stream().map(this::toBorrowView).toList();
    }

    @PreAuthorize("hasAuthority('EQUIPMENT_ACCESS')")
    @Transactional
    public EquipmentModels.BorrowView createBorrow(Authentication authentication, EquipmentModels.BorrowCreateRequest request) {
        AccountEntity borrower = authService.requireAccount(authentication);
        return createBorrowInternal(borrower, request.equipmentId(), request.purpose(), request.expectedReturnDate(), false);
    }

    @Transactional
    public EquipmentModels.BorrowView createBorrowForAccount(
            AccountEntity borrower,
            UUID equipmentId,
            String purpose,
            LocalDate expectedReturnDate,
            boolean createdByAgent
    ) {
        return createBorrowInternal(borrower, equipmentId, purpose, expectedReturnDate, createdByAgent);
    }

    private EquipmentModels.BorrowView createBorrowInternal(
            AccountEntity borrower,
            UUID equipmentId,
            String purpose,
            LocalDate expectedReturnDate,
            boolean createdByAgent
    ) {
        EquipmentEntity equipment = requireLockedEquipment(equipmentId);
        if (equipment.getStatus() != EquipmentStatus.AVAILABLE) {
            throw new ApiException(HttpStatus.CONFLICT, "当前设备状态为「" + equipment.getStatus().label() + "」，暂不可借用");
        }
        LocalDate today = LocalDate.now(LAB_TIME_ZONE);
        if (expectedReturnDate == null || expectedReturnDate.isBefore(today)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "预计归还日期不能早于今天");
        }
        if (purpose == null || purpose.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "请填写借用用途");
        }
        String borrowerName = displayName(borrower);
        String requestNo = generateNo("BRW");
        EquipmentBorrowEntity saved = borrows.save(new EquipmentBorrowEntity(
                requestNo, equipment, borrower, borrowerName, purpose.trim(), expectedReturnDate, createdByAgent
        ));
        recordOp("BORROW", saved.getId(), createdByAgent ? "AGENT_CREATE" : "CREATE",
                "提交借用申请 " + requestNo + "（设备：" + equipment.getAssetCode() + "）", borrowerName);
        return toBorrowView(saved);
    }

    @PreAuthorize("hasAuthority('EQUIPMENT_ACCESS')")
    @Transactional
    public EquipmentModels.BorrowView cancelOwnBorrow(Authentication authentication, UUID borrowId) {
        AccountEntity account = authService.requireAccount(authentication);
        EquipmentBorrowEntity borrow = requireBorrow(borrowId);
        if (!borrow.getBorrower().getId().equals(account.getId()) && !account.getRole().isSystemAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "只能撤回本人借用申请");
        }
        if (borrow.getStatus() != BorrowStatus.SUBMITTED) {
            throw new ApiException(HttpStatus.CONFLICT, "仅待审批状态的借用申请可以撤回");
        }
        borrow.cancel();
        EquipmentBorrowEntity saved = borrows.save(borrow);
        recordOp("BORROW", saved.getId(), "CANCEL", "撤回借用申请 " + saved.getRequestNo(), displayName(account));
        return toBorrowView(saved);
    }

    @PreAuthorize("hasAuthority('EQUIPMENT_MANAGE')")
    @Transactional
    public EquipmentModels.BorrowView reviewBorrow(Authentication authentication, UUID borrowId, EquipmentModels.BorrowReviewRequest request) {
        AccountEntity operator = authService.requireAccount(authentication);
        EquipmentBorrowEntity borrow = requireBorrow(borrowId);
        if (borrow.getStatus() != BorrowStatus.SUBMITTED) {
            throw new ApiException(HttpStatus.CONFLICT, "该借用申请已处理，不能重复审批");
        }
        EquipmentEntity equipment = requireLockedEquipment(borrow.getEquipment().getId());
        String operatorName = displayName(operator);
        String comment = trimOrNull(request.comment());
        if (request.approved()) {
            if (equipment.getStatus() != EquipmentStatus.AVAILABLE
                    || borrows.existsByEquipment_IdAndStatusIn(equipment.getId(), ACTIVE_BORROW_STATUSES)) {
                throw new ApiException(HttpStatus.CONFLICT, "该设备已被占用或不可用，无法通过审批");
            }
            borrow.approve(operator, operatorName, comment);
            equipment.changeStatus(EquipmentStatus.BORROWED);
            equipments.save(equipment);
            notifications.send(borrow.getBorrower(), "EQUIPMENT_BORROW", "设备借用申请已通过",
                    "你申请借用的「" + equipment.getName() + "（" + equipment.getAssetCode() + "）」已审批通过，请及时办理领用。",
                    EQUIPMENT_CENTER_PATH);
            recordOp("BORROW", borrow.getId(), "APPROVE", "审批通过借用申请 " + borrow.getRequestNo(), operatorName);
        } else {
            if (comment == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "驳回借用申请必须填写原因");
            }
            borrow.reject(operator, operatorName, comment);
            notifications.send(borrow.getBorrower(), "EQUIPMENT_BORROW", "设备借用申请已驳回",
                    "你申请借用的「" + equipment.getName() + "」被驳回：" + comment, EQUIPMENT_CENTER_PATH);
            recordOp("BORROW", borrow.getId(), "REJECT", "驳回借用申请：" + comment, operatorName);
        }
        return toBorrowView(borrows.save(borrow));
    }

    @PreAuthorize("hasAuthority('EQUIPMENT_MANAGE')")
    @Transactional
    public EquipmentModels.BorrowView checkoutBorrow(Authentication authentication, UUID borrowId) {
        AccountEntity operator = authService.requireAccount(authentication);
        EquipmentBorrowEntity borrow = requireBorrow(borrowId);
        if (borrow.getStatus() != BorrowStatus.APPROVED) {
            throw new ApiException(HttpStatus.CONFLICT, "只有已通过待领用的借用单可以确认领用");
        }
        EquipmentEntity equipment = requireLockedEquipment(borrow.getEquipment().getId());
        equipment.changeStatus(EquipmentStatus.BORROWED);
        equipments.save(equipment);
        borrow.checkOut();
        EquipmentBorrowEntity saved = borrows.save(borrow);
        recordOp("BORROW", saved.getId(), "CHECKOUT", "确认设备领用出库 " + saved.getRequestNo(), displayName(operator));
        return toBorrowView(saved);
    }

    @PreAuthorize("hasAuthority('EQUIPMENT_MANAGE')")
    @Transactional
    public EquipmentModels.BorrowView returnBorrow(Authentication authentication, UUID borrowId, EquipmentModels.BorrowReturnRequest request) {
        AccountEntity operator = authService.requireAccount(authentication);
        EquipmentBorrowEntity borrow = requireBorrow(borrowId);
        if (borrow.getStatus() != BorrowStatus.BORROWED && borrow.getStatus() != BorrowStatus.APPROVED) {
            throw new ApiException(HttpStatus.CONFLICT, "当前状态不能办理归还验收");
        }
        EquipmentEntity equipment = requireLockedEquipment(borrow.getEquipment().getId());
        String note = trimOrNull(request.note());
        borrow.markReturned(request.condition(), note);
        borrows.save(borrow);

        String operatorName = displayName(operator);
        if (request.condition() == ReturnCondition.ABNORMAL) {
            equipment.changeStatus(EquipmentStatus.MAINTENANCE);
            equipments.save(equipment);
            String ticketNo = generateNo("MNT");
            MaintenanceTicketEntity ticket = tickets.save(new MaintenanceTicketEntity(
                    ticketNo, equipment, operator, operatorName,
                    "归还验收异常：" + equipment.getName(),
                    note == null ? "设备归还验收发现异常，需安排检修。" : note,
                    MaintenanceUrgency.HIGH, null, false
            ));
            recordOp("MAINTENANCE", ticket.getId(), "CREATE", "归还异常自动转报修单 " + ticketNo, operatorName);
        } else {
            equipment.changeStatus(EquipmentStatus.AVAILABLE);
            equipments.save(equipment);
        }
        recordOp("BORROW", borrow.getId(), "RETURN", "归还验收（" + request.condition().label() + "）", operatorName);
        return toBorrowView(borrow);
    }

    // ---------- 维修工单 ----------

    @PreAuthorize("hasAuthority('EQUIPMENT_ACCESS')")
    @Transactional(readOnly = true)
    public List<EquipmentModels.MaintenanceView> listTickets(Authentication authentication, boolean all) {
        AccountEntity account = authService.requireAccount(authentication);
        boolean admin = account.getRole().isSystemAdmin();
        List<MaintenanceTicketEntity> rows = (all && admin)
                ? tickets.findAllByOrderByCreatedAtDesc()
                : tickets.findByReporter_IdOrderByCreatedAtDesc(account.getId());
        return rows.stream().map(this::toMaintenanceView).toList();
    }

    @PreAuthorize("hasAuthority('EQUIPMENT_ACCESS')")
    @Transactional
    public EquipmentModels.MaintenanceView createTicket(Authentication authentication, EquipmentModels.MaintenanceCreateRequest request) {
        AccountEntity reporter = authService.requireAccount(authentication);
        return createTicketInternal(
                reporter, request.equipmentId(), request.title(), request.faultDescription(),
                request.urgency(), request.aiDiagnosis(), false
        );
    }

    @Transactional
    public EquipmentModels.MaintenanceView createTicketForAccount(
            AccountEntity reporter,
            UUID equipmentId,
            String title,
            String faultDescription,
            MaintenanceUrgency urgency,
            String aiDiagnosis,
            boolean createdByAgent
    ) {
        return createTicketInternal(reporter, equipmentId, title, faultDescription, urgency, aiDiagnosis, createdByAgent);
    }

    private EquipmentModels.MaintenanceView createTicketInternal(
            AccountEntity reporter,
            UUID equipmentId,
            String title,
            String faultDescription,
            MaintenanceUrgency urgency,
            String aiDiagnosis,
            boolean createdByAgent
    ) {
        EquipmentEntity equipment = requireLockedEquipment(equipmentId);
        if (equipment.getStatus() == EquipmentStatus.SCRAPPED) {
            throw new ApiException(HttpStatus.CONFLICT, "已报废设备不能创建维修工单");
        }
        if (title == null || title.isBlank() || faultDescription == null || faultDescription.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "请填写故障标题与详细描述");
        }
        String reporterName = displayName(reporter);
        String ticketNo = generateNo("MNT");
        MaintenanceTicketEntity saved = tickets.save(new MaintenanceTicketEntity(
                ticketNo, equipment, reporter, reporterName,
                title.trim(), faultDescription.trim(),
                urgency == null ? MaintenanceUrgency.MEDIUM : urgency,
                trimOrNull(aiDiagnosis), createdByAgent
        ));
        if (!createdByAgent && equipment.getStatus() == EquipmentStatus.AVAILABLE) {
            equipment.changeStatus(EquipmentStatus.MAINTENANCE);
            equipments.save(equipment);
        }
        recordOp("MAINTENANCE", saved.getId(), createdByAgent ? "AGENT_CREATE" : "CREATE",
                (createdByAgent ? "智能体代建维修工单（待管理员确认） " : "提交维修工单 ") + ticketNo, reporterName);
        return toMaintenanceView(saved);
    }

    @PreAuthorize("hasAuthority('EQUIPMENT_MANAGE')")
    @Transactional
    public EquipmentModels.MaintenanceView reviewTicket(Authentication authentication, UUID ticketId, EquipmentModels.MaintenanceReviewRequest request) {
        AccountEntity operator = authService.requireAccount(authentication);
        MaintenanceTicketEntity ticket = requireTicket(ticketId);
        if (ticket.getStatus() != MaintenanceStatus.PENDING_REVIEW) {
            throw new ApiException(HttpStatus.CONFLICT, "只有待确认状态的工单需要审批确认");
        }
        String operatorName = displayName(operator);
        EquipmentEntity equipment = requireLockedEquipment(ticket.getEquipment().getId());
        if (request.approved()) {
            AccountEntity assignee = resolveAssignee(request.assigneeUsername());
            ticket.confirmReview(operatorName, assignee, assignee == null ? null : displayName(assignee));
            if (equipment.getStatus() == EquipmentStatus.AVAILABLE) {
                equipment.changeStatus(EquipmentStatus.MAINTENANCE);
                equipments.save(equipment);
            }
            notifications.send(ticket.getReporter(), "EQUIPMENT_MAINTENANCE", "维修工单已确认受理",
                    "工单 " + ticket.getTicketNo() + "（" + ticket.getTitle() + "）已确认进入维修流程。", EQUIPMENT_CENTER_PATH);
            recordOp("MAINTENANCE", ticket.getId(), "CONFIRM", "确认受理智能体/待审工单 " + ticket.getTicketNo(), operatorName);
        } else {
            String comment = trimOrNull(request.comment());
            if (comment == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "驳回工单需填写理由");
            }
            ticket.reject(operatorName, comment);
            notifications.send(ticket.getReporter(), "EQUIPMENT_MAINTENANCE", "维修工单已驳回",
                    "工单 " + ticket.getTicketNo() + " 被驳回：" + comment, EQUIPMENT_CENTER_PATH);
            recordOp("MAINTENANCE", ticket.getId(), "REJECT", "驳回工单：" + comment, operatorName);
        }
        return toMaintenanceView(tickets.save(ticket));
    }

    @PreAuthorize("hasAuthority('EQUIPMENT_MANAGE')")
    @Transactional
    public EquipmentModels.MaintenanceView startTicket(Authentication authentication, UUID ticketId, String assigneeUsername) {
        AccountEntity operator = authService.requireAccount(authentication);
        MaintenanceTicketEntity ticket = requireTicket(ticketId);
        if (ticket.getStatus() != MaintenanceStatus.OPEN) {
            throw new ApiException(HttpStatus.CONFLICT, "只有待维修状态的工单可以开始维修");
        }
        AccountEntity assignee = assigneeUsername == null || assigneeUsername.isBlank()
                ? operator : resolveAssignee(assigneeUsername);
        EquipmentEntity equipment = requireLockedEquipment(ticket.getEquipment().getId());
        if (equipment.getStatus() == EquipmentStatus.AVAILABLE) {
            equipment.changeStatus(EquipmentStatus.MAINTENANCE);
            equipments.save(equipment);
        }
        ticket.startRepair(assignee, displayName(assignee));
        MaintenanceTicketEntity saved = tickets.save(ticket);
        recordOp("MAINTENANCE", saved.getId(), "START", "开始维修，负责人：" + saved.getAssigneeName(), displayName(operator));
        return toMaintenanceView(saved);
    }

    @PreAuthorize("hasAuthority('EQUIPMENT_MANAGE')")
    @Transactional
    public EquipmentModels.MaintenanceView resolveTicket(Authentication authentication, UUID ticketId, EquipmentModels.MaintenanceResolveRequest request) {
        AccountEntity operator = authService.requireAccount(authentication);
        MaintenanceTicketEntity ticket = requireTicket(ticketId);
        if (ticket.getStatus() != MaintenanceStatus.OPEN && ticket.getStatus() != MaintenanceStatus.IN_PROGRESS) {
            throw new ApiException(HttpStatus.CONFLICT, "当前工单状态不能提交修复结果");
        }
        if (request.consumableId() != null && request.consumableQuantity() != null && request.consumableQuantity() > 0) {
            adjustConsumableInternal(
                    operator,
                    request.consumableId(),
                    StockLogType.MAINTENANCE_USE,
                    request.consumableQuantity(),
                    "维修工单 " + ticket.getTicketNo() + " 领用耗材",
                    ticket.getId()
            );
        }
        ticket.resolve(request.resolutionNote().trim());
        MaintenanceTicketEntity saved = tickets.save(ticket);
        recordOp("MAINTENANCE", saved.getId(), "RESOLVE", "提交维修结果：" + saved.getTicketNo(), displayName(operator));
        return toMaintenanceView(saved);
    }

    @PreAuthorize("hasAuthority('EQUIPMENT_MANAGE')")
    @Transactional
    public EquipmentModels.MaintenanceView closeTicket(Authentication authentication, UUID ticketId, EquipmentModels.MaintenanceCloseRequest request) {
        AccountEntity operator = authService.requireAccount(authentication);
        MaintenanceTicketEntity ticket = requireTicket(ticketId);
        if (ticket.getStatus() != MaintenanceStatus.RESOLVED) {
            throw new ApiException(HttpStatus.CONFLICT, "只有已修复待验收的工单可以关闭");
        }
        ticket.close(request == null ? null : trimOrNull(request.note()));
        tickets.save(ticket);

        EquipmentEntity equipment = requireLockedEquipment(ticket.getEquipment().getId());
        if (equipment.getStatus() == EquipmentStatus.MAINTENANCE
                && !tickets.existsByEquipment_IdAndStatusIn(equipment.getId(), ACTIVE_TICKET_STATUSES)) {
            equipment.changeStatus(EquipmentStatus.AVAILABLE);
            equipments.save(equipment);
        }
        notifications.send(ticket.getReporter(), "EQUIPMENT_MAINTENANCE", "维修工单已验收关闭",
                "设备「" + equipment.getName() + "」维修工单 " + ticket.getTicketNo() + " 已验收关闭并恢复可用。", EQUIPMENT_CENTER_PATH);
        recordOp("MAINTENANCE", ticket.getId(), "CLOSE", "验收关闭工单 " + ticket.getTicketNo(), displayName(operator));
        return toMaintenanceView(ticket);
    }

    // ---------- 耗材库存 ----------

    @PreAuthorize("hasAuthority('EQUIPMENT_ACCESS')")
    @Transactional(readOnly = true)
    public List<EquipmentModels.ConsumableView> listConsumables(String keyword, boolean lowStockOnly) {
        String cleanKeyword = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        return consumables.findAllByOrderByItemCodeAsc().stream()
                .filter(item -> !lowStockOnly || item.isLowStock())
                .filter(item -> cleanKeyword.isEmpty()
                        || item.getItemCode().toLowerCase(Locale.ROOT).contains(cleanKeyword)
                        || item.getName().toLowerCase(Locale.ROOT).contains(cleanKeyword)
                        || item.getCategory().toLowerCase(Locale.ROOT).contains(cleanKeyword))
                .map(this::toConsumableView)
                .toList();
    }

    @PreAuthorize("hasAuthority('EQUIPMENT_MANAGE')")
    @Transactional
    public EquipmentModels.ConsumableView createConsumable(Authentication authentication, EquipmentModels.ConsumableRequest request) {
        AccountEntity operator = authService.requireAccount(authentication);
        String requestedCode = request.itemCode() == null ? "" : request.itemCode().trim();
        String code = requestedCode.isEmpty()
                ? generateConsumableCode()
                : requestedCode.toUpperCase(Locale.ROOT);
        if (!requestedCode.isEmpty() && consumables.existsByItemCodeIgnoreCase(code)) {
            throw new ApiException(HttpStatus.CONFLICT, "耗材编码已存在：" + code);
        }
        ConsumableEntity saved = consumables.save(new ConsumableEntity(
                code, request.name().trim(), trimOrNull(request.specification()),
                request.category().trim(), request.unit().trim(),
                request.quantity(), request.safetyStock(), request.location().trim(), trimOrNull(request.notes())
        ));
        if (saved.getQuantity() > 0) {
            stockLogs.save(new ConsumableStockLogEntity(
                    saved, StockLogType.INBOUND, saved.getQuantity(), saved.getQuantity(),
                    null, "初始建档入库", operator, displayName(operator)
            ));
        }
        return toConsumableView(saved);
    }

    /**
     * 留空时生成唯一耗材编码；日期方便实验室按建档批次检索，随机后缀避免顺序号被猜测。
     * 点击保存时仍会在数据库唯一约束上兜底，手动编码重复则直接返回 409。
     */
    private String generateConsumableCode() {
        for (int attempt = 0; attempt < 20; attempt++) {
            String suffix = UUID.randomUUID().toString().replace("-", "")
                    .substring(0, 6).toUpperCase(Locale.ROOT);
            String code = "CON-" + LocalDate.now(LAB_TIME_ZONE).format(NO_DATE) + "-" + suffix;
            if (!consumables.existsByItemCodeIgnoreCase(code)) {
                return code;
            }
        }
        throw new ApiException(HttpStatus.CONFLICT, "自动生成耗材编码失败，请重试或手动填写编码");
    }

    @PreAuthorize("hasAuthority('EQUIPMENT_MANAGE')")
    @Transactional
    public EquipmentModels.ConsumableView updateConsumable(Authentication authentication, UUID consumableId, EquipmentModels.ConsumableRequest request) {
        AccountEntity operator = authService.requireAccount(authentication);
        ConsumableEntity entity = requireLockedConsumable(consumableId);
        entity.updateInfo(
                request.name().trim(), trimOrNull(request.specification()),
                request.category().trim(), request.unit().trim(),
                request.safetyStock(), request.location().trim(), trimOrNull(request.notes())
        );
        recordOp("CONSUMABLE", entity.getId(), "UPDATE", "更新耗材信息：" + entity.getName(), displayName(operator));
        return toConsumableView(consumables.save(entity));
    }

    @PreAuthorize("hasAuthority('EQUIPMENT_MANAGE')")
    @Transactional
    public EquipmentModels.ConsumableView adjustStock(
            Authentication authentication,
            UUID consumableId,
            EquipmentModels.ConsumableStockAdjustRequest request
    ) {
        AccountEntity operator = authService.requireAccount(authentication);
        return adjustConsumableInternal(
                operator, consumableId, request.logType(), request.quantity(), request.reason(), request.relatedTicketId()
        );
    }

    private EquipmentModels.ConsumableView adjustConsumableInternal(
            AccountEntity operator,
            UUID consumableId,
            StockLogType logType,
            int quantity,
            String reason,
            UUID relatedTicketId
    ) {
        ConsumableEntity entity = requireLockedConsumable(consumableId);
        int delta = (logType == StockLogType.INBOUND || logType == StockLogType.ADJUSTMENT) ? quantity : -quantity;
        if (entity.getQuantity() + delta < 0) {
            throw new ApiException(HttpStatus.CONFLICT, "库存不足：当前库存仅剩 " + entity.getQuantity() + " " + entity.getUnit());
        }
        entity.adjustQuantity(delta);
        ConsumableEntity saved = consumables.save(entity);
        stockLogs.save(new ConsumableStockLogEntity(
                saved, logType, delta, saved.getQuantity(),
                relatedTicketId, reason.trim(), operator, displayName(operator)
        ));
        return toConsumableView(saved);
    }

    @PreAuthorize("hasAuthority('EQUIPMENT_ACCESS')")
    @Transactional(readOnly = true)
    public List<EquipmentModels.StockLogView> listStockLogs(UUID consumableId) {
        List<ConsumableStockLogEntity> rows = consumableId == null
                ? stockLogs.findTop100ByOrderByCreatedAtDesc()
                : stockLogs.findByConsumable_IdOrderByCreatedAtDesc(consumableId);
        return rows.stream().map(log -> new EquipmentModels.StockLogView(
                log.getId(),
                log.getConsumable().getId(),
                log.getConsumable().getItemCode(),
                log.getConsumable().getName(),
                log.getLogType(),
                log.getLogType().label(),
                log.getDeltaQuantity(),
                log.getBalanceAfter(),
                log.getRelatedTicketId(),
                log.getReason(),
                log.getOperatorName(),
                log.getCreatedAt()
        )).toList();
    }

    @PreAuthorize("hasAuthority('EQUIPMENT_MANAGE')")
    @Transactional(readOnly = true)
    public List<EquipmentModels.OperationLogView> listOperationLogs() {
        return operationLogs.findTop100ByOrderByCreatedAtDesc().stream()
                .map(this::toOpLogView)
                .toList();
    }

    // ---------- 统计报表 ----------

    @PreAuthorize("hasAuthority('EQUIPMENT_ACCESS')")
    @Transactional(readOnly = true)
    public EquipmentModels.StatsView stats() {
        List<EquipmentEntity> allEquipments = equipments.findAllByOrderByAssetCodeAsc();
        List<EquipmentBorrowEntity> allBorrows = borrows.findAllByOrderByCreatedAtDesc();
        List<MaintenanceTicketEntity> allTickets = tickets.findAllByOrderByCreatedAtDesc();
        List<ConsumableEntity> allConsumables = consumables.findAllByOrderByItemCodeAsc();
        LocalDate today = LocalDate.now(LAB_TIME_ZONE);

        long available = allEquipments.stream().filter(e -> e.getStatus() == EquipmentStatus.AVAILABLE).count();
        long borrowed = allEquipments.stream().filter(e -> e.getStatus() == EquipmentStatus.BORROWED).count();
        long maintenance = allEquipments.stream().filter(e -> e.getStatus() == EquipmentStatus.MAINTENANCE).count();
        long scrapped = allEquipments.stream().filter(e -> e.getStatus() == EquipmentStatus.SCRAPPED).count();

        long pendingBorrows = allBorrows.stream().filter(b -> b.getStatus() == BorrowStatus.SUBMITTED).count();
        long activeBorrows = allBorrows.stream().filter(b -> ACTIVE_BORROW_STATUSES.contains(b.getStatus())).count();
        long overdueBorrows = allBorrows.stream().filter(b -> isOverdue(b, today)).count();

        long pendingReviewTickets = allTickets.stream().filter(t -> t.getStatus() == MaintenanceStatus.PENDING_REVIEW).count();
        long openTickets = allTickets.stream().filter(t -> ACTIVE_TICKET_STATUSES.contains(t.getStatus())).count();
        long closedTickets = allTickets.stream().filter(t -> t.getStatus() == MaintenanceStatus.CLOSED).count();
        long effectiveTickets = allTickets.stream().filter(t -> t.getStatus() != MaintenanceStatus.REJECTED).count();
        double completionRate = effectiveTickets == 0 ? 100.0 : Math.round(closedTickets * 1000.0 / effectiveTickets) / 10.0;

        Map<String, Long> categoryCounts = new LinkedHashMap<>();
        for (EquipmentCategory cat : EquipmentCategory.values()) {
            long cnt = allEquipments.stream().filter(e -> e.getCategory() == cat).count();
            if (cnt > 0) categoryCounts.put(cat.label(), cnt);
        }

        Map<UUID, Long> borrowCounts = allBorrows.stream()
                .filter(b -> b.getStatus() != BorrowStatus.REJECTED && b.getStatus() != BorrowStatus.CANCELLED)
                .collect(Collectors.groupingBy(b -> b.getEquipment().getId(), Collectors.counting()));
        List<EquipmentModels.EquipmentRankItem> topBorrowed = allEquipments.stream()
                .map(e -> new EquipmentModels.EquipmentRankItem(e.getId(), e.getAssetCode(), e.getName(), borrowCounts.getOrDefault(e.getId(), 0L)))
                .filter(item -> item.borrowCount() > 0)
                .sorted(Comparator.comparingLong(EquipmentModels.EquipmentRankItem::borrowCount).reversed())
                .limit(6)
                .toList();

        List<EquipmentModels.ConsumableView> lowStockItems = allConsumables.stream()
                .filter(ConsumableEntity::isLowStock)
                .map(this::toConsumableView)
                .toList();

        return new EquipmentModels.StatsView(
                allEquipments.size(), available, borrowed, maintenance, scrapped,
                pendingBorrows, activeBorrows, overdueBorrows,
                pendingReviewTickets, openTickets, closedTickets, completionRate,
                allConsumables.size(), lowStockItems.size(),
                categoryCounts, topBorrowed, lowStockItems
        );
    }

    // ---------- 内部辅助 ----------

    private EquipmentEntity requireEquipment(UUID id) {
        return equipments.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "设备不存在"));
    }

    private EquipmentEntity requireLockedEquipment(UUID id) {
        return equipments.findLockedById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "设备不存在"));
    }

    private EquipmentBorrowEntity requireBorrow(UUID id) {
        return borrows.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "借用申请不存在"));
    }

    private MaintenanceTicketEntity requireTicket(UUID id) {
        return tickets.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "维修工单不存在"));
    }

    private ConsumableEntity requireLockedConsumable(UUID id) {
        return consumables.findLockedById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "耗材不存在"));
    }

    private AccountEntity resolveAssignee(String username) {
        if (username == null || username.isBlank()) return null;
        return accounts.findByUsernameIgnoreCase(username.trim())
                .filter(AccountEntity::isEnabled)
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "指定的维修负责人不存在或已禁用"));
    }

    private String displayName(AccountEntity account) {
        return profiles.findByAccountId(account.getId())
                .map(MemberProfileEntity::getName)
                .orElse(account.getUsername());
    }

    private void recordOp(String targetType, UUID targetId, String action, String detail, String operatorName) {
        operationLogs.save(new EquipmentOperationLogEntity(targetType, targetId, action, detail, operatorName));
    }

    private String generateNo(String prefix) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase(Locale.ROOT);
        return prefix + "-" + LocalDate.now(LAB_TIME_ZONE).format(NO_DATE) + "-" + suffix;
    }

    private static boolean isOverdue(EquipmentBorrowEntity b, LocalDate today) {
        return (b.getStatus() == BorrowStatus.BORROWED || b.getStatus() == BorrowStatus.APPROVED)
                && b.getExpectedReturnDate().isBefore(today);
    }

    private static String trimOrNull(String value) {
        if (value == null || value.isBlank()) return null;
        return value.trim();
    }

    private EquipmentModels.EquipmentDetailView toEquipmentDetail(EquipmentEntity entity, AccountEntity viewer) {
        List<EquipmentModels.BorrowView> recentBorrows = borrows.findByEquipment_IdOrderByCreatedAtDesc(entity.getId())
                .stream().map(this::toBorrowView)
                .filter(view -> canView(viewer, view.borrowerAccountId()))
                .limit(10).toList();
        List<EquipmentModels.MaintenanceView> recentTickets = tickets.findByEquipment_IdOrderByCreatedAtDesc(entity.getId())
                .stream().map(this::toMaintenanceView)
                .filter(view -> canView(viewer, view.reporterAccountId()))
                .limit(10).toList();
        List<EquipmentModels.OperationLogView> logs = operationLogs
                .findByTargetTypeAndTargetIdOrderByCreatedAtDesc("EQUIPMENT", entity.getId())
                .stream().limit(15).map(this::toOpLogView).toList();
        return new EquipmentModels.EquipmentDetailView(toEquipmentView(entity), recentBorrows, recentTickets, logs);
    }

    /** 设备详情只对管理员展示全部近期借用/报修；普通成员仅见本人记录，其余记录不返回。 */
    private static boolean canView(AccountEntity viewer, UUID ownerAccountId) {
        return viewer == null || viewer.getRole().isSystemAdmin() || viewer.getId().equals(ownerAccountId);
    }

    private EquipmentModels.EquipmentView toEquipmentView(EquipmentEntity e) {
        return new EquipmentModels.EquipmentView(
                e.getId(), e.getAssetCode(), e.getName(), e.getModel(),
                e.getCategory(), e.getCategory().label(), e.getLocation(), e.getCustodianName(),
                e.getStatus(), e.getStatus().label(), e.getPurchaseDate(), e.getWarrantyUntil(),
                e.getManualHint(), e.getSpecs(), e.getUpdatedAt()
        );
    }

    private EquipmentModels.BorrowView toBorrowView(EquipmentBorrowEntity b) {
        LocalDate today = LocalDate.now(LAB_TIME_ZONE);
        return new EquipmentModels.BorrowView(
                b.getId(), b.getRequestNo(), b.getEquipment().getId(),
                b.getEquipment().getAssetCode(), b.getEquipment().getName(),
                b.getBorrower().getId(), b.getBorrowerName(), b.getPurpose(),
                b.getExpectedReturnDate(), b.getStatus(), b.getStatus().label(),
                b.getApproverName(), b.getReviewComment(), b.getReviewedAt(),
                b.getCheckedOutAt(), b.getReturnedAt(), b.getReturnCondition(), b.getReturnNote(),
                b.isCreatedByAgent(), isOverdue(b, today), b.getCreatedAt()
        );
    }

    private EquipmentModels.MaintenanceView toMaintenanceView(MaintenanceTicketEntity t) {
        return new EquipmentModels.MaintenanceView(
                t.getId(), t.getTicketNo(), t.getEquipment().getId(),
                t.getEquipment().getAssetCode(), t.getEquipment().getName(),
                t.getReporter().getId(), t.getReporterName(), t.getTitle(), t.getFaultDescription(),
                t.getUrgency(), t.getUrgency().label(), t.getStatus(), t.getStatus().label(),
                t.getAiDiagnosis(), t.isCreatedByAgent(), t.getAssigneeName(), t.getResolutionNote(),
                t.getReviewedByName(), t.getReviewedAt(), t.getResolvedAt(), t.getClosedAt(), t.getCreatedAt()
        );
    }

    private EquipmentModels.ConsumableView toConsumableView(ConsumableEntity c) {
        return new EquipmentModels.ConsumableView(
                c.getId(), c.getItemCode(), c.getName(), c.getSpecification(), c.getCategory(),
                c.getUnit(), c.getQuantity(), c.getSafetyStock(), c.isLowStock(),
                c.getLocation(), c.getNotes(), c.getUpdatedAt()
        );
    }

    private EquipmentModels.OperationLogView toOpLogView(EquipmentOperationLogEntity log) {
        return new EquipmentModels.OperationLogView(
                log.getId(), log.getTargetType(), log.getTargetId(),
                log.getAction(), log.getDetail(), log.getOperatorName(), log.getCreatedAt()
        );
    }
}
