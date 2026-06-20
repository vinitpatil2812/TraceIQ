package com.traceiq.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.traceiq.contract.LogEvent;
import com.traceiq.config.properties.AppProperties;
import com.traceiq.domain.IncidentDetails;
import com.traceiq.domain.Traces;
import com.traceiq.client.QdrantService;
import com.traceiq.dto.ExecutionStep;
import com.traceiq.dto.StepType;
import com.traceiq.repository.IncidentDetailsRepository;
import com.traceiq.repository.TracesRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

@Slf4j
@Service
public class AnalyzerService {

    private final ExecutionPathBuildingService executionPathBuildingService;
    private final FingerprintService fingerprintService;
    private final S3LogStore s3LogStore;
    private final IncidentDetailsRepository incidentRepo;
    private final TracesRepository tracesRepo;
    private final CodeIndexService codeIndexService;
    private final PromptAssembler promptAssembler;
    private final ClaudeClient claudeClient;
    private final QdrantService qdrantService;
    private final AppProperties appProperties;
    private final ObjectMapper objectMapper;

    public AnalyzerService(ExecutionPathBuildingService executionPathBuildingService,
                           FingerprintService fingerprintService,
                           S3LogStore s3LogStore,
                           IncidentDetailsRepository incidentRepo,
                           TracesRepository tracesRepo,
                           CodeIndexService codeIndexService,
                           PromptAssembler promptAssembler,
                           ClaudeClient claudeClient,
                           @Lazy QdrantService qdrantService,
                           AppProperties appProperties,
                           ObjectMapper objectMapper) {
        this.executionPathBuildingService = executionPathBuildingService;
        this.fingerprintService = fingerprintService;
        this.s3LogStore = s3LogStore;
        this.incidentRepo = incidentRepo;
        this.tracesRepo = tracesRepo;
        this.codeIndexService = codeIndexService;
        this.promptAssembler = promptAssembler;
        this.claudeClient = claudeClient;
        this.qdrantService = qdrantService;
        this.appProperties = appProperties;
        this.objectMapper = objectMapper;
    }

    /**
     * Main analysis pipeline. Called from TraceBufferService's analyzer executor thread.
     * All exceptions per step are caught, never fails silently without logging.
     */
    public void processAnalytics(String traceId, List<LogEvent> events) {
        log.info("Processing processAnalytics for trace {}", traceId);
        try {
            // Step 1: Reconstruct execution path
            List<ExecutionStep> path = executionPathBuildingService.buildExecutionPath(events);

            // Step 2: Extract meta from first event MDC
            String userId = "anonymous", endpoint = "unknown", httpMethod = "UNKNOWN";
            String service = "unknown", environment = "unknown";
            Long durationMs = null;

            if (!events.isEmpty()) {
                LogEvent first = events.get(0);
                LogEvent last = events.get(events.size() - 1);
                if (first.getMdc() != null) {
                    userId = first.getMdc().getOrDefault("userId", "anonymous");
                    endpoint = first.getMdc().getOrDefault("endpoint", "unknown");
                    httpMethod = first.getMdc().getOrDefault("httpMethod", "UNKNOWN");
                }
                service = first.getService() != null ? first.getService() : "unknown";
                environment = first.getEnvironment() != null ? first.getEnvironment() : "unknown";
                if (first.getTimestamp() != null && last.getTimestamp() != null) {
                    durationMs = last.getTimestamp().toEpochMilli() - first.getTimestamp().toEpochMilli();
                }
            }

            // Step 3: Find ERROR step
            ExecutionStep errorStep = path.stream()
                    .filter(s -> s.getType() == StepType.ERROR)
                    .findFirst().orElse(null);
            if (errorStep == null) {
                log.warn("No ERROR step found in trace {} — skipping analysis", traceId);
                return;
            }

            // Step 4: Fingerprint
            String fingerprint;
            try {
                fingerprint = fingerprintService.compute(errorStep);
            } catch (Exception e) {
                log.error("Fingerprint failed for trace {}: {}", traceId, e.getMessage(), e);
                return;
            }

            // Step 5: Upload to S3 (best-effort)
            String s3Key = null;
            try {
                Instant at = errorStep.getAt() != null ? errorStep.getAt() : Instant.now();
                s3Key = s3LogStore.upload(traceId, service, environment, at, events, path);
            } catch (Exception e) {
                log.warn("S3 upload failed for trace {} (continuing): {}", traceId, e.getMessage());
            }

            // Step 6: Dedup check
            int dedupWindowMinutes = appProperties.getDedup().getWindowMinutes();
            Instant dedupSince = Instant.now().minus(dedupWindowMinutes, ChronoUnit.MINUTES);
            try {
                Optional<IncidentDetails> existing =
                        incidentRepo.findByFingerprintAndLastSeenAfter(fingerprint, dedupSince);
                if (existing.isPresent()) {
                    IncidentDetails inc = existing.get();
                    incidentRepo.incrementHitCount(inc.getId(), Instant.now());
                    saveTrace(traceId, inc.getId(), userId, endpoint, httpMethod, durationMs, s3Key, errorStep);
                    log.info("Duplicate incident {} for trace {} — incremented hitCount", inc.getId(), traceId);
                    return;
                }
            } catch (Exception e) {
                log.error("Dedup check failed for trace {}: {}", traceId, e.getMessage(), e);
                return;
            }

            // Step 7: Enrich with code index
            try {
                codeIndexService.resolveSteps(path, service);
            } catch (Exception e) {
                log.warn("Code enrichment failed for trace {} (continuing): {}", traceId, e.getMessage());
            }

            // Step 8: Assemble prompt + call Claude
            String prompt;
            try {
                prompt = promptAssembler.assemble(endpoint, httpMethod, userId, service, environment, durationMs, path);
            } catch (Exception e) {
                log.error("Prompt assembly failed for trace {}: {}", traceId, e.getMessage(), e);
                return;
            }

            ClaudeAnalysis analysis;
            try {
                analysis = claudeClient.analyze(prompt);
            } catch (Exception e) {
                log.error("Claude analysis failed for trace {}: {}", traceId, e.getMessage(), e);
                ClaudeAnalysis fallback = new ClaudeAnalysis();
                fallback.setSummary("AI analysis failed: " + e.getMessage());
                fallback.setSeverity("MEDIUM");
                analysis = fallback;
            }

            // Step 9: Serialize enriched path (with source code stripped for storage efficiency)
            String pathJson = null;
            try {
                pathJson = objectMapper.writeValueAsString(path);
            } catch (Exception e) {
                log.warn("Failed to serialize execution path for trace {}: {}", traceId, e.getMessage());
            }

            // Step 10: Save incident + trace in a single transaction (spec §8 steps 8-9)
            IncidentDetails savedIncident = null;
            try {
                savedIncident = saveIncidentAndTrace(traceId, fingerprint, service, environment,
                        errorStep, analysis, pathJson, durationMs, userId, endpoint, httpMethod, s3Key);
            } catch (Exception e) {
                log.error("Failed to save incident/trace for trace {}: {}", traceId, e.getMessage(), e);
                return;
            }

            // Step 11: Embed + Qdrant (best-effort)
            final IncidentDetails finalIncident = savedIncident;
            try {
                qdrantService.upsert(finalIncident);
            } catch (Exception e) {
                log.warn("Qdrant upsert failed for incident {} (continuing): {}", finalIncident.getId(), e.getMessage());
            }

            log.info("Analysis complete for trace {} → incident {}", traceId, savedIncident.getId());
        } catch (Exception e) {
            log.error("Error occurred while processing analysis for trace {}: {}", traceId, e.getMessage(), e);
        }
    }

