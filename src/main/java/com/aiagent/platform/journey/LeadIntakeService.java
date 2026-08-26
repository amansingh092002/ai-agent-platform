package com.aiagent.platform.journey;

import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.conversation.Conversation;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.conversation.ConversationRepository;
import com.aiagent.platform.conversation.ConversationStatus;
import com.aiagent.platform.lead.LeadCaptureOutcome;
import com.aiagent.platform.lead.LeadService;
import com.aiagent.platform.organization.OrganizationMember;
import com.aiagent.platform.organization.OrganizationMembershipService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The generic external lead intake mechanism (sections 18/19) -- a per-organization bearer
 * credential, never a caller-asserted organization/agent id. Deliberately the smallest secure
 * mechanism that fits this codebase's existing patterns rather than a new one: a high-entropy
 * (256-bit) random secret, stored ONLY as its SHA-256 digest.
 *
 * <p><strong>Why a plain SHA-256 digest, not a salted/slow password hash (BCrypt):</strong> a
 * password needs a slow, salted hash because humans choose low-entropy secrets an attacker can
 * feasibly brute-force or rainbow-table -- a 256-bit random API key has no such weakness, so a
 * fast, unsalted digest is both safe and (critically) INDEXABLE for O(1) exact-match lookup,
 * which a per-key bcrypt salt would make impossible without iterating every credential in the
 * table on every request (see the phase's own explicit security requirement: the caller never
 * states which organization it is, so the digest itself IS the lookup key -- see {@link
 * LeadIntakeCredentialRepository#findByHashedApiKey}).
 *
 * <p><strong>External lead intake never trusts any caller-supplied tenant identity</strong> -- the
 * organization and default agent come ENTIRELY from the {@link LeadIntakeCredential} row the
 * presented key hashes to; nothing in the request body can influence which organization a lead is
 * attributed to (section 19).
 */
@Service
public class LeadIntakeService {

    private static final String PERMISSION_JOURNEY_MANAGE = "JOURNEY_MANAGE";
    private static final String HASH_ALGORITHM = "SHA-256";

    private final LeadIntakeCredentialRepository credentialRepository;
    private final OrganizationMembershipService organizationMembershipService;
    private final AgentRepository agentRepository;
    private final ConversationRepository conversationRepository;
    private final LeadService leadService;
    private final SecureRandom secureRandom = new SecureRandom();
    private final TransactionTemplate transactionTemplate;

    public LeadIntakeService(
            LeadIntakeCredentialRepository credentialRepository,
            OrganizationMembershipService organizationMembershipService,
            AgentRepository agentRepository,
            ConversationRepository conversationRepository,
            LeadService leadService,
            PlatformTransactionManager transactionManager) {
        this.credentialRepository = credentialRepository;
        this.organizationMembershipService = organizationMembershipService;
        this.agentRepository = agentRepository;
        this.conversationRepository = conversationRepository;
        this.leadService = leadService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /** Returns the PLAINTEXT key exactly once -- it is never stored and can never be retrieved again; calling this again for an already-enabled organization rotates the key, immediately invalidating the previous one. */
    public String enable(UUID organizationId, Long callerId, UUID defaultAgentId) {
        requireManage(organizationId, callerId);
        if (agentRepository.findByIdAndOrganizationId(defaultAgentId, organizationId).isEmpty()) {
            throw new InvalidLeadIntakeAgentAssignmentException();
        }
        String plaintext = generateKey();
        String hashed = sha256Hex(plaintext);
        transactionTemplate.executeWithoutResult(status -> {
            LeadIntakeCredential credential = credentialRepository.findByOrganizationId(organizationId).orElseGet(LeadIntakeCredential::new);
            credential.setOrganizationId(organizationId);
            credential.setDefaultAgentId(defaultAgentId);
            credential.setHashedApiKey(hashed);
            credential.setStatus(LeadIntakeCredentialStatus.ENABLED);
            credentialRepository.save(credential);
        });
        return plaintext;
    }

    public void disable(UUID organizationId, Long callerId) {
        requireManage(organizationId, callerId);
        transactionTemplate.executeWithoutResult(status -> credentialRepository.findByOrganizationId(organizationId)
                .ifPresent(credential -> {
                    credential.setStatus(LeadIntakeCredentialStatus.DISABLED);
                    credentialRepository.save(credential);
                }));
    }

    public Optional<LeadIntakeCredential> getStatus(UUID organizationId, Long callerId) {
        organizationMembershipService.getActiveMembership(organizationId, callerId);
        return credentialRepository.findByOrganizationId(organizationId);
    }

    /**
     * The public endpoint's sole entry point -- {@code apiKey} is the ONLY thing this method
     * trusts to determine the organization. A synthetic, immediately-closed {@link Conversation}
     * is created purely to satisfy {@code Lead}'s existing (non-nullable) {@code conversationId}
     * foreign key -- see the phase's own "do not create a new Lead/CRM model" requirement, which
     * this satisfies by reusing {@link LeadService#captureLead} verbatim rather than inventing a
     * parallel intake-specific lead table.
     */
    public UUID intake(String apiKey, String source, String name, String phone, String email, String externalId) {
        LeadIntakeCredential credential = credentialRepository.findByHashedApiKey(sha256Hex(apiKey))
                .filter(c -> c.getStatus() == LeadIntakeCredentialStatus.ENABLED)
                .orElseThrow(InvalidLeadIntakeCredentialException::new);

        UUID organizationId = credential.getOrganizationId();
        UUID agentId = credential.getDefaultAgentId();
        String effectiveSource = externalId != null && !externalId.isBlank()
                ? (source == null || source.isBlank() ? "external-lead-intake" : source) + " (external:" + externalId + ")"
                : (source == null || source.isBlank() ? "external-lead-intake" : source);

        UUID conversationId = transactionTemplate.execute(status -> {
            Conversation conversation = new Conversation();
            conversation.setOrganizationId(organizationId);
            conversation.setAgentId(agentId);
            conversation.setVisitorId("external-lead:" + UUID.randomUUID());
            conversation.setChannel(ConversationChannel.WEB);
            conversation.setStatus(ConversationStatus.CLOSED);
            return conversationRepository.save(conversation).getId();
        });

        LeadCaptureOutcome outcome = leadService.captureLead(organizationId, agentId, conversationId, name, email, phone, null, null, effectiveSource);
        return outcome.lead().getId();
    }

    private void requireManage(UUID organizationId, Long callerId) {
        OrganizationMember membership = organizationMembershipService.getActiveMembership(organizationId, callerId);
        organizationMembershipService.requirePermission(membership, PERMISSION_JOURNEY_MANAGE);
    }

    private String generateKey() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance(HASH_ALGORITHM);
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
