package com.aiagent.platform.lead;

import com.aiagent.platform.analytics.OutcomeEventService;
import com.aiagent.platform.analytics.OutcomeSourceType;
import com.aiagent.platform.analytics.OutcomeStatus;
import com.aiagent.platform.analytics.OutcomeType;
import com.aiagent.platform.conversation.Conversation;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.conversation.ConversationRepository;
import com.aiagent.platform.crm.CrmSyncService;
import com.aiagent.platform.customer360.CustomerChannelIdentity;
import com.aiagent.platform.customer360.CustomerIdentityService;
import com.aiagent.platform.journey.JourneyTriggerService;
import com.aiagent.platform.journey.JourneyTriggerType;
import com.aiagent.platform.memory.MemorySubjectRef;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Owns lead validation, tenant scoping, duplicate handling, and (new in this phase) triggering
 * CRM synchronization. {@link #captureLead} is the only write path and is always called with an
 * organization/agent/conversation id that has already been resolved from a trusted source
 * ({@code ToolExecutionContext} via {@code LeadCaptureTool}); this class does not re-derive or
 * trust any tenant identity from its own parameters beyond using them verbatim to scope the
 * write -- see {@code LeadCaptureTool}'s Javadoc for why that trust boundary lives one layer up.
 *
 * <p><strong>Duplicate handling:</strong> a lead is looked up first by (organizationId, email)
 * then by (organizationId, phone) -- whichever contact method was supplied -- and, if found,
 * updated in place rather than duplicated (a returning visitor re-stating their details is not a
 * second lead). {@code uq_leads_org_email}/{@code uq_leads_org_phone} (partial unique indexes,
 * see the migration) are the real, race-free guard behind this check-then-act lookup; the rare
 * concurrent-insert race is handled by retrying as an update rather than failing the request.
 *
 * <p><strong>CRM synchronization:</strong> deliberately NOT inside the same database transaction
 * as the local lead write -- {@link #captureLead} uses an injected {@link TransactionTemplate}
 * (matching {@code ChatService}/{@code LlmUsageGuard}'s established pattern) for exactly the
 * local persistence, then calls {@link CrmSyncService#syncLeadIfConnected} afterward, with no
 * transaction held open across that (potentially slow, network-bound) call. {@code
 * CrmSyncService} never throws, so a CRM failure can never affect the local lead this method
 * already durably committed and is about to return -- see that class's Javadoc for the full
 * "never lose the local lead" reasoning.
 */
@Service
public class LeadService {

    private static final Logger log = LoggerFactory.getLogger(LeadService.class);

    /** Deliberately simple: good enough to catch obviously malformed input without pretending to be a full RFC 5322 validator. */
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final Pattern PHONE_PATTERN = Pattern.compile("^[+0-9()\\-\\s]{7,50}$");

    private static final String PERMISSION_AGENT_MANAGE = "AGENT_MANAGE";

    private final LeadRepository leadRepository;
    private final OrganizationMembershipService organizationMembershipService;
    private final CrmSyncService crmSyncService;
    private final OutcomeEventService outcomeEventService;
    private final ConversationRepository conversationRepository;
    private final CustomerIdentityService customerIdentityService;
    private final JourneyTriggerService journeyTriggerService;
    private final TransactionTemplate transactionTemplate;

    public LeadService(
            LeadRepository leadRepository,
            OrganizationMembershipService organizationMembershipService,
            CrmSyncService crmSyncService,
            OutcomeEventService outcomeEventService,
            ConversationRepository conversationRepository,
            CustomerIdentityService customerIdentityService,
            JourneyTriggerService journeyTriggerService,
            PlatformTransactionManager transactionManager) {
        this.leadRepository = leadRepository;
        this.organizationMembershipService = organizationMembershipService;
        this.crmSyncService = crmSyncService;
        this.outcomeEventService = outcomeEventService;
        this.conversationRepository = conversationRepository;
        this.customerIdentityService = customerIdentityService;
        this.journeyTriggerService = journeyTriggerService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public LeadCaptureOutcome captureLead(
            UUID organizationId,
            UUID agentId,
            UUID conversationId,
            String name,
            String email,
            String phone,
            String company,
            String requirement,
            String source) {
        LeadCaptureOutcome outcome = transactionTemplate.execute(status -> persistLead(
                organizationId, agentId, conversationId, name, email, phone, company, requirement, source));
        if (outcome.isNewLead()) {
            outcomeEventService.record(
                    organizationId, agentId, conversationId, OutcomeType.LEAD_CREATED, OutcomeStatus.SUCCESS,
                    OutcomeSourceType.LEAD, outcome.lead().getId(), null);
            linkCustomerAndTriggerJourneys(organizationId, agentId, conversationId, outcome.lead());
        }
        crmSyncService.syncLeadIfConnected(outcome.lead());
        return outcome;
    }

    /**
     * Phase Q: resolves (or creates) the Customer 360 identity this lead belongs to from the
     * TRUSTED conversation channel/visitor id -- never from the lead's own free-text fields --
     * then starts any enabled {@code LEAD_CREATED} journey. Wrapped so a failure here can never
     * fail lead capture itself, matching {@code OutcomeEventService#record}'s identical
     * "never lose the real domain write" contract; deliberately outside the {@link
     * #transactionTemplate} block above, since {@code JourneyTriggerService} performs its own
     * independent, short transactions (see that class's Javadoc).
     */
    private void linkCustomerAndTriggerJourneys(UUID organizationId, UUID agentId, UUID conversationId, Lead lead) {
        try {
            Optional<Conversation> conversation = conversationRepository.findById(conversationId);
            if (conversation.isEmpty()) {
                return;
            }
            ConversationChannel channel = conversation.get().getChannel();
            MemorySubjectRef subject = MemorySubjectRef.fromVisitorId(conversation.get().getVisitorId());
            boolean verified = channel == ConversationChannel.WHATSAPP || channel == ConversationChannel.VOICE;
            CustomerChannelIdentity identity =
                    customerIdentityService.resolveOrCreateChannelIdentity(organizationId, channel, subject.subjectId(), verified);
            UUID customerId = identity.getCustomerId();

            if (lead.getPhone() != null && !lead.getPhone().isBlank() && channel != ConversationChannel.WHATSAPP && channel != ConversationChannel.VOICE) {
                customerIdentityService.attachAdditionalIdentity(organizationId, customerId, ConversationChannel.VOICE, lead.getPhone(), false);
            }

            transactionTemplate.executeWithoutResult(status -> {
                Lead managed = leadRepository.findById(lead.getId()).orElse(null);
                if (managed != null) {
                    managed.setCustomerId(customerId);
                    leadRepository.save(managed);
                }
            });

            journeyTriggerService.onTrustedEvent(organizationId, agentId, JourneyTriggerType.LEAD_CREATED, customerId, lead.getId(), channel);
        } catch (RuntimeException ex) {
            log.warn("Failed to link customer identity / trigger journeys for lead leadId={}", lead.getId(), ex);
        }
    }

    /**
     * The one place a {@link Lead#getStatus()} can change after capture -- deliberately NOT a
     * full CRM pipeline (no required-fields validation, no assignment, no stage-order
     * enforcement): a dashboard user may move a lead to any {@link LeadStatus} directly. Reuses
     * {@code AGENT_MANAGE} rather than introducing a new permission (see the phase's own "avoid
     * configuration explosion" guidance, already applied identically by {@code
     * AgentModelRoutingService}). Only the transition TO {@link LeadStatus#QUALIFIED} emits an
     * {@link OutcomeType#LEAD_QUALIFIED} outcome -- the ONLY status value this phase's evidence-
     * based outcome catalog has a dedicated type for (see {@code OutcomeType}'s Javadoc);
     * transitioning to CONTACTED/CONVERTED/LOST changes the lead's own record but intentionally
     * emits no outcome event.
     */
    public Lead updateStatus(UUID organizationId, UUID leadId, Long userId, LeadStatus newStatus) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, userId);
        organizationMembershipService.requirePermission(membership, PERMISSION_AGENT_MANAGE);
        Lead saved = transactionTemplate.execute(status -> {
            Lead lead = leadRepository.findByIdAndOrganizationId(leadId, organizationId).orElseThrow(LeadNotFoundException::new);
            LeadStatus previousStatus = lead.getStatus();
            lead.setStatus(newStatus);
            Lead updated = leadRepository.save(lead);
            if (previousStatus != LeadStatus.QUALIFIED && newStatus == LeadStatus.QUALIFIED) {
                outcomeEventService.record(
                        organizationId, updated.getAgentId(), updated.getConversationId(), OutcomeType.LEAD_QUALIFIED, OutcomeStatus.SUCCESS,
                        OutcomeSourceType.LEAD, updated.getId(), null);
            }
            return updated;
        });
        if (saved.getStatus() == LeadStatus.QUALIFIED && saved.getCustomerId() != null) {
            conversationRepository.findById(saved.getConversationId())
                    .ifPresent(conversation -> journeyTriggerService.onTrustedEvent(
                            organizationId, saved.getAgentId(), JourneyTriggerType.LEAD_QUALIFIED,
                            saved.getCustomerId(), saved.getId(), conversation.getChannel()));
        }
        return saved;
    }

    private LeadCaptureOutcome persistLead(
            UUID organizationId,
            UUID agentId,
            UUID conversationId,
            String name,
            String email,
            String phone,
            String company,
            String requirement,
            String source) {
        if (name == null || name.isBlank()) {
            throw new LeadValidationException("A lead requires a name");
        }
        String normalizedEmail = normalizeBlank(email);
        String normalizedPhone = normalizeBlank(phone);
        if (normalizedEmail == null && normalizedPhone == null) {
            throw new LeadValidationException("A lead requires an email or a phone number");
        }
        if (normalizedEmail != null && !EMAIL_PATTERN.matcher(normalizedEmail).matches()) {
            throw new LeadValidationException("The provided email address is not valid");
        }
        if (normalizedPhone != null && !PHONE_PATTERN.matcher(normalizedPhone).matches()) {
            throw new LeadValidationException("The provided phone number is not valid");
        }

        Optional<Lead> existing = normalizedEmail != null
                ? leadRepository.findByOrganizationIdAndEmailIgnoreCase(organizationId, normalizedEmail)
                : Optional.empty();
        if (existing.isEmpty() && normalizedPhone != null) {
            existing = leadRepository.findByOrganizationIdAndPhone(organizationId, normalizedPhone);
        }

        boolean isNewLead = existing.isEmpty();
        Lead lead = existing.orElseGet(Lead::new);
        if (isNewLead) {
            lead.setOrganizationId(organizationId);
            lead.setAgentId(agentId);
            lead.setConversationId(conversationId);
            lead.setStatus(LeadStatus.NEW);
        }
        lead.setName(name.trim());
        if (normalizedEmail != null) {
            lead.setEmail(normalizedEmail);
        }
        if (normalizedPhone != null) {
            lead.setPhone(normalizedPhone);
        }
        if (company != null && !company.isBlank()) {
            lead.setCompany(company.trim());
        }
        if (requirement != null && !requirement.isBlank()) {
            lead.setRequirement(requirement.trim());
        }
        if (source != null && !source.isBlank()) {
            lead.setSource(source.trim());
        }

        try {
            return new LeadCaptureOutcome(leadRepository.save(lead), isNewLead);
        } catch (DataIntegrityViolationException ex) {
            // A concurrent request for the same organization+contact method won the race between
            // our lookup above and this insert -- fetch what it created and update that instead
            // of failing an otherwise perfectly valid lead capture.
            log.info("Lead capture raced a concurrent insert for the same contact method; retrying as an update organizationId={}", organizationId);
            return retryAsUpdate(organizationId, normalizedEmail, normalizedPhone, name, company, requirement, source);
        }
    }

    private LeadCaptureOutcome retryAsUpdate(
            UUID organizationId, String email, String phone, String name, String company, String requirement, String source) {
        Optional<Lead> winner = email != null
                ? leadRepository.findByOrganizationIdAndEmailIgnoreCase(organizationId, email)
                : leadRepository.findByOrganizationIdAndPhone(organizationId, phone);
        Lead lead = winner.orElseThrow(() -> new IllegalStateException("Lead insert conflicted but no row could be found"));
        lead.setName(name.trim());
        if (phone != null) {
            lead.setPhone(phone);
        }
        if (company != null && !company.isBlank()) {
            lead.setCompany(company.trim());
        }
        if (requirement != null && !requirement.isBlank()) {
            lead.setRequirement(requirement.trim());
        }
        if (source != null && !source.isBlank()) {
            lead.setSource(source.trim());
        }
        return new LeadCaptureOutcome(leadRepository.save(lead), false);
    }

    @Transactional(readOnly = true)
    public List<Lead> listLeads(UUID organizationId, UUID agentId, Long userId) {
        organizationMembershipService.getActiveMembership(organizationId, userId);
        return agentId != null
                ? leadRepository.findByOrganizationIdAndAgentIdOrderByCreatedAtDesc(organizationId, agentId)
                : leadRepository.findByOrganizationIdOrderByCreatedAtDesc(organizationId);
    }

    private String normalizeBlank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
