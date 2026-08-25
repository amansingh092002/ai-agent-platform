package com.aiagent.platform.calendar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aiagent.platform.organization.Organization;
import com.aiagent.platform.organization.OrganizationRepository;
import com.aiagent.platform.organization.OrganizationStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Real Postgres, {@link GoogleCalendarApiClient} mocked. The concurrency test spawns real,
 * independent threads that each open their own database transaction outside this test method's
 * own -- so, like other virtual-thread/multi-thread tests in this codebase, this class does NOT
 * use {@code @Transactional} (a rollback on the main test thread would not undo what the other
 * threads committed); every row created here is deleted manually in {@link #tearDown}.
 */
@SpringBootTest
@TestPropertySource(properties = "APP_CALENDAR_ENCRYPTION_KEY=XCazHrz8W/gJ9ZWL3P4OPEIqxOdLXBnUtZHLfzmDs2c=")
class GoogleTokenRefreshServiceTest {

    @Autowired
    private GoogleTokenRefreshService tokenRefreshService;

    @Autowired
    private OrganizationCalendarConnectionRepository connectionRepository;

    @Autowired
    private CalendarCredentialStore credentialStore;

    @Autowired
    private OrganizationRepository organizationRepository;

    @MockitoBean
    private GoogleCalendarApiClient apiClient;

    private UUID organizationId;
    private UUID connectionId;

    @BeforeEach
    void setUp() {
        Organization organization = new Organization();
        organization.setName("Token Refresh Test Org " + UUID.randomUUID());
        organization.setSlug("token-refresh-test-org-" + UUID.randomUUID());
        organization.setStatus(OrganizationStatus.ACTIVE);
        organizationId = organizationRepository.save(organization).getId();
    }

    @AfterEach
    void tearDown() {
        if (connectionId != null) {
            connectionRepository.deleteById(connectionId);
        }
        organizationRepository.deleteById(organizationId);
    }

    private UUID persistConnection(Instant accessTokenExpiresAt) {
        OrganizationCalendarConnection connection = new OrganizationCalendarConnection();
        connection.setOrganizationId(organizationId);
        connection.setProvider(CalendarProvider.GOOGLE);
        connection.setExternalAccountId("owner@example.com");
        connection.setEncryptedAccessToken(credentialStore.encryptAccessToken("initial-access-token"));
        connection.setEncryptedRefreshToken(credentialStore.encryptRefreshToken("initial-refresh-token"));
        connection.setAccessTokenExpiresAt(accessTokenExpiresAt);
        connection.setStatus(CalendarConnectionStatus.CONNECTED);
        connectionId = connectionRepository.save(connection).getId();
        return connectionId;
    }

    @Test
    void aStillFreshTokenIsReturnedWithoutCallingGoogleAtAll() {
        persistConnection(Instant.now().plusSeconds(3600));

        String token = tokenRefreshService.getValidAccessToken(connectionId);

        assertThat(token).isEqualTo("initial-access-token");
        verify(apiClient, times(0)).refreshAccessToken(any());
    }

    @Test
    void anExpiredTokenIsRefreshedAndThePersistedConnectionIsUpdated() {
        persistConnection(Instant.now().minusSeconds(60));
        when(apiClient.refreshAccessToken("initial-refresh-token"))
                .thenReturn(new GoogleTokenResponse("refreshed-access-token", null, Instant.now().plusSeconds(3600), "scope"));

        String token = tokenRefreshService.getValidAccessToken(connectionId);

        assertThat(token).isEqualTo("refreshed-access-token");
        OrganizationCalendarConnection reloaded = connectionRepository.findById(connectionId).orElseThrow();
        assertThat(credentialStore.decryptAccessToken(reloaded)).isEqualTo("refreshed-access-token");
        // Google did not rotate the refresh token -- the original must be preserved, never nulled out.
        assertThat(credentialStore.decryptRefreshToken(reloaded)).isEqualTo("initial-refresh-token");
    }

    @Test
    void aRotatedRefreshTokenReplacesTheStoredOne() {
        persistConnection(Instant.now().minusSeconds(60));
        when(apiClient.refreshAccessToken("initial-refresh-token"))
                .thenReturn(new GoogleTokenResponse("refreshed-access-token", "rotated-refresh-token", Instant.now().plusSeconds(3600), "scope"));

        tokenRefreshService.getValidAccessToken(connectionId);

        OrganizationCalendarConnection reloaded = connectionRepository.findById(connectionId).orElseThrow();
        assertThat(credentialStore.decryptRefreshToken(reloaded)).isEqualTo("rotated-refresh-token");
    }

    @Test
    void anInvalidRefreshTokenMarksTheConnectionErrorAndThrowsASafeException() {
        persistConnection(Instant.now().minusSeconds(60));
        when(apiClient.refreshAccessToken("initial-refresh-token"))
                .thenThrow(new GoogleCalendarIntegrationException(
                        GoogleCalendarIntegrationException.Category.AUTHORIZATION_FAILED, "Google Calendar authorization failed"));

        assertThatThrownBy(() -> tokenRefreshService.getValidAccessToken(connectionId))
                .isInstanceOf(CalendarReauthRequiredException.class);

        OrganizationCalendarConnection reloaded = connectionRepository.findById(connectionId).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(CalendarConnectionStatus.ERROR);
    }

    @Test
    void concurrentRefreshesForTheSameConnectionConvergeOnAValidTokenWithoutFailingOrCorrupting() throws InterruptedException {
        persistConnection(Instant.now().minusSeconds(60));
        when(apiClient.refreshAccessToken("initial-refresh-token"))
                .thenReturn(new GoogleTokenResponse("refreshed-access-token", null, Instant.now().plusSeconds(3600), "scope"));

        int threadCount = 5;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch go = new CountDownLatch(1);
        List<AtomicReference<Object>> results = new java.util.ArrayList<>();
        for (int i = 0; i < threadCount; i++) {
            results.add(new AtomicReference<>());
        }

        try {
            for (int i = 0; i < threadCount; i++) {
                int index = i;
                executor.submit(() -> {
                    ready.countDown();
                    try {
                        go.await(5, TimeUnit.SECONDS);
                        results.get(index).set(tokenRefreshService.getValidAccessToken(connectionId));
                    } catch (Exception ex) {
                        results.get(index).set(ex);
                    }
                });
            }
            ready.await(5, TimeUnit.SECONDS);
            go.countDown();
            executor.shutdown();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        } finally {
            executor.shutdownNow();
        }

        // Every racing caller must converge on a valid token -- never an exception, never a stale
        // or corrupted value -- even though only one of them could have actually won the write.
        for (AtomicReference<Object> result : results) {
            assertThat(result.get()).isEqualTo("refreshed-access-token");
        }
        OrganizationCalendarConnection reloaded = connectionRepository.findById(connectionId).orElseThrow();
        assertThat(credentialStore.decryptAccessToken(reloaded)).isEqualTo("refreshed-access-token");
    }
}
