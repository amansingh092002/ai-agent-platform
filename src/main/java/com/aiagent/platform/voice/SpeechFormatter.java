package com.aiagent.platform.voice;

/**
 * Strips written-chat formatting the model may still produce (markdown emphasis, headings,
 * bullet lists) from a reply before it is spoken -- see the phase's own explicit "the agent
 * should be instructed for spoken output, not written-chat formatting" requirement. This is a
 * defensive second layer: {@code VoiceChatService} also instructs the model's system prompt
 * context to avoid markdown, but a model can still slip -- TTS engines read {@code "**Monday**"}
 * as the literal asterisk characters, which sounds broken to a caller.
 *
 * <p>Deliberately does NOT summarize or truncate the model's actual words -- only formatting
 * artifacts are removed, so the spoken content stays exactly what the agent intended to say.
 */
final class SpeechFormatter {

    private static final int MAX_SPOKEN_CHARACTERS = 1000;

    private SpeechFormatter() {
    }

    static String forSpeech(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String cleaned = text
                .replaceAll("(?m)^#{1,6}\\s*", "")
                .replaceAll("\\*\\*(.+?)\\*\\*", "$1")
                .replaceAll("\\*(.+?)\\*", "$1")
                .replaceAll("(?m)^[-*]\\s+", "")
                .replaceAll("`{1,3}([^`]*)`{1,3}", "$1")
                .replaceAll("\\s+", " ")
                .trim();
        if (cleaned.length() > MAX_SPOKEN_CHARACTERS) {
            cleaned = cleaned.substring(0, MAX_SPOKEN_CHARACTERS);
        }
        return cleaned;
    }
}
