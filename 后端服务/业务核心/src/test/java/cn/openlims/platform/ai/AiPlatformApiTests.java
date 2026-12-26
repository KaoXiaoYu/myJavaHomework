package cn.openlims.platform.ai;

import cn.openlims.platform.ai.service.AiToolExecutor;
import cn.openlims.platform.identity.model.AccountEntity;
import cn.openlims.platform.identity.repository.AccountRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class AiPlatformApiTests {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private AiToolExecutor toolExecutor;

    @Autowired
    private AccountRepository accounts;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void seededModelsKnowledgeBaseAndSkillsWorkAndDocumentDisableDropsRetrieval() throws Exception {
        String teacher = login("teacher", "OpenLIMS-Teacher-2026!");

        // 1. 预置了 DeepSeek 与通义千问模型配置
        mvc.perform(get("/api/v1/admin/ai/models").header("Authorization", bearer(teacher)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].provider", hasItem("DEEPSEEK")))
                .andExpect(jsonPath("$.data[*].provider", hasItem("QWEN")));

        // 2. 预置了 3 份 skills/ 领域 SOP
        mvc.perform(get("/api/v1/ai/skills").header("Authorization", bearer(teacher)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()", greaterThanOrEqualTo(3)))
                .andExpect(jsonPath("$.data[*].skillName", hasItem("equipment-fault-triage")));

        // 3. 预置了 >= 12 份知识库文档
        String kbResp = mvc.perform(get("/api/v1/admin/ai/knowledge-bases").header("Authorization", bearer(teacher)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].documentCount", greaterThanOrEqualTo(12)))
                .andReturn().getResponse().getContentAsString();
        String kbId = JsonPath.read(kbResp, "$.data[0].id");

        // 4. 知识库检索命中锂电池充电规范
        String searchBefore = mvc.perform(post("/api/v1/ai/knowledge-bases/search")
                        .header("Authorization", bearer(teacher))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"query\":\"锂电池充电倍率 4.20V 防爆存储电压\",\"topK\":3,\"minScore\":0.15}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()", greaterThanOrEqualTo(1)))
                .andReturn().getResponse().getContentAsString();
        String topDocId = JsonPath.read(searchBefore, "$.data[0].documentId");
        String topDocTitle = JsonPath.read(searchBefore, "$.data[0].documentTitle");
        assertThat(topDocTitle).contains("锂");

        // 5. 答辩抽验 #3：下线该文档后，同样查询立即不再召回该文档
        mvc.perform(patch("/api/v1/admin/ai/documents/{id}/enabled", topDocId)
                        .header("Authorization", bearer(teacher))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(false));

        String searchAfter = mvc.perform(post("/api/v1/ai/knowledge-bases/search")
                        .header("Authorization", bearer(teacher))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"query\":\"锂电池充电倍率 4.20V 防爆存储电压\",\"topK\":5,\"minScore\":0.15}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<String> returnedDocIds = JsonPath.read(searchAfter, "$.data[*].documentId");
        assertThat(returnedDocIds).doesNotContain(topDocId);

        // 6. 文档上传即解析入库
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "custom-laser-sop.md",
                "text/markdown",
                "# 激光切割机安全规程\n\n## 1. 排风检查\n启动前必须开启抽风与水冷循环，水温需控制在 20-25℃。".getBytes(StandardCharsets.UTF_8)
        );
        mvc.perform(multipart("/api/v1/admin/ai/knowledge-bases/{kbId}/documents/upload", kbId)
                        .file(file)
                        .header("Authorization", bearer(teacher)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.segmentCount", greaterThanOrEqualTo(1)));
    }

    @Test
    void agentToolExecutorActivatesSkillAndCreatesRealMaintenanceTicketInDb() throws Exception {
        String memberToken = login("member", "OpenLIMS-Member-2026!");
        String teacherToken = login("teacher", "OpenLIMS-Teacher-2026!");
        AccountEntity member = accounts.findByUsernameIgnoreCase("member").orElseThrow();

        // 1. 绑定设备对象会话（重复绑定复用到同一会话，不串号）
        String s1 = mvc.perform(post("/api/v1/ai/sessions/bind")
                        .header("Authorization", bearer(memberToken))
                        .param("businessType", "EQUIPMENT")
                        .param("businessId", "EQ-UAV-001")
                        .param("businessLabel", "四旋翼科研测试无人机 #1"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String sessionId = JsonPath.read(s1, "$.data.id");

        String s2 = mvc.perform(post("/api/v1/ai/sessions/bind")
                        .header("Authorization", bearer(memberToken))
                        .param("businessType", "EQUIPMENT")
                        .param("businessId", "EQ-UAV-001")
                        .param("businessLabel", "四旋翼科研测试无人机 #1"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(s2, "$.data.id")).isEqualTo(sessionId);

        // 2. 激活故障初判技能
        var skillOutcome = toolExecutor.execute(
                UUID.fromString(sessionId), member, "普通成员",
                "activate_skill", "{\"skillName\":\"equipment-fault-triage\"}"
        );
        assertThat(skillOutcome.record().success()).isTrue();
        assertThat(skillOutcome.toolOutput()).contains("实验室设备故障初判与报修 SOP");

        // 3. 真实写库创建待确认维修工单
        var ticketOutcome = toolExecutor.execute(
                UUID.fromString(sessionId), member, "普通成员",
                "create_maintenance_ticket",
                """
                {"equipmentId":"EQ-UAV-001","title":"悬停高频抖动待检修",
                 "faultDescription":"起飞悬停时右前电机异响且抖动严重","urgency":"HIGH",
                 "aiDiagnosis":"依据《多旋翼无人机起飞前检查与飞行安全规程》建议停机检查桨叶动平衡与电调。"}
                """
        );
        assertThat(ticketOutcome.record().success()).isTrue();
        assertThat(ticketOutcome.toolOutput()).contains("PENDING_REVIEW");

        // 4. 业务工单列表立即可见该智能体代建工单，且监控看板记录了工具审计日志
        mvc.perform(get("/api/v1/equipment/tickets").param("all", "true")
                        .header("Authorization", bearer(teacherToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.title=='悬停高频抖动待检修')].createdByAgent", hasItem(true)))
                .andExpect(jsonPath("$.data[?(@.title=='悬停高频抖动待检修')].status", hasItem("PENDING_REVIEW")));

        mvc.perform(get("/api/v1/admin/ai/monitor").header("Authorization", bearer(teacherToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalToolInvocations", greaterThanOrEqualTo(2)));
    }

    @Test
    void adminBusinessToolsWriteEquipmentAndConsumablesWhileMemberToolsRemainScoped() throws Exception {
        String memberToken = login("member", "OpenLIMS-Member-2026!");
        String teacherToken = login("teacher", "OpenLIMS-Teacher-2026!");
        AccountEntity member = accounts.findByUsernameIgnoreCase("member").orElseThrow();
        AccountEntity teacher = accounts.findByUsernameIgnoreCase("teacher").orElseThrow();
        String suffix = UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        // 1. 管理工具只下发给管理员；普通成员的工具清单、业务快照始终限定在本人范围。
        String adminSchemas = toolExecutor.toolSchemas(teacher).toString();
        String memberSchemas = toolExecutor.toolSchemas(member).toString();
        assertThat(adminSchemas).contains("create_equipment", "create_consumable", "adjust_consumable_stock");
        assertThat(memberSchemas).doesNotContain("create_equipment", "create_consumable", "adjust_consumable_stock");
        String adminSnapshot = toolExecutor.businessSnapshot(teacher);
        String memberSnapshot = toolExecutor.businessSnapshot(member);
        assertThat(adminSnapshot).contains("\"pendingBorrows\"", "\"pendingTickets\"");
        assertThat(memberSnapshot).contains("\"myBorrows\"", "\"myTickets\"").doesNotContain("\"pendingBorrows\"");

        // 2. 普通成员即使伪造管理员工具调用，也会在落库前被权限校验拒绝。
        var denied = toolExecutor.execute(
                UUID.randomUUID(), member, "普通成员", "query_all_borrows", "{}"
        );
        assertThat(denied.record().success()).isFalse();
        assertThat(denied.toolOutput()).contains("无实验室管理员权限");
        var deniedCreate = toolExecutor.execute(
                UUID.randomUUID(), member, "普通成员", "create_equipment",
                "{\"assetCode\":\"DENIED-" + suffix + "\",\"name\":\"越权设备\",\"category\":\"GENERAL\",\"location\":\"A区\"}"
        );
        assertThat(deniedCreate.record().success()).isFalse();
        mvc.perform(get("/api/v1/equipment").param("keyword", "DENIED-" + suffix)
                        .header("Authorization", bearer(memberToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));

        // 3. 管理员通过智能体工具真实新增设备，业务列表可查到。
        var equipmentOutcome = toolExecutor.execute(
                UUID.randomUUID(), teacher, "指导教师", "create_equipment",
                """
                {"assetCode":"AI-EQ-%s","name":"智能体测试信号源","category":"INSTRUMENT",
                 "location":"A区 101 测试台","model":"AI-SG100","specs":"1MHz 函数信号发生器"}
                """.formatted(suffix)
        );
        assertThat(equipmentOutcome.record().success()).isTrue();
        mvc.perform(get("/api/v1/equipment").param("keyword", "AI-EQ-" + suffix)
                        .header("Authorization", bearer(memberToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].assetCode").value("AI-EQ-" + suffix))
                .andExpect(jsonPath("$.data[0].status").value("AVAILABLE"));

        // 4. 管理员新增耗材并入库，库存与流水均真实落库。
        String itemCode = "AI-CON-" + suffix;
        var consumableOutcome = toolExecutor.execute(
                UUID.randomUUID(), teacher, "指导教师", "create_consumable",
                """
                {"itemCode":"%s","name":"智能体测试导热硅脂","category":"耗材","unit":"支",
                 "location":"A区耗材柜","quantity":1,"safetyStock":2}
                """.formatted(itemCode)
        );
        assertThat(consumableOutcome.record().success()).isTrue();
        String consumableId = JsonPath.read(consumableOutcome.toolOutput(), "$.id");
        var adjustOutcome = toolExecutor.execute(
                UUID.randomUUID(), teacher, "指导教师", "adjust_consumable_stock",
                "{\"consumableId\":\"%s\",\"logType\":\"INBOUND\",\"quantity\":4,\"reason\":\"AI 助手测试入库\"}"
                        .formatted(itemCode)
        );
        assertThat(adjustOutcome.record().success()).isTrue();
        mvc.perform(get("/api/v1/equipment/consumables").param("keyword", itemCode)
                        .header("Authorization", bearer(memberToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].quantity").value(5));
        mvc.perform(get("/api/v1/equipment/consumables/logs").param("consumableId", consumableId)
                        .header("Authorization", bearer(teacherToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.deltaQuantity==4)].balanceAfter", hasItem(5)))
                .andExpect(jsonPath("$.data[?(@.deltaQuantity==4)].reason", hasItem("AI 助手测试入库")));
    }

    private String login(String username, String password) throws Exception {
        String body = mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.accessToken");
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }
}
