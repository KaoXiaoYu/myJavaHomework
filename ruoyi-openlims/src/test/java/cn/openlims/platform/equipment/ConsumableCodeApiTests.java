package cn.openlims.platform.equipment;

import cn.openlims.platform.equipment.repository.ConsumableRepository;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 耗材编码规则：留空由后端生成唯一编码、手填归一化为大写、重复编码返回冲突且不落库。
 */
@SpringBootTest
@Transactional
class ConsumableCodeApiTests {

    private static final String GENERATED_CODE_PATTERN = "CON-\\d{8}-[A-Z0-9]{6}";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ConsumableRepository consumables;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void blankItemCodeIsGeneratedUniquelyAndWritesInitialStockLog() throws Exception {
        String teacher = login();

        String first = mvc.perform(post("/api/v1/admin/equipment/consumables")
                        .header("Authorization", bearer(teacher))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"编码留空测试-18650","category":"耗材","unit":"节",
                                 "quantity":6,"safetyStock":2,"location":"A区 101","notes":"留空自动生成"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.itemCode").value(matchesPattern(GENERATED_CODE_PATTERN)))
                .andExpect(jsonPath("$.data.quantity").value(6))
                .andReturn().getResponse().getContentAsString();
        String firstCode = JsonPath.read(first, "$.data.itemCode");
        String firstId = JsonPath.read(first, "$.data.id");
        assertThat(firstCode).isNotBlank();

        String second = mvc.perform(post("/api/v1/admin/equipment/consumables")
                        .header("Authorization", bearer(teacher))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"itemCode":"   ","name":"编码留空测试-杜邦线","category":"耗材","unit":"排",
                                 "quantity":0,"safetyStock":0,"location":"A区 101"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.itemCode").value(matchesPattern(GENERATED_CODE_PATTERN)))
                .andReturn().getResponse().getContentAsString();
        String secondCode = JsonPath.read(second, "$.data.itemCode");
        assertThat(secondCode).isNotEqualTo(firstCode);
        assertThat(consumables.findByItemCodeIgnoreCase(firstCode)).isPresent();
        assertThat(consumables.findByItemCodeIgnoreCase(secondCode)).isPresent();

        // 留空自动建档后，初始库存入账流水必须可追溯，且数量为 0 时不生成初始入库流水。
        mvc.perform(get("/api/v1/equipment/consumables/logs").param("consumableId", firstId)
                        .header("Authorization", bearer(teacher)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].itemCode").value(firstCode))
                .andExpect(jsonPath("$.data[0].logType").value("INBOUND"))
                .andExpect(jsonPath("$.data[0].deltaQuantity").value(6))
                .andExpect(jsonPath("$.data[0].balanceAfter").value(6))
                .andExpect(jsonPath("$.data[0].reason").value("初始建档入库"));
    }

    @Test
    void manualItemCodeIsUppercasedAndLockedAfterCreate() throws Exception {
        String teacher = login();

        String created = mvc.perform(post("/api/v1/admin/equipment/consumables")
                        .header("Authorization", bearer(teacher))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"itemCode":"  con-test-manual  ","name":"手填编码测试","category":"耗材","unit":"个",
                                 "quantity":3,"safetyStock":1,"location":"B区 202"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.itemCode").value("CON-TEST-MANUAL"))
                .andExpect(jsonPath("$.data.quantity").value(3))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.data.id");

        // 编辑接口不修改编码：即使请求体换了 itemCode，也必须保留原编码与库存。
        mvc.perform(put("/api/v1/admin/equipment/consumables/{id}", id)
                        .header("Authorization", bearer(teacher))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"itemCode":"CON-SHOULD-NOT-CHANGE","name":"手填编码测试（已改名）","category":"耗材","unit":"个",
                                 "quantity":99,"safetyStock":2,"location":"B区 203"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.itemCode").value("CON-TEST-MANUAL"))
                .andExpect(jsonPath("$.data.name").value("手填编码测试（已改名）"))
                .andExpect(jsonPath("$.data.quantity").value(3))
                .andExpect(jsonPath("$.data.safetyStock").value(2));

        assertThat(consumables.findByItemCodeIgnoreCase("CON-TEST-MANUAL")).isPresent();
        assertThat(consumables.findByItemCodeIgnoreCase("CON-SHOULD-NOT-CHANGE")).isEmpty();
    }

    @Test
    void duplicateManualItemCodeIsRejectedWithoutCreatingOrChangingStock() throws Exception {
        String teacher = login();

        String created = mvc.perform(post("/api/v1/admin/equipment/consumables")
                        .header("Authorization", bearer(teacher))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"itemCode":"CON-DUP-901","name":"重复编码原始耗材","category":"耗材","unit":"个",
                                 "quantity":4,"safetyStock":1,"location":"C区 303"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.itemCode").value("CON-DUP-901"))
                .andReturn().getResponse().getContentAsString();
        String originalId = JsonPath.read(created, "$.data.id");
        long countBefore = consumables.count();

        // 大小写不同也视为重复编码，必须返回 409，且不得写入第二条耗材或库存流水。
        mvc.perform(post("/api/v1/admin/equipment/consumables")
                        .header("Authorization", bearer(teacher))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"itemCode":"con-dup-901","name":"重复编码冒名耗材","category":"耗材","unit":"个",
                                 "quantity":99,"safetyStock":1,"location":"C区 303"}
                                """))
                .andExpect(status().isConflict());

        assertThat(consumables.count()).isEqualTo(countBefore);
        assertThat(consumables.findByItemCodeIgnoreCase("CON-DUP-901"))
                .get().satisfies(entity -> {
                    assertThat(entity.getId().toString()).isEqualTo(originalId);
                    assertThat(entity.getName()).isEqualTo("重复编码原始耗材");
                    assertThat(entity.getQuantity()).isEqualTo(4);
                });

        mvc.perform(get("/api/v1/equipment/consumables/logs").param("consumableId", originalId)
                        .header("Authorization", bearer(teacher)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].deltaQuantity").value(4));
    }

    private String login() throws Exception {
        String response = mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"teacher\",\"password\":\"OpenLIMS-Teacher-2026!\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.accessToken");
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }
}
