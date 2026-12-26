package cn.openlims.platform.ai.service;

import cn.openlims.platform.ai.model.AiEnums.ModelProvider;
import cn.openlims.platform.ai.model.AiEnums.ModelType;
import cn.openlims.platform.ai.model.AiKnowledgeBaseEntity;
import cn.openlims.platform.ai.model.AiModelConfigEntity;
import cn.openlims.platform.ai.repository.AiKbDocumentRepository;
import cn.openlims.platform.ai.repository.AiKnowledgeBaseRepository;
import cn.openlims.platform.ai.repository.AiModelConfigRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

@Component
@Order(220)
public class AiDataInitializer implements ApplicationRunner {

    private static final String DEFAULT_KB_NAME = "实验室设备与安全规程知识库";

    private final AiModelConfigRepository modelConfigs;
    private final AiKnowledgeBaseRepository knowledgeBases;
    private final AiKbDocumentRepository documents;
    private final AiKnowledgeService knowledgeService;
    private final AiSkillService skillService;
    private final OpenLimsAiProperties aiProperties;

    public AiDataInitializer(
            AiModelConfigRepository modelConfigs,
            AiKnowledgeBaseRepository knowledgeBases,
            AiKbDocumentRepository documents,
            AiKnowledgeService knowledgeService,
            AiSkillService skillService,
            OpenLimsAiProperties aiProperties
    ) {
        this.modelConfigs = modelConfigs;
        this.knowledgeBases = knowledgeBases;
        this.documents = documents;
        this.knowledgeService = knowledgeService;
        this.skillService = skillService;
        this.aiProperties = aiProperties;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        seedModelConfigs();
        seedKnowledgeBase();
        skillService.syncFromSkillsDirectory();
    }

    private void seedModelConfigs() {
        // 默认模型来自私有配置（openlims.ai.deepseek.*），API Key 由 AiModelCredentials 解析，
        // 绝不写入源码或种子 SQL。启动时幂等迁移旧的 DeepSeek 预置行，并确保旧库不会因默认指向未配置模型而不可用。
        String dsBase = trimToDefault(aiProperties.getBaseUrl(), "https://api.deepseek.com");
        String dsModel = trimToDefault(aiProperties.getModel(), "deepseek-flash");
        String dsName = trimToDefault(aiProperties.getName(), "DeepSeek 官方模型");

        List<AiModelConfigEntity> llmModels = modelConfigs.findByModelType(ModelType.LLM);
        AiModelConfigEntity deepseek = llmModels.stream()
                .filter(m -> m.getProvider() == ModelProvider.DEEPSEEK)
                .findFirst()
                .orElse(null);
        if (deepseek == null) {
            deepseek = new AiModelConfigEntity(
                    dsName, ModelProvider.DEEPSEEK, ModelType.LLM,
                    dsBase, dsModel, null, "DEEPSEEK_API_KEY",
                    aiProperties.getTemperature(), aiProperties.getMaxTokens(), true
            );
        } else {
            boolean legacy = "deepseek-chat".equalsIgnoreCase(deepseek.getModelName())
                    || deepseek.getName() == null || deepseek.getName().startsWith("DeepSeek-V3");
            deepseek.update(
                    legacy ? dsName : deepseek.getName(),
                    ModelProvider.DEEPSEEK,
                    ModelType.LLM,
                    legacy ? dsBase : deepseek.getBaseUrl(),
                    legacy ? dsModel : deepseek.getModelName(),
                    null,
                    "DEEPSEEK_API_KEY",
                    legacy ? aiProperties.getTemperature() : deepseek.getTemperature(),
                    legacy ? aiProperties.getMaxTokens() : deepseek.getMaxTokens(),
                    true
            );
            deepseek.setDefaultModel(true);
        }
        modelConfigs.save(deepseek);

        // 旧版预置的通义千问模型保留为可选模板；用户未配置密钥时自动停用，避免默认选中不可用模型。
        AiModelConfigEntity qwenLlm = llmModels.stream()
                .filter(m -> m.getProvider() == ModelProvider.QWEN)
                .findFirst()
                .orElse(null);
        if (qwenLlm == null) {
            qwenLlm = new AiModelConfigEntity(
                    "通义千问 Qwen-Plus", ModelProvider.QWEN, ModelType.LLM,
                    "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus",
                    null, "DASHSCOPE_API_KEY", 0.3, 2048, false
            );
        }
        if (qwenLlm.resolveApiKey() == null) {
            qwenLlm.update(qwenLlm.getName(), qwenLlm.getProvider(), qwenLlm.getModelType(),
                    qwenLlm.getBaseUrl(), qwenLlm.getModelName(), null, qwenLlm.getEnvKeyName(),
                    qwenLlm.getTemperature(), qwenLlm.getMaxTokens(), false);
            qwenLlm.setDefaultModel(false);
        }
        modelConfigs.save(qwenLlm);

        AiModelConfigEntity embedding = modelConfigs.findByModelType(ModelType.EMBEDDING).stream()
                .findFirst()
                .orElse(null);
        if (embedding == null) {
            embedding = new AiModelConfigEntity(
                    "通义千问 Text-Embedding-v3", ModelProvider.QWEN, ModelType.EMBEDDING,
                    "https://dashscope.aliyuncs.com/compatible-mode/v1", "text-embedding-v3",
                    null, "DASHSCOPE_API_KEY", 0.0, 1024, false
            );
        }
        if (embedding.resolveApiKey() == null) {
            embedding.update(embedding.getName(), embedding.getProvider(), embedding.getModelType(),
                    embedding.getBaseUrl(), embedding.getModelName(), null, embedding.getEnvKeyName(),
                    embedding.getTemperature(), embedding.getMaxTokens(), false);
            embedding.setDefaultModel(false);
        }
        modelConfigs.save(embedding);
    }

    private static String trimToDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private void seedKnowledgeBase() {
        AiKnowledgeBaseEntity kb = knowledgeBases.findByNameIgnoreCase(DEFAULT_KB_NAME)
                .orElseGet(() -> knowledgeBases.save(new AiKnowledgeBaseEntity(
                        DEFAULT_KB_NAME,
                        "包含实验室无人机、示波器、直流电源、3D 打印机、激光雷达、锂电池安全与借用维修制度等 12 份官方规程文档。",
                        360,
                        40
                )));
        try {
            PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
            Resource[] resources = resolver.getResources("classpath:kb-seed/*.md");
            Arrays.sort(resources, Comparator.comparing(r -> r.getFilename() == null ? "" : r.getFilename()));
            for (Resource resource : resources) {
                String fileName = resource.getFilename();
                if (fileName == null || documents.existsByKbIdAndFileNameIgnoreCase(kb.getId(), fileName)) {
                    continue;
                }
                String content = resource.getContentAsString(StandardCharsets.UTF_8);
                String title = extractMarkdownTitle(content, fileName);
                knowledgeService.ingestDocumentInternal(kb, title, fileName, "MARKDOWN", content);
            }
        } catch (Exception ignored) {
            // Seed resources optional in custom packaging.
        }
    }

    private static String extractMarkdownTitle(String content, String fallback) {
        for (String line : content.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("# ")) {
                return trimmed.substring(2).trim();
            }
        }
        return fallback.replaceFirst("\\.md$", "");
    }
}
