package cn.openlims.platform.ai.service;

import cn.openlims.platform.ai.api.AiModels;
import cn.openlims.platform.ai.model.AiEnums.ModelType;
import cn.openlims.platform.ai.model.AiKbDocumentEntity;
import cn.openlims.platform.ai.model.AiKbInvocationEntity;
import cn.openlims.platform.ai.model.AiKbSegmentEntity;
import cn.openlims.platform.ai.model.AiKnowledgeBaseEntity;
import cn.openlims.platform.ai.model.AiModelConfigEntity;
import cn.openlims.platform.ai.repository.AiKbDocumentRepository;
import cn.openlims.platform.ai.repository.AiKbInvocationRepository;
import cn.openlims.platform.ai.repository.AiKbSegmentRepository;
import cn.openlims.platform.ai.repository.AiKnowledgeBaseRepository;
import cn.openlims.platform.ai.repository.AiModelConfigRepository;
import cn.openlims.platform.common.error.ApiException;
import tools.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class AiKnowledgeService {

    private final AiKnowledgeBaseRepository knowledgeBases;
    private final AiKbDocumentRepository documents;
    private final AiKbSegmentRepository segments;
    private final AiKbInvocationRepository kbInvocations;
    private final AiModelConfigRepository modelConfigs;
    private final OpenAiCompatibleClient openAiClient;
    private final AiModelCredentials modelCredentials;
    private final DocumentParserService parserService;
    private final ObjectMapper objectMapper;

    public AiKnowledgeService(
            AiKnowledgeBaseRepository knowledgeBases,
            AiKbDocumentRepository documents,
            AiKbSegmentRepository segments,
            AiKbInvocationRepository kbInvocations,
            AiModelConfigRepository modelConfigs,
            OpenAiCompatibleClient openAiClient,
            AiModelCredentials modelCredentials,
            DocumentParserService parserService,
            ObjectMapper objectMapper
    ) {
        this.knowledgeBases = knowledgeBases;
        this.documents = documents;
        this.segments = segments;
        this.kbInvocations = kbInvocations;
        this.modelConfigs = modelConfigs;
        this.openAiClient = openAiClient;
        this.modelCredentials = modelCredentials;
        this.parserService = parserService;
        this.objectMapper = objectMapper;
    }

    @PreAuthorize("hasAuthority('AI_USE')")
    @Transactional(readOnly = true)
    public List<AiModels.KnowledgeBaseView> listKnowledgeBases() {
        return knowledgeBases.findAllByOrderByCreatedAtAsc().stream()
                .map(this::toKbView)
                .toList();
    }

    @PreAuthorize("hasAuthority('AI_MANAGE')")
    @Transactional
    public AiModels.KnowledgeBaseView createKnowledgeBase(AiModels.KnowledgeBaseRequest request) {
        if (knowledgeBases.findByNameIgnoreCase(request.name().trim()).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "知识库名称已存在");
        }
        int chunkSize = request.chunkSize() == null ? 360 : request.chunkSize();
        int chunkOverlap = request.chunkOverlap() == null ? 40 : request.chunkOverlap();
        AiKnowledgeBaseEntity saved = knowledgeBases.save(new AiKnowledgeBaseEntity(
                request.name().trim(), request.description(), chunkSize, chunkOverlap
        ));
        return toKbView(saved);
    }

    @PreAuthorize("hasAuthority('AI_USE')")
    @Transactional(readOnly = true)
    public List<AiModels.KbDocumentView> listDocuments(UUID kbId) {
        return documents.findByKbIdOrderByCreatedAtDesc(kbId).stream()
                .map(this::toDocView)
                .toList();
    }

    @PreAuthorize("hasAuthority('AI_MANAGE')")
    @Transactional(readOnly = true)
    public List<AiModels.KbSegmentView> listSegments(UUID documentId) {
        return segments.findByDocumentIdOrderBySegmentIndexAsc(documentId).stream()
                .map(s -> new AiModels.KbSegmentView(
                        s.getId(), s.getDocumentId(), s.getSegmentIndex(),
                        s.getSectionTitle(), s.getContent(), s.getEmbeddingDim()))
                .toList();
    }

    @PreAuthorize("hasAuthority('AI_MANAGE')")
    @Transactional
    public AiModels.KbDocumentView addDocument(UUID kbId, AiModels.KbDocumentCreateRequest request) {
        AiKnowledgeBaseEntity kb = requireKb(kbId);
        String fileName = (request.fileName() == null || request.fileName().isBlank())
                ? request.title().trim() + ".md" : request.fileName().trim();
        return ingestDocumentInternal(kb, request.title().trim(), fileName, "MARKDOWN", request.content());
    }

    @PreAuthorize("hasAuthority('AI_MANAGE')")
    @Transactional
    public AiModels.KbDocumentView uploadDocument(UUID kbId, MultipartFile file, String customTitle) {
        AiKnowledgeBaseEntity kb = requireKb(kbId);
        DocumentParserService.ParsedDocument parsed = parserService.parse(file);
        String title = (customTitle != null && !customTitle.isBlank())
                ? customTitle.trim() : stripExtension(parsed.fileName());
        return ingestDocumentInternal(kb, title, parsed.fileName(), parsed.sourceType(), parsed.content());
    }

    @Transactional
    public AiModels.KbDocumentView ingestDocumentInternal(
            AiKnowledgeBaseEntity kb,
            String title,
            String fileName,
            String sourceType,
            String content
    ) {
        AiKbDocumentEntity doc = documents.save(new AiKbDocumentEntity(kb.getId(), title, fileName, sourceType, content));
        int count = chunkAndEmbed(kb, doc);
        doc.updateSegmentCount(count);
        return toDocView(documents.save(doc));
    }

    /** 单文档启用/下线开关（支撑答辩抽验 #3：下线文档后检索立即排除）。 */
    @PreAuthorize("hasAuthority('AI_MANAGE')")
    @Transactional
    public AiModels.KbDocumentView toggleDocumentEnabled(UUID documentId, boolean enabled) {
        AiKbDocumentEntity doc = documents.findById(documentId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "知识库文档不存在"));
        doc.setEnabled(enabled);
        return toDocView(documents.save(doc));
    }

    @PreAuthorize("hasAuthority('AI_MANAGE')")
    @Transactional
    public void deleteDocument(UUID documentId) {
        AiKbDocumentEntity doc = documents.findById(documentId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "知识库文档不存在"));
        segments.deleteByDocumentId(doc.getId());
        documents.delete(doc);
    }

    @PreAuthorize("hasAuthority('AI_USE')")
    @Transactional(readOnly = true)
    public List<AiModels.RetrievedChunk> search(AiModels.KbSearchRequest request) {
        int topK = request.topK() == null ? 4 : Math.max(1, Math.min(10, request.topK()));
        double minScore = request.minScore() == null ? 0.15 : request.minScore();
        return retrieveInternal(request.query(), request.kbId(), topK, minScore, null);
    }

    @Transactional
    public List<AiModels.RetrievedChunk> retrieveForChat(UUID sessionId, String query, int topK, double minScore) {
        return retrieveInternal(query, null, topK, minScore, sessionId);
    }

    private List<AiModels.RetrievedChunk> retrieveInternal(
            String query,
            UUID kbId,
            int topK,
            double minScore,
            UUID sessionIdForAudit
    ) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        // 只检索已启用的文档！临时下线某份文档后立即退出召回。
        List<AiKbDocumentEntity> activeDocs = kbId == null
                ? documents.findByEnabledTrue()
                : documents.findByKbIdAndEnabledTrue(kbId);
        if (activeDocs.isEmpty()) {
            return List.of();
        }
        Map<UUID, AiKbDocumentEntity> docById = new HashMap<>();
        for (AiKbDocumentEntity doc : activeDocs) {
            docById.put(doc.getId(), doc);
        }
        List<AiKbSegmentEntity> candidates = segments.findByDocumentIdIn(docById.keySet());
        if (candidates.isEmpty()) {
            return List.of();
        }

        double[] queryVec = tryComputeEmbedding(query);
        Set<String> queryTokens = tokenize(query);

        List<AiModels.RetrievedChunk> scored = new ArrayList<>();
        for (AiKbSegmentEntity seg : candidates) {
            AiKbDocumentEntity doc = docById.get(seg.getDocumentId());
            if (doc == null) continue;
            double lexical = lexicalSimilarity(query, queryTokens, doc.getTitle() + " " + (seg.getSectionTitle() == null ? "" : seg.getSectionTitle()) + " " + seg.getContent());
            double score = lexical;
            if (queryVec != null && seg.getEmbeddingJson() != null && seg.getEmbeddingDim() == queryVec.length) {
                double[] segVec = parseVector(seg.getEmbeddingJson());
                if (segVec != null) {
                    double cosine = Math.max(0.0, cosineSimilarity(queryVec, segVec));
                    score = 0.70 * cosine + 0.30 * lexical;
                }
            }
            if (score >= minScore) {
                double rounded = Math.round(score * 1000.0) / 1000.0;
                scored.add(new AiModels.RetrievedChunk(
                        doc.getId(),
                        doc.getTitle(),
                        seg.getSectionTitle() == null ? "正文" : seg.getSectionTitle(),
                        seg.getSegmentIndex(),
                        rounded,
                        seg.getContent()
                ));
            }
        }

        List<AiModels.RetrievedChunk> top = scored.stream()
                .sorted(Comparator.comparingDouble(AiModels.RetrievedChunk::score).reversed())
                .limit(topK)
                .toList();

        if (sessionIdForAudit != null && !top.isEmpty()) {
            for (AiModels.RetrievedChunk hit : top) {
                kbInvocations.save(new AiKbInvocationEntity(
                        sessionIdForAudit, hit.documentId(), hit.documentTitle(),
                        hit.segmentIndex(), hit.score(), hit.snippet()
                ));
            }
        }
        return top;
    }

    private int chunkAndEmbed(AiKnowledgeBaseEntity kb, AiKbDocumentEntity doc) {
        List<SectionChunk> chunks = splitMarkdownBySections(doc.getContent(), kb.getChunkSize(), kb.getChunkOverlap());
        int index = 0;
        for (SectionChunk chunk : chunks) {
            double[] vec = tryComputeEmbedding(chunk.content());
            String vecJson = null;
            int dim = 0;
            if (vec != null) {
                try {
                    vecJson = objectMapper.writeValueAsString(vec);
                    dim = vec.length;
                } catch (Exception ignored) {
                    // Fallback to lexical only.
                }
            }
            segments.save(new AiKbSegmentEntity(
                    kb.getId(), doc.getId(), index++, chunk.sectionTitle(), chunk.content(), vecJson, dim
            ));
        }
        return index;
    }

    private double[] tryComputeEmbedding(String text) {
        AiModelConfigEntity embedModel = modelConfigs
                .findFirstByModelTypeAndIsDefaultTrueAndEnabledTrue(ModelType.EMBEDDING)
                .or(() -> modelConfigs.findFirstByModelTypeAndEnabledTrueOrderByCreatedAtAsc(ModelType.EMBEDDING))
                .orElse(null);
        if (embedModel == null || !modelCredentials.supportsEmbedding(embedModel)) {
            return null;
        }
        return openAiClient.embed(embedModel, text);
    }

    private double[] parseVector(String json) {
        try {
            return objectMapper.readValue(json, double[].class);
        } catch (Exception e) {
            return null;
        }
    }

    private static List<SectionChunk> splitMarkdownBySections(String content, int chunkSize, int overlap) {
        List<SectionChunk> result = new ArrayList<>();
        String currentSection = "概述";
        StringBuilder buffer = new StringBuilder();
        String[] lines = content.replace("\r\n", "\n").split("\n");
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.startsWith("#")) {
                flushBuffer(result, currentSection, buffer.toString(), chunkSize, overlap);
                buffer.setLength(0);
                currentSection = trimmed.replaceFirst("^#+\\s*", "").trim();
                continue;
            }
            if (!trimmed.isEmpty()) {
                if (!buffer.isEmpty()) buffer.append('\n');
                buffer.append(trimmed);
            }
        }
        flushBuffer(result, currentSection, buffer.toString(), chunkSize, overlap);
        return result;
    }

    private static void flushBuffer(List<SectionChunk> out, String section, String text, int chunkSize, int overlap) {
        String clean = text.trim();
        if (clean.isEmpty()) return;
        int step = Math.max(80, chunkSize - Math.max(0, overlap));
        if (clean.length() <= chunkSize) {
            out.add(new SectionChunk(section, clean));
            return;
        }
        for (int start = 0; start < clean.length(); start += step) {
            int end = Math.min(clean.length(), start + chunkSize);
            out.add(new SectionChunk(section, clean.substring(start, end)));
            if (end >= clean.length()) break;
        }
    }

    /** 面向中英文混合文本的词项与 2-gram 混合相关度（0..1）。 */
    private static double lexicalSimilarity(String rawQuery, Set<String> queryTokens, String candidateText) {
        if (queryTokens.isEmpty() || candidateText == null || candidateText.isBlank()) return 0.0;
        String lowerCandidate = candidateText.toLowerCase(Locale.ROOT);
        int matched = 0;
        for (String token : queryTokens) {
            if (lowerCandidate.contains(token)) {
                matched++;
            }
        }
        double coverage = (double) matched / queryTokens.size();
        String cleanQuery = rawQuery.trim().toLowerCase(Locale.ROOT);
        if (cleanQuery.length() >= 3 && lowerCandidate.contains(cleanQuery)) {
            coverage = Math.min(1.0, coverage + 0.25);
        }
        return coverage;
    }

    private static Set<String> tokenize(String text) {
        Set<String> tokens = new HashSet<>();
        String lower = text.toLowerCase(Locale.ROOT);
        // 英文/数字词元
        StringBuilder word = new StringBuilder();
        StringBuilder cjkRun = new StringBuilder();
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '_') {
                word.append(c);
                flushCjk(cjkRun, tokens);
            } else if (Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN) {
                flushWord(word, tokens);
                cjkRun.append(c);
            } else {
                flushWord(word, tokens);
                flushCjk(cjkRun, tokens);
            }
        }
        flushWord(word, tokens);
        flushCjk(cjkRun, tokens);
        return tokens;
    }

    private static void flushWord(StringBuilder sb, Set<String> tokens) {
        if (sb.length() >= 2) {
            tokens.add(sb.toString());
        }
        sb.setLength(0);
    }

    private static void flushCjk(StringBuilder sb, Set<String> tokens) {
        if (sb.length() == 1) {
            tokens.add(sb.toString());
        } else if (sb.length() >= 2) {
            for (int i = 0; i < sb.length() - 1; i++) {
                String bi = sb.substring(i, i + 2);
                if (!isStopBigram(bi)) {
                    tokens.add(bi);
                }
            }
        }
        sb.setLength(0);
    }

    private static boolean isStopBigram(String s) {
        return "什么".equals(s) || "怎么".equals(s) || "如何".equals(s) || "请问".equals(s)
                || "一下".equals(s) || "可以".equals(s) || "需要".equals(s) || "这个".equals(s);
    }

    private static double cosineSimilarity(double[] a, double[] b) {
        double dot = 0.0, normA = 0.0, normB = 0.0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            normA += a[i] * a[i];
            normB += b[i] * b[i];
        }
        if (normA == 0.0 || normB == 0.0) return 0.0;
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    private static String stripExtension(String fileName) {
        int idx = fileName.lastIndexOf('.');
        return idx > 0 ? fileName.substring(0, idx) : fileName;
    }

    private AiKnowledgeBaseEntity requireKb(UUID id) {
        return knowledgeBases.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "知识库不存在"));
    }

    private AiModels.KnowledgeBaseView toKbView(AiKnowledgeBaseEntity kb) {
        return new AiModels.KnowledgeBaseView(
                kb.getId(), kb.getName(), kb.getDescription(), kb.getChunkSize(), kb.getChunkOverlap(),
                documents.countByKbId(kb.getId()),
                documents.countByKbIdAndEnabledTrue(kb.getId()),
                segments.countByKbId(kb.getId()),
                kb.getUpdatedAt()
        );
    }

    private AiModels.KbDocumentView toDocView(AiKbDocumentEntity doc) {
        return new AiModels.KbDocumentView(
                doc.getId(), doc.getKbId(), doc.getTitle(), doc.getFileName(),
                doc.getSourceType(), doc.getSegmentCount(), doc.isEnabled(),
                doc.getCreatedAt(), doc.getUpdatedAt()
        );
    }

    private record SectionChunk(String sectionTitle, String content) { }
}
