package com.aiagent.platform.journey;

import static org.assertj.core.api.Assertions.assertThat;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.billing.BillingPlan;
import com.aiagent.platform.billing.OrganizationBilling;
import com.aiagent.platform.billing.OrganizationBillingRepository;
import com.aiagent.platform.billing.SubscriptionStatus;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.customer360.CustomerChannelIdentity;
import com.aiagent.platform.instagram.InstagramConnectionStatus;
import com.aiagent.platform.instagram.OrganizationInstagramConnection;
import com.aiagent.platform.instagram.OrganizationInstagramConnectionRepository;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import com.aiagent.platform.voice.DoNotCallEntryRepository;
import com.aiagent.platform.voice.OrganizationVoiceConnection;
import com.aiagent.platform.voice.OrganizationVoiceConnectionRepository;
import com.aiagent.platform.voice.VoiceConnectionStatus;
import com.aiagent.platform.whatsapp.OrganizationWhatsAppConnection;
import com.aiagent.platform.whatsapp.OrganizationWhatsAppConnectionRepository;
import com.aiagent.platform.whatsapp.WhatsAppConnectionStatus;
import com.aiagent.platform.whatsapp.WhatsAppProviderType;
import com.aiagent.platform.voice.VoiceProviderType;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

/**
 * The hard requirement of this phase (sections 7/8): every check {@link ChannelEntitlementResolver}
 * performs, tested against REAL Postgres rows -- no mocking of the resolver's own dependencies,
 * since this class's entire value is correctly composing several real repositories/services.
 * {@code app.journey.rate-limit.max-actions-per-channel-per-hour} is overridden low so the rate
 * limit path is testable without needing 50 real rows.
 */
@SpringBootTest(properties = "app.journey.rate-limit.max-actions-per-channel-per-hour=2")
@Transactional
class ChannelEntitlementResolverTest {

    @Autowired
    private ChannelEntitlementResolver resolver;
    @Autowired
    private OrganizationRepository organizationRepository;
    @Autowired
    private AgentRepository agentRepository;
    @Autowired
    private OrganizationBillingRepository billingRepository;
    @Autowired
    private OrganizationWhatsAppConnectionRepository whatsAppConnectionRepository;
    @Autowired
    private OrganizationInstagramConnectionRepository instagramConnectionRepository;
    @Autowired
    private DoNotCallEntryRepository doNotCallEntryRepository;
    @Autowired
    private OrganizationVoiceConnectionRepository voiceConnectionRepository;
    @Autowired
    private JourneyActionAttemptRepository actionAttemptRepository;
    @Autowired
    private JourneyExecutionRepository executionRepository;
    @Autowired
    private CustomerJourneyRepository journeyRepository;

    private UUID createOrganization() {
        Organization organization = new Organization();
        organization.setName("Entitlement Test Org " + UUID.randomUUID());
        organization.setSlug("entitlement-test-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        return organizationRepository.saveAndFlush(organization).getId();
    }

    private UUID createAgent(UUID organizationId) {
        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Entitlement Test Agent " + UUID.randomUUID());
        agent.setSystemPrompt("You are helpful.");
        agent.setModel("claude-sonnet-5");
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setTemperature(0.7);
        agent.setMaxTokens(500);
        agent.setStatus(AgentStatus.ACTIVE);
        return agentRepository.saveAndFlush(agent).getId();
    }

    private void giveBilling(UUID organizationId, BillingPlan plan) {
        OrganizationBilling billing = new OrganizationBilling();
        billing.setOrganizationId(organizationId);
        billing.setPlan(plan);
        billing.setSubscriptionStatus(plan == BillingPlan.FREE ? SubscriptionStatus.NONE : SubscriptionStatus.ACTIVE);
        billingRepository.saveAndFlush(billing);
    }

    private void connectWhatsApp(UUID organizationId, WhatsAppConnectionStatus status) {
        OrganizationWhatsAppConnection connection = new OrganizationWhatsAppConnection();
        connection.setOrganizationId(organizationId);
        connection.setProvider(WhatsAppProviderType.META);
        connection.setPhoneNumberId("PHONE_" + UUID.randomUUID());
        connection.setStatus(status);
        whatsAppConnectionRepository.saveAndFlush(connection);
    }

    private void connectVoice(UUID organizationId, String phoneNumber, VoiceConnectionStatus status) {
        OrganizationVoiceConnection connection = new OrganizationVoiceConnection();
        connection.setOrganizationId(organizationId);
        connection.setProvider(VoiceProviderType.TWILIO);
        connection.setPhoneNumber(phoneNumber);
        connection.setStatus(status);
        voiceConnectionRepository.saveAndFlush(connection);
    }

    private void connectInstagram(UUID organizationId, InstagramConnectionStatus status) {
        OrganizationInstagramConnection connection = new OrganizationInstagramConnection();
        connection.setOrganizationId(organizationId);
        connection.setInstagramBusinessAccountId("biz-" + UUID.randomUUID());
        connection.setStatus(status);
        instagramConnectionRepository.saveAndFlush(connection);
    }

    private CustomerChannelIdentity identity(UUID organizationId, ConversationChannel channel, String externalId, boolean reachable, boolean optedOut) {
        CustomerChannelIdentity identity = new CustomerChannelIdentity();
        identity.setOrganizationId(organizationId);
        identity.setCustomerId(UUID.randomUUID());
        identity.setChannel(channel);
        identity.setExternalIdentity(externalId);
        identity.setReachable(reachable);
        identity.setOptedOut(optedOut);
        return identity;
    }

    @Test
    void anOrganizationWithNoBillingRowIsNotEnforcedAndCanUseAConnectedReachableChannel() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        connectWhatsApp(orgId, WhatsAppConnectionStatus.CONNECTED);
        CustomerChannelIdentity identity = identity(orgId, ConversationChannel.WHATSAPP, "15551234567", true, false);

        ChannelAvailabilityDecision decision = resolver.resolve(orgId, agentId, ConversationChannel.WHATSAPP, identity);

        assertThat(decision.isAvailable()).isTrue();
    }

