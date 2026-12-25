package cn.openlims.platform;

import cn.openlims.platform.identity.model.AccountEntity;
import cn.openlims.platform.identity.repository.AccountRepository;
import cn.openlims.platform.task.model.TaskEntity;
import cn.openlims.platform.task.repository.TaskRepository;
import cn.openlims.platform.task.service.TaskSettlementService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class LogicFixesRegressionTests {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private TaskSettlementService settlementService;

    @Autowired
    private AccountRepository accountRepository;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void bountyCreationPersistsAudienceRulesAndBlocksIneligibleMember() throws Exception {
        String teacher = login("teacher", "OpenLIMS-Teacher-2026!");
        String member = login("member", "OpenLIMS-Member-2026!");
        String core = login("core", "OpenLIMS-Core-2026!");
        String endDate = LocalDate.now().plusDays(10).toString();

        String created = mvc.perform(post("/api/v1/admin/bounties")
                        .header("Authorization", bearer(teacher))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"核心专属悬赏","contentHtml":"<p>仅限核心学生接取</p>",
                                 "prizeDescription":"奖金 100 元","prizeSlots":1,"headcountLimit":2,
                                 "endDate":"%s","points":20,"subtasks":[],
                                 "rules":[{"dimension":"ROLE","value":"CORE_STUDENT"}]}
                                """.formatted(endDate)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rules.length()").value(1))
                .andReturn().getResponse().getContentAsString();
        String taskId = JsonPath.read(created, "$.data.id");

        mvc.perform(post("/api/v1/admin/bounties/{id}/publish", taskId)
                        .header("Authorization", bearer(teacher)))
                .andExpect(status().isOk());

        // 普通成员不符合 ROLE=CORE_STUDENT 规则，不能接取。
        mvc.perform(post("/api/v1/bounties/{id}/claim", taskId)
                        .header("Authorization", bearer(member)))
                .andExpect(status().isConflict());

        // 核心学生符合规则，可以接取。
        mvc.perform(post("/api/v1/bounties/{id}/claim", taskId)
                        .header("Authorization", bearer(core)))
                .andExpect(status().isOk());
    }

    @Test
    void expiredDraftTaskIsExcludedFromDueSettlement() throws Exception {
        String teacher = login("teacher", "OpenLIMS-Teacher-2026!");
        String pastEnd = LocalDate.now().minusDays(2).toString();

        String created = mvc.perform(post("/api/v1/admin/tasks")
                        .header("Authorization", bearer(teacher))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"过期草稿不结算","contentHtml":"<p>草稿</p>",
                                 "endDate":"%s","points":25,"subtasks":[],
                                 "rules":[{"dimension":"ROLE","value":"MEMBER"}],
                                 "memberProfileIds":[]}
                                """.formatted(pastEnd)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        UUID taskId = UUID.fromString(JsonPath.read(created, "$.data.id"));

        assertThat(settlementService.findDue(LocalDate.now())).doesNotContain(taskId);
        var summary = settlementService.settle(taskId);
        assertThat(summary.settled()).isFalse();
        assertThat(taskRepository.findById(taskId).orElseThrow().getPointsSettledAt()).isNull();
    }

    @Test
    void lateApprovalAfterSettlementDoesNotFailWithLazyInitialization() throws Exception {
        String teacher = login("teacher", "OpenLIMS-Teacher-2026!");
        String member = login("member", "OpenLIMS-Member-2026!");
        String startDate = LocalDate.now().minusDays(5).toString();
        String endDate = LocalDate.now().plusDays(5).toString();

        String created = mvc.perform(post("/api/v1/admin/tasks")
                        .header("Authorization", bearer(teacher))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"逾期审核补发积分","contentHtml":"<p>说明</p>",
                                 "startDate":"%s","endDate":"%s","points":15,"subtasks":[],
                                 "rules":[{"dimension":"ROLE","value":"MEMBER"},
                                          {"dimension":"MEMBER_STATUS","value":"OFFICIAL"}],
                                 "memberProfileIds":[]}
                                """.formatted(startDate, endDate)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        UUID taskId = UUID.fromString(JsonPath.read(created, "$.data.id"));

        mvc.perform(post("/api/v1/admin/tasks/{id}/publish", taskId)
                        .header("Authorization", bearer(teacher)))
                .andExpect(status().isOk());

        String myTasks = mvc.perform(get("/api/v1/tasks").header("Authorization", bearer(member)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<String> assignmentIds = JsonPath.read(myTasks, "$.data[?(@.taskId=='" + taskId + "')].assignmentId");
        String assignmentId = assignmentIds.getFirst();

        mvc.perform(post("/api/v1/tasks/{id}/submission", assignmentId)
                        .header("Authorization", bearer(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"completionNote\":\"按时提交\"}"))
                .andExpect(status().isOk());

        // 模拟任务已到期并先完成一次定时结算（此时尚未审核，结算仅写入 pointsSettledAt）。
        TaskEntity entity = taskRepository.findById(taskId).orElseThrow();
        entity.updateDetails(entity.getTitle(), entity.getContentHtml(),
                LocalDate.now().minusDays(10), LocalDate.now().minusDays(1), entity.getPoints());
        taskRepository.saveAndFlush(entity);
        var settled = settlementService.settle(taskId);
        assertThat(settled.settled()).isTrue();

        // 结算后管理员再审核通过：应触发 settleLateApproval 且成功补发积分，不报 500。
        mvc.perform(put("/api/v1/admin/tasks/{taskId}/assignments/{assignmentId}/review", taskId, assignmentId)
                        .header("Authorization", bearer(teacher))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"APPROVED\",\"comment\":\"同意通过\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.awardedPoints").value(15));
    }

    @Test
    void recruitmentStageEndpointRejectsDirectTransitionToFormalMember() throws Exception {
        String teacher = login("teacher", "OpenLIMS-Teacher-2026!");
        String visitor = register("direct-formal@example.com", "Direct123");

        String questionsResp = mvc.perform(get("/api/v1/recruitment/me/questions")
                        .header("Authorization", bearer(visitor)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<String> questionIds = JsonPath.read(questionsResp, "$.data[*].id");
        String questionJson = questionIds.stream().map(id -> "\"" + id + "\"")
                .collect(java.util.stream.Collectors.joining(","));
        String answerJson = questionIds.stream().limit(3)
                .map(id -> "{\"questionId\":\"" + id + "\",\"answer\":\"我的技术理解与实践经验\"}")
                .collect(java.util.stream.Collectors.joining(","));

        String app = mvc.perform(put("/api/v1/recruitment/me")
                        .header("Authorization", bearer(visitor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"直跳转正测试","email":"direct-formal@example.com","phone":"13800138999",
                                 "wechat":"wx_direct","major":"自动化","className":"2301","grade":"2023",
                                 "interestDirections":["控制"],"existingSkills":["Java"],"intendedTags":["后端"],
                                 "selfIntroduction":"测试直跳拦截","experience":"项目经历",
                                 "portfolioIntroduction":"作品","mediaLinks":[],
                                 "technicalQuestionIds":[%s],"technicalAnswers":[%s]}
                                """.formatted(questionJson, answerJson)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String applicationId = JsonPath.read(app, "$.data.id");

        mvc.perform(patch("/api/v1/admin/recruitment/applications/{id}/stage", applicationId)
                        .header("Authorization", bearer(teacher))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stage\":\"FORMAL_MEMBER\",\"note\":\"试图绕过门禁\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void completedMemberCannotOverwriteQualificationAgain() throws Exception {
        String member = login("member", "OpenLIMS-Member-2026!");
        mvc.perform(put("/api/v1/member/profile/qualification")
                        .header("Authorization", bearer(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"memberCode\":\"HACK-999\",\"skillTags\":[\"篡改\"]}"))
                .andExpect(status().isConflict());
    }

    @Test
    void disabledAdminJwtIsImmediatelyRejected() throws Exception {
        String coreToken = login("core", "OpenLIMS-Core-2026!");
        AccountEntity core = accountRepository.findByUsernameIgnoreCase("core").orElseThrow();
        core.setEnabled(false);
        accountRepository.saveAndFlush(core);

        // 即使调用不注入 Authentication 的管理接口，旧 JWT 也应立即返回 401。
        mvc.perform(get("/api/v1/admin/bounties")
                        .header("Authorization", bearer(coreToken)))
                .andExpect(status().isUnauthorized());
    }

    private String login(String username, String password) throws Exception {
        String body = mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.accessToken");
    }

    private String register(String username, String password) throws Exception {
        String body = mvc.perform(post("/api/v1/auth/register")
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
