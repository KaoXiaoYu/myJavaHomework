package cn.openlims.platform.ai.controller;

import cn.openlims.platform.ai.api.AiModels;
import cn.openlims.platform.ai.model.AiEnums.BusinessContextType;
import cn.openlims.platform.ai.service.AiAgentService;
import cn.openlims.platform.ai.service.AiKnowledgeService;
import cn.openlims.platform.ai.service.AiSkillService;
import cn.openlims.platform.common.api.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/ai")
public class AiChatController {

    private final AiAgentService agentService;
    private final AiKnowledgeService knowledgeService;
    private final AiSkillService skillService;

    public AiChatController(
            AiAgentService agentService,
            AiKnowledgeService knowledgeService,
            AiSkillService skillService
    ) {
        this.agentService = agentService;
        this.knowledgeService = knowledgeService;
        this.skillService = skillService;
    }

    @GetMapping("/models")
    public ApiResponse<List<AiModels.ModelConfigView>> models() {
        return ApiResponse.ok(agentService.listModels());
    }

    @GetMapping("/skills")
    public ApiResponse<List<AiModels.SkillView>> skills() {
        return ApiResponse.ok(skillService.listSkills());
    }

    @GetMapping("/knowledge-bases")
    public ApiResponse<List<AiModels.KnowledgeBaseView>> knowledgeBases() {
        return ApiResponse.ok(knowledgeService.listKnowledgeBases());
    }

    @PostMapping("/knowledge-bases/search")
    public ApiResponse<List<AiModels.RetrievedChunk>> searchKb(@Valid @RequestBody AiModels.KbSearchRequest request) {
        return ApiResponse.ok(knowledgeService.search(request));
    }

    @GetMapping("/sessions")
    public ApiResponse<List<AiModels.ChatSessionView>> sessions(Authentication authentication) {
        return ApiResponse.ok(agentService.listMySessions(authentication));
    }

    @PostMapping("/sessions/bind")
    public ApiResponse<AiModels.ChatSessionView> bindSession(
            Authentication authentication,
            @RequestParam(defaultValue = "GENERAL") BusinessContextType businessType,
            @RequestParam(required = false) String businessId,
            @RequestParam(required = false) String businessLabel
    ) {
        return ApiResponse.ok(agentService.getOrCreateBoundSession(authentication, businessType, businessId, businessLabel));
    }

    @GetMapping("/sessions/{sessionId}/messages")
    public ApiResponse<List<AiModels.ChatMessageView>> messages(
            Authentication authentication,
            @PathVariable UUID sessionId
    ) {
        return ApiResponse.ok(agentService.listSessionMessages(authentication, sessionId));
    }

    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamChat(
            Authentication authentication,
            @Valid @RequestBody AiModels.ChatStreamRequest request
    ) {
        return agentService.streamChat(authentication, request);
    }
}
