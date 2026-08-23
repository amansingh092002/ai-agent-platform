package com.aiagent.platform.knowledge.embedding;

import com.aiagent.platform.knowledge.EmbeddingProviderType;
import java.util.regex.Pattern;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * A real, network-free, fully deterministic embedding function -- active on every profile except
 * {@code prod} (see {@link OpenAiEmbeddingProvider}, the real network-backed implementation used
 * there), mirroring {@code LoggingPasswordResetEmailSender}/{@code SmtpPasswordResetEmailSender}'s
 * established split exactly: a genuinely working, non-production implementation for local
 * development and this codebase's own test suite, so the entire RAG pipeline (chunking,
 * embedding, vector storage, similarity search, ranking, grounded-context injection) is provable
 * end-to-end without any API key or network access.
 *
 * <p>Uses the hashing trick (bag-of-words term hashing into a fixed-width vector, L2-normalized)
 * -- the same well-known technique behind e.g. scikit-learn's {@code HashingVectorizer}. This is
 * NOT a substitute for a real neural embedding model's semantic quality; it is deterministic and
 * genuinely puts text sharing vocabulary closer together (by cosine similarity) than unrelated
 * text, which is exactly what's needed to prove retrieval ranking works correctly without a real
 * provider. {@link String#hashCode()}'s algorithm is specified by the Java Language
 * Specification, so this is stable across JVM versions/vendors, not merely "usually consistent."
 */
@Component
@Profile("!prod")
public class LocalDeterministicEmbeddingProvider implements EmbeddingProvider {

    private static final String MODEL = "local-hashing-v1";
    private static final Pattern WORD_BOUNDARY = Pattern.compile("[^\\p{L}\\p{N}]+");

    @Override
    public EmbeddingProviderType getProviderType() {
        return EmbeddingProviderType.LOCAL;
    }

    @Override
    public String getModel() {
        return MODEL;
    }

    @Override
    public EmbeddingResult generateEmbedding(String text) {
        float[] vector = new float[DIMENSIONS];
        String[] words = WORD_BOUNDARY.split(text.toLowerCase());

        for (String word : words) {
            if (word.isEmpty()) {
                continue;
            }
            int hash = word.hashCode();
            int index = Math.floorMod(hash, DIMENSIONS);
            float sign = ((hash >> 1) & 1) == 0 ? 1f : -1f;
            vector[index] += sign;
        }

        normalizeInPlace(vector);
        return new EmbeddingResult(vector, estimateTokens(text));
    }

    private void normalizeInPlace(float[] vector) {
        double sumOfSquares = 0;
        for (float value : vector) {
            sumOfSquares += (double) value * value;
        }
        if (sumOfSquares == 0) {
            return;
        }
        float norm = (float) Math.sqrt(sumOfSquares);
        for (int i = 0; i < vector.length; i++) {
            vector[i] /= norm;
        }
    }

    /** Same rough ~4-characters-per-token approximation as {@code TextChunker} -- no real tokenizer dependency exists in this codebase. */
    private int estimateTokens(String text) {
        return Math.max(1, text.length() / 4);
    }
}
