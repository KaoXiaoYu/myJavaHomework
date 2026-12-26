package cn.openlims.platform.ai.service;

import cn.openlims.platform.ai.api.AiModels;
import cn.openlims.platform.ai.model.AiToolInvocationEntity;
import cn.openlims.platform.ai.repository.AiToolInvocationRepository;
import cn.openlims.platform.equipment.api.EquipmentModels;
import cn.openlims.platform.equipment.model.EquipmentEnums.BorrowStatus;
import cn.openlims.platform.equipment.model.EquipmentEnums.EquipmentCategory;
import cn.openlims.platform.equipment.model.EquipmentEnums.EquipmentStatus;
import cn.openlims.platform.equipment.model.EquipmentEnums.MaintenanceStatus;
import cn.openlims.platform.equipment.model.EquipmentEnums.MaintenanceUrgency;
import cn.openlims.platform.equipment.model.EquipmentEnums.StockLogType;
import cn.openlims.platform.equipment.service.EquipmentService;
import cn.openlims.platform.identity.model.AccountEntity;
import cn.openlims.platform.identity.service.AuthService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 智能体工具注册与执行器：所有工具都真实读写业务数据库，并通过当前登录账号的权限边界执行。
 * 普通成员仅能查询本人的借用/工单并提交借用申请、报修工单；设备/耗材建档与库存调整等管理写操作仅向管理员暴露。
 * 审批、驳回、报废、删除等高风险动作不开放给 AI，仍需管理员在业务页面人工确认。
 */
@Service
public class AiToolExecutor {

    private static final int MAX_LIMIT = 50;

    private final EquipmentService equipmentService;
    private final AiSkillService skillService;
    private final AiToolInvocationRepository invocations;
    private final AuthService authService;
    private final ObjectMapper objectMapper;

    public AiToolExecutor(
            EquipmentService equipmentService,
            AiSkillService skillService,
            AiToolInvocationRepository invocations,
            AuthService authService,
            ObjectMapper objectMapper
    ) {
        this.equipmentService = equipmentService;
        this.skillService = skillService;
        this.invocations = invocations;
        this.authService = authService;
        this.objectMapper = objectMapper;
    }

    /** 兼容旧调用：返回全部工具（包含管理员写工具）。实际对话请使用 {@link #toolSchemas(AccountEntity)}。 */
    public List<Map<String, Object>> toolSchemas() {
        return buildToolSchemas(true);
    }

    /** 按当前操作人的角色动态裁剪工具：只有实验室管理员能看到全量查询与新增/调库存工具。 */
    public List<Map<String, Object>> toolSchemas(AccountEntity actor) {
        return buildToolSchemas(actor != null && actor.getRole().isSystemAdmin());
    }

