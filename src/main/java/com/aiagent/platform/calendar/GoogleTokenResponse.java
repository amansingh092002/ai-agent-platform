package com.aiagent.platform.calendar;

import java.time.Instant;

/** {@code refreshToken} is {@code null} on a refresh response when Google did not rotate it (the common case) -- callers must keep the existing stored refresh token in that case, never overwrite it with null. Never logged, never exposed outside {@code GoogleCalendarApiClient}/{@code GoogleOAuthService}/{@code GoogleTokenRefreshService}. */
public record GoogleTokenResponse(String accessToken, String refreshToken, Instant expiresAt, String scope) {
}
