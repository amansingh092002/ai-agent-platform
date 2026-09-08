package com.aiagent.platform.conversation;

import com.aiagent.platform.auth.AuthenticatedUser;
import com.aiagent.platform.conversation.dto.ChatRequest;
import com.aiagent.platform.conversation.dto.ChatResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Authenticated "test this agent" endpoint for the AI Employee Builder (Phase R3) -- see {@link
 * AgentTestChatService}'s Javadoc for why this exists alongside the public {@link ChatController}
 * rather than reusing it. Requires {@code AGENT_MANAGE} in the path's organization, same as
 * creating/editing an agent.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/agents/{agentId}/test-chat")
public class AgentTestChatController {

    private final AgentTestChatService agentTestChatService;

    public AgentTestChatController(AgentTestChatService agentTestChatService) {
        this.agentTestChatService = agentTestChatService;
    }

    @PostMapping
    public ResponseEntity<ChatResponse> testChat(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID organizationId,
            @PathVariable UUID agentId,
            @Valid @RequestBody ChatRequest request) {
        ChatService.ChatResult result = agentTestChatService.sendTestMessage(
                organizationId, agentId, principal.getNumericId(), request.conversationId(), request.message());
        return ResponseEntity.ok(ChatResponseMapper.toResponse(result));
    }
}
