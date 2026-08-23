package com.aiagent.platform.knowledge.embedding;

import com.aiagent.platform.knowledge.EmbeddingProviderType;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Real, network-backed OpenAI embeddings integration -- active only on {@code prod} (see {@link
 * LocalDeterministicEmbeddingProvider} for every other profile). Unlike {@code
 * OpenAiLlmProvider}/{@code AnthropicLlmProvider} (whose {@code complete()} methods are
 * deliberately stubbed, real HTTP integration explicitly out of scope for a prior phase), the
 * embeddings API is a genuinely small surface -- one POST, one flat JSON response -- so this
 * phase implements the real call rather than adding a second stubbed integration.
 *
 * <p>The API key is read from the {@code OPENAI_API_KEY} environment variable (never from
 * {@code application.yaml}, never logged, never exposed via any response), exactly matching
 * {@code OpenAiLlmProvider}'s established pattern.
 */
@Component
@Profile("prod")
public class OpenAiEmbeddingProvider implements EmbeddingProvider {

    private static final String MODEL = "text-embedding-3-small";
    private static final String ENDPOINT = "https://api.openai.com/v1/embeddings";

    /** Deliberately private and never exposed via any getter, log statement, or API response. */
    private final String apiKey;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public OpenAiEmbeddingProvider(@Value("${OPENAI_API_KEY:}") String apiKey, ObjectMapper objectMapper) {
        this.apiKey = apiKey;
        this.restClient = RestClient.create();
        this.objectMapper = objectMapper;
    }

    @Override
    public EmbeddingProviderType getProviderType() {
        return EmbeddingProviderType.OPENAI;
    }

    @Override
    public String getModel() {
        return MODEL;
    }

    @Override
    public EmbeddingResult generateEmbedding(String text) {
        return generateEmbeddings(List.of(text)).get(0);
    }

    @Override
    public List<EmbeddingResult> generateEmbeddings(List<String> texts) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new EmbeddingProviderException(EmbeddingProviderType.OPENAI, "OPENAI_API_KEY is not configured");
        }
        if (texts.isEmpty()) {
            return List.of();
        }

        String responseBody;
        try {
            responseBody = restClient.post()
                    .uri(ENDPOINT)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("model", MODEL, "input", texts))
                    .retrieve()
                    .body(String.class);
        } catch (RestClientException ex) {
            throw new EmbeddingProviderException(EmbeddingProviderType.OPENAI, "Embedding request failed", ex);
        }

        return parseEmbeddings(responseBody, texts);
    }

    private List<EmbeddingResult> parseEmbeddings(String responseBody, List<String> originalTexts) {
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            JsonNode data = root.get("data");
            if (data == null || !data.isArray() || data.size() != originalTexts.size()) {
                throw new EmbeddingProviderException(
                        EmbeddingProviderType.OPENAI, "Unexpected embeddings response shape");
            }

            List<EmbeddingResult> results = new ArrayList<>(data.size());
            for (int i = 0; i < data.size(); i++) {
                JsonNode embeddingNode = data.get(i).get("embedding");
                float[] vector = new float[DIMENSIONS];
                for (int d = 0; d < DIMENSIONS && d < embeddingNode.size(); d++) {
                    vector[d] = (float) embeddingNode.get(d).asDouble();
                }
                // Estimated rather than parsed from the response's own "usage" block -- a single
                // reported total for the whole batch does not cleanly map back to one count per
                // input text, and this keeps the same estimation approach every embedding
                // provider (including the local one) already uses consistently.
                results.add(new EmbeddingResult(vector, Math.max(1, originalTexts.get(i).length() / 4)));
            }
            return results;
        } catch (EmbeddingProviderException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new EmbeddingProviderException(EmbeddingProviderType.OPENAI, "Unable to parse embeddings response", ex);
        }
    }
}
