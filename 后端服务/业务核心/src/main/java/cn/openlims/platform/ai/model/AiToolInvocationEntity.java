package cn.openlims.platform.ai.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ai_tool_invocations")
public class AiToolInvocationEntity {

    @Id
    private UUID id;

    @Column(name = "session_id")
    private UUID sessionId;

    @Column(name = "tool_name", nullable = false, length = 100)
    private String toolName;

    @Column(name = "arguments_json", columnDefinition = "TEXT")
    private String argumentsJson;

    @Column(name = "result_summary", columnDefinition = "TEXT")
    private String resultSummary;

    @Column(nullable = false)
    private boolean success;

    @Column(name = "duration_ms", nullable = false)
    private long durationMs;

    @Column(name = "operator_name", nullable = false, length = 80)
    private String operatorName;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected AiToolInvocationEntity() { }

    public AiToolInvocationEntity(
            UUID sessionId,
            String toolName,
            String argumentsJson,
            String resultSummary,
            boolean success,
            long durationMs,
            String operatorName
    ) {
        this.id = UUID.randomUUID();
        this.sessionId = sessionId;
        this.toolName = toolName;
        this.argumentsJson = argumentsJson;
        this.resultSummary = resultSummary;
        this.success = success;
        this.durationMs = durationMs;
        this.operatorName = operatorName;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getSessionId() { return sessionId; }
    public String getToolName() { return toolName; }
    public String getArgumentsJson() { return argumentsJson; }
    public String getResultSummary() { return resultSummary; }
    public boolean isSuccess() { return success; }
    public long getDurationMs() { return durationMs; }
    public String getOperatorName() { return operatorName; }
    public Instant getCreatedAt() { return createdAt; }
}
