package cn.openlims.platform.ai.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ai_kb_invocations")
public class AiKbInvocationEntity {

    @Id
    private UUID id;

    @Column(name = "session_id")
    private UUID sessionId;

    @Column(name = "document_id", nullable = false)
    private UUID documentId;

    @Column(name = "document_title", nullable = false, length = 200)
    private String documentTitle;

    @Column(name = "segment_index", nullable = false)
    private int segmentIndex;

    @Column(nullable = false)
    private double score;

    @Column(nullable = false, length = 500)
    private String snippet;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected AiKbInvocationEntity() { }

    public AiKbInvocationEntity(
            UUID sessionId,
            UUID documentId,
            String documentTitle,
            int segmentIndex,
            double score,
            String snippet
    ) {
        this.id = UUID.randomUUID();
        this.sessionId = sessionId;
        this.documentId = documentId;
        this.documentTitle = documentTitle;
        this.segmentIndex = segmentIndex;
        this.score = score;
        this.snippet = snippet.length() > 490 ? snippet.substring(0, 490) + "…" : snippet;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getSessionId() { return sessionId; }
    public UUID getDocumentId() { return documentId; }
    public String getDocumentTitle() { return documentTitle; }
    public int getSegmentIndex() { return segmentIndex; }
    public double getScore() { return score; }
    public String getSnippet() { return snippet; }
    public Instant getCreatedAt() { return createdAt; }
}
