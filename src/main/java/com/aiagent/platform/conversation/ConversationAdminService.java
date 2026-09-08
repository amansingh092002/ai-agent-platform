package com.aiagent.platform.conversation;

import com.aiagent.platform.common.web.PageResponse;
import com.aiagent.platform.conversation.dto.ChatMessageResponse;
import com.aiagent.platform.conversation.dto.ConversationDetailResponse;
import com.aiagent.platform.conversation.dto.ConversationSummaryResponse;
import com.aiagent.platform.organization.OrganizationMembershipService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dashboard-facing, read-only view over the same {@link Conversation}/{@link ConversationMessage}
 * tables {@code ChatService} writes to -- this class never writes conversation data. Every query
 * is organization-scoped at the database level (via {@link ConversationRepository#search}/{@link
 * ConversationRepository#findByIdAndOrganizationId}), so a membership in organization A can never
 * resolve a conversation belonging to organization B; an id that exists but belongs to a
 * different organization is treated as not found, matching the rest of the codebase's
 * existence-hiding convention.
 */
@Service
public class ConversationAdminService {

    private final OrganizationMembershipService organizationMembershipService;
    private final ConversationRepository conversationRepository;
    private final ConversationMessageRepository conversationMessageRepository;

    public ConversationAdminService(
            OrganizationMembershipService organizationMembershipService,
            ConversationRepository conversationRepository,
            ConversationMessageRepository conversationMessageRepository) {
        this.organizationMembershipService = organizationMembershipService;
        this.conversationRepository = conversationRepository;
        this.conversationMessageRepository = conversationMessageRepository;
    }

    @Transactional(readOnly = true)
    public PageResponse<ConversationSummaryResponse> listConversations(
            UUID organizationId,
            Long userId,
            UUID agentId,
            ConversationStatus status,
            LocalDateTime from,
            LocalDateTime to,
            Pageable pageable) {
        organizationMembershipService.getActiveMembership(organizationId, userId);
        Page<Conversation> page = conversationRepository.search(organizationId, agentId, status, from, to, pageable);
        return PageResponse.of(page, this::toSummary);
    }

    @Transactional(readOnly = true)
    public ConversationDetailResponse getConversation(UUID organizationId, UUID conversationId, Long userId) {
        organizationMembershipService.getActiveMembership(organizationId, userId);

        Conversation conversation = conversationRepository.findByIdAndOrganizationId(conversationId, organizationId)
                .orElseThrow(ConversationNotFoundException::new);

        List<ChatMessageResponse> messages = conversationMessageRepository
                .findByConversationIdOrderBySequenceNumberAsc(conversationId)
                .stream()
                .map(this::toMessageResponse)
                .toList();

        return new ConversationDetailResponse(
                conversation.getId(),
                conversation.getOrganizationId(),
                conversation.getAgentId(),
                conversation.getVisitorId(),
                conversation.getStatus().name(),
                conversation.getCreatedAt(),
                conversation.getUpdatedAt(),
                messages,
                conversation.getChannel().name(),
                conversation.getCustomerId());
    }

    private ConversationSummaryResponse toSummary(Conversation conversation) {
        return new ConversationSummaryResponse(
                conversation.getId(),
                conversation.getOrganizationId(),
                conversation.getAgentId(),
                conversation.getVisitorId(),
                conversation.getStatus().name(),
                conversation.getCreatedAt(),
                conversation.getUpdatedAt(),
                conversation.getChannel().name(),
                conversation.getCustomerId());
    }

    private ChatMessageResponse toMessageResponse(ConversationMessage message) {
        return new ChatMessageResponse(message.getId(), message.getRole().name(), message.getContent(), message.getCreatedAt());
    }
}
