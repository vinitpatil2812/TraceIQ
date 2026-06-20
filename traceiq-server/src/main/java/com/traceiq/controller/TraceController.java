package com.traceiq.controller;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.traceiq.contract.LogEvent;
import com.traceiq.client.S3LogStore;
import com.traceiq.domain.IncidentDetails;
import com.traceiq.domain.Traces;
import com.traceiq.dto.ExecutionStep;
import com.traceiq.repository.IncidentDetailsRepository;
import com.traceiq.repository.TracesRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/traces")
public class TraceController {

    private final TracesRepository tracesRepo;
    private final IncidentDetailsRepository incidentRepo;
    private final S3LogStore s3LogStore;
    private final ObjectMapper objectMapper;

    @GetMapping("/{traceId}")
    public ResponseEntity<Map<String, Object>> getTrace(
            @PathVariable String traceId,
            @RequestParam(defaultValue = "true") boolean includeRawLogs) {

        log.info("Received request to get trace: {}", traceId);

        Traces trace = tracesRepo.findByTraceId(traceId)
                .orElseThrow(() -> new EntityNotFoundException("Trace not found: " + traceId));

        IncidentDetails incident = incidentRepo.findById(trace.getIncidentId())
                .orElseThrow(() -> new EntityNotFoundException("Incident not found: " + trace.getIncidentId()));

        List<ExecutionStep> executionPath = Collections.emptyList();
        if (incident.getExecutionPathJson() != null) {
            try {
                executionPath = objectMapper.readValue(incident.getExecutionPathJson(),
                        new TypeReference<>() {});
            } catch (Exception ignored) {}
        }

        List<LogEvent> rawLogs = Collections.emptyList();
        if (includeRawLogs && trace.getS3Path() != null && !trace.getS3Path().isBlank()) {
            try {
                S3LogStore.S3TraceData data = s3LogStore.download(trace.getS3Path());
                rawLogs = data.events();
            } catch (Exception ignored) {}
        }

        Map<String, Object> incidentMap = new LinkedHashMap<>();
        incidentMap.put("id", incident.getId());
        incidentMap.put("summary", incident.getAiSummary());
        incidentMap.put("rootCause", incident.getRootCause());
        incidentMap.put("suggestedFix", incident.getSuggestedFix());
        incidentMap.put("severity", incident.getSeverity());
        incidentMap.put("businessFlow", incident.getBusinessFlow());
        incidentMap.put("status", incident.getStatus());
        incidentMap.put("hitCount", incident.getHitCount());
        incidentMap.put("firstSeen", incident.getFirstSeen());
        incidentMap.put("lastSeen", incident.getLastSeen());

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("traceId", trace.getTraceId());
        response.put("endpoint", trace.getEndpoint());
        response.put("httpMethod", trace.getHttpMethod());
        response.put("userId", trace.getUserId());
        response.put("durationMs", trace.getDurationMs());
        response.put("errorAt", trace.getErrorAt());
        response.put("incident", incidentMap);
        response.put("executionPath", executionPath);
        response.put("rawLogs", rawLogs);

        return ResponseEntity.ok(response);
    }
}
