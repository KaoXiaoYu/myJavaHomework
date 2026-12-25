package cn.openlims.platform.acceptance;

import cn.openlims.platform.common.error.ApiException;
import cn.openlims.platform.equipment.api.EquipmentModels;
import cn.openlims.platform.equipment.model.ConsumableStockLogEntity;
import cn.openlims.platform.equipment.model.EquipmentBorrowEntity;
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
import cn.openlims.platform.equipment.service.EquipmentService;
import cn.openlims.platform.identity.model.AccountEntity;
import cn.openlims.platform.identity.repository.AccountRepository;
import cn.openlims.platform.notification.model.NotificationEntity;
import cn.openlims.platform.notification.repository.NotificationRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 验收测试：通过 @MockitoSpyBean 在真实 Spring 事务内注入故障，验证产线写链路的原子性。
 *
 * <p>本类刻意不加 @Transactional：每个 service 调用都跑在自己的真实事务里并提交/回滚，
 * 故障注入点之前的写入如果未随事务回滚，会在方法返回后的独立查询里被看到。
 * 使用 H2 测试库（application.yml：ddl-auto=create-drop、Flyway 关闭），不会碰 MySQL 生产数据。</p>
 *
 * <p>另附：借用/维修状态机的服务层断言（含智能体代建工单 PENDING_REVIEW 分支），
 * 与真实 MySQL API 验收脚本 02-consumable-maintenance.mjs 互补。</p>
 */
@SpringBootTest
class EquipmentTransactionRollbackTests {

    private static final String INJECTED = "INJECTED_FAILURE_FOR_ROLLBACK_TEST";

    @Autowired
    private EquipmentService equipmentService;
    @Autowired
    private AccountRepository accounts;
    @Autowired
    private EquipmentRepository equipments;
    @Autowired
    private ConsumableRepository consumables;

    @MockitoSpyBean
    private EquipmentOperationLogRepository operationLogs;
    @MockitoSpyBean
    private EquipmentBorrowRepository borrows;
    @MockitoSpyBean
    private MaintenanceTicketRepository tickets;
    @MockitoSpyBean
    private ConsumableStockLogRepository stockLogs;
    @MockitoSpyBean
    private NotificationRepository notifications;

    /**
     * 直接调用 service 时，@PreAuthorize 读取的是 SecurityContextHolder 而不是方法入参 Authentication；
     * 因此 auth(...) 同时把同一凭据放入当前线程的 SecurityContext。
     */
    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    // ---------------------------------------------------------------- 辅助方法

