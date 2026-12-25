package cn.openlims.platform.ai.api;

import cn.openlims.platform.ai.model.AiEnums.BusinessContextType;
import cn.openlims.platform.ai.model.AiEnums.ModelProvider;
import cn.openlims.platform.ai.model.AiEnums.ModelType;
import cn.openlims.platform.ai.model.AiEnums.SkillSource;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class AiModels {
    private AiModels() { }

    public record ModelConfigRequest(
            @NotBlank @Size(max = 120) String name,
            @NotNull ModelProvider provider,
            @NotNull ModelType modelType,
            @NotBlank @Size(max = 300) String baseUrl,
            @NotBlank @Size(max = 120) String modelName,
            @Size(max = 300) String apiKey,
            @Size(max = 80) String envKeyName,
            Double temperature,
            Integer maxTokens,
            Boolean enabled
    ) { }

    public record ModelConfigView(
            UUID id,
            String name,
            ModelProvider provider,
            String providerLabel,
            ModelType modelType,
            String modelTypeLabel,
            String baseUrl,
            String modelName,
            boolean apiKeyConfigured,
            String maskedApiKey,
            String envKeyName,
            double temperature,
            int maxTokens,
            boolean isDefault,
            boolean enabled,
            Instant updatedAt
    ) { }

    public record ModelTestResult(
            boolean ok,
            long latencyMs,
            String message
    ) { }

    public record KnowledgeBaseRequest(
            @NotBlank @Size(max = 140) String name,
            @Size(max = 500) String description,
            @Min(100) @Max(2000) Integer chunkSize,
            @Min(0) @Max(400) Integer chunkOverlap
    ) { }

    public record KnowledgeBaseView(
            UUID id,
            String name,
            String description,
            int chunkSize,
            int chunkOverlap,
            long documentCount,
            long enabledDocumentCount,
            long segmentCount,
            Instant updatedAt
    ) { }

    public record KbDocumentCreateRequest(
            @NotBlank @Size(max = 200) String title,
            @Size(max = 200) String fileName,
            @NotBlank String content
    ) { }

    public record KbDocumentView(
            UUID id,
            UUID kbId,
            String title,
            String fileName,
            String sourceType,
            int segmentCount,
            boolean enabled,
            Instant createdAt,
            Instant updatedAt
    ) { }

    public record KbSegmentView(
            UUID id,
            UUID documentId,
            int segmentIndex,
            String sectionTitle,
            String content,
            int embeddingDim
    ) { }

    public record RetrievedChunk(
            UUID documentId,
            String documentTitle,
            String sectionTitle,
            int segmentIndex,
            double score,
            String snippet
    ) { }

    public record KbSearchRequest(
            @NotBlank String query,
            UUID kbId,
            Integer topK,
            Double minScore
    ) { }

    public record SkillRequest(
            @NotBlank @Size(max = 100) String skillName,
            @NotBlank @Size(max = 160) String displayTitle,
            @NotBlank @Size(max = 500) String description,
            @NotBlank String content,
            Boolean enabled
    ) { }

    public record SkillView(
            UUID id,
            String skillName,
            String displayTitle,
            String description,
            String content,
            SkillSource source,
            boolean enabled,
            Instant updatedAt
    ) { }

    public record ChatSessionView(
            UUID id,
            BusinessContextType businessType,
            String businessTypeLabel,
            String businessId,
            String businessLabel,
            String title,
            Instant updatedAt
    ) { }

    public record ToolCallRecord(
            String toolName,
            String arguments,
            String resultSummary,
            boolean success,
            long durationMs
    ) { }

    public record ChatMessageView(
            UUID id,
            String role,
            String content,
            List<RetrievedChunk> retrieved,
            List<ToolCallRecord> toolCalls,
            String modelName,
            long latencyMs,
            int promptTokens,
            int completionTokens,
            boolean success,
            String errorMessage,
            Instant createdAt
    ) { }

    public record ChatStreamRequest(
            UUID sessionId,
            BusinessContextType businessType,
            String businessId,
            String businessLabel,
            UUID modelId,
            @NotBlank @Size(max = 4000) String message
    ) { }

    public record ToolInvocationView(
            UUID id,
            UUID sessionId,
            String toolName,
            String argumentsJson,
            String resultSummary,
            boolean success,
            long durationMs,
            String operatorName,
            Instant createdAt
    ) { }

    public record KbInvocationView(
            UUID id,
            UUID sessionId,
            UUID documentId,
            String documentTitle,
            int segmentIndex,
            double score,
            String snippet,
            Instant createdAt
    ) { }

    public record AiMonitorView(
            long totalCalls,
            long successCalls,
            long failedCalls,
            double successRate,
            long avgLatencyMs,
            long totalPromptTokens,
            long totalCompletionTokens,
            long totalToolInvocations,
            long totalKbInvocations,
            List<ToolInvocationView> recentTools,
            List<KbInvocationView> recentKbHits
    ) { }
}
