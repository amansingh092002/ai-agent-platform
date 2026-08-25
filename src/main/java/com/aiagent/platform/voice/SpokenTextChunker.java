package com.aiagent.platform.voice;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Splits a complete assistant reply into sentence/phrase-boundary chunks suitable for incremental,
 * streaming text-to-speech -- see the phase's "prefer speech chunks aligned to natural
 * sentence/phrase boundaries" requirement. Reuses {@link SpeechFormatter} first so a streaming TTS
 * session is never fed markdown/formatting artifacts, exactly like the V1 (Gather/Say) path.
 *
 * <p>Package-visible so {@code RealtimeVoiceOrchestrator} (in the {@code realtime} subpackage)
 * can use it -- {@link SpeechFormatter} itself stays package-private to {@code
 * com.aiagent.platform.voice}, so this class is the one public seam realtime code goes through.
 */
public final class SpokenTextChunker {

    /** Split on sentence-ending punctuation followed by whitespace, or a comma-based clause break for otherwise-long sentences. */
    private static final Pattern SENTENCE_BOUNDARY = Pattern.compile("(?<=[.!?])\\s+");
    private static final int MAX_CHUNK_CHARS = 200;

    private SpokenTextChunker() {
    }

    /** Applies the same speech-formatting (markdown stripped, length-bounded) {@link #chunk} uses, to a single ALREADY-boundary-split fragment -- the seam {@code IncrementalSpokenTextChunker} uses so a chunk streamed token-by-token gets identical treatment to a complete response chunked all at once. */
    public static String formatChunk(String rawChunk) {
        return SpeechFormatter.forSpeech(rawChunk);
    }

    /** @return the reply, already speech-formatted, split into naturally-boundaried chunks -- never empty fragments, never longer than a comfortable single-breath phrase. */
    public static List<String> chunk(String rawText) {
        String cleaned = SpeechFormatter.forSpeech(rawText);
        if (cleaned.isBlank()) {
            return List.of();
        }
        List<String> chunks = new ArrayList<>();
        for (String sentence : SENTENCE_BOUNDARY.split(cleaned)) {
            String trimmed = sentence.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (trimmed.length() <= MAX_CHUNK_CHARS) {
                chunks.add(trimmed);
                continue;
            }
            // A single very long "sentence" (no terminal punctuation) is further split on commas
            // so no chunk is so long it delays the start of audible speech.
            Matcher commaSplit = Pattern.compile(",\\s+").matcher(trimmed);
            int start = 0;
            while (commaSplit.find()) {
                chunks.add(trimmed.substring(start, commaSplit.end()).trim());
                start = commaSplit.end();
            }
            if (start < trimmed.length()) {
                chunks.add(trimmed.substring(start).trim());
            }
        }
        return chunks;
    }
}
