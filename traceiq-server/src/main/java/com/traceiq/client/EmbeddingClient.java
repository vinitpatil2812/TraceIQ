package com.traceiq.client;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.traceiq.config.properties.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class EmbeddingClient {

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final String model;

    public EmbeddingClient(AppProperties props, ObjectMapper objectMapper,
                           @Value("${OPENAI_API_KEY:}") String apiKey) {
        this.objectMapper = objectMapper;
        this.model = props.getEmbedding().getModel();
        this.restClient = RestClient.builder()
                .baseUrl("https://api.openai.com/v1/embeddings")
                .defaultHeader("Authorization", "Bearer " + apiKey)
                .defaultHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    /**
     * Returns a 1536-dim float vector for the given text.
     * Retries 3x with 1/2/4s backoff on failure.
     */
    public List<Float> embed(String text) {
        int[] backoff = {1, 2, 4};
        Exception lastEx = null;
        for (int attempt = 0; attempt <= backoff.length; attempt++) {
            if (attempt > 0) {
                try { Thread.sleep(Duration.ofSeconds(backoff[attempt - 1]).toMillis()); }
                catch (InterruptedException ie) { Thread.currentThread().interrupt(); break; }
            }
            try {
                return callEmbedding(text);
            } catch (Exception e) {
                lastEx = e;
                log.warn("Embedding attempt {} failed: {}", attempt + 1, e.getMessage());
            }
        }
        throw new RuntimeException("Embedding failed after retries: "
                + (lastEx != null ? lastEx.getMessage() : "unknown"), lastEx);
    }

    @SuppressWarnings("unchecked")
    private List<Float> callEmbedding(String text) throws Exception {
        String json = restClient.post()
                .body(Map.of("model", model, "input", text))
                .retrieve()
                .body(String.class);
        Map<String, Object> response = objectMapper.readValue(json, new TypeReference<>() {});
        List<Map<String, Object>> data = (List<Map<String, Object>>) response.get("data");
        List<Double> raw = (List<Double>) data.get(0).get("embedding");
        return raw.stream().map(Double::floatValue).toList();
    }
}
