package com.aiagent.platform.conversation;

import com.aiagent.platform.conversation.dto.ChatMessageResponse;
import com.aiagent.platform.conversation.dto.ChatRequest;
import com.aiagent.platform.conversation.dto.ChatResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public, unauthenticated endpoint for anonymous website visitors -- see {@code
 * SecurityConfig}, which permits exactly this one path/method and nothing else under
 * {@code /api/public/**}. {@code agentId} here is the agent's existing UUID, which already
 * doubles as a safe public identifier (see the V8 migration comment for the reasoning).
 */
@RestController
@RequestMapping("/api/public/agents/{agentId}/chat")
public class ChatController {

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    @PostMapping
    public ResponseEntity<ChatResponse> chat(@PathVariable UUID agentId, @Valid @RequestBody ChatRequest request) {
        ChatService.ChatResult result = chatService.sendMessage(agentId, request.conversationId(), request.message());
        ConversationMessage assistantMessage = result.assistantMessage();
        ChatMessageResponse messageResponse = new ChatMessageResponse(
                assistantMessage.getId(),
                assistantMessage.getRole().name(),
                assistantMessage.getContent(),
                assistantMessage.getCreatedAt());
        return ResponseEntity.ok(new ChatResponse(result.conversationId(), messageResponse));
    }
}
