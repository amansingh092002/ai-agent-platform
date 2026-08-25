package com.aiagent.platform.crm;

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
 * Real HTTP-level coverage of {@link HubSpotApiClient}, using {@link MockRestServiceServer} bound
 * to the exact two {@link RestClient}s the client uses internally -- mirrors {@code
 * GoogleCalendarApiClientTest}'s established pattern exactly. The real HubSpot API is never called
 * by any automated test.
 */
class HubSpotApiClientTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    private record Fixture(HubSpotApiClient client, MockRestServiceServer tokenServer, MockRestServiceServer apiServer) {
    }

    private Fixture client(String clientId, String clientSecret, String redirectUri) {
        RestClient.Builder tokenBuilder = RestClient.builder().baseUrl("https://api.hubapi.com");
        RestClient.Builder apiBuilder = RestClient.builder().baseUrl("https://api.hubapi.com");
        MockRestServiceServer tokenServer = MockRestServiceServer.bindTo(tokenBuilder).build();
        MockRestServiceServer apiServer = MockRestServiceServer.bindTo(apiBuilder).build();
        HubSpotApiClient client = new HubSpotApiClient(
                clientId, clientSecret, redirectUri, "crm.objects.contacts.read crm.objects.contacts.write",
                "https://app.hubspot.com/oauth/authorize", tokenBuilder.build(), apiBuilder.build(), objectMapper);
        return new Fixture(client, tokenServer, apiServer);
    }

    private Fixture configuredClient() {
        return client("client-id-123", "client-secret-xyz", "https://app.example.com/callback");
    }

    @Test
    void buildsAWellFormedAuthorizationUrl() {
        HubSpotApiClient client = configuredClient().client();

        String url = client.buildAuthorizationUrl("a-state-value");

        assertThat(url).startsWith("https://app.hubspot.com/oauth/authorize?");
        assertThat(url).contains("client_id=client-id-123");
        assertThat(url).contains("state=a-state-value");
        assertThat(url).contains("redirect_uri=");
    }

    @Test
    void failsFastWithNoNetworkCallWhenNotConfigured() {
        HubSpotApiClient unconfigured = client("", "", "").client();

        assertThat(unconfigured.isConfigured()).isFalse();
        assertThatThrownBy(() -> unconfigured.buildAuthorizationUrl("some-state"))
                .isInstanceOf(CrmNotConfiguredException.class);
        assertThatThrownBy(() -> unconfigured.exchangeCodeForToken("some-code"))
                .isInstanceOf(CrmNotConfiguredException.class);
        assertThatThrownBy(() -> unconfigured.refreshAccessToken("some-refresh-token"))
                .isInstanceOf(CrmNotConfiguredException.class);
    }

    @Test
    void exchangesAnAuthorizationCodeForATokenResponse() {
        Fixture fixture = configuredClient();
        fixture.tokenServer()
                .expect(requestTo("https://api.hubapi.com/oauth/v1/token"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(
                        """
                        {"access_token":"pat-access","refresh_token":"pat-refresh","expires_in":1800,"token_type":"bearer"}
                        """,
                        MediaType.APPLICATION_JSON));

        HubSpotTokenResponse response = fixture.client().exchangeCodeForToken("auth-code-1");

        assertThat(response.accessToken()).isEqualTo("pat-access");
        assertThat(response.refreshToken()).isEqualTo("pat-refresh");
        fixture.tokenServer().verify();
    }

    @Test
    void refreshOmittingARefreshTokenReturnsNullRefreshTokenNeverAnEmptyOrFabricatedOne() {
        Fixture fixture = configuredClient();
        fixture.tokenServer()
                .expect(requestTo("https://api.hubapi.com/oauth/v1/token"))
                .andRespond(withSuccess("""
                        {"access_token":"refreshed-access","expires_in":1800}
                        """, MediaType.APPLICATION_JSON));

        HubSpotTokenResponse response = fixture.client().refreshAccessToken("existing-refresh");

        assertThat(response.accessToken()).isEqualTo("refreshed-access");
        assertThat(response.refreshToken()).isNull();
    }

    @Test
    void aTokenExchangeAuthFailureIsClassifiedAsAuthorizationFailedNeverExposingTheRawBody() {
        Fixture fixture = configuredClient();
        fixture.tokenServer()
                .expect(requestTo("https://api.hubapi.com/oauth/v1/token"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED)
                        .body("{\"status\":\"error\",\"message\":\"invalid refresh token: super-secret-detail\"}")
                        .contentType(MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> fixture.client().exchangeCodeForToken("bad-code"))
                .isInstanceOf(CrmIntegrationException.class)
                .satisfies(ex -> {
                    CrmIntegrationException integrationEx = (CrmIntegrationException) ex;
                    assertThat(integrationEx.getCategory()).isEqualTo(CrmIntegrationException.Category.AUTHORIZATION_FAILED);
                    assertThat(integrationEx.getMessage()).doesNotContain("super-secret-detail");
                });
    }

    @Test
    void findsAContactIdByEmailUsingABearerToken() {
        Fixture fixture = configuredClient();
        fixture.apiServer()
                .expect(requestTo("https://api.hubapi.com/crm/v3/objects/contacts/search"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer pat-access"))
                .andRespond(withSuccess("{\"results\":[{\"id\":\"contact_1\"}]}", MediaType.APPLICATION_JSON));

        String contactId = fixture.client().findContactIdByEmail("pat-access", "jane@example.com");

        assertThat(contactId).isEqualTo("contact_1");
    }

    @Test
    void noMatchingContactReturnsNullRatherThanThrowingNotFound() {
        Fixture fixture = configuredClient();
        fixture.apiServer()
                .expect(requestTo("https://api.hubapi.com/crm/v3/objects/contacts/search"))
                .andRespond(withSuccess("{\"results\":[]}", MediaType.APPLICATION_JSON));

        String contactId = fixture.client().findContactIdByEmail("pat-access", "unknown@example.com");

        assertThat(contactId).isNull();
    }

    @Test
    void createsAContactAndReturnsItsId() {
        Fixture fixture = configuredClient();
        fixture.apiServer()
                .expect(requestTo("https://api.hubapi.com/crm/v3/objects/contacts"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"id\":\"contact_new\"}", MediaType.APPLICATION_JSON));

        HubSpotContactResult result = fixture.client()
                .createContact("pat-access", new CrmLeadData("Jane Doe", "jane@example.com", null, null, null));

        assertThat(result.contactId()).isEqualTo("contact_new");
    }

    @Test
    void updatesAContactAndReturnsItsId() {
        Fixture fixture = configuredClient();
        fixture.apiServer()
                .expect(requestTo("https://api.hubapi.com/crm/v3/objects/contacts/contact_1"))
                .andExpect(method(HttpMethod.PATCH))
                .andRespond(withSuccess("{\"id\":\"contact_1\"}", MediaType.APPLICATION_JSON));

        HubSpotContactResult result = fixture.client()
                .updateContact("pat-access", "contact_1", new CrmLeadData("Jane Doe", "jane@example.com", null, null, null));

        assertThat(result.contactId()).isEqualTo("contact_1");
    }

    @Test
    void addsANoteAssociatedWithTheContactInOneCall() {
        Fixture fixture = configuredClient();
        fixture.apiServer()
                .expect(requestTo("https://api.hubapi.com/crm/v3/objects/notes"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"id\":\"note_1\"}", MediaType.APPLICATION_JSON));

        fixture.client().addNoteToContact("pat-access", "contact_1", "Interested in a demo");

        fixture.apiServer().verify();
    }

    @Test
    void fetchesAccountInfo() {
        Fixture fixture = configuredClient();
        fixture.apiServer()
                .expect(requestTo("https://api.hubapi.com/oauth/v1/access-tokens/pat-access"))
                .andRespond(withSuccess("{\"hub_domain\":\"example.hubspot.com\",\"user\":\"owner@example.com\"}", MediaType.APPLICATION_JSON));

        HubSpotAccountInfo info = fixture.client().fetchAccountInfo("pat-access");

        assertThat(info.hubDomain()).isEqualTo("example.hubspot.com");
    }

    @Test
    void aRateLimitedResponseIsClassifiedAsRateLimited() {
        Fixture fixture = configuredClient();
        fixture.apiServer()
                .expect(requestTo("https://api.hubapi.com/crm/v3/objects/contacts/search"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).body("{}").contentType(MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> fixture.client().findContactIdByEmail("pat-access", "jane@example.com"))
                .isInstanceOf(CrmIntegrationException.class)
                .satisfies(ex -> assertThat(((CrmIntegrationException) ex).getCategory())
                        .isEqualTo(CrmIntegrationException.Category.RATE_LIMITED));
    }

    @Test
    void aServerErrorResponseIsClassifiedAsProviderUnavailable() {
        Fixture fixture = configuredClient();
        fixture.apiServer()
                .expect(requestTo("https://api.hubapi.com/crm/v3/objects/contacts/search"))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR).body("{}").contentType(MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> fixture.client().findContactIdByEmail("pat-access", "jane@example.com"))
                .isInstanceOf(CrmIntegrationException.class)
                .satisfies(ex -> assertThat(((CrmIntegrationException) ex).getCategory())
                        .isEqualTo(CrmIntegrationException.Category.PROVIDER_UNAVAILABLE));
    }

    @Test
    void aForbiddenResponseIsClassifiedAsPermissionDenied() {
        Fixture fixture = configuredClient();
        fixture.apiServer()
                .expect(requestTo("https://api.hubapi.com/crm/v3/objects/contacts"))
                .andRespond(withStatus(HttpStatus.FORBIDDEN).body("{}").contentType(MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> fixture.client().createContact("pat-access", new CrmLeadData("Jane", "jane@example.com", null, null, null)))
                .isInstanceOf(CrmIntegrationException.class)
                .satisfies(ex -> assertThat(((CrmIntegrationException) ex).getCategory())
                        .isEqualTo(CrmIntegrationException.Category.PERMISSION_DENIED));
    }

    @Test
    void aMalformedSuccessResponseIsHandledSafelyRatherThanThrowingAnUncheckedParsingException() {
        Fixture fixture = configuredClient();
        fixture.apiServer()
                .expect(requestTo("https://api.hubapi.com/crm/v3/objects/contacts/search"))
                .andRespond(withSuccess("not json at all", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> fixture.client().findContactIdByEmail("pat-access", "jane@example.com"))
                .isInstanceOf(CrmIntegrationException.class)
                .satisfies(ex -> assertThat(((CrmIntegrationException) ex).getCategory())
                        .isEqualTo(CrmIntegrationException.Category.MALFORMED_RESPONSE));
    }

    @Test
    void aSuccessResponseMissingTheContactIdIsTreatedAsMalformedRatherThanReturningNull() {
        Fixture fixture = configuredClient();
        fixture.apiServer()
                .expect(requestTo("https://api.hubapi.com/crm/v3/objects/contacts"))
                .andRespond(withSuccess("{\"properties\":{}}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> fixture.client().createContact("pat-access", new CrmLeadData("Jane", "jane@example.com", null, null, null)))
                .isInstanceOf(CrmIntegrationException.class)
                .satisfies(ex -> assertThat(((CrmIntegrationException) ex).getCategory())
                        .isEqualTo(CrmIntegrationException.Category.MALFORMED_RESPONSE));
    }
}