    @Test
    void aFreePlanOrganizationIsNotSubscribedForWhatsApp() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.FREE);
        connectWhatsApp(orgId, WhatsAppConnectionStatus.CONNECTED);
        CustomerChannelIdentity identity = identity(orgId, ConversationChannel.WHATSAPP, "15551234567", true, false);

        ChannelAvailabilityDecision decision = resolver.resolve(orgId, agentId, ConversationChannel.WHATSAPP, identity);

        assertThat(decision.action()).isEqualTo(ChannelAvailabilityAction.NOT_SUBSCRIBED);
    }

    @Test
    void theExistenceOfAPhoneNumberNeverImpliesVoicePermission() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.FREE);
        // No Voice connection at all -- only a phone-bearing identity exists.
        CustomerChannelIdentity identity = identity(orgId, ConversationChannel.VOICE, "15551234567", true, false);

        ChannelAvailabilityDecision decision = resolver.resolve(orgId, agentId, ConversationChannel.VOICE, identity);

        assertThat(decision.action()).isEqualTo(ChannelAvailabilityAction.NOT_SUBSCRIBED);
    }

    @Test
    void aSubscribedButUnconnectedChannelIsNotConnected() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        // No WhatsApp connection row at all.
        CustomerChannelIdentity identity = identity(orgId, ConversationChannel.WHATSAPP, "15551234567", true, false);

        ChannelAvailabilityDecision decision = resolver.resolve(orgId, agentId, ConversationChannel.WHATSAPP, identity);

        assertThat(decision.action()).isEqualTo(ChannelAvailabilityAction.NOT_CONNECTED);
    }

    @Test
    void aNullIdentityIsNotReachable() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        connectWhatsApp(orgId, WhatsAppConnectionStatus.CONNECTED);

        ChannelAvailabilityDecision decision = resolver.resolve(orgId, agentId, ConversationChannel.WHATSAPP, null);

        assertThat(decision.action()).isEqualTo(ChannelAvailabilityAction.NOT_REACHABLE);
    }

    @Test
    void anUnreachableIdentityIsNotReachable() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        connectWhatsApp(orgId, WhatsAppConnectionStatus.CONNECTED);
        CustomerChannelIdentity identity = identity(orgId, ConversationChannel.WHATSAPP, "15551234567", false, false);

        ChannelAvailabilityDecision decision = resolver.resolve(orgId, agentId, ConversationChannel.WHATSAPP, identity);

        assertThat(decision.action()).isEqualTo(ChannelAvailabilityAction.NOT_REACHABLE);
    }

    @Test
    void anOptedOutIdentityIsRejected() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        connectInstagram(orgId, InstagramConnectionStatus.CONNECTED);
        CustomerChannelIdentity identity = identity(orgId, ConversationChannel.INSTAGRAM, "igsid-1", true, true);

        ChannelAvailabilityDecision decision = resolver.resolve(orgId, agentId, ConversationChannel.INSTAGRAM, identity);

        assertThat(decision.action()).isEqualTo(ChannelAvailabilityAction.OPTED_OUT);
    }

    @Test
    void voiceReusesTheExistingDoNotCallMechanismEvenWhenTheIdentityItselfIsNotFlaggedOptedOut() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        String phone = "15559990000";
        connectVoice(orgId, "15550001111", VoiceConnectionStatus.CONNECTED);
        doNotCallEntryRepository.insertIfAbsent(orgId, phone, "customer requested no calls");
        CustomerChannelIdentity identity = identity(orgId, ConversationChannel.VOICE, phone, true, false);

        ChannelAvailabilityDecision decision = resolver.resolve(orgId, agentId, ConversationChannel.VOICE, identity);

        assertThat(decision.action()).isEqualTo(ChannelAvailabilityAction.OPTED_OUT);
    }

    @Test
    void aFullyEligibleChannelIsAvailable() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        connectInstagram(orgId, InstagramConnectionStatus.CONNECTED);
        CustomerChannelIdentity identity = identity(orgId, ConversationChannel.INSTAGRAM, "igsid-2", true, false);

        ChannelAvailabilityDecision decision = resolver.resolve(orgId, agentId, ConversationChannel.INSTAGRAM, identity);

        assertThat(decision.isAvailable()).isTrue();
    }

    @Test
    void webIsNeverAValidProactiveFollowUpChannel() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        CustomerChannelIdentity identity = identity(orgId, ConversationChannel.WEB, "visitor-token-1", true, false);

        ChannelAvailabilityDecision decision = resolver.resolve(orgId, agentId, ConversationChannel.WEB, identity);

        assertThat(decision.action()).isEqualTo(ChannelAvailabilityAction.NOT_REACHABLE);
    }

    private UUID createExecution(UUID organizationId, UUID agentId) {
        CustomerJourney journey = new CustomerJourney();
        journey.setOrganizationId(organizationId);
        journey.setName("Rate Limit Test Journey " + UUID.randomUUID());
        journey.setTriggerType(JourneyTriggerType.LEAD_CREATED);
        journey.setDefaultAgentId(agentId);
        UUID journeyId = journeyRepository.saveAndFlush(journey).getId();

        JourneyExecution execution = new JourneyExecution();
        execution.setOrganizationId(organizationId);
        execution.setJourneyId(journeyId);
        execution.setJourneyVersion(0L);
        execution.setStepsSnapshot("[]");
        execution.setAgentId(agentId);
        execution.setSourceChannel(ConversationChannel.INSTAGRAM);
        execution.setPrimaryChannel(ConversationChannel.INSTAGRAM);
        execution.setStatus(JourneyExecutionStatus.PENDING);
        execution.setStartedAt(java.time.LocalDateTime.now());
        execution.setExpiresAt(java.time.LocalDateTime.now().plusDays(1));
        return executionRepository.saveAndFlush(execution).getId();
    }

    @Test
    void exceedingTheHourlyPerChannelActionCeilingIsRateLimited() {
        UUID orgId = createOrganization();
        UUID agentId = createAgent(orgId);
        giveBilling(orgId, BillingPlan.BUSINESS);
        connectInstagram(orgId, InstagramConnectionStatus.CONNECTED);
        CustomerChannelIdentity identity = identity(orgId, ConversationChannel.INSTAGRAM, "igsid-3", true, false);
        UUID executionId = createExecution(orgId, agentId);

        for (int i = 0; i < 2; i++) {
            actionAttemptRepository.insertIfAbsent(orgId, executionId, UUID.randomUUID(), 1, "INSTAGRAM", java.time.LocalDateTime.now());
        }
        // insertIfAbsent's placeholder outcome is SKIPPED -- bump the rows to SUCCESS+selectedChannel directly so the count query matches.
        for (com.aiagent.platform.journey.JourneyActionAttempt attempt : actionAttemptRepository.findAll()) {
            if (attempt.getOrganizationId().equals(orgId)) {
                attempt.setSelectedChannel(ConversationChannel.INSTAGRAM);
                attempt.setOutcome(JourneyActionOutcome.SUCCESS);
                actionAttemptRepository.save(attempt);
            }
        }

        ChannelAvailabilityDecision decision = resolver.resolve(orgId, agentId, ConversationChannel.INSTAGRAM, identity);

        assertThat(decision.action()).isEqualTo(ChannelAvailabilityAction.RATE_LIMITED);
    }
}
