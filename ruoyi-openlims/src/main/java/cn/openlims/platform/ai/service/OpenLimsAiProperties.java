package cn.openlims.platform.ai.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * DeepSeek 官方接入的私有配置。推荐通过 config/openlims-private.yml（已被 .gitignore 忽略）
 * 的 openlims.ai.deepseek.* 配置，也支持环境变量 OPENLIMS_DEEPSEEK_API_KEY 覆盖。
 * 绝不把真实 API Key 写入源码、SQL 或 Git 跟踪的配置文件。
 */
@Component
@ConfigurationProperties(prefix = "openlims.ai.deepseek")
public class OpenLimsAiProperties {

    /** DeepSeek 官方 API Key。留空时仍可启动并使用知识库/业务工具，但真实对话会提示未配置。 */
    private String apiKey = "";

    /** DeepSeek 官方 OpenAI 兼容接口基地址。 */
    private String baseUrl = "https://api.deepseek.com";

    /** DeepSeek 官方对话模型名称。 */
    private String model = "deepseek-flash";

    /** 在 AI 模型管理页面展示的显示名。 */
    private String name = "DeepSeek 官方模型";

    private double temperature = 0.3;

    /**
     * 默认输出上限。2048 在中文场景下约 1700 字就会被截断（长回答的 Markdown 表格可能来不及输出），
     * 因此预置 DeepSeek 模型默认放宽到 4096；管理员仍可在模型管理中按需调小以控制成本。
     */
    private int maxTokens = 4096;

    /** 是否启用 DeepSeek 思考模式（默认关闭）。 */
    private boolean thinking = false;

    public String getApiKey() { return apiKey; }
    public void setApiKey(String apiKey) { this.apiKey = apiKey; }
    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public double getTemperature() { return temperature; }
    public void setTemperature(double temperature) { this.temperature = temperature; }
    public int getMaxTokens() { return maxTokens; }
    public void setMaxTokens(int maxTokens) { this.maxTokens = maxTokens; }
    public boolean isThinking() { return thinking; }
    public void setThinking(boolean thinking) { this.thinking = thinking; }
}
