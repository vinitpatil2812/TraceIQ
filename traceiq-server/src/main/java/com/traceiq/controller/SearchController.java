package com.traceiq.controller;

import com.traceiq.domain.IncidentDetails;
import com.traceiq.domain.Traces;
import com.traceiq.client.QdrantService;
import com.traceiq.dto.SearchFilters;
import com.traceiq.dto.SearchHit;
import com.traceiq.repository.IncidentDetailsRepository;
import com.traceiq.repository.TracesRepository;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/search")
public class SearchController {

    private final QdrantService qdrantService;
    private final IncidentDetailsRepository incidentRepo;
    private final TracesRepository tracesRepo;

    @PostMapping
    public ResponseEntity<List<Map<String, Object>>> search(@RequestBody SearchRequest request) {
        if (request.getQuery() == null || request.getQuery().isBlank()) {
            throw new IllegalArgumentException("Query must not be blank");
        }
        log.info("Received request to search incidents: query={}", request.getQuery());
        int limit = request.getLimit() != null ? request.getLimit() : 10;

        List<SearchHit> hits = qdrantService.search(request.getQuery(), request.getFilters(), limit);

        List<Map<String, Object>> results = new ArrayList<>();
        for (SearchHit hit : hits) {
            if (hit.getIncidentId() == null) continue;
            Optional<IncidentDetails> incOpt = incidentRepo.findById(hit.getIncidentId());
            if (incOpt.isEmpty()) continue;
            IncidentDetails inc = incOpt.get();

            Optional<Traces> latestTrace = tracesRepo.findTopByIncidentIdOrderByErrorAtDesc(inc.getId());

            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("score", hit.getScore());
            entry.put("incidentId", inc.getId());
            entry.put("service", inc.getService());
            entry.put("environment", inc.getEnvironment());
            entry.put("severity", inc.getSeverity());
            entry.put("status", inc.getStatus());
            entry.put("summary", inc.getAiSummary());
            entry.put("rootCause", inc.getRootCause());
            entry.put("businessFlow", inc.getBusinessFlow());
            entry.put("hitCount", inc.getHitCount());
            entry.put("firstSeen", inc.getFirstSeen());
            entry.put("lastSeen", inc.getLastSeen());
            latestTrace.ifPresent(t -> entry.put("latestTraceId", t.getTraceId()));
            results.add(entry);
        }

        return ResponseEntity.ok(results);
    }

    @Data
    @NoArgsConstructor
    public static class SearchRequest {
        private String query;
        private SearchFilters filters;
        private Integer limit;
    }
}
