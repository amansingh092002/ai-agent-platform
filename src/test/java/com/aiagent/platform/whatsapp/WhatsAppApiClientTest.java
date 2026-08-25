package com.aiagent.platform.whatsapp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Real HTTP-level coverage of {@link WhatsAppApiClient}, using {@link MockRestServiceServer}
 * bound to the exact {@link RestClient} it uses internally -- mirrors {@code
 * HubSpotApiClientTest}'s established pattern exactly. The real Meta Graph API is never called by
 * any automated test.
 */
class WhatsAppApiClientTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    private record Fixture(WhatsAppApiClient client, MockRestServiceServer server) {
    }

    private Fixture client(String appId, String appSecret) {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://graph.facebook.com/v20.0");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        WhatsAppApiClient client = new WhatsAppApiClient(appId, appSecret, builder.build(), objectMapper);
        return new Fixture(client, server);
    }

    private Fixture configuredClient() {
        return client("app-id-123", "app-secret-xyz");
    }

    @Test
    void failsFastWithNoNetworkCallWhenNotConfigured() {
        WhatsAppApiClient unconfigured = client("", "").client();

        assertThat(unconfigured.isConfigured()).isFalse();
        assertThatThrownBy(() -> unconfigured.exchangeCodeForToken("some-code")).isInstanceOf(WhatsAppNotConfiguredException.class);
    }

    @Test
    void exchangesAnEmbeddedSignupCodeForAnAccessToken() {
        Fixture fixture = configuredClient();
        fixture.server()
                .expect(requestTo("https://graph.facebook.com/v20.0/oauth/access_token?client_id=app-id-123&client_secret=app-secret-xyz&code=signup-code"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"access_token\":\"system-user-token\",\"token_type\":\"bearer\"}", MediaType.APPLICATION_JSON));

        WhatsAppTokenResponse response = fixture.client().exchangeCodeForToken("signup-code");

        assertThat(response.accessToken()).isEqualTo("system-user-token");
        fixture.server().verify();
    }

    @Test
    void aTokenExchangeAuthFailureIsClassifiedAsAuthorizationFailedNeverExposingTheRawBody() {
        Fixture fixture = configuredClient();
        fixture.server()
                .expect(requestTo("https://graph.facebook.com/v20.0/oauth/access_token?client_id=app-id-123&client_secret=app-secret-xyz&code=bad-code"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).body("{\"error\":{\"message\":\"secret-detail\"}}").contentType(MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> fixture.client().exchangeCodeForToken("bad-code"))
                .isInstanceOf(WhatsAppIntegrationException.class)
                .satisfies(ex -> {
                    WhatsAppIntegrationException integrationEx = (WhatsAppIntegrationException) ex;
                    assertThat(integrationEx.getCategory()).isEqualTo(WhatsAppIntegrationException.Category.AUTHORIZATION_FAILED);
                    assertThat(integrationEx.getMessage()).doesNotContain("secret-detail");
                });
    }

    @Test
    void fetchesPhoneNumberInfoUsingABearerToken() {
        Fixture fixture = configuredClient();
        fixture.server()
                .expect(requestTo("https://graph.facebook.com/v20.0/PHONE_ID_1?fields=display_phone_number,verified_name"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer system-user-token"))
                .andRespond(withSuccess("{\"display_phone_number\":\"+1 555-0100\",\"verified_name\":\"Acme Corp\"}", MediaType.APPLICATION_JSON));

        WhatsAppPhoneNumberInfo info = fixture.client().fetchPhoneNumberInfo("system-user-token", "PHONE_ID_1");

        assertThat(info.displayPhoneNumber()).isEqualTo("+1 555-0100");
        assertThat(info.verifiedName()).isEqualTo("Acme Corp");
    }

    @Test
    void aNotFoundPhoneNumberLookupIsClassifiedAsNotFound() {
        Fixture fixture = configuredClient();
        fixture.server()
                .expect(requestTo("https://graph.facebook.com/v20.0/unknown-phone?fields=display_phone_number,verified_name"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND).body("{}").contentType(MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> fixture.client().fetchPhoneNumberInfo("token", "unknown-phone"))
                .isInstanceOf(WhatsAppIntegrationException.class)
                .satisfies(ex -> assertThat(((WhatsAppIntegrationException) ex).getCategory())
                        .isEqualTo(WhatsAppIntegrationException.Category.NOT_FOUND));
    }

    @Test
    void sendsATextMessageAndReturnsTheProviderMessageId() {
        Fixture fixture = configuredClient();
        fixture.server()
                .expect(requestTo("https://graph.facebook.com/v20.0/PHONE_ID_1/messages"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer system-user-token"))
                .andRespond(withSuccess("{\"messages\":[{\"id\":\"wamid.OUT1\"}]}", MediaType.APPLICATION_JSON));

        String providerMessageId = fixture.client().sendTextMessage("system-user-token", "PHONE_ID_1", "15551234567", "Hello there");

        assertThat(providerMessageId).isEqualTo("wamid.OUT1");
    }

    @Test
    void aRateLimitedSendIsClassifiedAsRateLimited() {
        Fixture fixture = configuredClient();
        fixture.server()
                .expect(requestTo("https://graph.facebook.com/v20.0/PHONE_ID_1/messages"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).body("{}").contentType(MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> fixture.client().sendTextMessage("token", "PHONE_ID_1", "15551234567", "hi"))
                .isInstanceOf(WhatsAppIntegrationException.class)
                .satisfies(ex -> assertThat(((WhatsAppIntegrationException) ex).getCategory())
                        .isEqualTo(WhatsAppIntegrationException.Category.RATE_LIMITED));
    }

    @Test
    void aMalformedSuccessResponseIsHandledSafelyRatherThanThrowingAnUncheckedParsingException() {
        Fixture fixture = configuredClient();
        fixture.server()
                .expect(requestTo("https://graph.facebook.com/v20.0/oauth/access_token?client_id=app-id-123&client_secret=app-secret-xyz&code=weird"))
                .andRespond(withSuccess("not json", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> fixture.client().exchangeCodeForToken("weird"))
                .isInstanceOf(WhatsAppIntegrationException.class)
                .satisfies(ex -> assertThat(((WhatsAppIntegrationException) ex).getCategory())
                        .isEqualTo(WhatsAppIntegrationException.Category.MALFORMED_RESPONSE));
    }
}