    /**
     * Saves both the IncidentDetails and the linked Trace in a single transaction.
     * Spec §8: "Steps 8–9 in one @Transactional method."
     */
    @Transactional
    protected IncidentDetails saveIncidentAndTrace(String traceId, String fingerprint,
                                                    String service, String environment,
                                                    ExecutionStep errorStep, ClaudeAnalysis analysis,
                                                    String pathJson, Long durationMs,
                                                    String userId, String endpoint,
                                                    String httpMethod, String s3Key) {
        Instant now = Instant.now();

        IncidentDetails incident = IncidentDetails.builder()
                .fingerprint(fingerprint)
                .service(service)
                .environment(environment)
                .exceptionClass(errorStep.getExceptionClass())
                .aiSummary(analysis.getSummary())
                .rootCause(analysis.getRootCause())
                .suggestedFix(analysis.getSuggestedFix())
                .severity(analysis.getSeverity())
                .businessFlow(analysis.getBusinessFlow())
                .suspectMethodKey(analysis.getSuspectMethodKey())
                .executionPathJson(pathJson)
                .hitCount(1)
                .firstSeen(now)
                .lastSeen(now)
                .status("OPEN")
                .build();
        IncidentDetails saved = incidentRepo.save(incident);

        Instant errorAt = errorStep.getAt() != null ? errorStep.getAt() : now;
        Traces trace = Traces.builder()
                .traceId(traceId)
                .incidentId(saved.getId())
                .userId(userId)
                .endpoint(endpoint)
                .httpMethod(httpMethod)
                .durationMs(durationMs)
                .s3Path(s3Key != null ? s3Key : "")
                .errorAt(errorAt)
                .build();
        tracesRepo.save(trace);

        return saved;
    }

    /** Used for duplicate traces — saves only the trace row, linking to an existing incident. */
    @Transactional
    protected void saveTrace(String traceId, Long incidentId, String userId, String endpoint,
                              String httpMethod, Long durationMs, String s3Key, ExecutionStep errorStep) {
        Instant errorAt = errorStep != null && errorStep.getAt() != null ? errorStep.getAt() : Instant.now();
        Traces trace = Traces.builder()
                .traceId(traceId)
                .incidentId(incidentId)
                .userId(userId)
                .endpoint(endpoint)
                .httpMethod(httpMethod)
                .durationMs(durationMs)
                .s3Path(s3Key != null ? s3Key : "")
                .errorAt(errorAt)
                .build();
        tracesRepo.save(trace);
    }
}
