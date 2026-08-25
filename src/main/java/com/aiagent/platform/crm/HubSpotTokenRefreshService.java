package com.aiagent.platform.crm;

import jakarta.persistence.EntityNotFoundException;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;

/**
 * Resolves a currently-usable, plaintext HubSpot access token for a connection -- refreshing it
 * first if expired or close to expiring. Mirrors {@code GoogleTokenRefreshService} exactly,
 * including its concurrency strategy (optimistic-locked compare-and-set, no database transaction
 * held across the actual HubSpot network call) and its "no self-invocation @Transactional" note
 * -- see that class's Javadoc for the full reasoning.
 */
@Service
public class HubSpotTokenRefreshService {

    private static final Logger log = LoggerFactory.getLogger(HubSpotTokenRefreshService.class);
    private static final long EXPIRY_BUFFER_SECONDS = 120;

    private final OrganizationCrmConnectionRepository connectionRepository;
    private final CrmCredentialStore credentialStore;
    private final HubSpotApiClient apiClient;

    public HubSpotTokenRefreshService(
            OrganizationCrmConnectionRepository connectionRepository, CrmCredentialStore credentialStore, HubSpotApiClient apiClient) {
        this.connectionRepository = connectionRepository;
        this.credentialStore = credentialStore;
        this.apiClient = apiClient;
    }

    public String getValidAccessToken(UUID connectionId) {
        ReadResult read = readCurrentToken(connectionId);
        if (read.stillValid()) {
            return read.plaintextAccessToken();
        }

        HubSpotTokenResponse refreshed;
        try {
            refreshed = apiClient.refreshAccessToken(read.plaintextRefreshToken());
        } catch (CrmIntegrationException ex) {
            if (ex.getCategory() == CrmIntegrationException.Category.AUTHORIZATION_FAILED) {
                markError(connectionId);
                throw new CrmReauthRequiredException();
            }
            throw ex;
        }

        try {
            return persistRefreshedToken(connectionId, refreshed);
        } catch (OptimisticLockingFailureException ex) {
            log.info("HubSpot token refresh raced a concurrent refresh connectionId={}, using the winner's token", connectionId);
            return readCurrentToken(connectionId).plaintextAccessToken();
        }
    }

    private ReadResult readCurrentToken(UUID connectionId) {
        OrganizationCrmConnection connection = connectionRepository.findById(connectionId)
                .orElseThrow(() -> new EntityNotFoundException("CRM connection not found: " + connectionId));
        boolean stillValid = connection.getAccessTokenExpiresAt() != null
                && connection.getEncryptedAccessToken() != null
                && connection.getAccessTokenExpiresAt().isAfter(Instant.now().plusSeconds(EXPIRY_BUFFER_SECONDS));
        String accessToken = stillValid ? credentialStore.decryptAccessToken(connection) : null;
        String refreshToken = stillValid ? null : credentialStore.decryptRefreshToken(connection);
        return new ReadResult(stillValid, accessToken, refreshToken);
    }

    private String persistRefreshedToken(UUID connectionId, HubSpotTokenResponse refreshed) {
        OrganizationCrmConnection connection = connectionRepository.findById(connectionId)
                .orElseThrow(() -> new EntityNotFoundException("CRM connection not found: " + connectionId));
        connection.setEncryptedAccessToken(credentialStore.encryptAccessToken(refreshed.accessToken()));
        if (refreshed.refreshToken() != null && !refreshed.refreshToken().isBlank()) {
            connection.setEncryptedRefreshToken(credentialStore.encryptRefreshToken(refreshed.refreshToken()));
        }
        connection.setAccessTokenExpiresAt(refreshed.expiresAt());
        connectionRepository.saveAndFlush(connection);
        return refreshed.accessToken();
    }

    private void markError(UUID connectionId) {
        connectionRepository.findById(connectionId).ifPresent(connection -> {
            connection.setStatus(CrmConnectionStatus.ERROR);
            connectionRepository.save(connection);
        });
    }

    private record ReadResult(boolean stillValid, String plaintextAccessToken, String plaintextRefreshToken) {
    }
}
