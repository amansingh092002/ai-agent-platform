package com.aiagent.platform.voice;

public class VoiceConnectionNotFoundException extends RuntimeException {
    public VoiceConnectionNotFoundException() {
        super("No voice connection was found for this organization");
    }
}
