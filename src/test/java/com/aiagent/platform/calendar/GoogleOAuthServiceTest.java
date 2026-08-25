package com.aiagent.platform.calendar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.aiagent.platform.integration.InvalidOAuthStateException;
import com.aiagent.platform.integration.OAuthState;
import com.aiagent.platform.integration.OAuthStateRepository;
import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

/**
 * Real Postgres (state/connection persistence, the atomic single-use claim, real optimistic
 * locking) with {@link GoogleCalendarApiClient} replaced by a Mockito mock -- no automated test
 * ever calls the real Google API. Covers the phase's explicit OAuth security checklist: valid
 * state, invalid state, expired state, replayed (already-consumed) state, missing code, and a
 * token exchange that never returns a refresh token.
 *
 * <p>{@code APP_CALENDAR_ENCRYPTION_KEY} is set to a fixed, test-only value via {@link
 * TestPropertySource} -- a real secret is never checked in, and this key exists solely so the
 * real {@link TokenEncryptor}/{@link CalendarCredentialStore} code paths (not a mock of them) are
 * exercised here.
 */
@SpringBootTest
@TestPropertySource(properties = "APP_CALENDAR_ENCRYPTION_KEY=XCazHrz8W/gJ9ZWL3P4OPEIqxOdLXBnUtZHLfzmDs2c=")
@Transactional
class GoogleOAuthServiceTest {

    @Autowired
    private GoogleOAuthService googleOAuthService;

    @Autowired
    private OAuthStateRepository oauthStateRepository;

    @Autowired
    private OrganizationCalendarConnectionRepository connectionRepository;

    @Autowired
    private OrganizationRepository organizationRepository;

    @MockitoBean
    private GoogleCalendarApiClient apiClient;

    private UUID organizationId;