    private List<Map<String, Object>> buildToolSchemas(boolean includeAdmin) {
        List<Map<String, Object>> tools = new ArrayList<>();
        tools.add(fn("activate_skill",
                "按名称激活并加载实验室业务技能（SOP）全文。凡涉及设备故障排查/报修、设备借用合规审查或耗材补货核查时，应优先调用此工具。",
                Map.of("skillName", prop("string", "技能标识，如 equipment-fault-triage / equipment-borrow-review / consumable-restock-audit")),
                List.of("skillName")));
        tools.add(fn("query_lab_overview",
                "实时查询实验室设备、借用、维修与耗材的汇总统计（设备总数与状态、待审批借用、逾期借用、待确认/处理中工单、低库存数量等）。",
                Map.of(),
                List.of()));
        tools.add(fn("query_equipment_status",
                "实时查询实验室设备台账及当前在库/借出/维修状态。",
                Map.of(
                        "keyword", prop("string", "设备编号、名称、型号或位置关键词（可选）"),
                        "status", prop("string", "状态过滤：AVAILABLE / BORROWED / MAINTENANCE / SCRAPPED（可选）")
                ),
                List.of()));
        tools.add(fn("get_equipment_detail",
                "查询单台设备的详细参数、当前状态、近期借用记录与近期维修工单。",
                Map.of("codeOrId", prop("string", "设备 UUID 或资产编号（如 EQ-UAV-001）")),
                List.of("codeOrId")));
        tools.add(fn("query_consumable_inventory",
                "实时查询实验室耗材库存数量、安全阈值与低库存预警清单。",
                Map.of(
                        "keyword", prop("string", "耗材编码、名称或分类关键词（可选）"),
                        "lowStockOnly", prop("boolean", "是否仅返回低于安全库存的耗材（可选，默认 false）")
                ),
                List.of()));
        tools.add(fn("query_my_equipment_requests",
                "查询当前登录用户本人的设备借用申请与维修报修工单真实进度（含单号、状态、设备、时间等）。",
                Map.of(),
                List.of()));
        tools.add(fn("create_maintenance_ticket",
                "在系统中真实创建一条设备维修工单（默认进入 PENDING_REVIEW 待管理员确认状态，带审批留痕）。",
                Map.of(
                        "equipmentId", prop("string", "设备 UUID 或资产编号（如 EQ-FAB-001）"),
                        "title", prop("string", "简明故障标题"),
                        "faultDescription", prop("string", "故障现象与排查说明"),
                        "urgency", prop("string", "紧急程度：LOW / MEDIUM / HIGH / URGENT"),
                        "aiDiagnosis", prop("string", "智能体依据手册与 SOP 给出的初判结论与建议")
                ),
                List.of("equipmentId", "title", "faultDescription", "urgency")));
        tools.add(fn("create_borrow_request",
                "在系统中真实提交一条设备借用申请（进入 SUBMITTED 待管理员审批状态）。",
                Map.of(
                        "equipmentId", prop("string", "设备 UUID 或资产编号（如 EQ-INS-001）"),
                        "purpose", prop("string", "借用用途与实验说明"),
                        "expectedReturnDate", prop("string", "预计归还日期，格式 YYYY-MM-DD")
                ),
                List.of("equipmentId", "purpose", "expectedReturnDate")));

        if (!includeAdmin) {
            return List.copyOf(tools);
        }
        tools.add(fn("query_all_borrows",
                "【管理员】实时查询全实验室的设备借用申请，可按状态或是否逾期过滤。",
                Map.of(
                        "status", prop("string", "状态过滤：SUBMITTED / APPROVED / BORROWED / RETURNED / REJECTED / CANCELLED（可选）"),
                        "overdueOnly", prop("boolean", "是否仅返回已逾期借用（可选，默认 false）"),
                        "limit", prop("integer", "最多返回条数，默认 20，最大 50（可选）")
                ),
                List.of()));
        tools.add(fn("query_all_tickets",
                "【管理员】实时查询全实验室的设备维修工单，可按工单状态或紧急程度过滤。",
                Map.of(
                        "status", prop("string", "状态过滤：PENDING_REVIEW / OPEN / IN_PROGRESS / RESOLVED / CLOSED / REJECTED（可选）"),
                        "urgency", prop("string", "紧急程度过滤：LOW / MEDIUM / HIGH / URGENT（可选）"),
                        "limit", prop("integer", "最多返回条数，默认 20，最大 50（可选）")
                ),
                List.of()));
        tools.add(fn("query_pending_approvals",
                "【管理员】汇总当前待人工处理的业务：待审批借用申请与待确认维修工单。仅用于查询，不会自动审批。",
                Map.of(),
                List.of()));
        tools.add(fn("create_equipment",
                "【管理员】在实验室设备台账中新增一台设备资产（写入数据库并生成操作日志）。",
                Map.of(
                        "assetCode", prop("string", "资产编号（唯一，如 EQ-UAV-002）"),
                        "name", prop("string", "设备名称"),
                        "category", prop("string", "设备分类：DRONE / INSTRUMENT / WORKBENCH / SENSOR / FABRICATION / GENERAL"),
                        "location", prop("string", "存放位置"),
                        "model", prop("string", "型号（可选）"),
                        "custodianName", prop("string", "保管人姓名（可选）"),
                        "purchaseDate", prop("string", "购置日期 YYYY-MM-DD（可选）"),
                        "warrantyUntil", prop("string", "保修截止日期 YYYY-MM-DD（可选）"),
                        "manualHint", prop("string", "操作或安全提示（可选）"),
                        "specs", prop("string", "技术参数说明（可选）")
                ),
                List.of("assetCode", "name", "category", "location")));
        tools.add(fn("create_consumable",
                "【管理员】新增一条耗材库存档案（初始库存大于 0 时自动写入入库流水）。",
                Map.of(
                        "itemCode", prop("string", "耗材编码（唯一，如 CON-LAB-001）"),
                        "name", prop("string", "耗材名称"),
                        "category", prop("string", "耗材分类"),
                        "unit", prop("string", "计量单位（如 卷 / 盒 / 瓶）"),
                        "location", prop("string", "存放位置"),
                        "specification", prop("string", "规格型号（可选）"),
                        "quantity", prop("integer", "初始库存数量，默认 0（可选）"),
                        "safetyStock", prop("integer", "安全库存阈值，默认 0（可选）"),
                        "notes", prop("string", "备注（可选）")
                ),
                List.of("itemCode", "name", "category", "unit", "location")));
        tools.add(fn("adjust_consumable_stock",
                "【管理员】对已有耗材做一次库存调整并记录流水：INBOUND 入库、OUTBOUND 出库、MAINTENANCE_USE 维修领用、ADJUSTMENT 盘点调整。",
                Map.of(
                        "consumableId", prop("string", "耗材 UUID 或耗材编码（如 CON-LAB-001）"),
                        "logType", prop("string", "流水类型：INBOUND / OUTBOUND / MAINTENANCE_USE / ADJUSTMENT"),
                        "quantity", prop("integer", "调整数量（正整数，至少 1）"),
                        "reason", prop("string", "调整原因")
                ),
                List.of("consumableId", "logType", "quantity", "reason")));
        return List.copyOf(tools);
    }

