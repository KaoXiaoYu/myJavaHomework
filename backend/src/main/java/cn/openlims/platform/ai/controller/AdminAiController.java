package cn.openlims.platform.ai.controller;

import cn.openlims.platform.ai.api.AiModels;
import cn.openlims.platform.ai.service.AiAgentService;
import cn.openlims.platform.ai.service.AiKnowledgeService;
import cn.openlims.platform.ai.service.AiSkillService;
import cn.openlims.platform.common.api.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/ai")
public class AdminAiController {

    private final AiAgentService agentService;
    private final AiKnowledgeService knowledgeService;
    private final AiSkillService skillService;

    public AdminAiController(
            AiAgentService agentService,
            AiKnowledgeService knowledgeService,
            AiSkillService skillService
    ) {
        this.agentService = agentService;
        this.knowledgeService = knowledgeService;
        this.skillService = skillService;
    }

    // ---------- 模型配置 ----------

    @GetMapping("/models")
    public ApiResponse<List<AiModels.ModelConfigView>> listModels() {
        return ApiResponse.ok(agentService.listModels());
    }

    @PostMapping("/models")
    public ApiResponse<AiModels.ModelConfigView> createModel(@Valid @RequestBody AiModels.ModelConfigRequest request) {
        return ApiResponse.ok(agentService.createModel(request));
    }

    @PutMapping("/models/{modelId}")
    public ApiResponse<AiModels.ModelConfigView> updateModel(
            @PathVariable UUID modelId,
            @Valid @RequestBody AiModels.ModelConfigRequest request
    ) {
        return ApiResponse.ok(agentService.updateModel(modelId, request));
    }

    @PostMapping("/models/{modelId}/default")
    public ApiResponse<AiModels.ModelConfigView> setDefaultModel(@PathVariable UUID modelId) {
        return ApiResponse.ok(agentService.setDefaultModel(modelId));
    }

    @PostMapping("/models/{modelId}/test")
    public ApiResponse<AiModels.ModelTestResult> testModel(@PathVariable UUID modelId) {
        return ApiResponse.ok(agentService.testModel(modelId));
    }

    // ---------- 知识库管理 ----------

    @GetMapping("/knowledge-bases")
    public ApiResponse<List<AiModels.KnowledgeBaseView>> listKnowledgeBases() {
        return ApiResponse.ok(knowledgeService.listKnowledgeBases());
    }

    @PostMapping("/knowledge-bases")
    public ApiResponse<AiModels.KnowledgeBaseView> createKnowledgeBase(@Valid @RequestBody AiModels.KnowledgeBaseRequest request) {
        return ApiResponse.ok(knowledgeService.createKnowledgeBase(request));
    }

    @GetMapping("/knowledge-bases/{kbId}/documents")
    public ApiResponse<List<AiModels.KbDocumentView>> listDocuments(@PathVariable UUID kbId) {
        return ApiResponse.ok(knowledgeService.listDocuments(kbId));
    }

    @GetMapping("/documents/{documentId}/segments")
    public ApiResponse<List<AiModels.KbSegmentView>> listSegments(@PathVariable UUID documentId) {
        return ApiResponse.ok(knowledgeService.listSegments(documentId));
    }

    @PostMapping("/knowledge-bases/{kbId}/documents")
    public ApiResponse<AiModels.KbDocumentView> addDocument(
            @PathVariable UUID kbId,
            @Valid @RequestBody AiModels.KbDocumentCreateRequest request
    ) {
        return ApiResponse.ok(knowledgeService.addDocument(kbId, request));
    }

    @PostMapping(value = "/knowledge-bases/{kbId}/documents/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<AiModels.KbDocumentView> uploadDocument(
            @PathVariable UUID kbId,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "title", required = false) String title
    ) {
        return ApiResponse.ok(knowledgeService.uploadDocument(kbId, file, title));
    }

    @PatchMapping("/documents/{documentId}/enabled")
    public ApiResponse<AiModels.KbDocumentView> toggleDocumentEnabled(
            @PathVariable UUID documentId,
            @RequestBody Map<String, Boolean> body
    ) {
        boolean enabled = Boolean.TRUE.equals(body.get("enabled"));
        return ApiResponse.ok(knowledgeService.toggleDocumentEnabled(documentId, enabled));
    }

    @DeleteMapping("/documents/{documentId}")
    public ApiResponse<Void> deleteDocument(@PathVariable UUID documentId) {
        knowledgeService.deleteDocument(documentId);
        return ApiResponse.ok(null);
    }

    // ---------- 技能管理 ----------

    @GetMapping("/skills")
    public ApiResponse<List<AiModels.SkillView>> listSkills() {
        return ApiResponse.ok(skillService.listSkills());
    }

    @PostMapping("/skills")
    public ApiResponse<AiModels.SkillView> createSkill(@Valid @RequestBody AiModels.SkillRequest request) {
        return ApiResponse.ok(skillService.createSkill(request));
    }

    @PutMapping("/skills/{skillId}")
    public ApiResponse<AiModels.SkillView> updateSkill(
            @PathVariable UUID skillId,
            @Valid @RequestBody AiModels.SkillRequest request
    ) {
        return ApiResponse.ok(skillService.updateSkill(skillId, request));
    }

    @DeleteMapping("/skills/{skillId}")
    public ApiResponse<Void> deleteSkill(@PathVariable UUID skillId) {
        skillService.deleteSkill(skillId);
        return ApiResponse.ok(null);
    }

    // ---------- 监控看板 ----------

    @GetMapping("/monitor")
    public ApiResponse<AiModels.AiMonitorView> monitor() {
        return ApiResponse.ok(agentService.monitor());
    }
}
