package com.aiagent.platform.voice.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Covers the phase's "prefer sentence/phrase boundaries... do not wait unnecessarily for the entire response" requirement for streaming TTS text feeding. */
class IncrementalSpokenTextChunkerTest {

    @Test
    void aSentenceSplitAcrossManyTokenSizedDeltasEmitsExactlyOnceOnceComplete() {
        IncrementalSpokenTextChunker chunker = new IncrementalSpokenTextChunker();

        assertThat(chunker.append("Saturday")).isEmpty();
        assertThat(chunker.append(" is available")).isEmpty();
        assertThat(chunker.append(" at two")).isEmpty();
        List<String> ready = chunker.append(" PM.");

        assertThat(ready).containsExactly("Saturday is available at two PM.");
    }

    @Test
    void twoCompleteSentencesInOneDeltaEmitBothImmediately() {
        IncrementalSpokenTextChunker chunker = new IncrementalSpokenTextChunker();

        List<String> ready = chunker.append("Saturday is available at two PM. Sunday is also open.");

        assertThat(ready).containsExactly("Saturday is available at two PM.", "Sunday is also open.");
    }

    @Test
    void trailingTextWithNoTerminalPunctuationIsOnlyEmittedOnFlush() {
        IncrementalSpokenTextChunker chunker = new IncrementalSpokenTextChunker();
        chunker.append("Saturday is available at two PM or four PM");

        assertThat(chunker.flush()).contains("Saturday is available at two PM or four PM");
    }

    @Test
    void flushingWithNothingBufferedReturnsEmpty() {
        IncrementalSpokenTextChunker chunker = new IncrementalSpokenTextChunker();

        assertThat(chunker.flush()).isEmpty();
    }

    @Test
    void markdownInAnEmittedChunkIsStripped() {
        IncrementalSpokenTextChunker chunker = new IncrementalSpokenTextChunker();

        List<String> ready = chunker.append("Your appointment is **confirmed**.");

        assertThat(ready).containsExactly("Your appointment is confirmed.");
    }

    @Test
    void emptyDeltasAreSafelyIgnored() {
        IncrementalSpokenTextChunker chunker = new IncrementalSpokenTextChunker();

        assertThat(chunker.append("")).isEmpty();
        assertThat(chunker.append(null)).isEmpty();
    }
}
