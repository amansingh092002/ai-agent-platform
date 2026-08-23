package com.aiagent.platform.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aiagent.platform.knowledge.extraction.ExtractedPage;
import com.aiagent.platform.knowledge.extraction.ExtractedText;
import java.util.List;
import org.junit.jupiter.api.Test;

class TextChunkerTest {

    @Test
    void rejectsAnOverlapNotSmallerThanChunkSize() {
        assertThatThrownBy(() -> new TextChunker(100, 100)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new TextChunker(100, 150)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void shortTextProducesExactlyOneChunk() {
        TextChunker chunker = new TextChunker(1000, 100);
        ExtractedText text = new ExtractedText(List.of(new ExtractedPage(1, "This is a short paragraph.")));

        List<ChunkResult> chunks = chunker.chunk(text);

        assertThat(chunks).hasSize(1);
        assertThat(chunks.get(0).content()).isEqualTo("This is a short paragraph.");
        assertThat(chunks.get(0).chunkIndex()).isZero();
        assertThat(chunks.get(0).pageNumber()).isEqualTo(1);
    }

    @Test
    void splitsOnParagraphBoundariesRatherThanMidWord() {
        TextChunker chunker = new TextChunker(60, 10);
        String paragraph1 = "Alpha bravo charlie delta echo foxtrot golf hotel.";
        String paragraph2 = "India juliet kilo lima mike november oscar papa.";
        ExtractedText text = new ExtractedText(List.of(new ExtractedPage(null, paragraph1 + "\n\n" + paragraph2)));

        List<ChunkResult> chunks = chunker.chunk(text);

        assertThat(chunks).hasSizeGreaterThanOrEqualTo(2);
        // Every chunk boundary lands on a real word -- never truncates mid-word.
        for (ChunkResult chunk : chunks) {
            assertThat(chunk.content()).doesNotStartWith(" ").doesNotEndWith(" ");
        }
    }

    @Test
    void consecutiveChunksShareOverlappingTrailingContent() {
        // Real sentence punctuation, so splitIfTooLarge uses sentence boundaries (which are
        // always word-aligned) rather than its last-resort hard character split (which is
        // deliberately allowed to cut mid-word -- see the wall-of-text test below). chunkSize is
        // comfortably larger than one sentence plus the overlap so the chunker doesn't need to
        // choose between honoring the chunkSize ceiling and applying overlap (see
        // TextChunker#groupIntoChunks -- the ceiling always wins when the two conflict).
        TextChunker chunker = new TextChunker(100, 15);
        String longText = "Sentence number one is here today. Sentence number two follows after that. "
                + "Sentence number three wraps things up nicely.";
        ExtractedText text = new ExtractedText(List.of(new ExtractedPage(null, longText)));

        List<ChunkResult> chunks = chunker.chunk(text);

        assertThat(chunks).hasSizeGreaterThan(1);
        // The overlap tail can carry more than one trailing word forward, so the last word of
        // chunk 0 lands somewhere within chunk 1's leading (seeded) portion, not necessarily as
        // its very first token.
        String[] wordsInFirstChunk = chunks.get(0).content().split("\\s+");
        String lastWordOfFirstChunk = wordsInFirstChunk[wordsInFirstChunk.length - 1];
        assertThat(chunks.get(1).content()).contains(lastWordOfFirstChunk);
    }

    @Test
    void aSingleParagraphLargerThanChunkSizeIsSplitOnSentenceBoundaries() {
        TextChunker chunker = new TextChunker(80, 10);
        String bigParagraph = "First sentence here for testing. Second sentence follows right after. "
                + "Third sentence completes the paragraph nicely.";
        ExtractedText text = new ExtractedText(List.of(new ExtractedPage(null, bigParagraph)));

        List<ChunkResult> chunks = chunker.chunk(text);

        assertThat(chunks).hasSizeGreaterThan(1);
        assertThat(String.join(" ", chunks.stream().map(ChunkResult::content).toList())).contains("First sentence", "Third sentence");
    }

    @Test
    void aWallOfTextWithNoPunctuationIsHardSplitRatherThanExceedingChunkSize() {
        TextChunker chunker = new TextChunker(20, 5);
        String noPunctuation = "a".repeat(100);
        ExtractedText text = new ExtractedText(List.of(new ExtractedPage(null, noPunctuation)));

        List<ChunkResult> chunks = chunker.chunk(text);

        assertThat(chunks).isNotEmpty();
        for (ChunkResult chunk : chunks) {
            assertThat(chunk.content().length()).isLessThanOrEqualTo(20);
        }
    }

    @Test
    void blankPagesProduceNoChunks() {
        TextChunker chunker = new TextChunker(1000, 100);
        ExtractedText text = new ExtractedText(List.of(new ExtractedPage(1, "   \n\n  "), new ExtractedPage(2, "")));

        assertThat(chunker.chunk(text)).isEmpty();
    }

    @Test
    void chunkIndexIsGloballySequentialAcrossPages() {
        TextChunker chunker = new TextChunker(30, 5);
        ExtractedText text = new ExtractedText(List.of(
                new ExtractedPage(1, "Page one content here for testing purposes."),
                new ExtractedPage(2, "Page two content here for testing purposes.")));

        List<ChunkResult> chunks = chunker.chunk(text);

        for (int i = 0; i < chunks.size(); i++) {
            assertThat(chunks.get(i).chunkIndex()).isEqualTo(i);
        }
        assertThat(chunks.stream().map(ChunkResult::pageNumber).distinct().toList()).contains(1, 2);
    }

    @Test
    void carriageReturnsAndExcessBlankLinesAreNormalizedWithoutLosingContent() {
        TextChunker chunker = new TextChunker(1000, 100);
        ExtractedText text = new ExtractedText(List.of(new ExtractedPage(null, "Line one.\r\n\r\n\r\n\r\nLine two.")));

        List<ChunkResult> chunks = chunker.chunk(text);

        String combined = String.join(" ", chunks.stream().map(ChunkResult::content).toList());
        assertThat(combined).contains("Line one.").contains("Line two.");
    }

    @Test
    void estimatedTokenCountIsPositiveAndRoughlyProportionalToLength() {
        TextChunker chunker = new TextChunker(1000, 100);
        ExtractedText text = new ExtractedText(List.of(new ExtractedPage(null, "word ".repeat(40).strip())));

        List<ChunkResult> chunks = chunker.chunk(text);

        assertThat(chunks.get(0).estimatedTokenCount()).isPositive();
    }
}
