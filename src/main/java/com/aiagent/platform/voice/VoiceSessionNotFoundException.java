package com.aiagent.platform.voice;

/** Thrown when a telephony webhook references a call/session id this application does not recognize -- never trusted as "must be a bug," since an unknown session is exactly what a forged or replayed webhook request would look like. */
public class VoiceSessionNotFoundException extends RuntimeException {
    public VoiceSessionNotFoundException() {
        super("No voice session was found for this call");
    }
}