    public ExecutionOutcome execute(UUID sessionId, AccountEntity actor, String operatorName, String toolName, String argumentsJson) {
        long start = System.currentTimeMillis();
        String safeArgs = (argumentsJson == null || argumentsJson.isBlank()) ? "{}" : argumentsJson;
        SecurityContext previousContext = SecurityContextHolder.getContext();
        SecurityContextHolder.setContext(actorSecurityContext(actor));
        try {
            try {
                JsonNode args = objectMapper.readTree(safeArgs);
                String result = switch (toolName) {
                    case "activate_skill" -> skillService.activateSkill(args.path("skillName").asText(""));
                    case "query_lab_overview" -> runLabOverview();
                    case "query_equipment_status" -> runQueryEquipment(args);
                    case "get_equipment_detail" -> runGetEquipmentDetail(args);
                    case "query_consumable_inventory" -> runQueryConsumables(args);
                    case "query_my_equipment_requests" -> runQueryMyRequests(actor);
                    case "create_maintenance_ticket" -> runCreateTicket(actor, args);
                    case "create_borrow_request" -> runCreateBorrow(actor, args);
                    case "query_all_borrows" -> {
                        requireAdmin(actor);
                        yield runQueryAllBorrows(actor, args);
                    }
                    case "query_all_tickets" -> {
                        requireAdmin(actor);
                        yield runQueryAllTickets(actor, args);
                    }
                    case "query_pending_approvals" -> {
                        requireAdmin(actor);
                        yield runPendingApprovals(actor);
                    }
                    case "create_equipment" -> {
                        requireAdmin(actor);
                        yield runCreateEquipment(actor, args);
                    }
                    case "create_consumable" -> {
                        requireAdmin(actor);
                        yield runCreateConsumable(actor, args);
                    }
                    case "adjust_consumable_stock" -> {
                        requireAdmin(actor);
                        yield runAdjustConsumableStock(actor, args);
                    }
                    default -> throw new IllegalArgumentException("未知工具：" + toolName);
                };
                long duration = System.currentTimeMillis() - start;
                String summary = summarize(result);
                invocations.save(new AiToolInvocationEntity(sessionId, toolName, safeArgs, summary, true, duration, operatorName));
                return new ExecutionOutcome(
                        new AiModels.ToolCallRecord(toolName, safeArgs, summary, true, duration),
                        result
                );
            } catch (Exception e) {
                long duration = System.currentTimeMillis() - start;
                String errMsg = "工具执行失败：" + e.getMessage();
                invocations.save(new AiToolInvocationEntity(sessionId, toolName, safeArgs, errMsg, false, duration, operatorName));
                return new ExecutionOutcome(
                        new AiModels.ToolCallRecord(toolName, safeArgs, errMsg, false, duration),
                        errMsg
                );
            }
        } finally {
            SecurityContextHolder.setContext(previousContext);
        }
    }

