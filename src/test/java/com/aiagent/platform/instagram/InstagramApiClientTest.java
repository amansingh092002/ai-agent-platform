package com.aiagent.platform.instagram;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.SocketTimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Real HTTP-level coverage of {@link InstagramApiClient}, using {@link MockRestServiceServer}
 * bound to the exact {@link RestClient}s it uses internally -- mirrors {@code
 * WhatsAppApiClientTest}'s established pattern exactly. The real Meta API is never called by any
 * automated test.
 */
class InstagramApiClientTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    private record Fixture(InstagramApiClient client, MockRestServiceServer tokenServer, MockRestServiceServer apiServer) {
    }

    private Fixture client(String appId, String appSecret, String redirectUri) {
        RestClient.Builder tokenBuilder = RestClient.builder().baseUrl("https://api.instagram.com");
        RestClient.Builder apiBuilder = RestClient.builder().baseUrl("https://graph.instagram.com/v21.0");
        MockRestServiceServer tokenServer = MockRestServiceServer.bindTo(tokenBuilder).build();
        MockRestServiceServer apiServer = MockRestServiceServer.bindTo(apiBuilder).build();
        InstagramApiClient client = new InstagramApiClient(
                appId, appSecret, redirectUri, "instagram_business_basic,instagram_business_manage_messages",
                "https://www.instagram.com/oauth/authorize", tokenBuilder.build(), apiBuilder.build(), objectMapper);
        return new Fixture(client, tokenServer, apiServer);
    }

    private Fixture configuredClient() {
        return client("app-id-123", "app-secret-xyz", "https://dashboard.example.com/callback");
    }

    @Test
    void failsFastWithNoNetworkCallWhenNotConfigured() {
        InstagramApiClient unconfigured = client("", "", "").client();

        assertThat(unconfigured.isConfigured()).isFalse();
        assertThatThrownBy(() -> unconfigured.exchangeCodeForToken("some-code")).isInstanceOf(InstagramNotConfiguredException.class);
        assertThatThrownBy(() -> unconfigured.buildAuthorizationUrl("state")).isInstanceOf(InstagramNotConfiguredException.class);
    }

    @Test
    void buildsAnAuthorizationUrlCarryingTheOpaqueStateValue() {
        Fixture fixture = configuredClient();

        String url = fixture.client().buildAuthorizationUrl("state-abc-123");

        assertThat(url).startsWith("https://www.instagram.com/oauth/authorize?");
        assertThat(url).contains("client_id=app-id-123");
        assertThat(url).contains("redirect_uri=https%3A%2F%2Fdashboard.example.com%2Fcallback");
        assertThat(url).contains("state=state-abc-123");
        assertThat(url).contains("scope=instagram_business_basic");
    }

    @Test
    void exchangesAnAuthorizationCodeForALongLivedAccessToken() {
        Fixture fixture = configuredClient();
        fixture.tokenServer()
                .expect(requestTo("https://api.instagram.com/oauth/access_token"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"access_token\":\"short-lived-token\",\"user_id\":123}", MediaType.APPLICATION_JSON));
        fixture.apiServer()
                .expect(requestTo("https://graph.instagram.com/v21.0/access_token?grant_type=ig_exchange_token&client_secret=app-secret-xyz&access_token=short-lived-token"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"access_token\":\"long-lived-token\",\"token_type\":\"bearer\",\"expires_in\":5183944}", MediaType.APPLICATION_JSON));

        InstagramTokenResponse response = fixture.client().exchangeCodeForToken("auth-code");

        assertThat(response.accessToken()).isEqualTo("long-lived-token");
        fixture.tokenServer().verify();
        fixture.apiServer().verify();
    }

    @Test
    void aTokenExchangeAuthFailureIsClassifiedAsAuthorizationFailedNeverExposingTheRawBody() {
        Fixture fixture = configuredClient();
        fixture.tokenServer()
                .expect(requestTo("https://api.instagram.com/oauth/access_token"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).body("{\"error_message\":\"secret-detail\"}").contentType(MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> fixture.client().exchangeCodeForToken("bad-code"))
                .isInstanceOf(InstagramIntegrationException.class)
                .satisfies(ex -> {
                    InstagramIntegrationException integrationEx = (InstagramIntegrationException) ex;
                    assertThat(integrationEx.getCategory()).isEqualTo(InstagramIntegrationException.Category.AUTHORIZATION_FAILED);
                    assertThat(integrationEx.getMessage()).doesNotContain("secret-detail");
                });
    }

    @Test
    void fetchesIdentityUsingTheAccessTokenAndTreatsItAsVerification() {
        Fixture fixture = configuredClient();
        fixture.apiServer()
                .expect(requestTo("https://graph.instagram.com/v21.0/me?fields=user_id,username,name&access_token=long-lived-token"))
                .andRespond(withSuccess("{\"user_id\":\"17800000000\",\"username\":\"acme_realty\",\"name\":\"Acme Realty\"}", MediaType.APPLICATION_JSON));

        InstagramIdentityInfo identity = fixture.client().fetchIdentity("long-lived-token");

        assertThat(identity.instagramBusinessAccountId()).isEqualTo("17800000000");
        assertThat(identity.username()).isEqualTo("acme_realty");
        assertThat(identity.displayName()).isEqualTo("Acme Realty");
    }

    @Test
    void anUnauthorizedIdentityFetchIsClassifiedAsAuthorizationFailed() {
        Fixture fixture = configuredClient();
        fixture.apiServer()
                .expect(requestTo("https://graph.instagram.com/v21.0/me?fields=user_id,username,name&access_token=bad-token"))
                .andRespond(withStatus(HttpStatus.FORBIDDEN).body("{}").contentType(MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> fixture.client().fetchIdentity("bad-token"))
                .isInstanceOf(InstagramIntegrationException.class)
                .satisfies(ex -> assertThat(((InstagramIntegrationException) ex).getCategory())
                        .isEqualTo(InstagramIntegrationException.Category.AUTHORIZATION_FAILED));
    }

    @Test
    void sendsATextMessageAndReturnsTheProviderMessageId() {
        Fixture fixture = configuredClient();
        fixture.apiServer()
                .expect(requestTo("https://graph.instagram.com/v21.0/17800000000/messages?access_token=long-lived-token"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"recipient_id\":\"999\",\"message_id\":\"mid.OUT1\"}", MediaType.APPLICATION_JSON));

        String providerMessageId = fixture.client().sendTextMessage("long-lived-token", "17800000000", "999", "Hello there");

        assertThat(providerMessageId).isEqualTo("mid.OUT1");
    }

    @Test
    void aRateLimitedSendIsClassifiedAsRateLimited() {
        Fixture fixture = configuredClient();
        fixture.apiServer()
                .expect(requestTo("https://graph.instagram.com/v21.0/17800000000/messages?access_token=token"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).body("{}").contentType(MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> fixture.client().sendTextMessage("token", "17800000000", "999", "hi"))
                .isInstanceOf(InstagramIntegrationException.class)
                .satisfies(ex -> assertThat(((InstagramIntegrationException) ex).getCategory())
                        .isEqualTo(InstagramIntegrationException.Category.RATE_LIMITED));
    }

    @Test
    void aProviderServerErrorIsClassifiedAsProviderUnavailable() {
        Fixture fixture = configuredClient();
        fixture.apiServer()
                .expect(requestTo("https://graph.instagram.com/v21.0/17800000000/messages?access_token=token"))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR).body("{}").contentType(MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> fixture.client().sendTextMessage("token", "17800000000", "999", "hi"))
                .isInstanceOf(InstagramIntegrationException.class)
                .satisfies(ex -> assertThat(((InstagramIntegrationException) ex).getCategory())
                        .isEqualTo(InstagramIntegrationException.Category.PROVIDER_UNAVAILABLE));
    }

    @Test
    void aMalformedSuccessResponseIsHandledSafelyRatherThanThrowingAnUncheckedParsingException() {
        Fixture fixture = configuredClient();
        fixture.tokenServer()
                .expect(requestTo("https://api.instagram.com/oauth/access_token"))
                .andRespond(withSuccess("not json", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> fixture.client().exchangeCodeForToken("weird"))
                .isInstanceOf(InstagramIntegrationException.class)
                .satisfies(ex -> assertThat(((InstagramIntegrationException) ex).getCategory())
                        .isEqualTo(InstagramIntegrationException.Category.MALFORMED_RESPONSE));
    }

    @Test
    void aConnectionTimeoutIsClassifiedAsTimeoutNeverAsAGenericFailure() {
        RestClient.Builder tokenBuilder = RestClient.builder().baseUrl("https://api.instagram.com");
        RestClient failingRestClient = RestClient.builder()
                .baseUrl("https://api.instagram.com")
                .requestInterceptor((request, body, execution) -> {
                    throw new org.springframework.web.client.ResourceAccessException("timed out", new SocketTimeoutException("read timed out"));
                })
                .build();
        InstagramApiClient client = new InstagramApiClient(
                "app-id", "app-secret", "https://dashboard.example.com/callback", "scope", "https://www.instagram.com/oauth/authorize",
                failingRestClient, failingRestClient, objectMapper);

        assertThatThrownBy(() -> client.exchangeCodeForToken("code"))
                .isInstanceOf(InstagramIntegrationException.class)
                .satisfies(ex -> assertThat(((InstagramIntegrationException) ex).getCategory())
                        .isEqualTo(InstagramIntegrationException.Category.TIMEOUT));
    }
}
