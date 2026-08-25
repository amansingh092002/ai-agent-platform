package com.aiagent.platform.voice;

import static org.assertj.core.api.Assertions.assertThat;

import com.aiagent.platform.agent.Agent;
import com.aiagent.platform.agent.AgentRepository;
import com.aiagent.platform.agent.AgentStatus;
import com.aiagent.platform.llm.LlmProviderType;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/** {@link VoiceChannelRouter} is the ONLY thing standing between an inbound call and which tenant/agent it is dispatched to -- mirrors {@code WhatsAppChannelRouterTest} exactly. */
@SpringBootTest
@Transactional
class VoiceChannelRouterTest {

    @Autowired
    private VoiceChannelRouter router;

    @Autowired
    private OrganizationVoiceConnectionRepository connectionRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private AgentRepository agentRepository;

    private UUID agentId(UUID organizationId) {
        Agent agent = new Agent();
        agent.setOrganizationId(organizationId);
        agent.setName("Router Test Agent " + UUID.randomUUID());
        agent.setSystemPrompt("You are helpful.");
        agent.setModel("claude-sonnet-5");
        agent.setTemperature(0.7);
        agent.setProvider(LlmProviderType.ANTHROPIC);
        agent.setMaxTokens(500);
        agent.setStatus(AgentStatus.ACTIVE);
        return agentRepository.save(agent).getId();
    }

    private UUID organizationId() {
        Organization organization = new Organization();
        organization.setName("Voice Router Test Org " + UUID.randomUUID());
        organization.setSlug("voice-router-test-org-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        return organizationRepository.save(organization).getId();
    }

    private void connection(UUID organizationId, String phoneNumber, VoiceConnectionStatus status, UUID defaultAgentId) {
        OrganizationVoiceConnection connection = new OrganizationVoiceConnection();
        connection.setOrganizationId(organizationId);
        connection.setProvider(VoiceProviderType.TWILIO);
        connection.setPhoneNumber(phoneNumber);
        connection.setStatus(status);
        connection.setDefaultAgentId(defaultAgentId);
        connectionRepository.save(connection);
    }

    @Test
    void anUnrecognizedBusinessPhoneNumberResolvesToEmpty() {
        assertThat(router.resolve("+10000000000")).isEmpty();
    }

    @Test
    void aDisconnectedConnectionResolvesToEmptyEvenIfThePhoneNumberMatches() {
        UUID organizationId = organizationId();
        connection(organizationId, "+15550000001", VoiceConnectionStatus.DISCONNECTED, agentId(organizationId));

        assertThat(router.resolve("+15550000001")).isEmpty();
    }

    @Test
    void aConnectionWithNoDefaultAgentResolvesToEmpty() {
        UUID organizationId = organizationId();
        connection(organizationId, "+15550000002", VoiceConnectionStatus.CONNECTED, null);

        assertThat(router.resolve("+15550000002")).isEmpty();
    }

    @Test
    void aFullyConfiguredConnectionResolvesToItsOrganizationAndDefaultAgent() {
        UUID organizationId = organizationId();
        UUID agentId = agentId(organizationId);
        connection(organizationId, "+15550000003", VoiceConnectionStatus.CONNECTED, agentId);

        VoiceRoutingResult result = router.resolve("+15550000003").orElseThrow();

        assertThat(result.organizationId()).isEqualTo(organizationId);
        assertThat(result.agentId()).isEqualTo(agentId);
    }

    @Test
    void twoDifferentOrganizationsPhoneNumbersResolveIndependently() {
        UUID orgA = organizationId();
        UUID orgB = organizationId();
        UUID agentA = agentId(orgA);
        UUID agentB = agentId(orgB);
        connection(orgA, "+15550000004", VoiceConnectionStatus.CONNECTED, agentA);
        connection(orgB, "+15550000005", VoiceConnectionStatus.CONNECTED, agentB);

        assertThat(router.resolve("+15550000004").orElseThrow().organizationId()).isEqualTo(orgA);
        assertThat(router.resolve("+15550000005").orElseThrow().organizationId()).isEqualTo(orgB);
    }
}
