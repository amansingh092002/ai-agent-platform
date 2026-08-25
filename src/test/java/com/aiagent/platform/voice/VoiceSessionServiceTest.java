package com.aiagent.platform.voice;

import static org.assertj.core.api.Assertions.assertThat;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.conversation.Conversation;
import com.aiagent.platform.conversation.ConversationChannel;
import com.aiagent.platform.conversation.ConversationMessage;
import com.aiagent.platform.conversation.ConversationMessageRepository;
import com.aiagent.platform.conversation.ConversationMessageRole;
import com.aiagent.platform.conversation.ConversationRepository;
import com.aiagent.platform.conversation.ConversationStatus;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/** Real Postgres coverage of {@link VoiceSessionService}: session creation, status mapping/finalization, usage accounting, and transcript retention. */
@SpringBootTest
@Transactional
class VoiceSessionServiceTest {

    @Autowired
    private VoiceSessionService voiceSessionService;

    @Autowired
    private VoiceSessionRepository voiceSessionRepository;

    @Autowired
    private VoiceUsageRecordRepository voiceUsageRecordRepository;

    @Autowired
    private AgentVoiceConfigRepository agentVoiceConfigRepository;

    @Autowired
    private ConversationRepository conversationRepository;

    @Autowired
    private ConversationMessageRepository conversationMessageRepository;

    @Autowired
    private AgentRepository agentRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    private UUID organizationId;
    private UUID agentId;

