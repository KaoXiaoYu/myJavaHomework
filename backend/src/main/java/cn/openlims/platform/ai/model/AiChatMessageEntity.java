package cn.openlims.platform.ai.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ai_chat_messages")
public class AiChatMessageEntity {

    @Id
    private UUID id;

    @Column(name = "session_id", nullable = false)
    private UUID sessionId;

    @Column(nullable = false, length = 24)
    private String role;

    @Lob
    @Column(nullable = false, columnDefinition = "LONGTEXT")
    private String content;

    @Lob
    @Column(name = "retrieved_json", columnDefinition = "LONGTEXT")
    private String retrievedJson;

    @Lob
    @Column(name = "tool_calls_json", columnDefinition = "LONGTEXT")
    private String toolCallsJson;

    @Column(name = "model_name", length = 120)
    private String modelName;

    @Column(name = "latency_ms", nullable = false)
    private long latencyMs;

    @Column(name = "prompt_tokens", nullable = false)
    private int promptTokens;

    @Column(name = "completion_tokens", nullable = false)
    private int completionTokens;

    @Column(nullable = false)
    private boolean success;

    @Column(name = "error_message", length = 500)
    private String errorMessage;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected AiChatMessageEntity() { }

    public AiChatMessageEntity(
            UUID sessionId,
            String role,
            String content,
            String retrievedJson,
            String toolCallsJson,
            String modelName,
            long latencyMs,
            int promptTokens,
            int completionTokens,
            boolean success,
            String errorMessage
    ) {
        this.id = UUID.randomUUID();
        this.sessionId = sessionId;
        this.role = role;
        this.content = content;
        this.retrievedJson = retrievedJson;
        this.toolCallsJson = toolCallsJson;
        this.modelName = modelName;
        this.latencyMs = latencyMs;
        this.promptTokens = promptTokens;
        this.completionTokens = completionTokens;
        this.success = success;
        this.errorMessage = errorMessage;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getSessionId() { return sessionId; }
    public String getRole() { return role; }
    public String getContent() { return content; }
    public String getRetrievedJson() { return retrievedJson; }
    public String getToolCallsJson() { return toolCallsJson; }
    public String getModelName() { return modelName; }
    public long getLatencyMs() { return latencyMs; }
    public int getPromptTokens() { return promptTokens; }
    public int getCompletionTokens() { return completionTokens; }
    public boolean isSuccess() { return success; }
    public String getErrorMessage() { return errorMessage; }
    public Instant getCreatedAt() { return createdAt; }
}
