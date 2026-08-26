package com.aiagent.platform.instagram;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Plain unit test -- no Spring context. Proves {@link InstagramChannelAgentRouter} resolves
 * organization/agent entirely server-side from Meta's own {@code instagramBusinessAccountId}
 * routing key, and never throws -- every "cannot route safely" case returns empty so the webhook
 * handler can always safely acknowledge Meta.
 */
class InstagramChannelRouterTest {

    private final OrganizationInstagramConnectionRepository repository = mock(OrganizationInstagramConnectionRepository.class);
    private final InstagramChannelAgentRouter router = new InstagramChannelAgentRouter(repository);

    private OrganizationInstagramConnection connection(InstagramConnectionStatus status, UUID defaultAgentId) {
        OrganizationInstagramConnection connection = new OrganizationInstagramConnection();
        connection.setOrganizationId(UUID.randomUUID());
        connection.setInstagramBusinessAccountId("17800000000");
        connection.setStatus(status);
        connection.setDefaultAgentId(defaultAgentId);
        return connection;
    }

    @Test
    void anUnrecognizedBusinessAccountIdResolvesToEmpty() {
        when(repository.findByInstagramBusinessAccountId("unknown")).thenReturn(Optional.empty());

        assertThat(router.resolve("unknown")).isEmpty();
    }

    @Test
    void aConnectionThatIsNotConnectedResolvesToEmpty() {
        OrganizationInstagramConnection connection = connection(InstagramConnectionStatus.DISCONNECTED, UUID.randomUUID());
        when(repository.findByInstagramBusinessAccountId("17800000000")).thenReturn(Optional.of(connection));

        assertThat(router.resolve("17800000000")).isEmpty();
    }

    @Test
    void aConnectionWithNoDefaultAgentResolvesToEmpty() {
        OrganizationInstagramConnection connection = connection(InstagramConnectionStatus.CONNECTED, null);
        when(repository.findByInstagramBusinessAccountId("17800000000")).thenReturn(Optional.of(connection));

        assertThat(router.resolve("17800000000")).isEmpty();
    }

    @Test
    void aConnectedConnectionWithADefaultAgentResolvesToTheServerKnownOrganizationAndAgent() {
        UUID agentId = UUID.randomUUID();
        OrganizationInstagramConnection connection = connection(InstagramConnectionStatus.CONNECTED, agentId);
        when(repository.findByInstagramBusinessAccountId("17800000000")).thenReturn(Optional.of(connection));

        Optional<InstagramChannelRoutingResult> result = router.resolve("17800000000");

        assertThat(result).isPresent();
        assertThat(result.get().organizationId()).isEqualTo(connection.getOrganizationId());
        assertThat(result.get().agentId()).isEqualTo(agentId);
    }
}
