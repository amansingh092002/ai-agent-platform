package com.aiagent.platform.knowledge;

import com.aiagent.platform.billing.PlanLimitService;
import com.aiagent.platform.knowledge.dto.CreateKnowledgeBaseRequest;
import com.aiagent.platform.knowledge.dto.KnowledgeBaseResponse;
import com.aiagent.platform.knowledge.dto.UpdateKnowledgeBaseRequest;
import com.aiagent.platform.knowledge.storage.DocumentStorage;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Admin (organization-scoped) knowledge base management -- same authorization sequence as {@link
 * com.aiagent.platform.agent.AgentService}: resolve the caller's active membership, check {@code
 * KNOWLEDGE_MANAGE} (write operations only), verify the organization isn't archived (write
 * operations only), then resolve the knowledge base scoped to that organization. All
 * authorization decisions are delegated to {@link OrganizationMembershipService}; no {@code
 * @PreAuthorize}/{@code hasRole}/{@code hasAuthority} anywhere.
 */
@Service
public class KnowledgeBaseService {

    private static final String PERMISSION_KNOWLEDGE_MANAGE = "KNOWLEDGE_MANAGE";

    private final OrganizationMembershipService organizationMembershipService;
    private final KnowledgeBaseRepository knowledgeBaseRepository;
    private final KnowledgeDocumentRepository knowledgeDocumentRepository;
    private final DocumentStorage documentStorage;
    private final PlanLimitService planLimitService;

    public KnowledgeBaseService(
            OrganizationMembershipService organizationMembershipService,
            KnowledgeBaseRepository knowledgeBaseRepository,
            KnowledgeDocumentRepository knowledgeDocumentRepository,
            DocumentStorage documentStorage,
            PlanLimitService planLimitService) {
        this.organizationMembershipService = organizationMembershipService;
        this.knowledgeBaseRepository = knowledgeBaseRepository;
        this.knowledgeDocumentRepository = knowledgeDocumentRepository;
        this.documentStorage = documentStorage;
        this.planLimitService = planLimitService;
    }

    @Transactional
    public KnowledgeBaseResponse createKnowledgeBase(UUID organizationId, Long userId, CreateKnowledgeBaseRequest request) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_KNOWLEDGE_MANAGE);
        organizationMembershipService.requireActiveOrganization(membership.getOrganization());
        planLimitService.requireKnowledgeBaseCreationAllowed(organizationId);

        KnowledgeBase knowledgeBase = new KnowledgeBase();
        knowledgeBase.setOrganizationId(organizationId);
        knowledgeBase.setName(request.name());
        knowledgeBase.setDescription(request.description());
        return toResponse(knowledgeBaseRepository.save(knowledgeBase));
    }

    @Transactional(readOnly = true)
    public List<KnowledgeBaseResponse> listKnowledgeBases(UUID organizationId, Long userId) {
        organizationMembershipService.getActiveMembership(organizationId, userId);
        return knowledgeBaseRepository.findByOrganizationId(organizationId).stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public KnowledgeBaseResponse getKnowledgeBase(UUID organizationId, UUID knowledgeBaseId, Long userId) {
        organizationMembershipService.getActiveMembership(organizationId, userId);
        return toResponse(requireKnowledgeBase(organizationId, knowledgeBaseId));
    }

    @Transactional
    public KnowledgeBaseResponse updateKnowledgeBase(
            UUID organizationId, UUID knowledgeBaseId, Long userId, UpdateKnowledgeBaseRequest request) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_KNOWLEDGE_MANAGE);
        organizationMembershipService.requireActiveOrganization(membership.getOrganization());

        KnowledgeBase knowledgeBase = requireKnowledgeBase(organizationId, knowledgeBaseId);
        knowledgeBase.setName(request.name());
        knowledgeBase.setDescription(request.description());
        return toResponse(knowledgeBaseRepository.save(knowledgeBase));
    }

    /**
     * Hard-deletes the knowledge base (and, via {@code ON DELETE CASCADE}, every document/chunk
     * row it owns -- see the V14 migration) -- unlike {@code Agent}, a knowledge base has no
     * soft-archive state to preserve, since nothing else references it the way conversations
     * reference an agent. Stored files are removed first, inside the same transaction: unlike
     * embedding calls or large-file reads, a local filesystem delete is fast enough that this
     * codebase's "no slow I/O inside a DB transaction" convention (see {@code LlmUsageGuard})
     * does not apply here. If the transaction later rolls back, the deleted file is a harmless,
     * silently orphaned artifact -- strictly preferable to the reverse ordering, which could
     * delete files for documents that remain referenced in the database.
     */
    @Transactional
    public void deleteKnowledgeBase(UUID organizationId, UUID knowledgeBaseId, Long userId) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_KNOWLEDGE_MANAGE);
        organizationMembershipService.requireActiveOrganization(membership.getOrganization());

        KnowledgeBase knowledgeBase = requireKnowledgeBase(organizationId, knowledgeBaseId);
        List<KnowledgeDocument> documents = knowledgeDocumentRepository.findByKnowledgeBaseIdOrderByCreatedAtDesc(knowledgeBaseId);
        documents.forEach(document -> documentStorage.delete(document.getStorageKey()));
        knowledgeBaseRepository.delete(knowledgeBase);
    }

    private KnowledgeBase requireKnowledgeBase(UUID organizationId, UUID knowledgeBaseId) {
        return knowledgeBaseRepository.findByIdAndOrganizationId(knowledgeBaseId, organizationId)
                .orElseThrow(KnowledgeBaseNotFoundException::new);
    }

    private KnowledgeBaseResponse toResponse(KnowledgeBase knowledgeBase) {
        return new KnowledgeBaseResponse(
                knowledgeBase.getId(),
                knowledgeBase.getOrganizationId(),
                knowledgeBase.getName(),
                knowledgeBase.getDescription(),
                knowledgeBase.getCreatedAt(),
                knowledgeBase.getUpdatedAt());
    }
}
