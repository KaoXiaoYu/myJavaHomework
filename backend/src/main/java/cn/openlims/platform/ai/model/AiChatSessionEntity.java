package cn.openlims.platform.ai.model;

import cn.openlims.platform.ai.model.AiEnums.BusinessContextType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ai_chat_sessions")
public class AiChatSessionEntity {

    @Id
    private UUID id;

    @Column(name = "owner_account_id", nullable = false)
    private UUID ownerAccountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "business_type", nullable = false, length = 32)
    private BusinessContextType businessType;

    @Column(name = "business_id", length = 64)
    private String businessId;

    @Column(name = "business_label", length = 200)
    private String businessLabel;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AiChatSessionEntity() { }

    public AiChatSessionEntity(
            UUID ownerAccountId,
            BusinessContextType businessType,
            String businessId,
            String businessLabel,
            String title
    ) {
        this.id = UUID.randomUUID();
        this.ownerAccountId = ownerAccountId;
        this.businessType = businessType == null ? BusinessContextType.GENERAL : businessType;
        this.businessId = businessId;
        this.businessLabel = businessLabel;
        this.title = title;
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void touch(String maybeTitle) {
        if (maybeTitle != null && !maybeTitle.isBlank() && this.title.startsWith("新对话")) {
            this.title = maybeTitle.length() > 60 ? maybeTitle.substring(0, 60) : maybeTitle;
        }
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getOwnerAccountId() { return ownerAccountId; }
    public BusinessContextType getBusinessType() { return businessType; }
    public String getBusinessId() { return businessId; }
    public String getBusinessLabel() { return businessLabel; }
    public String getTitle() { return title; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
