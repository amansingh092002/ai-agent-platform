package com.aiagent.platform.whatsapp;

public class WhatsAppConnectionNotFoundException extends RuntimeException {
    public WhatsAppConnectionNotFoundException() {
        super("No WhatsApp connection was found for this organization");
    }
}
