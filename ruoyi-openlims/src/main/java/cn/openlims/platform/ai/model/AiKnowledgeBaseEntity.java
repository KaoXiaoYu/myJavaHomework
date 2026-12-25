package cn.openlims.platform.ai.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ai_knowledge_bases")
public class AiKnowledgeBaseEntity {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true, length = 140)
    private String name;

    @Column(length = 500)
    private String description;

    @Column(name = "chunk_size", nullable = false)
    private int chunkSize;

    @Column(name = "chunk_overlap", nullable = false)
    private int chunkOverlap;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AiKnowledgeBaseEntity() { }

    public AiKnowledgeBaseEntity(String name, String description, int chunkSize, int chunkOverlap) {
        this.id = UUID.randomUUID();
        this.name = name;
        this.description = description;
        this.chunkSize = chunkSize;
        this.chunkOverlap = chunkOverlap;
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void update(String name, String description, int chunkSize, int chunkOverlap) {
        this.name = name;
        this.description = description;
        this.chunkSize = chunkSize;
        this.chunkOverlap = chunkOverlap;
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public int getChunkSize() { return chunkSize; }
    public int getChunkOverlap() { return chunkOverlap; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
