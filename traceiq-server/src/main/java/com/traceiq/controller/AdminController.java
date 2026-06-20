package com.traceiq.controller;

import com.traceiq.service.CodeIndexService;
import com.traceiq.dto.IndexJobStatus;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/admin")
public class AdminController {

    private final CodeIndexService codeIndexService;

    @PostMapping("/reindex")
    public ResponseEntity<Map<String, String>> startReindex() {
        log.info("Received request to start reindex");
        String jobId = codeIndexService.startIndexing();
        return ResponseEntity.accepted().body(Map.of("jobId", jobId));
    }

    @GetMapping("/reindex/{jobId}")
    public ResponseEntity<Map<String, Object>> getReindexStatus(@PathVariable String jobId) {
        log.info("Received request to get reindex status: jobId={}", jobId);
        IndexJobStatus status = codeIndexService.getJobStatus(jobId)
                .orElseThrow(() -> new EntityNotFoundException("Job not found: " + jobId));

        return ResponseEntity.ok(Map.of(
                "status", status.getStatus().name(),
                "filesProcessed", status.getFilesProcessed(),
                "methodsIndexed", status.getMethodsIndexed(),
                "errors", status.getErrors() != null ? status.getErrors() : java.util.List.of()
        ));
    }
}
