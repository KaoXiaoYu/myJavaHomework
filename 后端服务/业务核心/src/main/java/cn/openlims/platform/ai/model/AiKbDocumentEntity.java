package cn.openlims.platform.ai.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ai_kb_documents")
public class AiKbDocumentEntity {

    @Id
    private UUID id;

    @Column(name = "kb_id", nullable = false)
    private UUID kbId;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(name = "file_name", nullable = false, length = 200)
    private String fileName;

    @Column(name = "source_type", nullable = false, length = 32)
    private String sourceType;

    @Lob
    @Column(nullable = false, columnDefinition = "LONGTEXT")
    private String content;

    @Column(name = "segment_count", nullable = false)
    private int segmentCount;

    @Column(nullable = false)
    private boolean enabled;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AiKbDocumentEntity() { }

    public AiKbDocumentEntity(UUID kbId, String title, String fileName, String sourceType, String content) {
        this.id = UUID.randomUUID();
        this.kbId = kbId;
        this.title = title;
        this.fileName = fileName;
        this.sourceType = sourceType;
        this.content = content;
        this.segmentCount = 0;
        this.enabled = true;
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void updateSegmentCount(int segmentCount) {
        this.segmentCount = segmentCount;
        this.updatedAt = Instant.now();
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getKbId() { return kbId; }
    public String getTitle() { return title; }
    public String getFileName() { return fileName; }
    public String getSourceType() { return sourceType; }
    public String getContent() { return content; }
    public int getSegmentCount() { return segmentCount; }
    public boolean isEnabled() { return enabled; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
