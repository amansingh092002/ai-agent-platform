package com.aiagent.platform.billing;

import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.knowledge.KnowledgeBaseRepository;
import com.aiagent.platform.knowledge.KnowledgeDocumentRepository;
import com.aiagent.platform.organization.MembershipStatus;
import com.aiagent.platform.organization.OrganizationMemberRepository;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The single, centralized answer to "does this organization's current plan allow this action" --
 * every check a controller/service needs lives here, never scattered as {@code if (plan == PRO)}
 * through application code (see the phase's own explicit requirement).
 *
 * <p><strong>Plan limitation is not authorization.</strong> Every call site here runs strictly
 * AFTER the existing RBAC check ({@code OrganizationMembershipService.requirePermission}) has
 * already passed -- a user may have every permission needed to create an agent, and the
 * organization's plan may still refuse it. Both checks are required; neither substitutes for the
 * other. This class never touches {@code OrganizationMembershipService} itself.
 *
 * <p><strong>An organization with no {@link OrganizationBilling} row yet is NOT enforced against
 * -- every check here is a safe no-op for it, not a FREE-plan default.</strong> This mirrors
 * {@code BillingService#getOrCreateBilling}'s identical "provisioning is lazy" reasoning, applied
 * consistently to enforcement as well as provisioning: an organization only starts being
 * commercially gated once it has actually been onboarded into billing (its first {@code GET
 * .../billing} call, a completed checkout, or a webhook event -- see {@code
 * BillingService}/{@code StripeWebhookService}). This is a deliberate, load-bearing design choice,
 * not an oversight -- the count-based limits here (max agents/knowledge bases/documents/team
 * members) are a monetization boundary, not the "customers must never receive unlimited
 * uncontrolled AI usage" security invariant the phase is ultimately about; that invariant is
 * enforced separately and unconditionally by {@code LlmUsageGuard}, which fails CLOSED (rejects
 * everything) for an organization with no configured {@code OrganizationLlmQuota} row regardless
 * of billing state. Failing this class's checks OPEN for a not-yet-onboarded organization keeps
 * every pre-billing organization -- and, concretely, this codebase's large existing test suite,
 * which creates multiple agents/knowledge bases/members per organization with no billing
 * awareness at all -- working exactly as it did before this phase.
 *
 * <p><strong>Capability wiring (deliberately narrow, not a blanket gate):</strong> {@link
 * BillingCapability#CALENDAR}/{@link BillingCapability#CRM} gate only the EXTERNAL
 * connection (Google Calendar / HubSpot connect) -- internal, database-backed appointment
 * scheduling has no external dependency or marginal cost and remains available on every plan,
 * including FREE. {@link BillingCapability#EMAIL}/{@link BillingCapability#MEMORY} gate enabling
 * a {@code COMMUNICATION}/{@code MEMORY}-category tool on an agent (see {@code
 * AgentToolService}). {@link BillingCapability#WIDGET} gates enabling the embeddable widget (see
 * {@code WidgetService#setEnabled}). There is deliberately no generic "advanced tools" flag --
 * every tool category that is actually plan-gated already has one of the specific capabilities
 * above; a tool with no plan-gated category (knowledge search, lead capture) is available on
 * every plan.
 */
@Service
public class PlanLimitService {

    private final OrganizationBillingRepository billingRepository;
    private final BillingPlansProperties plansProperties;
    private final AgentRepository agentRepository;
    private final KnowledgeBaseRepository knowledgeBaseRepository;
    private final KnowledgeDocumentRepository knowledgeDocumentRepository;
    private final OrganizationMemberRepository organizationMemberRepository;

    public PlanLimitService(
            OrganizationBillingRepository billingRepository,
            BillingPlansProperties plansProperties,
            AgentRepository agentRepository,
            KnowledgeBaseRepository knowledgeBaseRepository,
            KnowledgeDocumentRepository knowledgeDocumentRepository,
            OrganizationMemberRepository organizationMemberRepository) {
        this.billingRepository = billingRepository;
        this.plansProperties = plansProperties;
        this.agentRepository = agentRepository;
        this.knowledgeBaseRepository = knowledgeBaseRepository;
        this.knowledgeDocumentRepository = knowledgeDocumentRepository;
        this.organizationMemberRepository = organizationMemberRepository;
    }

    @Transactional(readOnly = true)
    public void requireAgentCreationAllowed(UUID organizationId) {
        resolveLimits(organizationId).ifPresent(limits -> {
            long current = agentRepository.countByOrganizationId(organizationId);
            if (current >= limits.maxAgents()) {
                throw new PlanLimitExceededException(
                        "Your plan allows up to " + limits.maxAgents() + " agent(s). Upgrade your plan to create another.");
            }
        });
    }

    @Transactional(readOnly = true)
    public void requireKnowledgeBaseCreationAllowed(UUID organizationId) {
        resolveLimits(organizationId).ifPresent(limits -> {
            long current = knowledgeBaseRepository.countByOrganizationId(organizationId);
            if (current >= limits.maxKnowledgeBases()) {
                throw new PlanLimitExceededException(
                        "Your plan allows up to " + limits.maxKnowledgeBases() + " knowledge base(s). Upgrade your plan to create another.");
            }
        });
    }

    @Transactional(readOnly = true)
    public void requireDocumentUploadAllowed(UUID organizationId) {
        resolveLimits(organizationId).ifPresent(limits -> {
            long current = knowledgeDocumentRepository.countByOrganizationId(organizationId);
            if (current >= limits.maxDocuments()) {
                throw new PlanLimitExceededException(
                        "Your plan allows up to " + limits.maxDocuments() + " document(s). Upgrade your plan to upload another.");
            }
        });
    }

    @Transactional(readOnly = true)
    public void requireTeamMemberCreationAllowed(UUID organizationId) {
        resolveLimits(organizationId).ifPresent(limits -> {
            long current = organizationMemberRepository.countByOrganizationIdAndStatus(organizationId, MembershipStatus.ACTIVE);
            if (current >= limits.maxTeamMembers()) {
                throw new PlanLimitExceededException(
                        "Your plan allows up to " + limits.maxTeamMembers() + " team member(s). Upgrade your plan to add another.");
            }
        });
    }

    @Transactional(readOnly = true)
    public void requireCapability(UUID organizationId, BillingCapability capability) {
        resolveLimits(organizationId).ifPresent(limits -> {
            if (!limits.isCapabilityEnabled(capability)) {
                throw new PlanLimitExceededException(
                        "Your plan does not include " + capabilityLabel(capability) + ". Upgrade your plan to use it.");
            }
        });
    }

    /**
     * The non-throwing twin of {@link #requireCapability} -- for callers that need to make a
     * silent branching decision rather than reject a request, e.g. {@code
     * ChannelEntitlementResolver} deciding whether a channel is even worth considering for a
     * journey step (see the phase's own explicit "queued future action must be revalidated at
     * execution time, never trusted from creation time" requirement, which is exactly why that
     * resolver calls this fresh on every attempt rather than caching the answer). Same "not yet
     * onboarded to billing = not enforced" convention as every other method here: returns {@code
     * true} for an organization with no {@link OrganizationBilling} row yet.
     */
    @Transactional(readOnly = true)
    public boolean isCapabilityEnabled(UUID organizationId, BillingCapability capability) {
        return resolveLimits(organizationId).map(limits -> limits.isCapabilityEnabled(capability)).orElse(true);
    }

    /** Phase N: which {@link com.aiagent.platform.router.ModelTier}s an AUTO-mode agent's owning organization may route to. An organization not yet onboarded to billing is unrestricted (every tier) -- matching this class's own established "not billed yet = not enforced" convention (see the class Javadoc) -- never a FREE-plan-equivalent default. */
    @Transactional(readOnly = true)
    public java.util.Set<com.aiagent.platform.router.ModelTier> allowedModelTiers(UUID organizationId) {
        return resolveLimits(organizationId)
                .map(PlanLimits::allowedModelTiers)
                .orElse(java.util.EnumSet.allOf(com.aiagent.platform.router.ModelTier.class));
    }

    private String capabilityLabel(BillingCapability capability) {
        return switch (capability) {
            case CALENDAR -> "Google Calendar integration";
            case CRM -> "CRM integration";
            case EMAIL -> "the email tool";
            case MEMORY -> "long-term memory";
            case WIDGET -> "the embeddable widget";
            case WHATSAPP -> "the WhatsApp channel";
            case VOICE -> "the Voice channel";
            case INSTAGRAM -> "the Instagram channel";
            case JOURNEY_AUTOMATION -> "customer journey automation";
        };
    }

    /** Empty means "not yet onboarded to billing -- do not enforce" (see the class Javadoc); present means the organization has a real {@link OrganizationBilling} row and its current plan's limits apply. */
    private Optional<PlanLimits> resolveLimits(UUID organizationId) {
        return billingRepository.findByOrganizationId(organizationId).map(billing -> plansProperties.require(billing.getPlan()));
    }
}
