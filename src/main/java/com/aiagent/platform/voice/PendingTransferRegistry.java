package com.aiagent.platform.voice;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * A small, in-memory, single-JVM signal from {@code TransferToHumanTool} (which runs on a
 * separate virtual thread inside {@code ToolExecutor} -- see its Javadoc) back to {@code
 * VoiceChatService} (which called {@code ChatService#sendMessage} and is waiting on that same
 * turn to finish) -- {@code AgentRuntime}/{@code ToolExecutor} are never modified to add a
 * "transfer" concept themselves; a tool's only real contract is returning a JSON string result to
 * the model. This registry is deliberately minimal: one entry per conversation, always consumed
 * (removed) the instant {@code VoiceChatService} checks it after a turn, so it can never grow
 * unbounded or leak a stale signal into a later, unrelated turn.
 */
@Component
public class PendingTransferRegistry {

    private final Map<UUID, String> pendingByConversationId = new ConcurrentHashMap<>();

    public void requestTransfer(UUID conversationId, String reason) {
        pendingByConversationId.put(conversationId, reason == null || reason.isBlank() ? "Customer requested a human" : reason);
    }

    public Optional<String> consume(UUID conversationId) {
        return Optional.ofNullable(pendingByConversationId.remove(conversationId));
    }
}
