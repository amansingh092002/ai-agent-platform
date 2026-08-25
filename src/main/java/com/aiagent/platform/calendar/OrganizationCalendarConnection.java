package com.aiagent.platform.calendar;

import com.aiagent.platform.common.persistence.BaseAuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.UUID;

/**
 * One organization's connection to an external calendar provider. At most one row per {@code
 * (organizationId, provider)} pair -- reconnecting the same provider updates this row rather than
 * creating a second, ambiguous one (see {@code GoogleOAuthService#handleCallback}).
 *
 * <p>{@link #encryptedAccessToken}/{@link #encryptedRefreshToken} are opaque, AES-GCM-encrypted
 * ciphertext (see {@code CalendarCredentialStore}) -- this class never holds a plaintext token in
 * a field, and neither field is ever read directly by anything outside {@code
 * GoogleTokenRefreshService}/{@code GoogleOAuthService}. {@link #toString()} is deliberately left
 * as {@code Object}'s default (never overridden to print fields) so accidental logging of this
 * entity can never leak ciphertext or any other value.
 *
 * <p>{@link #version} guards concurrent token refreshes (see {@code GoogleTokenRefreshService}):
 * two requests racing to refresh an expiring token must not both write, silently discarding one
 * refreshed token and leaving the other stale.
 */
@Entity
@Table(name = "calendar_connections", uniqueConstraints = @UniqueConstraint(columnNames = {"organization_id", "provider"}))
public class OrganizationCalendarConnection extends BaseAuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @NotNull
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false, length = 30)
    private CalendarProvider provider;

    @Column(name = "external_account_id", length = 255)
    private String externalAccountId;

    @Column(name = "selected_calendar_id", length = 255)
    private String selectedCalendarId;

    @Column(name = "selected_calendar_summary", length = 255)
    private String selectedCalendarSummary;

    @Column(name = "selected_calendar_timezone", length = 100)
    private String selectedCalendarTimezone;

    @Column(name = "encrypted_access_token", columnDefinition = "text")
    private String encryptedAccessToken;

    @Column(name = "encrypted_refresh_token", columnDefinition = "text")
    private String encryptedRefreshToken;

    @Column(name = "access_token_expires_at")
    private Instant accessTokenExpiresAt;

    @Column(name = "scope", length = 500)
    private String scope;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private CalendarConnectionStatus status;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    public UUID getId() {
        return id;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public void setOrganizationId(UUID organizationId) {
        this.organizationId = organizationId;
    }

    public CalendarProvider getProvider() {
        return provider;
    }

    public void setProvider(CalendarProvider provider) {
        this.provider = provider;
    }

    public String getExternalAccountId() {
        return externalAccountId;
    }

    public void setExternalAccountId(String externalAccountId) {
        this.externalAccountId = externalAccountId;
    }

    public String getSelectedCalendarId() {
        return selectedCalendarId;
    }

    public void setSelectedCalendarId(String selectedCalendarId) {
        this.selectedCalendarId = selectedCalendarId;
    }

    public String getSelectedCalendarSummary() {
        return selectedCalendarSummary;
    }

    public void setSelectedCalendarSummary(String selectedCalendarSummary) {
        this.selectedCalendarSummary = selectedCalendarSummary;
    }

    public String getSelectedCalendarTimezone() {
        return selectedCalendarTimezone;
    }

    public void setSelectedCalendarTimezone(String selectedCalendarTimezone) {
        this.selectedCalendarTimezone = selectedCalendarTimezone;
    }

    public String getEncryptedAccessToken() {
        return encryptedAccessToken;
    }

    public void setEncryptedAccessToken(String encryptedAccessToken) {
        this.encryptedAccessToken = encryptedAccessToken;
    }

    public String getEncryptedRefreshToken() {
        return encryptedRefreshToken;
    }

    public void setEncryptedRefreshToken(String encryptedRefreshToken) {
        this.encryptedRefreshToken = encryptedRefreshToken;
    }

    public Instant getAccessTokenExpiresAt() {
        return accessTokenExpiresAt;
    }

    public void setAccessTokenExpiresAt(Instant accessTokenExpiresAt) {
        this.accessTokenExpiresAt = accessTokenExpiresAt;
    }

    public String getScope() {
        return scope;
    }

    public void setScope(String scope) {
        this.scope = scope;
    }

    public CalendarConnectionStatus getStatus() {
        return status;
    }

    public void setStatus(CalendarConnectionStatus status) {
        this.status = status;
    }

    public Long getVersion() {
        return version;
    }
}
