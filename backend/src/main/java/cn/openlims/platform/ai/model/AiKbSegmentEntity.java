package cn.openlims.platform.ai.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ai_kb_segments")
public class AiKbSegmentEntity {

    @Id
    private UUID id;

    @Column(name = "kb_id", nullable = false)
    private UUID kbId;

    @Column(name = "document_id", nullable = false)
    private UUID documentId;

    @Column(name = "segment_index", nullable = false)
    private int segmentIndex;

    @Column(name = "section_title", length = 200)
    private String sectionTitle;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String content;

    @Lob
    @Column(name = "embedding_json", columnDefinition = "LONGTEXT")
    private String embeddingJson;

    @Column(name = "embedding_dim", nullable = false)
    private int embeddingDim;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected AiKbSegmentEntity() { }

    public AiKbSegmentEntity(
            UUID kbId,
            UUID documentId,
            int segmentIndex,
            String sectionTitle,
            String content,
            String embeddingJson,
            int embeddingDim
    ) {
        this.id = UUID.randomUUID();
        this.kbId = kbId;
        this.documentId = documentId;
        this.segmentIndex = segmentIndex;
        this.sectionTitle = sectionTitle;
        this.content = content;
        this.embeddingJson = embeddingJson;
        this.embeddingDim = embeddingDim;
        this.createdAt = Instant.now();
    }

    public void updateEmbedding(String embeddingJson, int embeddingDim) {
        this.embeddingJson = embeddingJson;
        this.embeddingDim = embeddingDim;
    }

    public UUID getId() { return id; }
    public UUID getKbId() { return kbId; }
    public UUID getDocumentId() { return documentId; }
    public int getSegmentIndex() { return segmentIndex; }
    public String getSectionTitle() { return sectionTitle; }
    public String getContent() { return content; }
    public String getEmbeddingJson() { return embeddingJson; }
    public int getEmbeddingDim() { return embeddingDim; }
    public Instant getCreatedAt() { return createdAt; }
}
