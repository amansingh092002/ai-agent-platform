package com.aiagent.platform.calendar;

import jakarta.persistence.EntityNotFoundException;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;

/**
 * Resolves a currently-usable, plaintext Google access token for a connection -- refreshing it
 * first if it is expired or close to expiring. This is the ONLY place a refresh is triggered;
 * {@code GoogleCalendarBookingProvider}/{@code GoogleOAuthService} always call {@link
 * #getValidAccessToken} rather than reading {@link OrganizationCalendarConnection#getAccessTokenExpiresAt()}
 * themselves.
 *
 * <p><strong>Concurrency:</strong> the actual Google token-refresh network call is made with NO
 * database transaction open (this codebase's established rule -- never hold a transaction open
 * across a slow external call, see {@code ApprovalService}'s pause/resume design). Instead,
 * concurrent refreshes are reconciled with the connection's existing {@code @Version} optimistic
 * lock: if two requests race to refresh the same expiring token, both may call Google, but only
 * one write wins; the loser's {@link OptimisticLockingFailureException} is caught and it simply
 * re-reads the (now fresh) connection and returns the winner's token instead of failing the
 * request. At most one wasted extra Google call can happen per race -- never a lost or corrupted
 * write, and every caller converges on a valid token.
 *
 * <p>Each private helper below calls the repository directly rather than being wrapped in its
 * own {@code @Transactional} method on this class: {@code SimpleJpaRepository}'s {@code
 * findById}/{@code save}/{@code saveAndFlush} are already individually transactional (Spring
 * Data JPA annotates them on the repository proxy itself), and a same-class {@code
 * this.someTransactionalMethod(...)} call would bypass this bean's own proxy anyway and silently
 * not apply -- see {@code OrganizationMembershipService#changeRole}'s Javadoc for the same
 * pitfall. Optimistic-lock detection here does not require read and write to share one
 * transaction: {@link OrganizationCalendarConnection#getVersion()} travels with the entity across
 * the (now detached) read, and {@code save}'s merge still compares it against the current
 * database version at write time.
 */
@Service
public class GoogleTokenRefreshService {

    private static final Logger log = LoggerFactory.getLogger(GoogleTokenRefreshService.class);

    /** How close to actual expiry a token is treated as "needs refresh" -- avoids handing back a token that could expire mid-flight during a subsequent Google API call. */
    private static final long EXPIRY_BUFFER_SECONDS = 120;

    private final OrganizationCalendarConnectionRepository connectionRepository;
    private final CalendarCredentialStore credentialStore;
    private final GoogleCalendarApiClient apiClient;

    public GoogleTokenRefreshService(
            OrganizationCalendarConnectionRepository connectionRepository,
            CalendarCredentialStore credentialStore,
            GoogleCalendarApiClient apiClient) {
        this.connectionRepository = connectionRepository;
        this.credentialStore = credentialStore;
        this.apiClient = apiClient;
    }

    public String getValidAccessToken(UUID connectionId) {
        ReadResult read = readCurrentToken(connectionId);
        if (read.stillValid()) {
            return read.plaintextAccessToken();
        }

        String plaintextRefreshToken = read.plaintextRefreshToken();
        GoogleTokenResponse refreshed;
        try {
            refreshed = apiClient.refreshAccessToken(plaintextRefreshToken);
        } catch (GoogleCalendarIntegrationException ex) {
            if (ex.getCategory() == GoogleCalendarIntegrationException.Category.AUTHORIZATION_FAILED) {
                markError(connectionId);
                throw new CalendarReauthRequiredException();
            }
            throw ex;
        }

        try {
            return persistRefreshedToken(connectionId, refreshed);
        } catch (OptimisticLockingFailureException ex) {
            log.info("Google token refresh raced a concurrent refresh connectionId={}, using the winner's token", connectionId);
            ReadResult afterRace = readCurrentToken(connectionId);
            return afterRace.plaintextAccessToken();
        }
    }

    private ReadResult readCurrentToken(UUID connectionId) {
        OrganizationCalendarConnection connection = connectionRepository.findById(connectionId)
                .orElseThrow(() -> new EntityNotFoundException("Calendar connection not found: " + connectionId));
        boolean stillValid = connection.getAccessTokenExpiresAt() != null
                && connection.getEncryptedAccessToken() != null
                && connection.getAccessTokenExpiresAt().isAfter(Instant.now().plusSeconds(EXPIRY_BUFFER_SECONDS));
        String accessToken = stillValid ? credentialStore.decryptAccessToken(connection) : null;
        String refreshToken = stillValid ? null : credentialStore.decryptRefreshToken(connection);
        return new ReadResult(stillValid, accessToken, refreshToken);
    }

    private String persistRefreshedToken(UUID connectionId, GoogleTokenResponse refreshed) {
        OrganizationCalendarConnection connection = connectionRepository.findById(connectionId)
                .orElseThrow(() -> new EntityNotFoundException("Calendar connection not found: " + connectionId));
        connection.setEncryptedAccessToken(credentialStore.encryptAccessToken(refreshed.accessToken()));
        // Google frequently omits refresh_token on a refresh response (it did not rotate it) --
        // the existing stored refresh token must never be overwritten with null in that case.
        if (refreshed.refreshToken() != null && !refreshed.refreshToken().isBlank()) {
            connection.setEncryptedRefreshToken(credentialStore.encryptRefreshToken(refreshed.refreshToken()));
        }
        connection.setAccessTokenExpiresAt(refreshed.expiresAt());
        connectionRepository.saveAndFlush(connection);
        return refreshed.accessToken();
    }

    private void markError(UUID connectionId) {
        connectionRepository.findById(connectionId).ifPresent(connection -> {
            connection.setStatus(CalendarConnectionStatus.ERROR);
            connectionRepository.save(connection);
        });
    }

    private record ReadResult(boolean stillValid, String plaintextAccessToken, String plaintextRefreshToken) {
    }
}
