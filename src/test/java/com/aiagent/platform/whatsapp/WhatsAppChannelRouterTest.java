package com.aiagent.platform.whatsapp;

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

/**
 * {@link ChannelAgentRouter} is the ONLY thing standing between an inbound Meta payload and which
 * tenant/agent it is dispatched to -- these tests cover every "cannot safely route" branch
 * (unrecognized phoneNumberId, non-CONNECTED status, no default agent assigned) alongside the
 * happy path, proving the customer's own message content can never influence the outcome (see the
 * phase's "Channel != Agent" / "server determines all of these" requirement).
 */
@SpringBootTest
@Transactional
class WhatsAppChannelRouterTest {

    @Autowired
    private ChannelAgentRouter router;

    @Autowired
    private OrganizationWhatsAppConnectionRepository connectionRepository;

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
        organization.setName("Router Test Org " + UUID.randomUUID());
        organization.setSlug("router-test-org-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        return organizationRepository.save(organization).getId();
    }

    private OrganizationWhatsAppConnection connection(UUID organizationId, String phoneNumberId, WhatsAppConnectionStatus status, UUID defaultAgentId) {
        OrganizationWhatsAppConnection connection = new OrganizationWhatsAppConnection();
        connection.setOrganizationId(organizationId);
        connection.setProvider(WhatsAppProviderType.META);
        connection.setPhoneNumberId(phoneNumberId);
        connection.setStatus(status);
        connection.setDefaultAgentId(defaultAgentId);
        return connectionRepository.save(connection);
    }

    @Test
    void anUnrecognizedPhoneNumberIdResolvesToEmpty() {
        Optional<ChannelRoutingResult> result = router.resolve("no-such-phone-number-id");

        assertThat(result).isEmpty();
    }

    @Test
    void aDisconnectedConnectionResolvesToEmptyEvenIfAPhoneNumberIdMatches() {
        UUID organizationId = organizationId();
        connection(organizationId, "PHONE_DISCONNECTED", WhatsAppConnectionStatus.DISCONNECTED, agentId(organizationId));

        assertThat(router.resolve("PHONE_DISCONNECTED")).isEmpty();
    }

    @Test
    void aConnectionWithNoDefaultAgentResolvesToEmpty() {
        UUID organizationId = organizationId();
        connection(organizationId, "PHONE_NO_AGENT", WhatsAppConnectionStatus.CONNECTED, null);

        assertThat(router.resolve("PHONE_NO_AGENT")).isEmpty();
    }

    @Test
    void aFullyConfiguredConnectionResolvesToItsOrganizationAndDefaultAgent() {
        UUID organizationId = organizationId();
        UUID agentId = agentId(organizationId);
        connection(organizationId, "PHONE_READY", WhatsAppConnectionStatus.CONNECTED, agentId);

        ChannelRoutingResult result = router.resolve("PHONE_READY").orElseThrow();

        assertThat(result.organizationId()).isEqualTo(organizationId);
        assertThat(result.agentId()).isEqualTo(agentId);
    }

    @Test
    void twoDifferentOrganizationsPhoneNumbersResolveIndependently() {
        UUID orgA = organizationId();
        UUID orgB = organizationId();
        UUID agentA = agentId(orgA);
        UUID agentB = agentId(orgB);
        connection(orgA, "PHONE_A", WhatsAppConnectionStatus.CONNECTED, agentA);
        connection(orgB, "PHONE_B", WhatsAppConnectionStatus.CONNECTED, agentB);

        assertThat(router.resolve("PHONE_A").orElseThrow().organizationId()).isEqualTo(orgA);
        assertThat(router.resolve("PHONE_B").orElseThrow().organizationId()).isEqualTo(orgB);
    }
}
