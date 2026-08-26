package com.aiagent.platform.instagram;

/** Thrown when an organization has no Instagram connection row, or it exists but is not usable -- mirrors {@code WhatsAppConnectionNotFoundException}/{@code CalendarConnectionNotFoundException} exactly. */
public class InstagramConnectionNotFoundException extends RuntimeException {

    public InstagramConnectionNotFoundException() {
        super("Instagram connection not found");
    }
}
