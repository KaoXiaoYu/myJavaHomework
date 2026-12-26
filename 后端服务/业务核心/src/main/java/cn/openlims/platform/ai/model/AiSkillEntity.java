package cn.openlims.platform.ai.model;

import cn.openlims.platform.ai.model.AiEnums.SkillSource;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ai_skills")
public class AiSkillEntity {

    @Id
    private UUID id;

    @Column(name = "skill_name", nullable = false, unique = true, length = 100)
    private String skillName;

    @Column(name = "display_title", nullable = false, length = 160)
    private String displayTitle;

    @Column(nullable = false, length = 500)
    private String description;

    @Lob
    @Column(nullable = false, columnDefinition = "LONGTEXT")
    private String content;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private SkillSource source;

    @Column(nullable = false)
    private boolean enabled;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AiSkillEntity() { }

    public AiSkillEntity(String skillName, String displayTitle, String description, String content, SkillSource source) {
        this.id = UUID.randomUUID();
        this.skillName = skillName;
        this.displayTitle = displayTitle;
        this.description = description;
        this.content = content;
        this.source = source;
        this.enabled = true;
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void update(String displayTitle, String description, String content, boolean enabled) {
        this.displayTitle = displayTitle;
        this.description = description;
        this.content = content;
        this.enabled = enabled;
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public String getSkillName() { return skillName; }
    public String getDisplayTitle() { return displayTitle; }
    public String getDescription() { return description; }
    public String getContent() { return content; }
    public SkillSource getSource() { return source; }
    public boolean isEnabled() { return enabled; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
