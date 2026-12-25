package cn.openlims.platform.ai.service;

import cn.openlims.platform.ai.model.AiModelConfigEntity;
import cn.openlims.platform.common.error.ApiException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 标准 OpenAI 兼容协议客户端：原生兼容 DeepSeek、通义千问 DashScope 及其他 OpenAI 兼容接口。
 */
@Component
public class OpenAiCompatibleClient {

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final AiModelCredentials credentials;

    public OpenAiCompatibleClient(ObjectMapper objectMapper, AiModelCredentials credentials) {
        this.objectMapper = objectMapper;
        this.credentials = credentials;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .build();
    }

    public ChatCompletionResult chatCompletion(
            AiModelConfigEntity model,
            List<Map<String, Object>> messages,
            List<Map<String, Object>> tools
    ) {
        String apiKey = credentials.resolve(model);
        if (apiKey == null || apiKey.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "模型「" + model.getName() + "」尚未配置 API Key，请在 AI 模型管理页面填写，或在私有配置 "
                            + "config/openlims-private.yml 中设置 openlims.ai.deepseek.api-key（也可用环境变量 "
                            + (model.getEnvKeyName() == null ? "API_KEY" : model.getEnvKeyName()) + "）后重启。");
        }
        String endpoint = normalizeBaseUrl(model.getBaseUrl()) + "/chat/completions";
        try {
            ObjectNode body = objectMapper.createObjectNode();
            body.put("model", model.getModelName());
            body.put("temperature", model.getTemperature());
            body.put("max_tokens", model.getMaxTokens());
            body.set("messages", objectMapper.valueToTree(messages));
            if (credentials.thinkingEnabled(model)) {
                ObjectNode thinking = body.putObject("thinking");
                thinking.put("type", "enabled");
            }
            if (tools != null && !tools.isEmpty()) {
                body.set("tools", objectMapper.valueToTree(tools));
                body.put("tool_choice", "auto");
            }

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(60))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body), StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new ApiException(HttpStatus.BAD_GATEWAY, friendlyHttpError(response.statusCode(), response.body()));
            }

            JsonNode root = objectMapper.readTree(response.body());
            JsonNode choice = root.path("choices").path(0);
            JsonNode messageNode = choice.path("message");
            String content = messageNode.path("content").isMissingNode() || messageNode.path("content").isNull()
                    ? "" : messageNode.path("content").asText("");
            // DeepSeek 思考模式会额外返回 reasoning_content；只保留给工具调用回传，不直接展示给用户。
            String reasoning = messageNode.path("reasoning_content").isMissingNode() || messageNode.path("reasoning_content").isNull()
                    ? "" : messageNode.path("reasoning_content").asText("");
            List<ToolCallRequest> toolCalls = new ArrayList<>();
            JsonNode callsNode = messageNode.path("tool_calls");
            if (callsNode.isArray()) {
                for (JsonNode call : callsNode) {
                    String id = call.path("id").asText("call_" + toolCalls.size());
                    String name = call.path("function").path("name").asText("");
                    String args = call.path("function").path("arguments").asText("{}");
                    if (!name.isBlank()) {
                        toolCalls.add(new ToolCallRequest(id, name, args));
                    }
                }
            }
            int promptTokens = root.path("usage").path("prompt_tokens").asInt(0);
            int completionTokens = root.path("usage").path("completion_tokens").asInt(0);
            return new ChatCompletionResult(content, toolCalls, promptTokens, completionTokens, reasoning);
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "调用模型接口失败：" + e.getMessage());
        }
    }

    public double[] embed(AiModelConfigEntity model, String input) {
        if (!credentials.supportsEmbedding(model)) {
            return null;
        }
        String apiKey = credentials.resolve(model);
        if (apiKey == null || apiKey.isBlank()) {
            return null;
        }
        String endpoint = normalizeBaseUrl(model.getBaseUrl()) + "/embeddings";
        try {
            ObjectNode body = objectMapper.createObjectNode();
            body.put("model", model.getModelName());
            body.put("input", input.length() > 1500 ? input.substring(0, 1500) : input);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(25))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body), StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return null;
            }
            JsonNode root = objectMapper.readTree(response.body());
            JsonNode vectorNode = root.path("data").path(0).path("embedding");
            if (!vectorNode.isArray() || vectorNode.isEmpty()) {
                return null;
            }
            ArrayNode arr = (ArrayNode) vectorNode;
            double[] vec = new double[arr.size()];
            for (int i = 0; i < arr.size(); i++) {
                vec[i] = arr.get(i).asDouble();
            }
            return vec;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String normalizeBaseUrl(String baseUrl) {
        String clean = baseUrl == null ? "" : baseUrl.trim();
        while (clean.endsWith("/")) {
            clean = clean.substring(0, clean.length() - 1);
        }
        return clean;
    }

    /** 把上游错误转成用户可行动的提示，不暴露 API Key 或冗长原始响应。 */
    static String friendlyHttpError(int status, String body) {
        String snippet = body == null ? "" : body.trim();
        if (snippet.length() > 220) {
            snippet = snippet.substring(0, 220) + "…";
        }
        if (status == 401 || status == 403) {
            return "模型接口鉴权失败（HTTP " + status + "）：请检查 API Key 是否有效、是否与所选模型服务匹配。";
        }
        if (status == 402) {
            return "模型接口账户余额不足（HTTP 402）：请前往模型服务商控制台检查额度。";
        }
        if (status == 404) {
            return "模型接口地址或模型名不存在（HTTP 404）：请检查 Base URL 与模型名称。";
        }
        if (status == 429) {
            return "模型接口请求频率或额度受限（HTTP 429）：请稍后重试。";
        }
        if (status >= 500) {
            return "模型服务暂时不可用（HTTP " + status + "）：请稍后重试。";
        }
        return "模型接口返回 HTTP " + status + "：" + snippet;
    }

    public record ToolCallRequest(String id, String name, String argumentsJson) { }

    public record ChatCompletionResult(
            String content,
            List<ToolCallRequest> toolCalls,
            int promptTokens,
            int completionTokens,
            String reasoningContent
    ) { }
}
