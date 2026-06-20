package com.traceiq.client;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.traceiq.config.properties.AppProperties;
import com.traceiq.domain.IncidentDetails;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.*;

@Slf4j
@Service
public class QdrantService {

    private final RestClient restClient;
    private final EmbeddingClient embeddingClient;
    private final ObjectMapper objectMapper;
    private final String collectionName;

    public QdrantService(AppProperties props, EmbeddingClient embeddingClient, ObjectMapper objectMapper) {
        this.embeddingClient = embeddingClient;
        this.objectMapper = objectMapper;
        this.collectionName = props.getQdrant().getCollection();
        this.restClient = RestClient.builder()
                .baseUrl(props.getQdrant().getUrl())
                .defaultHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    @PostConstruct
    public void ensureCollection() {
        try {
            Map<String, Object> vectors = Map.of("size", 1536, "distance", "Cosine");
            Map<String, Object> body = Map.of("vectors", vectors);
            restClient.put()
                    .uri("/collections/" + collectionName)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
            log.info("Qdrant collection '{}' ensured", collectionName);
        } catch (Exception e) {
            // 409 = already exists — that's fine
            log.debug("ensureCollection: {}", e.getMessage());
        }
    }

    public void upsert(IncidentDetails incident) {
        String inputText = buildEmbeddingText(incident);
        List<Float> vector = embeddingClient.embed(inputText);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("incident_id", incident.getId());
        payload.put("service", incident.getService());
        payload.put("environment", incident.getEnvironment());
        payload.put("severity", incident.getSeverity());
        payload.put("status", incident.getStatus());
        payload.put("root_cause", incident.getRootCause());
        payload.put("business_flow", incident.getBusinessFlow());
        payload.put("exception_class", incident.getExceptionClass());
        payload.put("last_seen", incident.getLastSeen() != null ? incident.getLastSeen().toString() : null);

        Map<String, Object> point = new LinkedHashMap<>();
        point.put("id", incident.getId());
        point.put("vector", vector);
        point.put("payload", payload);

        Map<String, Object> body = Map.of("points", List.of(point));
        restClient.post()
                .uri("/collections/" + collectionName + "/points/upsert")
                .body(body)
                .retrieve()
                .toBodilessEntity();
    }

    @SuppressWarnings("unchecked")
    public List<SearchHit> search(String queryText, SearchFilters filters, int limit) {
        List<Float> vector = embeddingClient.embed(queryText);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("vector", vector);
        body.put("limit", limit);
        body.put("with_payload", true);

        Map<String, Object> qdrantFilter = buildFilter(filters);
        if (!qdrantFilter.isEmpty()) {
            body.put("filter", qdrantFilter);
        }

        try {
            String json = restClient.post()
                    .uri("/collections/" + collectionName + "/points/search")
                    .body(body)
                    .retrieve()
                    .body(String.class);

            Map<String, Object> response = objectMapper.readValue(json, new TypeReference<>() {});
            List<Map<String, Object>> results = (List<Map<String, Object>>) response.get("result");
            List<SearchHit> hits = new ArrayList<>();
            if (results != null) {
                for (Map<String, Object> r : results) {
                    SearchHit hit = new SearchHit();
                    Map<String, Object> payload = (Map<String, Object>) r.get("payload");
                    if (payload != null && payload.get("incident_id") instanceof Number n) {
                        hit.setIncidentId(n.longValue());
                    }
                    if (r.get("score") instanceof Number s) {
                        hit.setScore(s.doubleValue());
                    }
                    hits.add(hit);
                }
            }
            return hits;
        } catch (Exception e) {
            log.error("Qdrant search failed: {}", e.getMessage(), e);
            return Collections.emptyList();
        }
    }

    public void updateStatus(Long incidentId, String newStatus) {
        Map<String, Object> body = Map.of(
                "payload", Map.of("status", newStatus),
                "points", List.of(incidentId)
        );
        restClient.post()
                .uri("/collections/" + collectionName + "/points/payload")
                .body(body)
                .retrieve()
                .toBodilessEntity();
    }

    private String buildEmbeddingText(IncidentDetails incident) {
        return (incident.getAiSummary() != null ? incident.getAiSummary() : "")
                + "\nRoot cause: " + (incident.getRootCause() != null ? incident.getRootCause() : "")
                + "\nService: " + (incident.getService() != null ? incident.getService() : "")
                + "\nException: " + (incident.getExceptionClass() != null ? incident.getExceptionClass() : "")
                + "\nFlow: " + (incident.getBusinessFlow() != null ? incident.getBusinessFlow() : "");
    }

    private Map<String, Object> buildFilter(SearchFilters filters) {
        if (filters == null) return Collections.emptyMap();
        List<Map<String, Object>> must = new ArrayList<>();

        if (filters.getService() != null) {
            must.add(matchCondition("service", filters.getService()));
        }
        if (filters.getEnvironment() != null) {
            must.add(matchCondition("environment", filters.getEnvironment()));
        }
        if (filters.getSeverity() != null && !filters.getSeverity().isEmpty()) {
            must.add(Map.of("should", filters.getSeverity().stream()
                    .map(s -> matchCondition("severity", s)).toList()));
        }
        if (filters.getStatus() != null && !filters.getStatus().isEmpty()) {
            must.add(Map.of("should", filters.getStatus().stream()
                    .map(s -> matchCondition("status", s)).toList()));
        }

        return must.isEmpty() ? Collections.emptyMap() : Map.of("must", must);
    }

    private Map<String, Object> matchCondition(String key, String value) {
        return Map.of("key", key, "match", Map.of("value", value));
    }
}
