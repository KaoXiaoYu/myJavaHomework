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

@Component
@Order(220)
public class AiDataInitializer implements ApplicationRunner {

    private static final String DEFAULT_KB_NAME = "实验室设备与安全规程知识库";

    private final AiModelConfigRepository modelConfigs;
    private final AiKnowledgeBaseRepository knowledgeBases;
    private final AiKbDocumentRepository documents;
    private final AiKnowledgeService knowledgeService;
    private final AiSkillService skillService;

    public AiDataInitializer(
            AiModelConfigRepository modelConfigs,
            AiKnowledgeBaseRepository knowledgeBases,
            AiKbDocumentRepository documents,
            AiKnowledgeService knowledgeService,
            AiSkillService skillService
    ) {
        this.modelConfigs = modelConfigs;
        this.knowledgeBases = knowledgeBases;
        this.documents = documents;
        this.knowledgeService = knowledgeService;
        this.skillService = skillService;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        seedModelConfigs();
        seedKnowledgeBase();
        skillService.syncFromSkillsDirectory();
    }

    private void seedModelConfigs() {
        if (modelConfigs.count() > 0) return;
        // 预置 DeepSeek 与通义千问（DashScope）配置模板，API Key 均从环境变量或页面动态配置，绝不硬编码。
        modelConfigs.save(new AiModelConfigEntity(
                "DeepSeek-V3 (deepseek-chat)",
                ModelProvider.DEEPSEEK,
                ModelType.LLM,
                "https://api.deepseek.com/v1",
                "deepseek-chat",
                null,
                "DEEPSEEK_API_KEY",
                0.3,
                2048,
                true
        ));
        modelConfigs.save(new AiModelConfigEntity(
                "通义千问 Qwen-Plus",
                ModelProvider.QWEN,
                ModelType.LLM,
                "https://dashscope.aliyuncs.com/compatible-mode/v1",
                "qwen-plus",
                null,
                "DASHSCOPE_API_KEY",
                0.3,
                2048,
                false
        ));
        modelConfigs.save(new AiModelConfigEntity(
                "通义千问 Text-Embedding-v3",
                ModelProvider.QWEN,
                ModelType.EMBEDDING,
                "https://dashscope.aliyuncs.com/compatible-mode/v1",
                "text-embedding-v3",
                null,
                "DASHSCOPE_API_KEY",
                0.0,
                1024,
                true
        ));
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
