package cn.openlims.platform.ai.model;

import cn.openlims.platform.ai.model.AiEnums.ModelProvider;
import cn.openlims.platform.ai.model.AiEnums.ModelType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ai_model_configs")
public class AiModelConfigEntity {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true, length = 120)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private ModelProvider provider;

    @Enumerated(EnumType.STRING)
    @Column(name = "model_type", nullable = false, length = 32)
    private ModelType modelType;

    @Column(name = "base_url", nullable = false, length = 300)
    private String baseUrl;

    @Column(name = "model_name", nullable = false, length = 120)
    private String modelName;

    @Column(name = "api_key", length = 300)
    private String apiKey;

    @Column(name = "env_key_name", length = 80)
    private String envKeyName;

    @Column(nullable = false)
    private double temperature;

    @Column(name = "max_tokens", nullable = false)
    private int maxTokens;

    @Column(name = "is_default", nullable = false)
    private boolean isDefault;

    @Column(nullable = false)
    private boolean enabled;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AiModelConfigEntity() { }

    public AiModelConfigEntity(
            String name,
            ModelProvider provider,
            ModelType modelType,
            String baseUrl,
            String modelName,
            String apiKey,
            String envKeyName,
            double temperature,
            int maxTokens,
            boolean isDefault
    ) {
        this.id = UUID.randomUUID();
        this.name = name;
        this.provider = provider;
        this.modelType = modelType;
        this.baseUrl = baseUrl;
        this.modelName = modelName;
        this.apiKey = apiKey;
        this.envKeyName = envKeyName;
        this.temperature = temperature;
        this.maxTokens = maxTokens;
        this.isDefault = isDefault;
        this.enabled = true;
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void update(
            String name,
            ModelProvider provider,
            ModelType modelType,
            String baseUrl,
            String modelName,
            String apiKey,
            String envKeyName,
            double temperature,
            int maxTokens,
            boolean enabled
    ) {
        this.name = name;
        this.provider = provider;
        this.modelType = modelType;
        this.baseUrl = baseUrl;
        this.modelName = modelName;
        if (apiKey != null) {
            this.apiKey = apiKey.isBlank() ? null : apiKey.trim();
        }
        this.envKeyName = envKeyName;
        this.temperature = temperature;
        this.maxTokens = maxTokens;
        this.enabled = enabled;
        this.updatedAt = Instant.now();
    }

    public void setDefaultModel(boolean isDefault) {
        this.isDefault = isDefault;
        this.updatedAt = Instant.now();
    }

    public String resolveApiKey() {
        if (apiKey != null && !apiKey.isBlank()) {
            return apiKey.trim();
        }
        if (envKeyName != null && !envKeyName.isBlank()) {
            String fromEnv = System.getenv(envKeyName.trim());
            if (fromEnv != null && !fromEnv.isBlank()) {
                return fromEnv.trim();
            }
            String fromProp = System.getProperty(envKeyName.trim());
            if (fromProp != null && !fromProp.isBlank()) {
                return fromProp.trim();
            }
        }
        return null;
    }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public ModelProvider getProvider() { return provider; }
    public ModelType getModelType() { return modelType; }
    public String getBaseUrl() { return baseUrl; }
    public String getModelName() { return modelName; }
    public String getApiKey() { return apiKey; }
    public String getEnvKeyName() { return envKeyName; }
    public double getTemperature() { return temperature; }
    public int getMaxTokens() { return maxTokens; }
    public boolean isDefault() { return isDefault; }
    public boolean isEnabled() { return enabled; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