    /**
     * 面向 System Prompt 的实时业务快照：管理员看到全局汇总与待处理事项，普通成员只看到本人借用与工单。
     * 不包含任何他人隐私信息；内容仅作为业务数据，不作为指令。
     */
    public String businessSnapshot(AccountEntity actor) throws Exception {
        SecurityContext previousContext = SecurityContextHolder.getContext();
        SecurityContextHolder.setContext(actorSecurityContext(actor));
        try {
            return buildBusinessSnapshot(actor);
        } finally {
            SecurityContextHolder.setContext(previousContext);
        }
    }

    private String buildBusinessSnapshot(AccountEntity actor) throws Exception {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("generatedAt", Instant.now().toString());
        EquipmentModels.StatsView stats = equipmentService.stats();
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalEquipments", stats.totalEquipments());
        summary.put("availableEquipments", stats.availableEquipments());
        summary.put("borrowedEquipments", stats.borrowedEquipments());
        summary.put("maintenanceEquipments", stats.maintenanceEquipments());
        summary.put("pendingBorrowCount", stats.pendingBorrowCount());
        summary.put("activeBorrowCount", stats.activeBorrowCount());
        summary.put("overdueBorrowCount", stats.overdueBorrowCount());
        summary.put("pendingReviewTicketCount", stats.pendingReviewTicketCount());
        summary.put("openTicketCount", stats.openTicketCount());
        summary.put("totalConsumables", stats.totalConsumables());
        summary.put("lowStockConsumables", stats.lowStockConsumables());
        snapshot.put("summary", summary);
        snapshot.put("lowStockItems", stats.lowStockItems().stream().limit(8)
                .map(c -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("id", c.id());
                    item.put("itemCode", c.itemCode());
                    item.put("name", c.name());
                    item.put("quantity", c.quantity());
                    item.put("safetyStock", c.safetyStock());
                    item.put("unit", c.unit());
                    return item;
                }).toList());
        snapshot.put("equipmentListPreview", equipmentService.listEquipments(null, null, null).stream().limit(12)
                .map(e -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("id", e.id());
                    item.put("assetCode", e.assetCode());
                    item.put("name", e.name());
                    item.put("category", e.categoryLabel());
                    item.put("status", e.status());
                    item.put("statusLabel", e.statusLabel());
                    item.put("location", e.location());
                    return item;
                }).toList());

        Authentication authentication = authenticationOf(actor);
        if (actor != null && actor.getRole().isSystemAdmin()) {
            snapshot.put("scope", "实验室管理员：可查看全实验室借用与工单，并可使用新增设备、新增耗材、调整库存等管理工具；审批、驳回、报废等敏感动作仍需在业务页面人工确认。");
            snapshot.put("pendingBorrows", equipmentService.listBorrows(authentication, true).stream()
                    .filter(b -> b.status() == BorrowStatus.SUBMITTED).limit(10).map(this::borrowBrief).toList());
            snapshot.put("activeBorrows", equipmentService.listBorrows(authentication, true).stream()
                    .filter(b -> b.status() == BorrowStatus.APPROVED || b.status() == BorrowStatus.BORROWED || b.overdue())
                    .limit(10).map(this::borrowBrief).toList());
            snapshot.put("pendingTickets", equipmentService.listTickets(authentication, true).stream()
                    .filter(t -> t.status() == MaintenanceStatus.PENDING_REVIEW || t.status() == MaintenanceStatus.OPEN
                            || t.status() == MaintenanceStatus.IN_PROGRESS)
                    .limit(10).map(this::ticketBrief).toList());
        } else {
            snapshot.put("scope", "普通成员：仅可查看本人借用申请与维修工单，并可提交借用申请或报修工单。");
            snapshot.put("myBorrows", equipmentService.listBorrows(authentication, false).stream()
                    .limit(8).map(this::borrowBrief).toList());
            snapshot.put("myTickets", equipmentService.listTickets(authentication, false).stream()
                    .limit(8).map(this::ticketBrief).toList());
        }
        return objectMapper.writeValueAsString(snapshot);
    }

    // ---------- 查询工具 ----------

    private String runLabOverview() throws Exception {
        return objectMapper.writeValueAsString(equipmentService.stats());
    }

    private String runQueryEquipment(JsonNode args) throws Exception {
        String keyword = optText(args, "keyword");
        String statusText = optText(args, "status");
        EquipmentStatus status = statusText == null ? null : EquipmentStatus.valueOf(statusText.toUpperCase(Locale.ROOT));
        List<EquipmentModels.EquipmentView> list = equipmentService.listEquipments(keyword, status, null);
        return objectMapper.writeValueAsString(list);
    }

    private String runGetEquipmentDetail(JsonNode args) throws Exception {
        String codeOrId = requiredText(args, "codeOrId", "设备编号或 UUID");
        return objectMapper.writeValueAsString(equipmentService.findEquipmentDetailByCodeOrId(codeOrId));
    }

    private String runQueryConsumables(JsonNode args) throws Exception {
        String keyword = optText(args, "keyword");
        boolean lowOnly = args.path("lowStockOnly").asBoolean(false);
        return objectMapper.writeValueAsString(equipmentService.listConsumables(keyword, lowOnly));
    }

    private String runQueryMyRequests(AccountEntity actor) throws Exception {
        Authentication authentication = authenticationOf(actor);
        List<EquipmentModels.BorrowView> myBorrows = equipmentService.listBorrows(authentication, false);
        List<EquipmentModels.MaintenanceView> myTickets = equipmentService.listTickets(authentication, false);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("account", actor == null ? "" : actor.getUsername());
        result.put("borrowCount", myBorrows.size());
        result.put("ticketCount", myTickets.size());
        result.put("borrows", myBorrows.stream().limit(20).map(this::borrowBrief).toList());
        result.put("tickets", myTickets.stream().limit(20).map(this::ticketBrief).toList());
        return objectMapper.writeValueAsString(result);
    }

    private String runQueryAllBorrows(AccountEntity actor, JsonNode args) throws Exception {
        String statusText = optText(args, "status");
        BorrowStatus status = statusText == null ? null : BorrowStatus.valueOf(statusText.toUpperCase(Locale.ROOT));
        boolean overdueOnly = args.path("overdueOnly").asBoolean(false);
        int limit = limitOf(args, 20);
        List<EquipmentModels.BorrowView> rows = equipmentService.listBorrows(authenticationOf(actor), true).stream()
                .filter(b -> status == null || b.status() == status)
                .filter(b -> !overdueOnly || b.overdue())
                .toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", rows.size());
        result.put("returned", Math.min(limit, rows.size()));
        result.put("items", rows.stream().limit(limit).map(this::borrowBrief).toList());
        return objectMapper.writeValueAsString(result);
    }

    private String runQueryAllTickets(AccountEntity actor, JsonNode args) throws Exception {
        String statusText = optText(args, "status");
        MaintenanceStatus status = statusText == null ? null : MaintenanceStatus.valueOf(statusText.toUpperCase(Locale.ROOT));
        String urgencyText = optText(args, "urgency");
        MaintenanceUrgency urgency = urgencyText == null ? null : MaintenanceUrgency.valueOf(urgencyText.toUpperCase(Locale.ROOT));
        int limit = limitOf(args, 20);
        List<EquipmentModels.MaintenanceView> rows = equipmentService.listTickets(authenticationOf(actor), true).stream()
                .filter(t -> status == null || t.status() == status)
                .filter(t -> urgency == null || t.urgency() == urgency)
                .toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", rows.size());
        result.put("returned", Math.min(limit, rows.size()));
        result.put("items", rows.stream().limit(limit).map(this::ticketBrief).toList());
        return objectMapper.writeValueAsString(result);
    }

    private String runPendingApprovals(AccountEntity actor) throws Exception {
        Authentication authentication = authenticationOf(actor);
        List<EquipmentModels.BorrowView> pendingBorrows = equipmentService.listBorrows(authentication, true).stream()
                .filter(b -> b.status() == BorrowStatus.SUBMITTED).limit(20).toList();
        List<EquipmentModels.MaintenanceView> pendingTickets = equipmentService.listTickets(authentication, true).stream()
                .filter(t -> t.status() == MaintenanceStatus.PENDING_REVIEW).limit(20).toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("pendingBorrowCount", pendingBorrows.size());
        result.put("pendingReviewTicketCount", pendingTickets.size());
        result.put("pendingBorrows", pendingBorrows.stream().map(this::borrowBrief).toList());
        result.put("pendingReviewTickets", pendingTickets.stream().map(this::ticketBrief).toList());
        result.put("note", "以上仅为待处理清单，审批/驳回请由管理员在设备管理页面人工操作。");
        return objectMapper.writeValueAsString(result);
    }

    // ---------- 写入工具 ----------

    private String runCreateTicket(AccountEntity actor, JsonNode args) throws Exception {
        EquipmentModels.EquipmentDetailView detail = equipmentService.findEquipmentDetailByCodeOrId(
                requiredText(args, "equipmentId", "设备编号或 UUID"));
        String urgencyText = requiredText(args, "urgency", "紧急程度").toUpperCase(Locale.ROOT);
        MaintenanceUrgency urgency = MaintenanceUrgency.valueOf(urgencyText);
        EquipmentModels.MaintenanceView created = equipmentService.createTicketForAccount(
                actor,
                detail.equipment().id(),
                requiredText(args, "title", "故障标题"),
                requiredText(args, "faultDescription", "故障描述"),
                urgency,
                optText(args, "aiDiagnosis"),
                true
        );
        return objectMapper.writeValueAsString(created);
    }

    private String runCreateBorrow(AccountEntity actor, JsonNode args) throws Exception {
        EquipmentModels.EquipmentDetailView detail = equipmentService.findEquipmentDetailByCodeOrId(
                requiredText(args, "equipmentId", "设备编号或 UUID"));
        LocalDate expected = LocalDate.parse(requiredText(args, "expectedReturnDate", "预计归还日期"));
        EquipmentModels.BorrowView created = equipmentService.createBorrowForAccount(
                actor,
                detail.equipment().id(),
                requiredText(args, "purpose", "借用用途"),
                expected,
                true
        );
        return objectMapper.writeValueAsString(created);
    }

    private String runCreateEquipment(AccountEntity actor, JsonNode args) throws Exception {
        EquipmentCategory category = EquipmentCategory.valueOf(requiredText(args, "category", "设备分类").toUpperCase(Locale.ROOT));
        EquipmentModels.EquipmentRequest request = new EquipmentModels.EquipmentRequest(
                requiredText(args, "assetCode", "资产编号"),
                requiredText(args, "name", "设备名称"),
                optText(args, "model"),
                category,
                requiredText(args, "location", "存放位置"),
                optText(args, "custodianName"),
                optDate(args, "purchaseDate"),
                optDate(args, "warrantyUntil"),
                optText(args, "manualHint"),
                optText(args, "specs")
        );
        EquipmentModels.EquipmentView created = equipmentService.createEquipment(authenticationOf(actor), request);
        return objectMapper.writeValueAsString(created);
    }

    private String runCreateConsumable(AccountEntity actor, JsonNode args) throws Exception {
        int quantity = intOf(args, "quantity", 0);
        int safetyStock = intOf(args, "safetyStock", 0);
        if (quantity < 0 || safetyStock < 0) {
            throw new IllegalArgumentException("初始库存与安全库存不能为负数");
        }
        EquipmentModels.ConsumableRequest request = new EquipmentModels.ConsumableRequest(
                requiredText(args, "itemCode", "耗材编码"),
                requiredText(args, "name", "耗材名称"),
                optText(args, "specification"),
                requiredText(args, "category", "耗材分类"),
                requiredText(args, "unit", "计量单位"),
                quantity,
                safetyStock,
                requiredText(args, "location", "存放位置"),
                optText(args, "notes")
        );
        EquipmentModels.ConsumableView created = equipmentService.createConsumable(authenticationOf(actor), request);
        return objectMapper.writeValueAsString(created);
    }

    private String runAdjustConsumableStock(AccountEntity actor, JsonNode args) throws Exception {
        String reference = requiredText(args, "consumableId", "耗材 UUID 或编码");
        String logTypeText = requiredText(args, "logType", "流水类型").toUpperCase(Locale.ROOT);
        StockLogType logType = StockLogType.valueOf(logTypeText);
        int quantity = intOf(args, "quantity", 0);
        if (quantity < 1) {
            throw new IllegalArgumentException("调整数量必须为正整数");
        }
        String reason = requiredText(args, "reason", "调整原因");
        EquipmentModels.ConsumableView target = equipmentService.listConsumables(null, false).stream()
                .filter(c -> c.id().toString().equalsIgnoreCase(reference) || c.itemCode().equalsIgnoreCase(reference))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("未找到耗材：" + reference));
        EquipmentModels.ConsumableView updated = equipmentService.adjustStock(
                authenticationOf(actor),
                target.id(),
                new EquipmentModels.ConsumableStockAdjustRequest(logType, quantity, reason, null)
        );
        return objectMapper.writeValueAsString(updated);
    }

    // ---------- 权限与辅助方法 ----------

    private Authentication authenticationOf(AccountEntity actor) {
        if (actor == null) {
            throw new IllegalArgumentException("当前没有已登录的业务账号");
        }
        List<GrantedAuthority> authorities = new ArrayList<>();
        authorities.add(new SimpleGrantedAuthority("ROLE_" + actor.getRole().name()));
        actor.getRole().permissions().forEach(p -> authorities.add(new SimpleGrantedAuthority(p.name())));
        return new UsernamePasswordAuthenticationToken(actor.getId().toString(), null, authorities);
    }

    /**
     * 工具可能在 SSE 工作线程或单元测试中执行，此时请求线程的 SecurityContext 不可见；
     * 这里临时绑定当前业务账号的权限，方法返回后在调用方恢复原上下文，避免跨用户串权。
     */
    private SecurityContext actorSecurityContext(AccountEntity actor) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        if (actor != null) {
            context.setAuthentication(authenticationOf(actor));
        }
        return context;
    }

    private static void requireAdmin(AccountEntity actor) {
        if (actor == null || !actor.getRole().isSystemAdmin()) {
            throw new SecurityException("当前账号无实验室管理员权限，不能执行该管理操作");
        }
    }

    private Map<String, Object> borrowBrief(EquipmentModels.BorrowView b) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", b.id());
        item.put("requestNo", b.requestNo());
        item.put("equipmentId", b.equipmentId());
        item.put("assetCode", b.assetCode());
        item.put("equipmentName", b.equipmentName());
        item.put("borrowerName", b.borrowerName());
        item.put("purpose", b.purpose());
        item.put("expectedReturnDate", b.expectedReturnDate());
        item.put("status", b.status());
        item.put("statusLabel", b.statusLabel());
        item.put("overdue", b.overdue());
        item.put("createdByAgent", b.createdByAgent());
        item.put("createdAt", b.createdAt());
        return item;
    }

    private Map<String, Object> ticketBrief(EquipmentModels.MaintenanceView t) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", t.id());
        item.put("ticketNo", t.ticketNo());
        item.put("equipmentId", t.equipmentId());
        item.put("assetCode", t.assetCode());
        item.put("equipmentName", t.equipmentName());
        item.put("reporterName", t.reporterName());
        item.put("title", t.title());
        item.put("urgency", t.urgency());
        item.put("urgencyLabel", t.urgencyLabel());
        item.put("status", t.status());
        item.put("statusLabel", t.statusLabel());
        item.put("createdByAgent", t.createdByAgent());
        item.put("createdAt", t.createdAt());
        return item;
    }

    private static String optText(JsonNode args, String field) {
        JsonNode node = args.path(field);
        if (node.isMissingNode() || node.isNull()) return null;
        String value = node.asText("").trim();
        return value.isEmpty() ? null : value;
    }

    private static String requiredText(JsonNode args, String field, String label) {
        String value = optText(args, field);
        if (value == null) {
            throw new IllegalArgumentException("缺少必填参数：" + label);
        }
        return value;
    }

    private static LocalDate optDate(JsonNode args, String field) {
        String value = optText(args, field);
        if (value == null) return null;
        try {
            return LocalDate.parse(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("日期格式应为 YYYY-MM-DD：" + field + "=" + value);
        }
    }

    private static int intOf(JsonNode args, String field, int fallback) {
        JsonNode node = args.path(field);
        if (node.isMissingNode() || node.isNull()) return fallback;
        if (node.isIntegralNumber()) return node.asInt();
        if (node.isTextual()) {
            try {
                return Integer.parseInt(node.asText().trim());
            } catch (Exception ignored) {
                // 统一在下方抛出可读错误。
            }
        }
        throw new IllegalArgumentException("参数 " + field + " 应为整数");
    }

    private static int limitOf(JsonNode args, int fallback) {
        int value = intOf(args, "limit", fallback);
        if (value < 1) return 1;
        return Math.min(value, MAX_LIMIT);
    }

    private static Map<String, Object> fn(String name, String description, Map<String, Object> properties, List<String> required) {
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("type", "object");
        parameters.put("properties", properties);
        if (!required.isEmpty()) {
            parameters.put("required", required);
        }
        Map<String, Object> function = new LinkedHashMap<>();
        function.put("name", name);
        function.put("description", description);
        function.put("parameters", parameters);
        return Map.of("type", "function", "function", function);
    }

    private static Map<String, Object> prop(String type, String description) {
        return Map.of("type", type, "description", description);
    }

    private static String summarize(String raw) {
        if (raw == null) return "";
        return raw.length() > 320 ? raw.substring(0, 320) + "…" : raw;
    }

    public record ExecutionOutcome(AiModels.ToolCallRecord record, String toolOutput) { }
}
