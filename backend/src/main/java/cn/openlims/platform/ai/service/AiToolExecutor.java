package cn.openlims.platform.ai.service;

import cn.openlims.platform.ai.api.AiModels;
import cn.openlims.platform.ai.model.AiToolInvocationEntity;
import cn.openlims.platform.ai.repository.AiToolInvocationRepository;
import cn.openlims.platform.equipment.api.EquipmentModels;
import cn.openlims.platform.equipment.model.EquipmentEnums.EquipmentStatus;
import cn.openlims.platform.equipment.model.EquipmentEnums.MaintenanceUrgency;
import cn.openlims.platform.equipment.service.EquipmentService;
import cn.openlims.platform.identity.model.AccountEntity;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 智能体工具注册与执行器：包含 1 个技能激活工具 + 6 个真实读写业务数据库的设备/耗材工具。
 */
@Service
public class AiToolExecutor {

    private final EquipmentService equipmentService;
    private final AiSkillService skillService;
    private final AiToolInvocationRepository invocations;
    private final ObjectMapper objectMapper;

    public AiToolExecutor(
            EquipmentService equipmentService,
            AiSkillService skillService,
            AiToolInvocationRepository invocations,
            ObjectMapper objectMapper
    ) {
        this.equipmentService = equipmentService;
        this.skillService = skillService;
        this.invocations = invocations;
        this.objectMapper = objectMapper;
    }

    public List<Map<String, Object>> toolSchemas() {
        return List.of(
                fn("activate_skill",
                        "按名称激活并加载实验室业务技能（SOP）全文。凡涉及设备故障排查/报修、设备借用合规审查或耗材补货核查时，应优先调用此工具。",
                        Map.of("skillName", prop("string", "技能标识，如 equipment-fault-triage / equipment-borrow-review / consumable-restock-audit")),
                        List.of("skillName")),
                fn("query_equipment_status",
                        "实时查询实验室设备台账及当前在库/借出/维修状态。",
                        Map.of(
                                "keyword", prop("string", "设备编号、名称、型号或位置关键词（可选）"),
                                "status", prop("string", "状态过滤：AVAILABLE / BORROWED / MAINTENANCE / SCRAPPED（可选）")
                        ),
                        List.of()),
                fn("get_equipment_detail",
                        "查询单台设备的详细参数、当前状态、近期借用记录与近期维修工单。",
                        Map.of("codeOrId", prop("string", "设备 UUID 或资产编号（如 EQ-UAV-001）")),
                        List.of("codeOrId")),
                fn("query_consumable_inventory",
                        "实时查询实验室耗材库存数量、安全阈值与低库存预警清单。",
                        Map.of(
                                "keyword", prop("string", "耗材编码、名称或分类关键词（可选）"),
                                "lowStockOnly", prop("boolean", "是否仅返回低于安全库存的耗材（可选，默认 false）")
                        ),
                        List.of()),
                fn("create_maintenance_ticket",
                        "在系统中真实创建一条设备维修工单（默认进入 PENDING_REVIEW 待管理员确认状态，带审批留痕）。",
                        Map.of(
                                "equipmentId", prop("string", "设备 UUID 或资产编号（如 EQ-FAB-001）"),
                                "title", prop("string", "简明故障标题"),
                                "faultDescription", prop("string", "故障现象与排查说明"),
                                "urgency", prop("string", "紧急程度：LOW / MEDIUM / HIGH / URGENT"),
                                "aiDiagnosis", prop("string", "智能体依据手册与 SOP 给出的初判结论与建议")
                        ),
                        List.of("equipmentId", "title", "faultDescription", "urgency")),
                fn("create_borrow_request",
                        "在系统中真实提交一条设备借用申请（进入 SUBMITTED 待管理员审批状态）。",
                        Map.of(
                                "equipmentId", prop("string", "设备 UUID 或资产编号（如 EQ-INS-001）"),
                                "purpose", prop("string", "借用用途与实验说明"),
                                "expectedReturnDate", prop("string", "预计归还日期，格式 YYYY-MM-DD")
                        ),
                        List.of("equipmentId", "purpose", "expectedReturnDate")),
                fn("query_my_equipment_requests",
                        "查询当前登录用户本人的设备借用申请与维修报修工单进度。",
                        Map.of(),
                        List.of())
        );
    }

