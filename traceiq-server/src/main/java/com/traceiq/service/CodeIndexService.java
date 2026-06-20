package com.traceiq.service;

import com.traceiq.config.properties.AppProperties;
import com.traceiq.domain.CodeChunk;
import com.traceiq.dto.ExecutionStep;
import com.traceiq.dto.StepType;
import com.traceiq.repository.CodeChunkRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class CodeIndexService {

    private final CodeChunkRepository codeChunkRepository;
    private final JavaSourceIndexer javaSourceIndexer;
    private final AppProperties appProperties;
    private final Map<String, IndexJobStatus> jobs = new ConcurrentHashMap<>();

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        if (appProperties.getCodeindex().isIndexOnStartup()) {
            log.info("Starting code index on startup...");
            Thread.ofVirtual().start(this::runIndexing);
        }
    }

    public String startIndexing() {
        String jobId = UUID.randomUUID().toString();
        IndexJobStatus status = new IndexJobStatus();
        jobs.put(jobId, status);
        Thread.ofVirtual().start(() -> {
            try {
                runIndexingWithStatus(status);
            } catch (Exception e) {
                status.setStatus(IndexJobStatus.Status.FAILED);
                status.setErrors(List.of(e.getMessage()));
            }
        });
        return jobId;
    }

    public Optional<IndexJobStatus> getJobStatus(String jobId) {
        return Optional.ofNullable(jobs.get(jobId));
    }

    private void runIndexing() {
        runIndexingWithStatus(new IndexJobStatus());
    }

    private void runIndexingWithStatus(IndexJobStatus status) {
        int totalFiles = 0;
        int totalMethods = 0;
        List<String> allErrors = new ArrayList<>();

        for (AppProperties.RepoConfig repo : appProperties.getCodeindex().getRepos()) {
            try {
                IndexResult result = javaSourceIndexer.indexRepo(repo);
                totalFiles += result.getFilesProcessed();
                totalMethods += result.getMethodsIndexed();
                allErrors.addAll(result.getErrors());
                log.info("Indexed repo={} files={} methods={}",
                        repo.getName(), result.getFilesProcessed(), result.getMethodsIndexed());
            } catch (Exception e) {
                allErrors.add("Repo " + repo.getName() + " failed: " + e.getMessage());
                log.error("Failed to index repo {}: {}", repo.getName(), e.getMessage());
            }
        }

        status.setFilesProcessed(totalFiles);
        status.setMethodsIndexed(totalMethods);
        status.setErrors(allErrors);
        status.setStatus(allErrors.isEmpty() ? IndexJobStatus.Status.COMPLETED : IndexJobStatus.Status.FAILED);
    }

    /**
     * Enriches METHOD and ERROR steps with source code from the code index.
     */
    public void resolveSteps(List<ExecutionStep> steps, String service) {
        for (ExecutionStep step : steps) {
            if (step.getType() != StepType.METHOD && step.getType() != StepType.ERROR) continue;

            String fqcn = step.getFqcn();
            String method = step.getMethod();
            if (fqcn == null || method == null) continue;

            // Build method key from available info
            String paramTypes = buildParamTypes(step);
            String methodKey = fqcn + "#" + method + "(" + paramTypes + ")";

            // 1. Exact match
            Optional<CodeChunk> exact = codeChunkRepository.findByServiceAndMethodKey(service, methodKey);
            if (exact.isPresent()) {
                enrich(step, exact.get());
                continue;
            }

            // 2. Fallback: by fqcn + method name
            List<CodeChunk> candidates = codeChunkRepository.findByServiceAndFqcnAndMethodName(service, fqcn, method);
            if (candidates.isEmpty()) continue;
            if (candidates.size() == 1) {
                enrich(step, candidates.get(0));
                continue;
            }

            // Multiple overloads: pick by argument count
            int argCount = step.getArgs() != null ? step.getArgs().size() : 0;
            Optional<CodeChunk> byArgCount = candidates.stream()
                    .filter(c -> countParams(c.getParamTypes()) == argCount)
                    .findFirst();
            if (byArgCount.isPresent()) {
                enrich(step, byArgCount.get());
            } else {
                // Ambiguous: take first and flag
                enrich(step, candidates.get(0));
                step.setOverloadAmbiguous(true);
            }
        }
    }

    private String buildParamTypes(ExecutionStep step) {
        // Use argTypes extracted from TIQ_ENTRY structured JSON for exact key matching.
        // Falls back to empty string (triggers fqcn+method fallback lookup) if not available.
        if (step.getArgTypes() == null || step.getArgTypes().isEmpty()) return "";
        return String.join(",", step.getArgTypes());
    }

    private int countParams(String paramTypes) {
        if (paramTypes == null || paramTypes.isBlank()) return 0;
        return paramTypes.split(",").length;
    }

    private void enrich(ExecutionStep step, CodeChunk chunk) {
        step.setSourceCode(chunk.getSourceCode());
        step.setFilePath(chunk.getFilePath());
        step.setStartLine(chunk.getStartLine());
        step.setEndLine(chunk.getEndLine());
        step.setLastCommitId(chunk.getLastCommitId());
        step.setLastCommitAuthor(chunk.getLastCommitAuthor());
        step.setLastCommitAt(chunk.getLastCommitAt());
        step.setLastCommitMessage(chunk.getLastCommitMessage());
    }
}
