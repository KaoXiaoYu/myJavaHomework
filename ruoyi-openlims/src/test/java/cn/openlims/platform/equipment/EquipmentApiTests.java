package cn.openlims.platform.equipment;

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

import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class EquipmentApiTests {

    @Autowired
    private WebApplicationContext context;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void fullBorrowAndMaintenanceAndConsumableLifecycleWorksEndToEnd() throws Exception {
        String teacher = login("teacher", "OpenLIMS-Teacher-2026!");
        String member = login("member", "OpenLIMS-Member-2026!");

        // 1. 演示种子数据已初始化
        mvc.perform(get("/api/v1/equipment").header("Authorization", bearer(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()", greaterThanOrEqualTo(8)));

        // 2. 管理员新增设备
        String createdEquip = mvc.perform(post("/api/v1/admin/equipment")
                        .header("Authorization", bearer(teacher))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"assetCode":"EQ-TEST-901","name":"频谱分析仪","model":"RSA3030",
                                 "category":"INSTRUMENT","location":"B区 208","custodianName":"指导教师"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("AVAILABLE"))
                .andReturn().getResponse().getContentAsString();
        String equipmentId = JsonPath.read(createdEquip, "$.data.id");

        // 3. 普通成员申请借用 -> 管理员审批通过 -> 领用 -> 异常归还自动转报修
        String borrowResp = mvc.perform(post("/api/v1/equipment/borrows")
                        .header("Authorization", bearer(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"equipmentId":"%s","purpose":"射频天线驻波比测量","expectedReturnDate":"%s"}
                                """.formatted(equipmentId, LocalDate.now().plusDays(3))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUBMITTED"))
                .andReturn().getResponse().getContentAsString();
        String borrowId = JsonPath.read(borrowResp, "$.data.id");

        mvc.perform(post("/api/v1/admin/equipment/borrows/{id}/review", borrowId)
                        .header("Authorization", bearer(teacher))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approved\":true,\"comment\":\"同意借用\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"));

        mvc.perform(post("/api/v1/admin/equipment/borrows/{id}/checkout", borrowId)
                        .header("Authorization", bearer(teacher)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("BORROWED"));

        mvc.perform(post("/api/v1/admin/equipment/borrows/{id}/return", borrowId)
                        .header("Authorization", bearer(teacher))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"condition\":\"ABNORMAL\",\"note\":\"SMA 接口松动\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RETURNED"));

        // 异常归还后设备自动转为维修中，且产生维修工单
        mvc.perform(get("/api/v1/equipment/{id}", equipmentId).header("Authorization", bearer(teacher)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.equipment.status").value("MAINTENANCE"))
                .andExpect(jsonPath("$.data.recentTickets.length()").value(1));

        String detailResp = mvc.perform(get("/api/v1/equipment/{id}", equipmentId).header("Authorization", bearer(teacher)))
                .andReturn().getResponse().getContentAsString();
        String ticketId = JsonPath.read(detailResp, "$.data.recentTickets[0].id");

        // 4. 创建耗材并维修领用扣减库存 -> 验收关闭恢复设备可用
        String consumableResp = mvc.perform(post("/api/v1/admin/equipment/consumables")
                        .header("Authorization", bearer(teacher))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"itemCode":"CON-SMA-901","name":"SMA 射频接头","specification":"50欧姆",
                                 "category":"电子耗材","unit":"个","quantity":10,"safetyStock":3,"location":"B区 208 柜"}
                                """))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String consumableId = JsonPath.read(consumableResp, "$.data.id");

        mvc.perform(post("/api/v1/admin/equipment/tickets/{id}/start", ticketId)
                        .header("Authorization", bearer(teacher)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"));

        mvc.perform(post("/api/v1/admin/equipment/tickets/{id}/resolve", ticketId)
                        .header("Authorization", bearer(teacher))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"resolutionNote":"已更换 SMA 接头并复测驻波比正常",
                                 "consumableId":"%s","consumableQuantity":2}
                                """.formatted(consumableId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RESOLVED"));

        mvc.perform(post("/api/v1/admin/equipment/tickets/{id}/close", ticketId)
                        .header("Authorization", bearer(teacher))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"验收通过\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CLOSED"));

        mvc.perform(get("/api/v1/equipment/{id}", equipmentId).header("Authorization", bearer(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.equipment.status").value("AVAILABLE"));

        // 5. 统计报表可正常返回
        mvc.perform(get("/api/v1/equipment/stats").header("Authorization", bearer(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalEquipments", greaterThanOrEqualTo(9)))
                .andExpect(jsonPath("$.data.lowStockConsumables", greaterThanOrEqualTo(3)));
    }

    @Test
    void memberDetailOnlyShowsOwnRecentBorrowsAndTickets() throws Exception {
        String teacher = login("teacher", "OpenLIMS-Teacher-2026!");
        String member = login("member", "OpenLIMS-Member-2026!");

        String createdEquip = mvc.perform(post("/api/v1/admin/equipment")
                        .header("Authorization", bearer(teacher))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"assetCode":"EQ-TEST-SCOPE","name":"可见性测试仪","model":"SCOPE-1",
                                 "category":"INSTRUMENT","location":"B区 209","custodianName":"指导教师"}
                                """))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String equipmentId = JsonPath.read(createdEquip, "$.data.id");

        // 同一台设备既有普通成员的申请/报修，也有教师的申请/报修。
        // 先创建两笔借用再报修：报修会把设备转为维修中，届时再借用会被状态机拒绝。
        for (String token : new String[]{member, teacher}) {
            mvc.perform(post("/api/v1/equipment/borrows")
                            .header("Authorization", bearer(token))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"equipmentId":"%s","purpose":"可见性测试借用","expectedReturnDate":"%s"}
                                    """.formatted(equipmentId, LocalDate.now().plusDays(2))))
                    .andExpect(status().isOk());
        }
        for (String token : new String[]{member, teacher}) {
            mvc.perform(post("/api/v1/equipment/tickets")
                            .header("Authorization", bearer(token))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"equipmentId":"%s","title":"可见性测试报修","faultDescription":"测试用故障描述","urgency":"MEDIUM"}
                                    """.formatted(equipmentId)))
                    .andExpect(status().isOk());
        }

        // 成员只看得到自己的一条借用和一条报修，不泄露另一账号的记录
        mvc.perform(get("/api/v1/equipment/{id}", equipmentId).header("Authorization", bearer(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recentBorrows.length()").value(1))
                .andExpect(jsonPath("$.data.recentTickets.length()").value(1));

        // 管理员仍可看到该设备的全部近期记录
        mvc.perform(get("/api/v1/equipment/{id}", equipmentId).header("Authorization", bearer(teacher)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recentBorrows.length()").value(2))
                .andExpect(jsonPath("$.data.recentTickets.length()").value(2));
    }

    @Test
    void memberCannotCallAdminEquipmentEndpoints() throws Exception {
        String member = login("member", "OpenLIMS-Member-2026!");
        mvc.perform(post("/api/v1/admin/equipment")
                        .header("Authorization", bearer(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"assetCode":"EQ-DENY-01","name":"越权设备","category":"GENERAL","location":"A区"}
                                """))
                .andExpect(status().isForbidden());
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