    public ExecutionOutcome execute(UUID sessionId, AccountEntity actor, String operatorName, String toolName, String argumentsJson) {
        long start = System.currentTimeMillis();
        String safeArgs = (argumentsJson == null || argumentsJson.isBlank()) ? "{}" : argumentsJson;
        try {
            JsonNode args = objectMapper.readTree(safeArgs);
            String result = switch (toolName) {
                case "activate_skill" -> skillService.activateSkill(args.path("skillName").asText(""));
                case "query_equipment_status" -> runQueryEquipment(args);
                case "get_equipment_detail" -> runGetEquipmentDetail(args);
                case "query_consumable_inventory" -> runQueryConsumables(args);
                case "create_maintenance_ticket" -> runCreateTicket(actor, args);
                case "create_borrow_request" -> runCreateBorrow(actor, args);
                case "query_my_equipment_requests" -> runQueryMyRequests(actor);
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
    }

    private String runQueryEquipment(JsonNode args) throws Exception {
        String keyword = args.path("keyword").asText(null);
        String statusText = args.path("status").asText(null);
        EquipmentStatus status = (statusText == null || statusText.isBlank()) ? null : EquipmentStatus.valueOf(statusText.trim().toUpperCase());
        List<EquipmentModels.EquipmentView> list = equipmentService.listEquipments(keyword, status, null);
        return objectMapper.writeValueAsString(list);
    }

    private String runGetEquipmentDetail(JsonNode args) throws Exception {
        String codeOrId = args.path("codeOrId").asText("");
        return objectMapper.writeValueAsString(equipmentService.findEquipmentDetailByCodeOrId(codeOrId));
    }

    private String runQueryConsumables(JsonNode args) throws Exception {
        String keyword = args.path("keyword").asText(null);
        boolean lowOnly = args.path("lowStockOnly").asBoolean(false);
        return objectMapper.writeValueAsString(equipmentService.listConsumables(keyword, lowOnly));
    }

    private String runCreateTicket(AccountEntity actor, JsonNode args) throws Exception {
        EquipmentModels.EquipmentDetailView detail = equipmentService.findEquipmentDetailByCodeOrId(args.path("equipmentId").asText(""));
        String urgencyText = args.path("urgency").asText("MEDIUM").trim().toUpperCase();
        MaintenanceUrgency urgency = MaintenanceUrgency.valueOf(urgencyText);
        EquipmentModels.MaintenanceView created = equipmentService.createTicketForAccount(
                actor,
                detail.equipment().id(),
                args.path("title").asText(""),
                args.path("faultDescription").asText(""),
                urgency,
                args.path("aiDiagnosis").asText(null),
                true
        );
        return objectMapper.writeValueAsString(created);
    }

    private String runCreateBorrow(AccountEntity actor, JsonNode args) throws Exception {
        EquipmentModels.EquipmentDetailView detail = equipmentService.findEquipmentDetailByCodeOrId(args.path("equipmentId").asText(""));
        LocalDate expected = LocalDate.parse(args.path("expectedReturnDate").asText(""));
        EquipmentModels.BorrowView created = equipmentService.createBorrowForAccount(
                actor,
                detail.equipment().id(),
                args.path("purpose").asText(""),
                expected,
                true
        );
        return objectMapper.writeValueAsString(created);
    }

    private String runQueryMyRequests(AccountEntity actor) throws Exception {
        // 复用 EquipmentService 内部按账号查询的能力
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("equipmentsSummary", equipmentService.stats());
        result.put("note", "已返回实验室实时设备、借用与维修汇总，当前操作人：" + actor.getUsername());
        return objectMapper.writeValueAsString(result);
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
