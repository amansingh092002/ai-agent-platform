package com.aiagent.platform.whatsapp;

/** Safe, display-only fields fetched from Meta about a phone number -- never includes anything secret. */
public record WhatsAppPhoneNumberInfo(String displayPhoneNumber, String verifiedName) {
}
