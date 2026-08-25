package com.aiagent.platform.voice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** Real HTTP-level coverage of {@link TwilioApiClient}, mirroring {@code WhatsAppApiClientTest}'s established pattern exactly. The real Twilio API is never called by any automated test. */
class TwilioApiClientTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    private record Fixture(TwilioApiClient client, MockRestServiceServer server) {
    }

    private Fixture client(String accountSid, String authToken) {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.twilio.com");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        TwilioApiClient client = new TwilioApiClient(accountSid, authToken, builder.build(), objectMapper);
        return new Fixture(client, server);
    }

    private Fixture configuredClient() {
        return client("AC123", "auth-token-xyz");
    }

    @Test
    void failsFastWithNoNetworkCallWhenNotConfigured() {
        TwilioApiClient unconfigured = client("", "").client();

        assertThat(unconfigured.isConfigured()).isFalse();
        assertThatThrownBy(() -> unconfigured.initiateOutboundCall("+1", "+2", "url", "url")).isInstanceOf(VoiceNotConfiguredException.class);
    }

    @Test
    void initiatesAnOutboundCallAndReturnsTheCallSid() {
        Fixture fixture = configuredClient();
        fixture.server()
                .expect(requestTo("https://api.twilio.com/2010-04-01/Accounts/AC123/Calls.json"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"sid\":\"CA123\"}", MediaType.APPLICATION_JSON));

        String callSid = fixture.client().initiateOutboundCall("+15551234567", "+15557654321", "https://app/answer", "https://app/status");

        assertThat(callSid).isEqualTo("CA123");
        fixture.server().verify();
    }

    @Test
    void aTokenExchangeAuthFailureIsClassifiedAsAuthorizationFailedNeverExposingTheRawBody() {
        Fixture fixture = configuredClient();
        fixture.server()
                .expect(requestTo("https://api.twilio.com/2010-04-01/Accounts/AC123/Calls.json"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).body("{\"message\":\"secret-detail\"}").contentType(MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> fixture.client().initiateOutboundCall("+1", "+2", "url", "url"))
                .isInstanceOf(VoiceIntegrationException.class)
                .satisfies(ex -> {
                    VoiceIntegrationException integrationEx = (VoiceIntegrationException) ex;
                    assertThat(integrationEx.getCategory()).isEqualTo(VoiceIntegrationException.Category.AUTHORIZATION_FAILED);
                    assertThat(integrationEx.getMessage()).doesNotContain("secret-detail");
                });
    }

    @Test
    void endsACall() {
        Fixture fixture = configuredClient();
        fixture.server()
                .expect(requestTo("https://api.twilio.com/2010-04-01/Accounts/AC123/Calls/CA123.json"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        fixture.client().endCall("CA123");

        fixture.server().verify();
    }

    @Test
    void redirectsALiveCallWithNewTwiml() {
        Fixture fixture = configuredClient();
        fixture.server()
                .expect(requestTo("https://api.twilio.com/2010-04-01/Accounts/AC123/Calls/CA123.json"))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        fixture.client().redirectCall("CA123", "<Response><Dial>+15551234567</Dial></Response>");

        fixture.server().verify();
    }

    @Test
    void getsCallStatus() {
        Fixture fixture = configuredClient();
        fixture.server()
                .expect(requestTo("https://api.twilio.com/2010-04-01/Accounts/AC123/Calls/CA123.json"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"status\":\"completed\"}", MediaType.APPLICATION_JSON));

        String status = fixture.client().getCallStatus("CA123");

        assertThat(status).isEqualTo("completed");
    }

    @Test
    void verifiesAPhoneNumberIsOwnedByThePlatformAccount() {
        Fixture fixture = configuredClient();
        fixture.server()
                .expect(requestTo("https://api.twilio.com/2010-04-01/Accounts/AC123/IncomingPhoneNumbers.json?PhoneNumber=+15551234567"))
                .andRespond(withSuccess("{\"incoming_phone_numbers\":[{\"sid\":\"PN1\"}]}", MediaType.APPLICATION_JSON));

        assertThat(fixture.client().isOwnedPhoneNumber("+15551234567")).isTrue();
    }

    @Test
    void aPhoneNumberNotOwnedByThePlatformAccountIsNotOwned() {
        Fixture fixture = configuredClient();
        fixture.server()
                .expect(requestTo("https://api.twilio.com/2010-04-01/Accounts/AC123/IncomingPhoneNumbers.json?PhoneNumber=+15559999999"))
                .andRespond(withSuccess("{\"incoming_phone_numbers\":[]}", MediaType.APPLICATION_JSON));

        assertThat(fixture.client().isOwnedPhoneNumber("+15559999999")).isFalse();
    }

    @Test
    void aRateLimitedResponseIsClassifiedAsRateLimited() {
        Fixture fixture = configuredClient();
        fixture.server()
                .expect(requestTo("https://api.twilio.com/2010-04-01/Accounts/AC123/Calls/CA123.json"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).body("{}").contentType(MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> fixture.client().getCallStatus("CA123"))
                .isInstanceOf(VoiceIntegrationException.class)
                .satisfies(ex -> assertThat(((VoiceIntegrationException) ex).getCategory()).isEqualTo(VoiceIntegrationException.Category.RATE_LIMITED));
    }
}
