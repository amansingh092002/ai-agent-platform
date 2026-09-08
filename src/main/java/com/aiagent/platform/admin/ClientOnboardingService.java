package com.aiagent.platform.admin;

import com.aiagent.platform.admin.dto.ClientDetailResponse;
import com.aiagent.platform.admin.dto.ClientSummaryResponse;
import com.aiagent.platform.admin.dto.CreateClientRequest;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.auth.PlatformAccessDeniedException;
import com.aiagent.platform.auth.PlatformRole;
import com.aiagent.platform.auth.TokenGenerator;
import com.aiagent.platform.auth.TokenHasher;
import com.aiagent.platform.auth.User;
import com.aiagent.platform.auth.UserRepository;
import com.aiagent.platform.billing.BillingService;
import com.aiagent.platform.instagram.OrganizationInstagramConnectionRepository;
import com.aiagent.platform.instagram.InstagramConnectionStatus;
import com.aiagent.platform.organization.MembershipStatus;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationConflictException;
import com.aiagent.platform.organization.OrganizationMembershipService;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationService;
import com.aiagent.platform.rbac.Role;
import com.aiagent.platform.rbac.RoleRepository;
import com.aiagent.platform.voice.OrganizationVoiceConnectionRepository;
import com.aiagent.platform.voice.VoiceConnectionStatus;
import com.aiagent.platform.whatsapp.OrganizationWhatsAppConnectionRepository;
import com.aiagent.platform.whatsapp.WhatsAppConnectionStatus;
import jakarta.persistence.EntityNotFoundException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Orchestrates ADMIN-driven client onboarding (Phase R1.1): create a business + invite its first
 * user, and that user accepting the invitation to activate their CLIENT account. Every method
 * that only an ADMIN may call re-checks {@code platformRole == ADMIN} itself
 * ({@link #requirePlatformAdmin}) -- this is platform-wide authorization, a genuinely different
 * concept from {@code OrganizationMembershipService}'s organization-scoped permission checks (see
 * {@code PlatformRole}'s Javadoc), so it is deliberately not layered on top of that service.
 */
@Service
public class ClientOnboardingService {

    private static final String DEFAULT_CLIENT_ROLE = "OWNER";
    private static final String ADMIN_ORGANIZATION_ROLE = "ADMIN";

    private final UserRepository userRepository;
    private final OrganizationRepository organizationRepository;
    private final OrganizationService organizationService;
    private final OrganizationMembershipService organizationMembershipService;
    private final RoleRepository roleRepository;
    private final ClientInvitationRepository clientInvitationRepository;
    private final ClientInvitationEmailSender emailSender;
    private final PasswordEncoder passwordEncoder;
    private final AgentRepository agentRepository;
    private final BillingService billingService;
    private final OrganizationWhatsAppConnectionRepository whatsAppConnectionRepository;
    private final OrganizationInstagramConnectionRepository instagramConnectionRepository;
    private final OrganizationVoiceConnectionRepository voiceConnectionRepository;
    private final long invitationExpirationMinutes;

    public ClientOnboardingService(
            UserRepository userRepository,
            OrganizationRepository organizationRepository,
            OrganizationService organizationService,
            OrganizationMembershipService organizationMembershipService,
            RoleRepository roleRepository,
            ClientInvitationRepository clientInvitationRepository,
            ClientInvitationEmailSender emailSender,
            PasswordEncoder passwordEncoder,
            AgentRepository agentRepository,
            BillingService billingService,
            OrganizationWhatsAppConnectionRepository whatsAppConnectionRepository,
            OrganizationInstagramConnectionRepository instagramConnectionRepository,
            OrganizationVoiceConnectionRepository voiceConnectionRepository,
            @Value("${app.client-invitation.expiration-minutes}") long invitationExpirationMinutes) {
        this.userRepository = userRepository;
        this.organizationRepository = organizationRepository;
        this.organizationService = organizationService;
        this.organizationMembershipService = organizationMembershipService;
        this.roleRepository = roleRepository;
        this.clientInvitationRepository = clientInvitationRepository;
        this.emailSender = emailSender;
        this.passwordEncoder = passwordEncoder;
        this.agentRepository = agentRepository;
        this.billingService = billingService;
        this.whatsAppConnectionRepository = whatsAppConnectionRepository;
        this.instagramConnectionRepository = instagramConnectionRepository;
        this.voiceConnectionRepository = voiceConnectionRepository;
        this.invitationExpirationMinutes = invitationExpirationMinutes;
    }

    /**
     * Creates the organization shell and a pending invitation, and sends it. Refuses an email
     * already belonging to a registered user (see this class's own Javadoc reasoning: silently
     * "activating" an existing account via a fresh invitation would let an ADMIN reset a stranger's
     * password by inviting their email -- an already-registered person must be added to an
     * organization through the existing Team "Add member" flow instead, which requires them to
     * already control that email's account).
     *
     * <p>Also adds the creating ADMIN as a real member of the new organization, with the
     * organization's own (org-scoped) ADMIN role -- this is what makes "Open Client" (section 28)
     * work at all: every organization-scoped route/API in this codebase requires an actual {@code
     * OrganizationMember} row via {@code OrganizationMembershipService.getActiveMembership}, and
     * this phase deliberately does not change that foundational, heavily-relied-on method to add
     * a platform-role bypass. A real, auditable membership row is a smaller, safer change that
     * reuses the existing data model exactly (see the README's own "Remaining limitations" for
     * the one gap this leaves: an ADMIN who did not personally create a given client organization
     * needs to be added to it the same way any team member would be).
     */
    @Transactional
    public ClientSummaryResponse createClient(Long actingUserId, CreateClientRequest request) {
        User admin = requirePlatformAdmin(actingUserId);

        if (userRepository.existsByEmail(request.email())) {
            throw new OrganizationConflictException(
                    "An account with this email already exists -- add them to an organization from its Team settings instead");
        }

        Organization organization = organizationService.createOrganizationShell(request.businessName());

        Role clientRole = roleRepository.findByOrganizationIdIsNullAndName(DEFAULT_CLIENT_ROLE)
                .orElseThrow(() -> new IllegalStateException("Default system role " + DEFAULT_CLIENT_ROLE + " is not seeded"));
        Role adminOrgRole = roleRepository.findByOrganizationIdIsNullAndName(ADMIN_ORGANIZATION_ROLE)
                .orElseThrow(() -> new IllegalStateException("Default system role " + ADMIN_ORGANIZATION_ROLE + " is not seeded"));
        organizationMembershipService.addMember(organization.getId(), actingUserId, adminOrgRole.getId(), MembershipStatus.ACTIVE);

        String rawToken = TokenGenerator.generateUrlSafeToken();
        ClientInvitation invitation = new ClientInvitation();
        invitation.setEmail(request.email());
        invitation.setOrganization(organization);
        invitation.setRole(clientRole);
        invitation.setInvitedBy(admin);
        invitation.setTokenHash(TokenHasher.sha256(rawToken));
        invitation.setExpiresAt(LocalDateTime.now().plusMinutes(invitationExpirationMinutes));
        ClientInvitation saved = clientInvitationRepository.save(invitation);

        emailSender.sendClientInvitationEmail(saved, rawToken);

        return toSummary(organization, saved);
    }

    @Transactional(readOnly = true)
    public List<ClientSummaryResponse> listClients(Long actingUserId) {
        requirePlatformAdmin(actingUserId);
        return organizationRepository.findAll().stream()
                .map(org -> toSummary(org, clientInvitationRepository.findTopByOrganizationIdOrderByCreatedAtDesc(org.getId()).orElse(null)))
                .toList();
    }

    @Transactional(readOnly = true)
    public ClientDetailResponse getClientDetail(Long actingUserId, UUID organizationId) {
        requirePlatformAdmin(actingUserId);
        Organization organization = organizationRepository.findById(organizationId)
                .orElseThrow(() -> new EntityNotFoundException("Organization not found: " + organizationId));
        ClientInvitation invitation =
                clientInvitationRepository.findTopByOrganizationIdOrderByCreatedAtDesc(organizationId).orElse(null);

        String plan = billingService.getOrCreateBilling(organizationId).getPlan().name();
        long agentCount = agentRepository.countByOrganizationId(organizationId);
        boolean whatsappConnected = whatsAppConnectionRepository.findByOrganizationId(organizationId)
                .map(c -> c.getStatus() == WhatsAppConnectionStatus.CONNECTED)
                .orElse(false);
        boolean instagramConnected = instagramConnectionRepository.findByOrganizationId(organizationId)
                .map(c -> c.getStatus() == InstagramConnectionStatus.CONNECTED)
                .orElse(false);
        boolean voiceConnected = voiceConnectionRepository.findByOrganizationId(organizationId)
                .map(c -> c.getStatus() == VoiceConnectionStatus.CONNECTED)
                .orElse(false);

        return new ClientDetailResponse(
                organization.getId(),
                organization.getName(),
                organization.getSlug(),
                organization.getStatus().name(),
                invitation != null ? invitation.getEmail() : null,
                invitationStatus(invitation),
                invitation != null ? invitation.getCreatedAt() : null,
                plan,
                agentCount,
                whatsappConnected,
                instagramConnected,
                voiceConnected);
    }

    /** No authentication required (the token IS the authorization) -- always creates platformRole = CLIENT. */
    @Transactional
    public void acceptInvitation(String rawToken, String newPassword) {
        String hash = TokenHasher.sha256(rawToken);
        ClientInvitation invitation = clientInvitationRepository.findByTokenHash(hash)
                .filter(ClientInvitation::isPending)
                .orElseThrow(InvalidInvitationTokenException::new);

        // A race with normal self-service registration (or a second invitation to the same
        // email) between invitation creation and acceptance -- refuse rather than silently
        // reusing/overwriting whatever now exists at that email.
        if (userRepository.existsByEmail(invitation.getEmail())) {
            throw new InvalidInvitationTokenException();
        }

        User user = new User();
        user.setUsername(invitation.getEmail());
        user.setEmail(invitation.getEmail());
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setPlatformRole(PlatformRole.CLIENT);
        // saveAndFlush, not save: numericId is DB-generated (GENERATED ALWAYS AS IDENTITY,
        // insertable = false) and is only populated on the Java entity once Hibernate actually
        // executes the INSERT and reads it back -- addMember below needs the real value
        // immediately, not whenever the persistence context would otherwise have flushed.
        User savedUser = userRepository.saveAndFlush(user);

        organizationMembershipService.addMember(
                invitation.getOrganization().getId(), savedUser.getNumericId(), invitation.getRole().getId(), MembershipStatus.ACTIVE);

        invitation.setConsumedAt(LocalDateTime.now());
        clientInvitationRepository.save(invitation);
    }

    private User requirePlatformAdmin(Long actingUserId) {
        User user = userRepository.findByNumericId(actingUserId)
                .orElseThrow(() -> new EntityNotFoundException("User not found: " + actingUserId));
        if (user.getPlatformRole() != PlatformRole.ADMIN) {
            throw new PlatformAccessDeniedException();
        }
        return user;
    }

    private String invitationStatus(ClientInvitation invitation) {
        if (invitation == null) {
            return "NONE";
        }
        if (invitation.getConsumedAt() != null) {
            return "ACCEPTED";
        }
        if (invitation.getCanceledAt() != null) {
            return "CANCELED";
        }
        if (invitation.getExpiresAt().isBefore(LocalDateTime.now())) {
            return "EXPIRED";
        }
        return "PENDING";
    }

    private ClientSummaryResponse toSummary(Organization organization, ClientInvitation invitation) {
        String plan = billingService.getOrCreateBilling(organization.getId()).getPlan().name();
        long agentCount = agentRepository.countByOrganizationId(organization.getId());
        return new ClientSummaryResponse(
                organization.getId(),
                organization.getName(),
                organization.getStatus().name(),
                invitation != null ? invitation.getEmail() : null,
                invitationStatus(invitation),
                plan,
                agentCount);
    }
}
