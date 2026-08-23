package com.aiagent.platform.conversation;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ConversationMessageRepository extends JpaRepository<ConversationMessage, UUID> {

    /** All messages in a conversation, deterministically ordered (oldest first). */
    List<ConversationMessage> findByConversationIdOrderBySequenceNumberAsc(UUID conversationId);

    /** The most recent {@code pageable}-limited messages, newest first -- callers wanting chronological order must reverse the result. Used to bound conversation history sent to the LLM provider. */
    List<ConversationMessage> findByConversationIdOrderBySequenceNumberDesc(UUID conversationId, Pageable pageable);

    /**
     * Total message count across every conversation belonging to one agent, for agent-level
     * stats. A single DB-side aggregation (join + count) -- never loads individual messages or
     * iterates per-conversation.
     */
    @Query("select count(m) from ConversationMessage m join Conversation c on c.id = m.conversationId "
            + "where c.agentId = :agentId")
    long countByAgentId(@Param("agentId") UUID agentId);
}