    private String tag() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase(Locale.ROOT);
    }

    private AccountEntity teacher() {
        return accounts.findByUsernameIgnoreCase("teacher").orElseThrow();
    }

    private AccountEntity member() {
        return accounts.findByUsernameIgnoreCase("member").orElseThrow();
    }

    private Authentication auth(String username, String... authorities) {
        AccountEntity account = accounts.findByUsernameIgnoreCase(username).orElseThrow();
        List<SimpleGrantedAuthority> granted = Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList();
        Authentication authentication = new UsernamePasswordAuthenticationToken(account.getId().toString(), "n/a", granted);
        SecurityContextHolder.getContext().setAuthentication(authentication);
        return authentication;
    }

    private Authentication adminAuth() {
        return auth("teacher", "EQUIPMENT_ACCESS", "EQUIPMENT_MANAGE");
    }

    private Authentication memberAuth() {
        return auth("member", "EQUIPMENT_ACCESS");
    }

    private EquipmentModels.EquipmentView newEquipment(String label) {
        String code = "ACC-" + label + "-" + tag();
        return equipmentService.createEquipment(adminAuth(), new EquipmentModels.EquipmentRequest(
                code, "验收测试设备-" + label, "M-1", EquipmentCategory.GENERAL, "A-101", "验收员",
                null, null, null, null));
    }

    private EquipmentModels.ConsumableView newConsumable(int quantity) {
        return equipmentService.createConsumable(adminAuth(), new EquipmentModels.ConsumableRequest(
                null, "验收测试耗材-" + tag(), "100ml", "试剂", "瓶", quantity, 2, "B-201", null));
    }

    private Set<String> actions(String targetType, UUID targetId) {
        Set<String> result = new HashSet<>();
        for (EquipmentOperationLogEntity log : operationLogs.findByTargetTypeAndTargetIdOrderByCreatedAtDesc(targetType, targetId)) {
            result.add(log.getAction());
        }
        return result;
    }

    /** 收件人维度按通知类型 + 文本（单号/设备编号）过滤，避免命中同库其它用例的通知。 */
    private List<NotificationEntity> notificationsTo(AccountEntity recipient, String type, String text) {
        return notifications.findTop50ByRecipientIdOrderByCreatedAtDesc(recipient.getId()).stream()
                .filter(n -> type.equals(n.getType()))
                .filter(n -> (n.getTitle() != null && n.getTitle().contains(text))
                        || (n.getSummary() != null && n.getSummary().contains(text)))
                .toList();
    }

    // ---------------------------------------------------------------- 1. 创建类写链路回滚

    @Test
    void createTicket_rollsBackTicketAndEquipmentWhenOperationLogWriteFails() {
        EquipmentModels.EquipmentView eq = newEquipment("T1");
        doThrow(new IllegalStateException(INJECTED)).when(operationLogs).save(any(EquipmentOperationLogEntity.class));

        assertThrows(IllegalStateException.class, () -> equipmentService.createTicket(adminAuth(),
                new EquipmentModels.MaintenanceCreateRequest(eq.id(), "验收测试故障", "用于回滚注入", MaintenanceUrgency.HIGH, null)));

        assertEquals(EquipmentStatus.AVAILABLE, equipments.findById(eq.id()).orElseThrow().getStatus());
        assertTrue(tickets.findByEquipment_IdOrderByCreatedAtDesc(eq.id()).isEmpty(),
                "recordOp 抛异常后，先保存的维修工单必须回滚，不得残留");
        assertEquals(Set.of("CREATE"), actions("EQUIPMENT", eq.id()));
    }

    @Test
    void createConsumable_rollsBackConsumableWhenInitialStockLogFails() {
        String name = "验收测试耗材-回滚-" + tag();
        doThrow(new IllegalStateException(INJECTED)).when(stockLogs).save(any(ConsumableStockLogEntity.class));

        assertThrows(IllegalStateException.class, () -> equipmentService.createConsumable(adminAuth(),
                new EquipmentModels.ConsumableRequest(null, name, "100ml", "试剂", "瓶", 10, 2, "B-201", null)));

        assertTrue(consumables.findAll().stream().noneMatch(c -> name.equals(c.getName())),
                "初始入库流水写入失败时，耗材主档（含自动编码）必须随之回滚");
        verify(stockLogs).save(any(ConsumableStockLogEntity.class));
    }

    @Test
    void createBorrow_rollsBackBorrowWhenOperationLogWriteFails() {
        EquipmentModels.EquipmentView eq = newEquipment("T2");
        doThrow(new IllegalStateException(INJECTED)).when(operationLogs).save(any(EquipmentOperationLogEntity.class));

        assertThrows(IllegalStateException.class, () -> equipmentService.createBorrow(memberAuth(),
                new EquipmentModels.BorrowCreateRequest(eq.id(), "验收测试借用", LocalDate.now().plusDays(7))));

        assertTrue(borrows.findByEquipment_IdOrderByCreatedAtDesc(eq.id()).isEmpty(),
                "借用申请记录必须回滚，不能出现无 CREATE 日志的孤儿借用单");
        assertEquals(EquipmentStatus.AVAILABLE, equipments.findById(eq.id()).orElseThrow().getStatus());
    }

    // ---------------------------------------------------------------- 2. “流水/日志/通知已发起、后续步骤失败”整体回滚

    @Test
    void approveBorrow_rollsBackBorrowEquipmentNotificationAndLogWhenFinalSaveFails() {
        EquipmentModels.EquipmentView eq = newEquipment("T3");
        EquipmentModels.BorrowView borrow = equipmentService.createBorrow(memberAuth(),
                new EquipmentModels.BorrowCreateRequest(eq.id(), "验收测试-审批回滚", LocalDate.now().plusDays(7)));

        // 故障点设在 APPROVE 日志与通知都已发起之后：reviewBorrow 末尾的 borrows.save(borrow)。
        doThrow(new IllegalStateException(INJECTED)).when(borrows)
                .save(argThat((EquipmentBorrowEntity e) -> e != null && e.getStatus() == BorrowStatus.APPROVED));

        assertThrows(IllegalStateException.class, () -> equipmentService.reviewBorrow(adminAuth(), borrow.id(),
                new EquipmentModels.BorrowReviewRequest(true, "同意")));

        EquipmentBorrowEntity after = borrows.findById(borrow.id()).orElseThrow();
        assertEquals(BorrowStatus.SUBMITTED, after.getStatus());
        assertNull(after.getApproverName());
        assertNull(after.getReviewedAt());
        assertNull(after.getReviewComment());
        assertEquals(EquipmentStatus.AVAILABLE, equipments.findById(eq.id()).orElseThrow().getStatus(),
                "审批通过时先改的 BORROWED 必须回滚");
        assertEquals(Set.of("CREATE"), actions("BORROW", borrow.id()),
                "已发起的 APPROVE 操作日志必须随事务回滚");
        assertTrue(notificationsTo(member(), "EQUIPMENT_BORROW", eq.assetCode()).isEmpty(),
                "已发起的审批通过通知必须随事务回滚");

        // 证明故障点之前确实执行到了记录日志/通知这一步（否则上面的“无残留”不构成回滚证明）。
        verify(notifications).save(argThat((NotificationEntity n) -> n != null
                && "EQUIPMENT_BORROW".equals(n.getType()) && n.getSummary() != null
                && n.getSummary().contains(eq.assetCode())));
        verify(operationLogs).save(argThat((EquipmentOperationLogEntity l) -> l != null
                && "BORROW".equals(l.getTargetType()) && borrow.id().equals(l.getTargetId())
                && "APPROVE".equals(l.getAction())));
    }

    @Test
    void approveTicket_rollsBackTicketEquipmentNotificationAndLogWhenFinalTicketSaveFails() {
        EquipmentModels.EquipmentView eq = newEquipment("T4");
        AccountEntity memberAccount = member();
        EquipmentModels.MaintenanceView ticket = equipmentService.createTicketForAccount(memberAccount, eq.id(),
                "智能体代建-回滚", "故障描述", MaintenanceUrgency.MEDIUM, "疑似电源故障", true);
        assertEquals(MaintenanceStatus.PENDING_REVIEW, tickets.findById(ticket.id()).orElseThrow().getStatus());
        assertEquals(EquipmentStatus.AVAILABLE, equipments.findById(eq.id()).orElseThrow().getStatus());

        // 故障点设在 CONFIRM 日志、通知、设备状态变更都已发起之后：reviewTicket 末尾的 tickets.save(ticket)。
        // confirmReview 在指定了负责人时直接把状态置为 IN_PROGRESS（MaintenanceTicketEntity.java:118-119），因此匹配 IN_PROGRESS。
        doThrow(new IllegalStateException(INJECTED)).when(tickets)
                .save(argThat((MaintenanceTicketEntity t) -> t != null && t.getStatus() == MaintenanceStatus.IN_PROGRESS));

        assertThrows(IllegalStateException.class, () -> equipmentService.reviewTicket(adminAuth(), ticket.id(),
                new EquipmentModels.MaintenanceReviewRequest(true, null, "teacher")));

        MaintenanceTicketEntity after = tickets.findById(ticket.id()).orElseThrow();
        assertEquals(MaintenanceStatus.PENDING_REVIEW, after.getStatus());
        assertNull(after.getReviewedByName());
        assertNull(after.getReviewedAt());
        assertNull(after.getAssigneeName());
        assertEquals(EquipmentStatus.AVAILABLE, equipments.findById(eq.id()).orElseThrow().getStatus(),
                "确认受理时先改的 MAINTENANCE 必须回滚");
        assertEquals(Set.of("AGENT_CREATE"), actions("MAINTENANCE", ticket.id()),
                "已发起的 CONFIRM 操作日志必须随事务回滚");
        assertTrue(notificationsTo(memberAccount, "EQUIPMENT_MAINTENANCE", ticket.ticketNo()).isEmpty(),
                "已发起的确认受理通知必须随事务回滚");

        verify(notifications).save(argThat((NotificationEntity n) -> n != null
                && "EQUIPMENT_MAINTENANCE".equals(n.getType()) && n.getSummary() != null
                && n.getSummary().contains(ticket.ticketNo())));
        verify(operationLogs).save(argThat((EquipmentOperationLogEntity l) -> l != null
                && "MAINTENANCE".equals(l.getTargetType()) && ticket.id().equals(l.getTargetId())
                && "CONFIRM".equals(l.getAction())));
    }

    @Test
    void approveTicket_rollsBackWhenNotificationWriteFails() {
        EquipmentModels.EquipmentView eq = newEquipment("T5");
        AccountEntity memberAccount = member();
        EquipmentModels.MaintenanceView ticket = equipmentService.createTicketForAccount(memberAccount, eq.id(),
                "智能体代建-通知失败", "故障描述", MaintenanceUrgency.MEDIUM, null, true);

        doThrow(new IllegalStateException(INJECTED)).when(notifications).save(any(NotificationEntity.class));

        assertThrows(IllegalStateException.class, () -> equipmentService.reviewTicket(adminAuth(), ticket.id(),
                new EquipmentModels.MaintenanceReviewRequest(true, null, "teacher")));

        MaintenanceTicketEntity after = tickets.findById(ticket.id()).orElseThrow();
        assertEquals(MaintenanceStatus.PENDING_REVIEW, after.getStatus());
        assertNull(after.getReviewedByName());
        assertNull(after.getAssigneeName());
        assertEquals(EquipmentStatus.AVAILABLE, equipments.findById(eq.id()).orElseThrow().getStatus());
        assertEquals(Set.of("AGENT_CREATE"), actions("MAINTENANCE", ticket.id()));
        assertTrue(notificationsTo(memberAccount, "EQUIPMENT_MAINTENANCE", ticket.ticketNo()).isEmpty());
        // 通知在 CONFIRM 日志之前，异常使流程根本走不到 recordOp
        verify(operationLogs, never()).save(argThat((EquipmentOperationLogEntity l) -> l != null
                && "CONFIRM".equals(l.getAction())));
    }

    // ---------------------------------------------------------------- 3. 耗材库存 / 维修解决回滚

    @Test
    void resolveTicket_rollsBackConsumableTicketStockLogAndOperationLogWhenOperationLogFails() {
        EquipmentModels.EquipmentView eq = newEquipment("T6");
        EquipmentModels.MaintenanceView ticket = equipmentService.createTicket(adminAuth(),
                new EquipmentModels.MaintenanceCreateRequest(eq.id(), "无法开机", "按下电源无反应", MaintenanceUrgency.HIGH, null));
        equipmentService.startTicket(adminAuth(), ticket.id(), "teacher");
        EquipmentModels.ConsumableView cons = newConsumable(10);
        assertEquals(10, consumables.findById(cons.id()).orElseThrow().getQuantity());

        // 故障点：耗材扣减、MAINTENANCE_USE 流水、工单 resolve 均已执行，最后一条 RESOLVE 操作日志写入失败。
        doThrow(new IllegalStateException(INJECTED)).when(operationLogs).save(any(EquipmentOperationLogEntity.class));

        assertThrows(IllegalStateException.class, () -> equipmentService.resolveTicket(adminAuth(), ticket.id(),
                new EquipmentModels.MaintenanceResolveRequest("更换电源模块", cons.id(), 3)));

        MaintenanceTicketEntity after = tickets.findById(ticket.id()).orElseThrow();
        assertEquals(MaintenanceStatus.IN_PROGRESS, after.getStatus());
        assertNull(after.getResolutionNote());
        assertNull(after.getResolvedAt());
        assertEquals(10, consumables.findById(cons.id()).orElseThrow().getQuantity(),
                "维修领用的库存扣减必须回滚");
        List<ConsumableStockLogEntity> logs = stockLogs.findByConsumable_IdOrderByCreatedAtDesc(cons.id());
        assertEquals(1, logs.size(), "只应剩建档时的初始 INBOUND 流水，新流水不得残留");
        assertEquals(StockLogType.INBOUND, logs.get(0).getLogType());
        assertEquals(10, logs.get(0).getBalanceAfter());
        assertEquals(Set.of("CREATE", "START"), actions("MAINTENANCE", ticket.id()),
                "已发起的 RESOLVE 操作日志必须回滚");

        // 故障前确已构造并尝试写入 -3 / 余额 7 的维修领用流水与 RESOLVE 日志。
        verify(stockLogs).save(argThat((ConsumableStockLogEntity l) -> l != null
                && l.getLogType() == StockLogType.MAINTENANCE_USE && l.getDeltaQuantity() == -3
                && l.getBalanceAfter() == 7 && ticket.id().equals(l.getRelatedTicketId())));
        verify(operationLogs).save(argThat((EquipmentOperationLogEntity l) -> l != null
                && "MAINTENANCE".equals(l.getTargetType()) && ticket.id().equals(l.getTargetId())
                && "RESOLVE".equals(l.getAction())));
    }

    @Test
    void resolveTicket_rollsBackConsumableAndTicketWhenStockLogWriteFails() {
        EquipmentModels.EquipmentView eq = newEquipment("T7");
        EquipmentModels.MaintenanceView ticket = equipmentService.createTicket(adminAuth(),
                new EquipmentModels.MaintenanceCreateRequest(eq.id(), "风扇异响", "开机后风扇噪音大", MaintenanceUrgency.MEDIUM, null));
        EquipmentModels.ConsumableView cons = newConsumable(10);

        doThrow(new IllegalStateException(INJECTED)).when(stockLogs).save(any(ConsumableStockLogEntity.class));

        assertThrows(IllegalStateException.class, () -> equipmentService.resolveTicket(adminAuth(), ticket.id(),
                new EquipmentModels.MaintenanceResolveRequest("更换散热风扇", cons.id(), 2)));

        MaintenanceTicketEntity after = tickets.findById(ticket.id()).orElseThrow();
        assertEquals(MaintenanceStatus.OPEN, after.getStatus());
        assertNull(after.getResolutionNote());
        assertNull(after.getResolvedAt());
        assertEquals(10, consumables.findById(cons.id()).orElseThrow().getQuantity());
        List<ConsumableStockLogEntity> logs = stockLogs.findByConsumable_IdOrderByCreatedAtDesc(cons.id());
        assertEquals(1, logs.size());
        assertEquals(StockLogType.INBOUND, logs.get(0).getLogType());
        assertEquals(Set.of("CREATE"), actions("MAINTENANCE", ticket.id()));
        verify(stockLogs).save(argThat((ConsumableStockLogEntity l) -> l != null
                && l.getLogType() == StockLogType.MAINTENANCE_USE && l.getDeltaQuantity() == -2));
    }

    @Test
    void closeTicket_rollsBackClosedStateEquipmentNotificationAndLogWhenOperationLogFails() {
        EquipmentModels.EquipmentView eq = newEquipment("T8");
        EquipmentModels.MaintenanceView ticket = equipmentService.createTicket(adminAuth(),
                new EquipmentModels.MaintenanceCreateRequest(eq.id(), "保险丝熔断", "无法上电", MaintenanceUrgency.HIGH, null));
        equipmentService.resolveTicket(adminAuth(), ticket.id(), new EquipmentModels.MaintenanceResolveRequest("已更换保险丝", null, null));
        assertEquals(MaintenanceStatus.RESOLVED, tickets.findById(ticket.id()).orElseThrow().getStatus());
        assertEquals(EquipmentStatus.MAINTENANCE, equipments.findById(eq.id()).orElseThrow().getStatus());

        // 故障点：工单已 close、设备已恢复 AVAILABLE、关闭通知已发起，最后 CLOSE 操作日志失败。
        doThrow(new IllegalStateException(INJECTED)).when(operationLogs).save(any(EquipmentOperationLogEntity.class));

        assertThrows(IllegalStateException.class, () -> equipmentService.closeTicket(adminAuth(), ticket.id(),
                new EquipmentModels.MaintenanceCloseRequest("验收通过")));

        MaintenanceTicketEntity after = tickets.findById(ticket.id()).orElseThrow();
        assertEquals(MaintenanceStatus.RESOLVED, after.getStatus());
        assertNull(after.getClosedAt());
        assertEquals(EquipmentStatus.MAINTENANCE, equipments.findById(eq.id()).orElseThrow().getStatus(),
                "关闭工单时恢复的 AVAILABLE 必须回滚");
        assertEquals(Set.of("CREATE", "RESOLVE"), actions("MAINTENANCE", ticket.id()),
                "已发起的 CLOSE 操作日志必须回滚");
        assertTrue(notificationsTo(teacher(), "EQUIPMENT_MAINTENANCE", ticket.ticketNo()).isEmpty(),
                "已发起的验收关闭通知必须回滚");

        verify(notifications).save(argThat((NotificationEntity n) -> n != null
                && "EQUIPMENT_MAINTENANCE".equals(n.getType()) && n.getSummary() != null
                && n.getSummary().contains(ticket.ticketNo()) && n.getTitle() != null
                && n.getTitle().contains("已验收关闭")));
        verify(operationLogs).save(argThat((EquipmentOperationLogEntity l) -> l != null
                && "MAINTENANCE".equals(l.getTargetType()) && ticket.id().equals(l.getTargetId())
                && "CLOSE".equals(l.getAction())));
    }

    @Test
    void returnBorrowAbnormal_rollsBackReturnEquipmentAndAutoTicketWhenOperationLogFails() {
        EquipmentModels.EquipmentView eq = newEquipment("T9");
        EquipmentModels.BorrowView borrow = equipmentService.createBorrow(memberAuth(),
                new EquipmentModels.BorrowCreateRequest(eq.id(), "验收测试-异常归还回滚", LocalDate.now().plusDays(3)));
        equipmentService.reviewBorrow(adminAuth(), borrow.id(), new EquipmentModels.BorrowReviewRequest(true, "同意"));
        equipmentService.checkoutBorrow(adminAuth(), borrow.id());
        assertEquals(EquipmentStatus.BORROWED, equipments.findById(eq.id()).orElseThrow().getStatus());

        // 故障点：借用单已标 RETURNED、设备已转 MAINTENANCE、异常归还自动转报修单已保存，CREATE 日志失败。
        doThrow(new IllegalStateException(INJECTED)).when(operationLogs).save(any(EquipmentOperationLogEntity.class));

        assertThrows(IllegalStateException.class, () -> equipmentService.returnBorrow(adminAuth(), borrow.id(),
                new EquipmentModels.BorrowReturnRequest(ReturnCondition.ABNORMAL, "屏幕碎裂")));

        EquipmentBorrowEntity after = borrows.findById(borrow.id()).orElseThrow();
        assertEquals(BorrowStatus.BORROWED, after.getStatus());
        assertNull(after.getReturnedAt());
        assertNull(after.getReturnCondition());
        assertNull(after.getReturnNote());
        assertEquals(EquipmentStatus.BORROWED, equipments.findById(eq.id()).orElseThrow().getStatus());
        assertTrue(tickets.findByEquipment_IdOrderByCreatedAtDesc(eq.id()).isEmpty(),
                "异常归还自动生成的报修单必须回滚");
        assertEquals(Set.of("CREATE", "APPROVE", "CHECKOUT"), actions("BORROW", borrow.id()));
        assertEquals(Set.of("CREATE"), actions("EQUIPMENT", eq.id()));
    }

    // ---------------------------------------------------------------- 4. 耗材调整 / 超量出库无部分写入

    @Test
    void adjustStock_rollsBackQuantityWhenStockLogWriteFails() {
        EquipmentModels.ConsumableView cons = newConsumable(10);

        doThrow(new IllegalStateException(INJECTED)).when(stockLogs).save(any(ConsumableStockLogEntity.class));

        assertThrows(IllegalStateException.class, () -> equipmentService.adjustStock(adminAuth(), cons.id(),
                new EquipmentModels.ConsumableStockAdjustRequest(StockLogType.OUTBOUND, 4, "验收测试出库", null)));

        assertEquals(10, consumables.findById(cons.id()).orElseThrow().getQuantity(),
                "流水写入失败时库存扣减必须回滚");
        List<ConsumableStockLogEntity> logs = stockLogs.findByConsumable_IdOrderByCreatedAtDesc(cons.id());
        assertEquals(1, logs.size());
        assertEquals(StockLogType.INBOUND, logs.get(0).getLogType());
        assertEquals(10, logs.get(0).getBalanceAfter());
        verify(stockLogs).save(argThat((ConsumableStockLogEntity l) -> l != null
                && l.getLogType() == StockLogType.OUTBOUND && l.getDeltaQuantity() == -4
                && l.getBalanceAfter() == 6));
    }

    @Test
    void adjustStock_blocksOverdrawWithoutAnyWrite() {
        EquipmentModels.ConsumableView cons = newConsumable(5);
        int beforeLogs = stockLogs.findByConsumable_IdOrderByCreatedAtDesc(cons.id()).size();
        assertEquals(1, beforeLogs);

        ApiException ex = assertThrows(ApiException.class, () -> equipmentService.adjustStock(adminAuth(), cons.id(),
                new EquipmentModels.ConsumableStockAdjustRequest(StockLogType.OUTBOUND, 6, "验收测试超量出库", null)));

        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        assertTrue(ex.getMessage().contains("库存不足"), "实际消息：" + ex.getMessage());
        assertEquals(5, consumables.findById(cons.id()).orElseThrow().getQuantity());
        List<ConsumableStockLogEntity> logs = stockLogs.findByConsumable_IdOrderByCreatedAtDesc(cons.id());
        assertEquals(1, logs.size(), "被拒的超量出库不得留下任何流水");
        assertEquals(StockLogType.INBOUND, logs.get(0).getLogType());
    }

    @Test
    void resolveTicket_withOverdrawIsRejectedAndLeavesNoPartialWrites() {
        EquipmentModels.EquipmentView eq = newEquipment("T10");
        EquipmentModels.MaintenanceView ticket = equipmentService.createTicket(adminAuth(),
                new EquipmentModels.MaintenanceCreateRequest(eq.id(), "缺耗材维修", "需要更换滤芯", MaintenanceUrgency.MEDIUM, null));
        EquipmentModels.ConsumableView cons = newConsumable(2);

        ApiException ex = assertThrows(ApiException.class, () -> equipmentService.resolveTicket(adminAuth(), ticket.id(),
                new EquipmentModels.MaintenanceResolveRequest("更换滤芯", cons.id(), 3)));

        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        assertTrue(ex.getMessage().contains("库存不足"), "实际消息：" + ex.getMessage());
        MaintenanceTicketEntity after = tickets.findById(ticket.id()).orElseThrow();
        assertEquals(MaintenanceStatus.OPEN, after.getStatus(), "维修领用超量被拒后工单不得进入 RESOLVED");
        assertNull(after.getResolutionNote());
        assertEquals(2, consumables.findById(cons.id()).orElseThrow().getQuantity());
        List<ConsumableStockLogEntity> logs = stockLogs.findByConsumable_IdOrderByCreatedAtDesc(cons.id());
        assertEquals(1, logs.size());
        assertEquals(StockLogType.INBOUND, logs.get(0).getLogType());
        assertEquals(Set.of("CREATE"), actions("MAINTENANCE", ticket.id()));
    }

    // ---------------------------------------------------------------- 5. 状态机（服务层 + DB 复核）

    @Test
    void borrowedEquipment_rejectsIllegalTransitionsWithoutStateChange() {
        EquipmentModels.EquipmentView eq = newEquipment("SM1");
        EquipmentModels.BorrowView borrow = equipmentService.createBorrow(memberAuth(),
                new EquipmentModels.BorrowCreateRequest(eq.id(), "状态机验收-借用", LocalDate.now().plusDays(5)));

        // SUBMITTED：不能领用、不能归还、不能重复审批但驳回空原因
        ApiException checkoutSubmitted = assertThrows(ApiException.class,
                () -> equipmentService.checkoutBorrow(adminAuth(), borrow.id()));
        assertEquals(HttpStatus.CONFLICT, checkoutSubmitted.getStatus());
        ApiException returnSubmitted = assertThrows(ApiException.class,
                () -> equipmentService.returnBorrow(adminAuth(), borrow.id(), new EquipmentModels.BorrowReturnRequest(ReturnCondition.INTACT, null)));
        assertEquals(HttpStatus.CONFLICT, returnSubmitted.getStatus());
        ApiException rejectWithoutComment = assertThrows(ApiException.class,
                () -> equipmentService.reviewBorrow(adminAuth(), borrow.id(), new EquipmentModels.BorrowReviewRequest(false, "  ")));
        assertEquals(HttpStatus.BAD_REQUEST, rejectWithoutComment.getStatus());
        assertEquals(BorrowStatus.SUBMITTED, borrows.findById(borrow.id()).orElseThrow().getStatus());
        assertEquals(EquipmentStatus.AVAILABLE, equipments.findById(eq.id()).orElseThrow().getStatus());

        // SUBMITTED -> APPROVED
        equipmentService.reviewBorrow(adminAuth(), borrow.id(), new EquipmentModels.BorrowReviewRequest(true, "同意"));
        EquipmentBorrowEntity approved = borrows.findById(borrow.id()).orElseThrow();
        assertEquals(BorrowStatus.APPROVED, approved.getStatus());
        assertEquals(EquipmentStatus.BORROWED, equipments.findById(eq.id()).orElseThrow().getStatus());
        assertNotNull(approved.getApproverName());
        assertNotNull(approved.getReviewedAt());

        // APPROVED：重复审批 / 再次申请同设备 / 报废 均被拒
        ApiException duplicateReview = assertThrows(ApiException.class,
                () -> equipmentService.reviewBorrow(adminAuth(), borrow.id(), new EquipmentModels.BorrowReviewRequest(true, "重复审批")));
        assertEquals(HttpStatus.CONFLICT, duplicateReview.getStatus());
        ApiException secondBorrow = assertThrows(ApiException.class, () -> equipmentService.createBorrow(memberAuth(),
                new EquipmentModels.BorrowCreateRequest(eq.id(), "重复申请", LocalDate.now().plusDays(2))));
        assertEquals(HttpStatus.CONFLICT, secondBorrow.getStatus());
        ApiException scrapApproved = assertThrows(ApiException.class,
                () -> equipmentService.scrapEquipment(adminAuth(), eq.id(), "测试报废"));
        assertEquals(HttpStatus.CONFLICT, scrapApproved.getStatus());
        assertEquals(BorrowStatus.APPROVED, borrows.findById(borrow.id()).orElseThrow().getStatus());
        assertEquals(EquipmentStatus.BORROWED, equipments.findById(eq.id()).orElseThrow().getStatus());
        assertEquals(1, borrows.findByEquipment_IdOrderByCreatedAtDesc(eq.id()).size());
        assertEquals(Set.of("CREATE", "APPROVE"), actions("BORROW", borrow.id()));

        // APPROVED -> BORROWED
        equipmentService.checkoutBorrow(adminAuth(), borrow.id());
        EquipmentBorrowEntity checkedOut = borrows.findById(borrow.id()).orElseThrow();
        assertEquals(BorrowStatus.BORROWED, checkedOut.getStatus());
        assertNotNull(checkedOut.getCheckedOutAt());
        assertEquals(EquipmentStatus.BORROWED, equipments.findById(eq.id()).orElseThrow().getStatus());

        // BORROWED：重复领用 / 报废 被拒
        ApiException duplicateCheckout = assertThrows(ApiException.class,
                () -> equipmentService.checkoutBorrow(adminAuth(), borrow.id()));
        assertEquals(HttpStatus.CONFLICT, duplicateCheckout.getStatus());
        ApiException scrapBorrowed = assertThrows(ApiException.class,
                () -> equipmentService.scrapEquipment(adminAuth(), eq.id(), "借出中报废"));
        assertEquals(HttpStatus.CONFLICT, scrapBorrowed.getStatus());
        assertEquals(BorrowStatus.BORROWED, borrows.findById(borrow.id()).orElseThrow().getStatus());
        assertEquals(EquipmentStatus.BORROWED, equipments.findById(eq.id()).orElseThrow().getStatus());

        // BORROWED -> RETURNED（完好归还），设备恢复 AVAILABLE
        equipmentService.returnBorrow(adminAuth(), borrow.id(), new EquipmentModels.BorrowReturnRequest(ReturnCondition.INTACT, "完好"));
        EquipmentBorrowEntity returned = borrows.findById(borrow.id()).orElseThrow();
        assertEquals(BorrowStatus.RETURNED, returned.getStatus());
        assertEquals(ReturnCondition.INTACT, returned.getReturnCondition());
        assertNotNull(returned.getReturnedAt());
        assertEquals(EquipmentStatus.AVAILABLE, equipments.findById(eq.id()).orElseThrow().getStatus());

        // RETURNED：已归还不能再次领用 / 归还 / 审批
        ApiException checkoutReturned = assertThrows(ApiException.class,
                () -> equipmentService.checkoutBorrow(adminAuth(), borrow.id()));
        assertEquals(HttpStatus.CONFLICT, checkoutReturned.getStatus());
        ApiException returnReturned = assertThrows(ApiException.class,
                () -> equipmentService.returnBorrow(adminAuth(), borrow.id(), new EquipmentModels.BorrowReturnRequest(ReturnCondition.INTACT, "重复归还")));
        assertEquals(HttpStatus.CONFLICT, returnReturned.getStatus());
        ApiException reviewReturned = assertThrows(ApiException.class,
                () -> equipmentService.reviewBorrow(adminAuth(), borrow.id(), new EquipmentModels.BorrowReviewRequest(true, "重复审批")));
        assertEquals(HttpStatus.CONFLICT, reviewReturned.getStatus());

        assertEquals(BorrowStatus.RETURNED, borrows.findById(borrow.id()).orElseThrow().getStatus());
        assertEquals(EquipmentStatus.AVAILABLE, equipments.findById(eq.id()).orElseThrow().getStatus());
        assertEquals(Set.of("CREATE", "APPROVE", "CHECKOUT", "RETURN"), actions("BORROW", borrow.id()),
                "非法迁移不得写任何操作日志");
    }

    @Test
    void maintenanceTicket_illegalTransitionsLeaveStateUnchanged() {
        EquipmentModels.EquipmentView eq = newEquipment("SM2");
        EquipmentModels.MaintenanceView ticket = equipmentService.createTicket(adminAuth(),
                new EquipmentModels.MaintenanceCreateRequest(eq.id(), "状态机-维修", "风扇不转", MaintenanceUrgency.MEDIUM, null));
        assertEquals(Set.of("CREATE"), actions("MAINTENANCE", ticket.id()));

        // OPEN：待维修状态不能直接关闭/验收；只能开始维修或直接提交修复结果
        ApiException closeOpen = assertThrows(ApiException.class,
                () -> equipmentService.closeTicket(adminAuth(), ticket.id(), new EquipmentModels.MaintenanceCloseRequest("未修先关")));
        assertEquals(HttpStatus.CONFLICT, closeOpen.getStatus());
        assertEquals(MaintenanceStatus.OPEN, tickets.findById(ticket.id()).orElseThrow().getStatus());
        assertEquals(EquipmentStatus.MAINTENANCE, equipments.findById(eq.id()).orElseThrow().getStatus());

        // OPEN -> IN_PROGRESS
        equipmentService.startTicket(adminAuth(), ticket.id(), "teacher");
        MaintenanceTicketEntity inProgress = tickets.findById(ticket.id()).orElseThrow();
        assertEquals(MaintenanceStatus.IN_PROGRESS, inProgress.getStatus());
        // assignee 是懒加载代理，事务外只能读非懒加载的 assigneeName 快照字段（存的是显示名"示例导师"，不是登录名）
        assertEquals("示例导师", inProgress.getAssigneeName());
        // 注意：管理员直接创建的工单 startTicket 只写 assignee/assigneeName，不写 reviewedByName（此处为 null）
        assertNull(inProgress.getReviewedByName());

        // IN_PROGRESS：重复开始维修被拒；未解决不能关闭
        ApiException startAgain = assertThrows(ApiException.class,
                () -> equipmentService.startTicket(adminAuth(), ticket.id(), "member"));
        assertEquals(HttpStatus.CONFLICT, startAgain.getStatus());
        ApiException closeInProgress = assertThrows(ApiException.class,
                () -> equipmentService.closeTicket(adminAuth(), ticket.id(), null));
        assertEquals(HttpStatus.CONFLICT, closeInProgress.getStatus());
        assertEquals(MaintenanceStatus.IN_PROGRESS, tickets.findById(ticket.id()).orElseThrow().getStatus());
        assertEquals(Set.of("CREATE", "START"), actions("MAINTENANCE", ticket.id()));

        // IN_PROGRESS -> RESOLVED
        equipmentService.resolveTicket(adminAuth(), ticket.id(), new EquipmentModels.MaintenanceResolveRequest("已更换风扇", null, null));
        MaintenanceTicketEntity resolved = tickets.findById(ticket.id()).orElseThrow();
        assertEquals(MaintenanceStatus.RESOLVED, resolved.getStatus());
        assertNotNull(resolved.getResolvedAt());
        assertEquals("已更换风扇", resolved.getResolutionNote());
        // 解决不改变设备状态（仍由工单占用为 MAINTENANCE）
        assertEquals(EquipmentStatus.MAINTENANCE, equipments.findById(eq.id()).orElseThrow().getStatus());

        // RESOLVED：不能重复开始 / 重复解决
        ApiException startResolved = assertThrows(ApiException.class,
                () -> equipmentService.startTicket(adminAuth(), ticket.id(), "teacher"));
        assertEquals(HttpStatus.CONFLICT, startResolved.getStatus());
        ApiException resolveResolved = assertThrows(ApiException.class,
                () -> equipmentService.resolveTicket(adminAuth(), ticket.id(), new EquipmentModels.MaintenanceResolveRequest("重复解决", null, null)));
        assertEquals(HttpStatus.CONFLICT, resolveResolved.getStatus());
        assertEquals(MaintenanceStatus.RESOLVED, tickets.findById(ticket.id()).orElseThrow().getStatus());
        assertEquals(Set.of("CREATE", "START", "RESOLVE"), actions("MAINTENANCE", ticket.id()));

        // RESOLVED -> CLOSED；设备无其它活跃工单，恢复 AVAILABLE
        equipmentService.closeTicket(adminAuth(), ticket.id(), new EquipmentModels.MaintenanceCloseRequest("验收通过"));
        MaintenanceTicketEntity closed = tickets.findById(ticket.id()).orElseThrow();
        assertEquals(MaintenanceStatus.CLOSED, closed.getStatus());
        assertNotNull(closed.getClosedAt());
        assertEquals(EquipmentStatus.AVAILABLE, equipments.findById(eq.id()).orElseThrow().getStatus());

        // CLOSED：终态不得再次关闭/解决/驳回/开始
        ApiException closeClosed = assertThrows(ApiException.class,
                () -> equipmentService.closeTicket(adminAuth(), ticket.id(), null));
        assertEquals(HttpStatus.CONFLICT, closeClosed.getStatus());
        ApiException resolveClosed = assertThrows(ApiException.class,
                () -> equipmentService.resolveTicket(adminAuth(), ticket.id(), new EquipmentModels.MaintenanceResolveRequest("终态再解决", null, null)));
        assertEquals(HttpStatus.CONFLICT, resolveClosed.getStatus());
        ApiException rejectClosed = assertThrows(ApiException.class,
                () -> equipmentService.reviewTicket(adminAuth(), ticket.id(), new EquipmentModels.MaintenanceReviewRequest(false, "终态再驳回", null)));
        assertEquals(HttpStatus.CONFLICT, rejectClosed.getStatus());
        assertEquals(MaintenanceStatus.CLOSED, tickets.findById(ticket.id()).orElseThrow().getStatus());
        assertEquals(EquipmentStatus.AVAILABLE, equipments.findById(eq.id()).orElseThrow().getStatus());
        assertEquals(Set.of("CREATE", "START", "RESOLVE", "CLOSE"), actions("MAINTENANCE", ticket.id()),
                "非法迁移不得写任何操作日志");
    }

    @Test
    void agentTicket_pendingReviewBranchApproveRejectAndIllegalTransitions() {
        AccountEntity memberAccount = member();

        // 智能体代建：PENDING_REVIEW，设备保持 AVAILABLE（不提前占用）
        EquipmentModels.EquipmentView eqA = newEquipment("SM3");
        EquipmentModels.MaintenanceView agentTicket = equipmentService.createTicketForAccount(memberAccount, eqA.id(),
                "智能体代建-投影仪无信号", "检测不到 HDMI 信号", MaintenanceUrgency.MEDIUM, "疑似线缆松动", true);
        MaintenanceTicketEntity pending = tickets.findById(agentTicket.id()).orElseThrow();
        assertEquals(MaintenanceStatus.PENDING_REVIEW, pending.getStatus());
        assertEquals(EquipmentStatus.AVAILABLE, equipments.findById(eqA.id()).orElseThrow().getStatus());
        assertEquals(Set.of("AGENT_CREATE"), actions("MAINTENANCE", agentTicket.id()));

        // PENDING_REVIEW：不能开始维修/解决/关闭；驳回必须填理由
        ApiException startPending = assertThrows(ApiException.class,
                () -> equipmentService.startTicket(adminAuth(), agentTicket.id(), "teacher"));
        assertEquals(HttpStatus.CONFLICT, startPending.getStatus());
        ApiException resolvePending = assertThrows(ApiException.class,
                () -> equipmentService.resolveTicket(adminAuth(), agentTicket.id(), new EquipmentModels.MaintenanceResolveRequest("未审先修", null, null)));
        assertEquals(HttpStatus.CONFLICT, resolvePending.getStatus());
        ApiException closePending = assertThrows(ApiException.class,
                () -> equipmentService.closeTicket(adminAuth(), agentTicket.id(), null));
        assertEquals(HttpStatus.CONFLICT, closePending.getStatus());
        ApiException rejectWithoutComment = assertThrows(ApiException.class, () -> equipmentService.reviewTicket(adminAuth(),
                agentTicket.id(), new EquipmentModels.MaintenanceReviewRequest(false, "   ", null)));
        assertEquals(HttpStatus.BAD_REQUEST, rejectWithoutComment.getStatus());
        assertEquals(MaintenanceStatus.PENDING_REVIEW, tickets.findById(agentTicket.id()).orElseThrow().getStatus());
        assertEquals(EquipmentStatus.AVAILABLE, equipments.findById(eqA.id()).orElseThrow().getStatus());
        assertEquals(Set.of("AGENT_CREATE"), actions("MAINTENANCE", agentTicket.id()));

        // PENDING_REVIEW -> IN_PROGRESS（确认受理；confirmReview 在指定负责人 teacher 时直接进入 IN_PROGRESS）；设备转 MAINTENANCE
        equipmentService.reviewTicket(adminAuth(), agentTicket.id(),
                new EquipmentModels.MaintenanceReviewRequest(true, null, "teacher"));
        MaintenanceTicketEntity approved = tickets.findById(agentTicket.id()).orElseThrow();
        assertEquals(MaintenanceStatus.IN_PROGRESS, approved.getStatus());
        // assigneeName / reviewedByName 存的是账号显示名"示例导师"（teacher 账号），不是登录名
        assertEquals("示例导师", approved.getAssigneeName());
        assertEquals("示例导师", approved.getReviewedByName());
        assertNotNull(approved.getReviewedAt());
        assertEquals(EquipmentStatus.MAINTENANCE, equipments.findById(eqA.id()).orElseThrow().getStatus());
        assertEquals(Set.of("AGENT_CREATE", "CONFIRM"), actions("MAINTENANCE", agentTicket.id()));
        assertEquals(1, notificationsTo(memberAccount, "EQUIPMENT_MAINTENANCE", agentTicket.ticketNo()).size());

        // IN_PROGRESS：重复审批被拒，状态/日志/通知不变
        int notificationsBefore = notificationsTo(memberAccount, "EQUIPMENT_MAINTENANCE", agentTicket.ticketNo()).size();
        ApiException reviewAgain = assertThrows(ApiException.class, () -> equipmentService.reviewTicket(adminAuth(),
                agentTicket.id(), new EquipmentModels.MaintenanceReviewRequest(true, null, "teacher")));
        assertEquals(HttpStatus.CONFLICT, reviewAgain.getStatus());
        assertEquals(MaintenanceStatus.IN_PROGRESS, tickets.findById(agentTicket.id()).orElseThrow().getStatus());
        assertEquals(Set.of("AGENT_CREATE", "CONFIRM"), actions("MAINTENANCE", agentTicket.id()));
        assertEquals(notificationsBefore, notificationsTo(memberAccount, "EQUIPMENT_MAINTENANCE", agentTicket.ticketNo()).size());

        // 另一张智能体工单：PENDING_REVIEW -> REJECTED（设备仍 AVAILABLE，不产生占用/释放）
        EquipmentModels.EquipmentView eqB = newEquipment("SM4");
        EquipmentModels.MaintenanceView rejectTarget = equipmentService.createTicketForAccount(memberAccount, eqB.id(),
                "智能体代建-鼠标失灵", "左键无响应", MaintenanceUrgency.LOW, null, true);
        equipmentService.reviewTicket(adminAuth(), rejectTarget.id(),
                new EquipmentModels.MaintenanceReviewRequest(false, "非设备故障，属于个人设置问题", null));
        MaintenanceTicketEntity rejected = tickets.findById(rejectTarget.id()).orElseThrow();
        assertEquals(MaintenanceStatus.REJECTED, rejected.getStatus());
        assertEquals(EquipmentStatus.AVAILABLE, equipments.findById(eqB.id()).orElseThrow().getStatus());
        assertEquals(Set.of("AGENT_CREATE", "REJECT"), actions("MAINTENANCE", rejectTarget.id()));
        assertEquals(1, notificationsTo(memberAccount, "EQUIPMENT_MAINTENANCE", rejectTarget.ticketNo()).size());
        // REJECTED 为终态：不能重新受理/开始/解决
        ApiException reviewRejected = assertThrows(ApiException.class, () -> equipmentService.reviewTicket(adminAuth(),
                rejectTarget.id(), new EquipmentModels.MaintenanceReviewRequest(true, null, "teacher")));
        assertEquals(HttpStatus.CONFLICT, reviewRejected.getStatus());
        assertEquals(MaintenanceStatus.REJECTED, tickets.findById(rejectTarget.id()).orElseThrow().getStatus());
        assertEquals(Set.of("AGENT_CREATE", "REJECT"), actions("MAINTENANCE", rejectTarget.id()));
    }
}
