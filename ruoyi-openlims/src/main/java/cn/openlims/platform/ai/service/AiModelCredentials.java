package cn.openlims.platform.ai.service;

import cn.openlims.platform.ai.model.AiEnums.ModelProvider;
import cn.openlims.platform.ai.model.AiModelConfigEntity;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.Locale;

/**
 * 统一的模型凭据解析：优先使用管理页面保存的 API Key，其次使用模型配置指定的环境变量/系统属性，
 * 最后对 DeepSeek 官方模型回退到私有配置 openlims.ai.deepseek.api-key。
 * 页面与接口只输出脱敏结果，绝不返回密钥明文。
 */
@Component
public class AiModelCredentials {

    private final OpenLimsAiProperties properties;

    public AiModelCredentials(OpenLimsAiProperties properties) {
        this.properties = properties;
    }

    public String resolve(AiModelConfigEntity model) {
        if (model == null) {
            return null;
        }
        String key = trimToNull(model.resolveApiKey());
        if (key == null && isDeepSeekOfficial(model)) {
            key = trimToNull(properties.getApiKey());
        }
        return key;
    }

    public boolean isConfigured(AiModelConfigEntity model) {
        return resolve(model) != null;
    }

    public boolean isDeepSeekOfficial(AiModelConfigEntity model) {
        if (model == null) {
            return false;
        }
        if (model.getProvider() == ModelProvider.DEEPSEEK) {
            return true;
        }
        try {
            String host = URI.create(normalize(model.getBaseUrl())).getHost();
            if (host != null) {
                host = host.toLowerCase(Locale.ROOT);
                return host.equals("api.deepseek.com") || host.endsWith(".api.deepseek.com");
            }
        } catch (Exception ignored) {
            // Invalid URL is surfaced later by the HTTP client.
        }
        return false;
    }

    /** DeepSeek 官方目前只提供对话模型，不提供向量接口；向量模型回退到词项检索。 */
    public boolean supportsEmbedding(AiModelConfigEntity model) {
        if (model == null || isDeepSeekOfficial(model)) {
            return false;
        }
        return resolve(model) != null;
    }

    public boolean thinkingEnabled(AiModelConfigEntity model) {
        return isDeepSeekOfficial(model) && properties.isThinking();
    }

    /** 只展示首尾 4 位，短密钥全部隐藏。 */
    public String mask(String key) {
        if (key == null || key.isBlank()) {
            return "";
        }
        String clean = key.trim();
        if (clean.length() <= 8) {
            return "****";
        }
        return clean.substring(0, 4) + "****" + clean.substring(clean.length() - 4);
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String normalize(String baseUrl) {
        String clean = baseUrl == null ? "" : baseUrl.trim();
        while (clean.endsWith("/")) {
            clean = clean.substring(0, clean.length() - 1);
        }
        return clean;
    }
}
