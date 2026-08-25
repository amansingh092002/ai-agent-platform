package com.aiagent.platform.calendar;

import com.aiagent.platform.integration.InvalidOAuthStateException;
import com.aiagent.platform.integration.OAuthState;
import com.aiagent.platform.integration.OAuthStateRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owns the Google Calendar OAuth flow end to end: building the authorization URL (state creation),
 * handling the callback (state validation, code exchange, connection persistence), and the
 * post-connection calendar list/select/disconnect operations. This is the only class that mutates
 * an {@link OAuthState} or the "which calendar is selected" part of an {@link
 * OrganizationCalendarConnection} -- token refresh itself is {@link GoogleTokenRefreshService}'s
 * job.
 *
 * <p><strong>Security (do not weaken):</strong> {@link #handleCallback} resolves the target
 * organization ONLY from the server-side {@link OAuthState} row looked up by the opaque {@code
 * state} value -- it never trusts an organizationId supplied directly by the callback request.
 * {@link OAuthStateRepository#claim} makes the state single-use via one atomic conditional
 * {@code UPDATE}, so a replayed or already-consumed state can never be accepted twice, and an
 * expired one is rejected by the same statement. See {@link InvalidOAuthStateException}.
 */
@Service
public class GoogleOAuthService {

    private static final Logger log = LoggerFactory.getLogger(GoogleOAuthService.class);
    private static final String PROVIDER_NAME = "GOOGLE";

    private final OAuthStateRepository oauthStateRepository;
    private final OrganizationCalendarConnectionRepository connectionRepository;
    private final GoogleCalendarApiClient apiClient;
    private final CalendarCredentialStore credentialStore;
    private final GoogleTokenRefreshService tokenRefreshService;
    private final long stateExpirationMinutes;

    public GoogleOAuthService(
            OAuthStateRepository oauthStateRepository,
            OrganizationCalendarConnectionRepository connectionRepository,
            GoogleCalendarApiClient apiClient,
            CalendarCredentialStore credentialStore,
            GoogleTokenRefreshService tokenRefreshService,
            @Value("${app.calendar.oauth-state.expiration-minutes:10}") long stateExpirationMinutes) {
        this.oauthStateRepository = oauthStateRepository;
        this.connectionRepository = connectionRepository;
        this.apiClient = apiClient;
        this.credentialStore = credentialStore;
        this.tokenRefreshService = tokenRefreshService;
        this.stateExpirationMinutes = stateExpirationMinutes;
    }

    @Transactional
    public String initiateConnection(UUID organizationId, Long userId) {
        OAuthState state = new OAuthState();
        state.setOrganizationId(organizationId);
        state.setUserId(userId);
        state.setProvider(PROVIDER_NAME);
        state.setExpiresAt(LocalDateTime.now().plusMinutes(stateExpirationMinutes));
        OAuthState saved = oauthStateRepository.save(state);
        return apiClient.buildAuthorizationUrl(saved.getId().toString());
    }

    /** Returns the organization the newly (re-)connected calendar belongs to -- resolved entirely from server-side state, never from the request. */
    public UUID handleCallback(String stateValue, String code) {
        OAuthState claimedState = claimState(stateValue);
        if (code == null || code.isBlank()) {
            throw new InvalidOAuthStateException();
        }

        GoogleTokenResponse token = apiClient.exchangeCodeForToken(code);
        if (token.refreshToken() == null || token.refreshToken().isBlank()) {
            // Google only returns a refresh_token the FIRST time an account grants consent for
            // this client (or when access_type=offline + prompt=consent, already requested in
            // buildAuthorizationUrl) unless the user is reconnecting after having previously
            // revoked access at Google's end -- in either case, without one this connection can
            // never refresh once the access token expires, so it is not worth persisting as-is.
            log.warn("Google OAuth callback returned no refresh token organizationId={}", claimedState.getOrganizationId());
            throw new GoogleCalendarIntegrationException(
                    GoogleCalendarIntegrationException.Category.AUTHORIZATION_FAILED,
                    "Google did not grant offline access. Please try connecting again and approve all requested permissions.");
        }
        GoogleUserInfo userInfo = apiClient.fetchUserInfo(token.accessToken());

        persistConnection(claimedState.getOrganizationId(), token, userInfo);
        return claimedState.getOrganizationId();
    }

    /**
     * Not itself annotated {@code @Transactional} -- deliberately, since it is called from
     * within this same class ({@link #handleCallback}) and a same-class call bypasses this
     * bean's proxy (see {@code GoogleTokenRefreshService}'s Javadoc for the same pitfall). This
     * still works correctly: {@link OAuthStateRepository#claim} and {@code findById} are each
     * individually transactional on the repository proxy itself (Spring Data JPA wraps every
     * repository method in its own transaction by default), so the atomic claim still cannot be
     * split by a concurrent request even without an outer transaction spanning both calls.
     */
    private OAuthState claimState(String stateValue) {
        UUID stateId;
        try {
            stateId = UUID.fromString(stateValue);
        } catch (IllegalArgumentException | NullPointerException ex) {
            throw new InvalidOAuthStateException();
        }
        int claimed = oauthStateRepository.claim(stateId, LocalDateTime.now());
        if (claimed == 0) {
            throw new InvalidOAuthStateException();
        }
        return oauthStateRepository.findById(stateId).orElseThrow(InvalidOAuthStateException::new);
    }

    private void persistConnection(UUID organizationId, GoogleTokenResponse token, GoogleUserInfo userInfo) {
        OrganizationCalendarConnection connection = connectionRepository
                .findByOrganizationIdAndProvider(organizationId, CalendarProvider.GOOGLE)
                .orElseGet(() -> {
                    OrganizationCalendarConnection created = new OrganizationCalendarConnection();
                    created.setOrganizationId(organizationId);
                    created.setProvider(CalendarProvider.GOOGLE);
                    return created;
                });
        connection.setExternalAccountId(userInfo.email());
        connection.setEncryptedAccessToken(credentialStore.encryptAccessToken(token.accessToken()));
        connection.setEncryptedRefreshToken(credentialStore.encryptRefreshToken(token.refreshToken()));
        connection.setAccessTokenExpiresAt(token.expiresAt());
        connection.setScope(token.scope());
        connection.setStatus(CalendarConnectionStatus.CONNECTED);
        // A reconnection intentionally clears any previously selected calendar -- the newly
        // granted account may not even have access to the same calendar id.
        connection.setSelectedCalendarId(null);
        connection.setSelectedCalendarSummary(null);
        connection.setSelectedCalendarTimezone(null);
        connectionRepository.save(connection);
    }

    @Transactional(readOnly = true)
    public Optional<OrganizationCalendarConnection> getConnection(UUID organizationId) {
        return connectionRepository.findByOrganizationIdAndProvider(organizationId, CalendarProvider.GOOGLE);
    }

    public List<GoogleCalendarListEntry> listCalendars(UUID organizationId) {
        OrganizationCalendarConnection connection = requireConnectedConnection(organizationId);
        String accessToken = tokenRefreshService.getValidAccessToken(connection.getId());
        return apiClient.listCalendars(accessToken);
    }

    /** Server-verifies {@code calendarId} is actually in the connected account's calendar list before ever persisting it -- never trusts a calendar id supplied by the frontend at face value. */
    public void selectCalendar(UUID organizationId, String calendarId) {
        OrganizationCalendarConnection connection = requireConnectedConnection(organizationId);
        String accessToken = tokenRefreshService.getValidAccessToken(connection.getId());
        List<GoogleCalendarListEntry> calendars = apiClient.listCalendars(accessToken);
        GoogleCalendarListEntry match = calendars.stream()
                .filter(entry -> entry.id().equals(calendarId))
                .findFirst()
                .orElseThrow(CalendarNotAccessibleException::new);

        OrganizationCalendarConnection fresh = connectionRepository.findById(connection.getId())
                .orElseThrow(CalendarConnectionNotFoundException::new);
        fresh.setSelectedCalendarId(match.id());
        fresh.setSelectedCalendarSummary(match.summary());
        fresh.setSelectedCalendarTimezone(match.timeZone());
        connectionRepository.save(fresh);
    }

    @Transactional
    public void disconnect(UUID organizationId) {
        OrganizationCalendarConnection connection = connectionRepository
                .findByOrganizationIdAndProvider(organizationId, CalendarProvider.GOOGLE)
                .orElseThrow(CalendarConnectionNotFoundException::new);
        connection.setStatus(CalendarConnectionStatus.DISCONNECTED);
        connection.setEncryptedAccessToken(null);
        connection.setEncryptedRefreshToken(null);
        connection.setAccessTokenExpiresAt(null);
        connectionRepository.save(connection);
    }

    private OrganizationCalendarConnection requireConnectedConnection(UUID organizationId) {
        OrganizationCalendarConnection connection = connectionRepository
                .findByOrganizationIdAndProvider(organizationId, CalendarProvider.GOOGLE)
                .orElseThrow(CalendarConnectionNotFoundException::new);
        if (connection.getStatus() != CalendarConnectionStatus.CONNECTED) {
            throw new CalendarConnectionNotFoundException();
        }
        return connection;
    }
}
