package com.aiagent.platform.crm;

import java.time.Instant;

/** {@code refreshToken} is {@code null} on a refresh response when HubSpot did not rotate it -- callers must keep the existing stored refresh token in that case. Never logged, never exposed outside {@code HubSpotApiClient}/{@code HubSpotOAuthService}/{@code HubSpotTokenRefreshService}. */
public record HubSpotTokenResponse(String accessToken, String refreshToken, Instant expiresAt) {
}
