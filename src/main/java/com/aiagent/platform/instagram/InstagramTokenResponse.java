package com.aiagent.platform.instagram;

/** The long-lived Instagram access token exchanged from an OAuth authorization code -- see {@code InstagramApiClient#exchangeCodeForToken}. */
public record InstagramTokenResponse(String accessToken) {
}
