package com.traceiq.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ExecutionStep {

    int sequence;
    StepType type;
    String fqcn;
    String method;
    Map<String, Object> args;
    /** Simple type names from TIQ_ENTRY structured JSON e.g. ["String", "BigDecimal"] */
    List<String> argTypes;
    Long durationMs;
    String outcome;
    String sql;
    List<List<Object>> sqlParams;
    Integer depth;
    String logMessage;
    String exceptionClass;
    String exceptionMessage;
    String stackTraceTopFrames;
    Instant at;

    @Builder.Default
    int repeatCount = 1;

    @Builder.Default
    boolean inferredFromStackTrace = false;

    @Builder.Default
    boolean overloadAmbiguous = false;

    // Code enrichment fields (populated by CodeIndexService)
    String sourceCode;
    String filePath;
    Integer startLine;
    Integer endLine;
    String lastCommitId;
    String lastCommitAuthor;
    Instant lastCommitAt;
    String lastCommitMessage;
}
