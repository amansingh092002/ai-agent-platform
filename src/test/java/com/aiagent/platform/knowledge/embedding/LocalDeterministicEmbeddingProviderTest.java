package com.aiagent.platform.knowledge.embedding;

import static org.assertj.core.api.Assertions.assertThat;

import com.aiagent.platform.knowledge.EmbeddingProviderType;
import org.junit.jupiter.api.Test;

class LocalDeterministicEmbeddingProviderTest {

    private final LocalDeterministicEmbeddingProvider provider = new LocalDeterministicEmbeddingProvider();

    @Test
    void reportsTheLocalProviderTypeAndTheConfiguredDimensionCount() {
        assertThat(provider.getProviderType()).isEqualTo(EmbeddingProviderType.LOCAL);
        assertThat(provider.generateEmbedding("hello world").vector()).hasSize(EmbeddingProvider.DIMENSIONS);
    }

    @Test
    void isFullyDeterministicForTheSameInput() {
        float[] first = provider.generateEmbedding("The return policy allows 30 day returns.").vector();
        float[] second = provider.generateEmbedding("The return policy allows 30 day returns.").vector();

        assertThat(first).isEqualTo(second);
    }

    @Test
    void producesANormalizedVector() {
        float[] vector = provider.generateEmbedding("Some reasonably long piece of text to embed.").vector();

        double sumOfSquares = 0;
        for (float v : vector) {
            sumOfSquares += (double) v * v;
        }
        assertThat(Math.sqrt(sumOfSquares)).isCloseTo(1.0, org.assertj.core.data.Offset.offset(0.001));
    }

    @Test
    void textSharingVocabularyIsMoreSimilarThanUnrelatedText() {
        float[] query = provider.generateEmbedding("What is your return policy for defective items?").vector();
        float[] related = provider.generateEmbedding("Our return policy allows returns of defective items within 30 days.").vector();
        float[] unrelated = provider.generateEmbedding("The quarterly financial results exceeded analyst expectations significantly.").vector();

        double similarityToRelated = cosineSimilarity(query, related);
        double similarityToUnrelated = cosineSimilarity(query, unrelated);

        assertThat(similarityToRelated).isGreaterThan(similarityToUnrelated);
    }

    @Test
    void identicalTextHasSimilarityOfApproximatelyOneToItself() {
        float[] vector = provider.generateEmbedding("Identical text for self-similarity check.").vector();

        assertThat(cosineSimilarity(vector, vector)).isCloseTo(1.0, org.assertj.core.data.Offset.offset(0.001));
    }

    @Test
    void emptyTextProducesAZeroVectorWithoutThrowing() {
        float[] vector = provider.generateEmbedding("").vector();

        for (float v : vector) {
            assertThat(v).isZero();
        }
    }

    @Test
    void batchGenerationProducesTheSameResultsAsIndividualCalls() {
        var batch = provider.generateEmbeddings(java.util.List.of("first text", "second text"));
        var individualFirst = provider.generateEmbedding("first text");
        var individualSecond = provider.generateEmbedding("second text");

        assertThat(batch.get(0).vector()).isEqualTo(individualFirst.vector());
        assertThat(batch.get(1).vector()).isEqualTo(individualSecond.vector());
    }

    private double cosineSimilarity(float[] a, float[] b) {
        double dot = 0;
        double normA = 0;
        double normB = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            normA += (double) a[i] * a[i];
            normB += (double) b[i] * b[i];
        }
        if (normA == 0 || normB == 0) {
            return 0;
        }
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }
}
