package com.aiagent.platform.instagram;

/** Thrown when {@code InstagramApiClient} is invoked before {@code META_INSTAGRAM_APP_ID}/{@code META_INSTAGRAM_APP_SECRET}/{@code META_INSTAGRAM_REDIRECT_URI} are all configured -- mirrors {@code WhatsAppNotConfiguredException}/{@code GoogleCalendarNotConfiguredException}'s "fail at first use, not at boot" convention. */
public class InstagramNotConfiguredException extends RuntimeException {

    public InstagramNotConfiguredException(String message) {
        super(message);
    }
}