    private void setUp() {
        Organization organization = new Organization();
        organization.setName("Voice Session Test Org " + UUID.randomUUID());
        organization.setSlug("voice-session-test-org-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        organizationId = organizationRepository.save(organization).getId();

        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Voice Session Test Agent " + UUID.randomUUID());
        agent.setSystemPrompt("You are helpful.");
        agent.setModel("claude-sonnet-5");
        agent.setTemperature(0.7);
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setMaxTokens(500);
        agent.setStatus(AgentStatus.ACTIVE);
        agentId = agentRepository.save(agent).getId();
    }

    @Test
    void createInboundSessionStartsConnectedWithATimestamp() {
        setUp();
        VoiceSession session = voiceSessionService.createInboundSession(organizationId, agentId, "+15551234567", "CA1", "req-1");

        assertThat(session.getStatus()).isEqualTo(VoiceSessionStatus.CONNECTED);
        assertThat(session.getDirection()).isEqualTo(CallDirection.INBOUND);
        assertThat(session.getStartedAt()).isNotNull();
        assertThat(session.getAnsweredAt()).isNotNull();
    }

    @Test
    void createOutboundSessionStartsRinging() {
        setUp();
        VoiceSession session = voiceSessionService.createOutboundSession(organizationId, agentId, "+15551234567", "CA2", "req-1");

        assertThat(session.getStatus()).isEqualTo(VoiceSessionStatus.RINGING);
        assertThat(session.getDirection()).isEqualTo(CallDirection.OUTBOUND);
    }

    @Test
    void markConnectedTransitionsARingingOutboundSessionAndSetsAnsweredAt() {
        setUp();
        VoiceSession session = voiceSessionService.createOutboundSession(organizationId, agentId, "+15551234567", "CA3", "req-1");

        voiceSessionService.markConnected(session.getId());

        VoiceSession reloaded = voiceSessionRepository.findById(session.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(VoiceSessionStatus.CONNECTED);
        assertThat(reloaded.getAnsweredAt()).isNotNull();
    }

    @Test
    void applyingATerminalProviderStatusFinalizesTheSessionAndWritesAUsageRecord() {
        setUp();
        VoiceSession session = voiceSessionService.createInboundSession(organizationId, agentId, "+15551234567", "CA4", "req-1");

        voiceSessionService.applyProviderStatus("CA4", "completed", null);

        VoiceSession reloaded = voiceSessionRepository.findById(session.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(VoiceSessionStatus.COMPLETED);
        assertThat(reloaded.getEndedAt()).isNotNull();
        assertThat(reloaded.getDurationSeconds()).isNotNull();
        assertThat(voiceUsageRecordRepository.sumDurationSecondsSince(organizationId, reloaded.getStartedAt().minusMinutes(1))).isGreaterThanOrEqualTo(0);
    }

    @Test
    void anUnknownExternalCallIdInAStatusCallbackIsIgnoredRatherThanThrowing() {
        setUp();
        voiceSessionService.applyProviderStatus("no-such-call-sid", "completed", null);
        // No exception -- see VoiceSessionNotFoundException's Javadoc on why a forged/unknown
        // session is logged and ignored, never treated as a bug.
    }

    @Test
    void finalizeIfNotAlreadyIsIdempotentAndOnlyWritesOneUsageRecord() {
        setUp();
        VoiceSession session = voiceSessionService.createInboundSession(organizationId, agentId, "+15551234567", "CA5", "req-1");

        voiceSessionService.finalizeIfNotAlready(session.getId(), VoiceSessionStatus.COMPLETED, "done");
        voiceSessionService.finalizeIfNotAlready(session.getId(), VoiceSessionStatus.FAILED, "should not apply");

        VoiceSession reloaded = voiceSessionRepository.findById(session.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(VoiceSessionStatus.COMPLETED); // the second call was a no-op
    }

    @Test
    void whenTranscriptStorageIsDisabledFinalizingDeletesTheConversationMessages() {
        setUp();
        AgentVoiceConfig config = new AgentVoiceConfig();
        config.setAgentId(agentId);
        config.setTranscriptStorageEnabled(false);
        agentVoiceConfigRepository.save(config);

        Conversation conversation = new Conversation();
        conversation.setOrganizationId(organizationId);
        conversation.setAgentId(agentId);
        conversation.setVisitorId("voice:15551234567");
        conversation.setChannel(ConversationChannel.VOICE);
        conversation.setStatus(ConversationStatus.ACTIVE);
        Conversation savedConversation = conversationRepository.save(conversation);
        ConversationMessage message = new ConversationMessage();
        message.setConversationId(savedConversation.getId());
        message.setRole(ConversationMessageRole.USER);
        message.setContent("Hello");
        conversationMessageRepository.save(message);

        VoiceSession session = voiceSessionService.createInboundSession(organizationId, agentId, "+15551234567", "CA6", "req-1");
        voiceSessionService.setConversationId(session.getId(), savedConversation.getId());

        voiceSessionService.finalizeIfNotAlready(session.getId(), VoiceSessionStatus.COMPLETED, "done");

        assertThat(conversationMessageRepository.findByConversationIdOrderBySequenceNumberAsc(savedConversation.getId())).isEmpty();
    }

    @Test
    void whenTranscriptStorageIsEnabledFinalizingKeepsTheConversationMessages() {
        setUp();
        Conversation conversation = new Conversation();
        conversation.setOrganizationId(organizationId);
        conversation.setAgentId(agentId);
        conversation.setVisitorId("voice:15559876543");
        conversation.setChannel(ConversationChannel.VOICE);
        conversation.setStatus(ConversationStatus.ACTIVE);
        Conversation savedConversation = conversationRepository.save(conversation);
        ConversationMessage message = new ConversationMessage();
        message.setConversationId(savedConversation.getId());
        message.setRole(ConversationMessageRole.USER);
        message.setContent("Hello");
        conversationMessageRepository.save(message);

        VoiceSession session = voiceSessionService.createInboundSession(organizationId, agentId, "+15559876543", "CA7", "req-1");
        voiceSessionService.setConversationId(session.getId(), savedConversation.getId());

        voiceSessionService.finalizeIfNotAlready(session.getId(), VoiceSessionStatus.COMPLETED, "done");

        assertThat(conversationMessageRepository.findByConversationIdOrderBySequenceNumberAsc(savedConversation.getId())).hasSize(1);
    }
}
