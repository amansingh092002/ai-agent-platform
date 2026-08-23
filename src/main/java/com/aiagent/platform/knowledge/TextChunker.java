package com.aiagent.platform.knowledge;

import com.aiagent.platform.knowledge.extraction.ExtractedPage;
import com.aiagent.platform.knowledge.extraction.ExtractedText;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Deterministic, boundary-aware chunking: never a blind "every N characters" split. Text is
 * normalized, then split on paragraph boundaries (blank lines) first; a paragraph that alone
 * exceeds {@code chunkSize} falls back to sentence boundaries, and a single sentence that still
 * exceeds it (rare -- a wall of text with no punctuation) is hard-split as a last resort.
 * Paragraphs/sentences are then greedily packed into chunks up to {@code chunkSize}, with each
 * new chunk seeded with the trailing {@code chunkOverlap} characters of the previous one (word-
 * boundary-aligned) so retrieval never loses context that happened to fall right at a chunk
 * edge. Both are configurable (and therefore profile-aware) via {@code
 * app.knowledge.chunking.*} -- see application.yaml.
 *
 * <p>{@code chunkSize}/{@code chunkOverlap} are measured in characters, not real LLM tokens --
 * this codebase has no tokenizer dependency (see {@link #estimateTokens}'s Javadoc for the same
 * approximation used for the stored token-count metadata and, in {@code RetrievalService}, for
 * bounding how much retrieved context reaches the LLM).
 */
@Component
public class TextChunker {

    private static final Pattern PARAGRAPH_BOUNDARY = Pattern.compile("\\n\\s*\\n+");
    private static final Pattern SENTENCE_BOUNDARY = Pattern.compile("(?<=[.!?])\\s+");
    private static final Pattern MULTIPLE_BLANK_LINES = Pattern.compile("\\n{3,}");
    private static final Pattern HORIZONTAL_WHITESPACE_RUN = Pattern.compile("[ \\t]+");

    private final int chunkSize;
    private final int chunkOverlap;

    public TextChunker(
            @Value("${app.knowledge.chunking.chunk-size:1000}") int chunkSize,
            @Value("${app.knowledge.chunking.chunk-overlap:150}") int chunkOverlap) {
        if (chunkOverlap >= chunkSize) {
            throw new IllegalStateException(
                    "app.knowledge.chunking.chunk-overlap must be smaller than app.knowledge.chunking.chunk-size");
        }
        this.chunkSize = chunkSize;
        this.chunkOverlap = chunkOverlap;
    }

    public List<ChunkResult> chunk(ExtractedText extractedText) {
        List<ChunkResult> results = new ArrayList<>();
        int chunkIndex = 0;
        for (ExtractedPage page : extractedText.pages()) {
            String normalized = normalize(page.text());
            if (normalized.isBlank()) {
                continue;
            }
            for (String chunkText : groupIntoChunks(splitParagraphs(normalized))) {
                results.add(new ChunkResult(chunkIndex++, chunkText, page.pageNumber(), estimateTokens(chunkText)));
            }
        }
        return results;
    }

    /** Collapses line-ending variants and excess whitespace without altering actual content, so a PDF/text-extraction artifact never becomes a spurious paragraph or token boundary. */
    private String normalize(String text) {
        String withUnixNewlines = text.replace("\r\n", "\n").replace("\r", "\n");
        String collapsedBlankLines = MULTIPLE_BLANK_LINES.matcher(withUnixNewlines).replaceAll("\n\n");
        String collapsedSpaces = HORIZONTAL_WHITESPACE_RUN.matcher(collapsedBlankLines).replaceAll(" ");
        return collapsedSpaces.lines().map(String::strip).reduce((a, b) -> a + "\n" + b).orElse("").strip();
    }

    private List<String> splitParagraphs(String text) {
        return PARAGRAPH_BOUNDARY.splitAsStream(text).map(String::strip).filter(s -> !s.isEmpty()).toList();
    }

    private List<String> groupIntoChunks(List<String> paragraphs) {
        List<String> chunks = new ArrayList<>();
        StringBuilder buffer = new StringBuilder();

        for (String paragraph : paragraphs) {
            for (String piece : splitIfTooLarge(paragraph)) {
                if (buffer.length() > 0 && buffer.length() + piece.length() + 2 > chunkSize) {
                    chunks.add(buffer.toString().strip());
                    String overlap = overlapTail(buffer.toString());
                    // Only seed the next chunk with overlap if doing so still leaves room for
                    // this next piece within chunkSize -- otherwise skip overlap for this one
                    // transition and start fresh. Matters only for back-to-back maximum-sized
                    // hard-split pieces (see splitIfTooLarge's last-resort branch), where there
                    // is no natural word boundary to overlap on anyway; normal paragraph/
                    // sentence-sized pieces are never close enough to chunkSize for this to
                    // trigger, so the usual overlap behavior is unaffected.
                    buffer = overlap.length() + piece.length() + 2 <= chunkSize
                            ? new StringBuilder(overlap)
                            : new StringBuilder();
                }
                if (buffer.length() > 0) {
                    buffer.append("\n\n");
                }
                buffer.append(piece);
            }
        }
        if (!buffer.toString().isBlank()) {
            chunks.add(buffer.toString().strip());
        }
        return chunks;
    }

    /** A unit (paragraph or, recursively, sentence) that alone exceeds chunkSize is split further -- never silently truncated or force-fit into one oversized chunk. */
    private List<String> splitIfTooLarge(String unit) {
        if (unit.length() <= chunkSize) {
            return List.of(unit);
        }
        List<String> sentences = SENTENCE_BOUNDARY.splitAsStream(unit).map(String::strip).filter(s -> !s.isEmpty()).toList();
        if (sentences.size() > 1) {
            List<String> result = new ArrayList<>();
            for (String sentence : sentences) {
                result.addAll(splitIfTooLarge(sentence));
            }
            return result;
        }
        // Last resort: no sentence punctuation to split on at all (e.g. a URL/code block/wall of
        // text) -- hard-split at chunkSize boundaries rather than exceed it.
        List<String> hardSplit = new ArrayList<>();
        for (int start = 0; start < unit.length(); start += chunkSize) {
            hardSplit.add(unit.substring(start, Math.min(start + chunkSize, unit.length())));
        }
        return hardSplit;
    }

    /** Word-boundary-aligned trailing slice of the just-completed chunk, seeded into the next one so context isn't lost right at a chunk edge. Deliberately bounded (not the whole previous chunk) to avoid the storage/embedding-cost blowup unbounded overlap would cause. */
    private String overlapTail(String completedChunk) {
        if (completedChunk.length() <= chunkOverlap) {
            return completedChunk;
        }
        int tailStart = completedChunk.length() - chunkOverlap;
        int wordBoundary = completedChunk.indexOf(' ', tailStart);
        return wordBoundary == -1 ? completedChunk.substring(tailStart) : completedChunk.substring(wordBoundary + 1);
    }

    /** Rough, well-known English-text approximation (~4 characters per token) -- this codebase has no real tokenizer dependency; see the class Javadoc. */
    private int estimateTokens(String text) {
        return Math.max(1, text.length() / 4);
    }
}
