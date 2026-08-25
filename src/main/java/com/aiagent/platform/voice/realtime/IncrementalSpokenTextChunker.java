package com.aiagent.platform.voice.realtime;

import com.aiagent.platform.voice.SpokenTextChunker;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The streaming counterpart of {@link SpokenTextChunker#chunk} -- that method chunks one COMPLETE
 * response; this class accumulates text arriving in small, arbitrary-length fragments (one LLM
 * token/delta at a time -- see {@code com.aiagent.platform.llm.StreamingLlmProvider#onTextDelta})
 * and emits a chunk the INSTANT a natural sentence boundary is recognized, so the caller can start
 * speaking it immediately rather than waiting for the whole response to finish generating (the
 * entire point of streaming TTS -- see the phase's "do not wait unnecessarily for the entire
 * response" requirement).
 *
 * <p>Stateful and single-use: one instance per LLM streaming round (never shared/reused), mirroring
 * {@code StreamingToolCallAssembler}'s identical lifecycle. Each emitted chunk is passed through
 * {@link SpokenTextChunker#formatChunk} (markdown stripped) independently -- a markdown marker
 * split exactly across a sentence boundary is a rare, accepted, cosmetic edge case (see that
 * method's Javadoc), not a correctness concern for the raw text underneath.
 */
public class IncrementalSpokenTextChunker {

    /**
     * Terminal punctuation, optionally followed by whitespace -- deliberately does NOT require a
     * trailing separator to already be present (unlike {@link SpokenTextChunker}'s own
     * batch-mode regex): a delta that ends EXACTLY at a period, with nothing after it yet, must
     * still be recognized as ready immediately for low-latency streaming -- waiting to see
     * whether more same-sentence text follows would defeat the entire purpose of this class.
     * Accepted tradeoff: an abbreviation ("Dr.") or decimal ("2.5") can occasionally be split
     * early -- the same heuristic risk {@link SpokenTextChunker#chunk} already accepts.
     */
    private static final Pattern SENTENCE_BOUNDARY = Pattern.compile("[.!?]+\\s*");

    private final StringBuilder buffer = new StringBuilder();

    /** @return zero or more chunks that are now ready to speak -- often empty (still accumulating), sometimes more than one if a single delta happened to complete multiple sentences at once. */
    public List<String> append(String textDelta) {
        if (textDelta == null || textDelta.isEmpty()) {
            return List.of();
        }
        buffer.append(textDelta);
        List<String> ready = new ArrayList<>();
        Matcher matcher = SENTENCE_BOUNDARY.matcher(buffer);
        int consumedUpTo = 0;
        while (matcher.find()) {
            String sentence = buffer.substring(consumedUpTo, matcher.end()).trim();
            if (!sentence.isEmpty()) {
                ready.add(SpokenTextChunker.formatChunk(sentence));
            }
            consumedUpTo = matcher.end();
        }
        buffer.delete(0, consumedUpTo);
        return ready;
    }

    /** Call once the round has no more text coming (a tool call started, or the generation completed) -- flushes any trailing, boundary-less text as a final chunk. */
    public Optional<String> flush() {
        String remaining = buffer.toString().trim();
        buffer.setLength(0);
        if (remaining.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(SpokenTextChunker.formatChunk(remaining));
    }
}