    @BeforeEach
    void setUp() {
        Organization organization = new Organization();
        organization.setName("Calendar Test Org " + UUID.randomUUID());
        organization.setSlug("calendar-test-org-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        organizationId = organizationRepository.save(organization).getId();
    }

    private GoogleTokenResponse validTokenResponse() {
        return new GoogleTokenResponse("ya29.access", "1//refresh", Instant.now().plusSeconds(3600), "scope");
    }

    @Test
    void initiatingAConnectionCreatesAnUnpredictableSingleUseState() {
        when(apiClient.buildAuthorizationUrl(anyString())).thenAnswer(inv -> "https://accounts.google.com/mock?state=" + inv.getArgument(0));

        String url = googleOAuthService.initiateConnection(organizationId, 42L);

        assertThat(url).contains("state=");
        assertThat(oauthStateRepository.count()).isEqualTo(1);
        OAuthState state = oauthStateRepository.findAll().get(0);
        assertThat(state.getOrganizationId()).isEqualTo(organizationId);
        assertThat(state.getConsumedAt()).isNull();
    }

    @Test
    void aValidCallbackExchangesTheCodeAndPersistsAConnectedConnection() {
        when(apiClient.buildAuthorizationUrl(anyString())).thenAnswer(inv -> "https://accounts.google.com/mock?state=" + inv.getArgument(0));
        String url = googleOAuthService.initiateConnection(organizationId, 42L);
        String state = url.substring(url.indexOf("state=") + 6);
        when(apiClient.exchangeCodeForToken("auth-code")).thenReturn(validTokenResponse());
        when(apiClient.fetchUserInfo("ya29.access")).thenReturn(new GoogleUserInfo("owner@example.com"));

        UUID resolvedOrganizationId = googleOAuthService.handleCallback(state, "auth-code");

        assertThat(resolvedOrganizationId).isEqualTo(organizationId);
        OrganizationCalendarConnection connection = connectionRepository
                .findByOrganizationIdAndProvider(organizationId, CalendarProvider.GOOGLE).orElseThrow();
        assertThat(connection.getStatus()).isEqualTo(CalendarConnectionStatus.CONNECTED);
        assertThat(connection.getExternalAccountId()).isEqualTo("owner@example.com");
        // Never plaintext at rest.
        assertThat(connection.getEncryptedAccessToken()).isNotEqualTo("ya29.access");
        assertThat(connection.getEncryptedRefreshToken()).isNotEqualTo("1//refresh");
    }

    @Test
    void anUnknownStateIsRejected() {
        assertThatThrownBy(() -> googleOAuthService.handleCallback(UUID.randomUUID().toString(), "auth-code"))
                .isInstanceOf(InvalidOAuthStateException.class);
    }

    @Test
    void aMalformedStateIsRejectedWithoutAServerError() {
        assertThatThrownBy(() -> googleOAuthService.handleCallback("not-a-uuid", "auth-code"))
                .isInstanceOf(InvalidOAuthStateException.class);
    }

    @Test
    void anExpiredStateIsRejected() {
        OAuthState state = new OAuthState();
        state.setOrganizationId(organizationId);
        state.setUserId(42L);
        state.setProvider("GOOGLE");
        state.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        OAuthState saved = oauthStateRepository.save(state);

        assertThatThrownBy(() -> googleOAuthService.handleCallback(saved.getId().toString(), "auth-code"))
                .isInstanceOf(InvalidOAuthStateException.class);
    }

    @Test
    void aReplayedAlreadyConsumedStateIsRejectedTheSecondTime() {
        when(apiClient.buildAuthorizationUrl(anyString())).thenAnswer(inv -> "https://accounts.google.com/mock?state=" + inv.getArgument(0));
        String url = googleOAuthService.initiateConnection(organizationId, 42L);
        String state = url.substring(url.indexOf("state=") + 6);
        when(apiClient.exchangeCodeForToken(any())).thenReturn(validTokenResponse());
        when(apiClient.fetchUserInfo(any())).thenReturn(new GoogleUserInfo("owner@example.com"));
        googleOAuthService.handleCallback(state, "auth-code");

        assertThatThrownBy(() -> googleOAuthService.handleCallback(state, "auth-code"))
                .isInstanceOf(InvalidOAuthStateException.class);
    }

    @Test
    void aCallbackWithNoAuthorizationCodeIsRejectedWithoutCallingGoogle() {
        when(apiClient.buildAuthorizationUrl(anyString())).thenAnswer(inv -> "https://accounts.google.com/mock?state=" + inv.getArgument(0));
        String url = googleOAuthService.initiateConnection(organizationId, 42L);
        String state = url.substring(url.indexOf("state=") + 6);

        assertThatThrownBy(() -> googleOAuthService.handleCallback(state, null))
                .isInstanceOf(InvalidOAuthStateException.class);
        assertThatThrownBy(() -> googleOAuthService.handleCallback(state, "  "))
                .isInstanceOf(InvalidOAuthStateException.class);
    }

    @Test
    void aTokenExchangeThatNeverReturnsARefreshTokenIsRejectedRatherThanPersistedUnrefreshable() {
        when(apiClient.buildAuthorizationUrl(anyString())).thenAnswer(inv -> "https://accounts.google.com/mock?state=" + inv.getArgument(0));
        String url = googleOAuthService.initiateConnection(organizationId, 42L);
        String state = url.substring(url.indexOf("state=") + 6);
        when(apiClient.exchangeCodeForToken("auth-code"))
                .thenReturn(new GoogleTokenResponse("ya29.access", null, Instant.now().plusSeconds(3600), "scope"));

        assertThatThrownBy(() -> googleOAuthService.handleCallback(state, "auth-code"))
                .isInstanceOf(GoogleCalendarIntegrationException.class);
        assertThat(connectionRepository.findByOrganizationIdAndProvider(organizationId, CalendarProvider.GOOGLE)).isEmpty();
    }

    @Test
    void selectingACalendarNotInTheAccountsListIsRejected() {
        connectConnection();
        when(apiClient.listCalendars(any())).thenReturn(java.util.List.of(new GoogleCalendarListEntry("primary", "Owner", "UTC", true)));

        assertThatThrownBy(() -> googleOAuthService.selectCalendar(organizationId, "someone-elses-calendar"))
                .isInstanceOf(CalendarNotAccessibleException.class);
    }

    @Test
    void selectingAnAccessibleCalendarPersistsIt() {
        connectConnection();
        when(apiClient.listCalendars(any())).thenReturn(java.util.List.of(new GoogleCalendarListEntry("team@group.calendar.google.com", "Team", "America/New_York", false)));

        googleOAuthService.selectCalendar(organizationId, "team@group.calendar.google.com");

        OrganizationCalendarConnection connection = connectionRepository
                .findByOrganizationIdAndProvider(organizationId, CalendarProvider.GOOGLE).orElseThrow();
        assertThat(connection.getSelectedCalendarId()).isEqualTo("team@group.calendar.google.com");
        assertThat(connection.getSelectedCalendarTimezone()).isEqualTo("America/New_York");
    }

    @Test
    void disconnectingClearsTokensAndMarksDisconnectedButKeepsTheRowForReconnectContext() {
        connectConnection();

        googleOAuthService.disconnect(organizationId);

        OrganizationCalendarConnection connection = connectionRepository
                .findByOrganizationIdAndProvider(organizationId, CalendarProvider.GOOGLE).orElseThrow();
        assertThat(connection.getStatus()).isEqualTo(CalendarConnectionStatus.DISCONNECTED);
        assertThat(connection.getEncryptedAccessToken()).isNull();
        assertThat(connection.getEncryptedRefreshToken()).isNull();
        assertThat(connection.getExternalAccountId()).isEqualTo("owner@example.com");
    }

    private void connectConnection() {
        when(apiClient.buildAuthorizationUrl(anyString())).thenAnswer(inv -> "https://accounts.google.com/mock?state=" + inv.getArgument(0));
        String url = googleOAuthService.initiateConnection(organizationId, 42L);
        String state = url.substring(url.indexOf("state=") + 6);
        when(apiClient.exchangeCodeForToken(any())).thenReturn(validTokenResponse());
        when(apiClient.fetchUserInfo(any())).thenReturn(new GoogleUserInfo("owner@example.com"));
        googleOAuthService.handleCallback(state, "auth-code");
    }
}
