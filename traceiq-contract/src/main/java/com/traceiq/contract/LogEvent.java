package com.traceiq.contract;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class LogEvent {

    private String traceId;
    private String service;
    private String environment;
    private Instant timestamp;
    private long seq;
    private String level;
    private String loggerName;
    private String threadName;
    private String methodName;
    private Integer lineNumber;
    private String message;
    private String stackTrace;
    private Map<String, String> mdc;
    /** null | "TIQ_ENTRY" | "TIQ_EXIT" | "TIQ_SQL" */
    private String marker;
    /** JSON payload for marker events; null otherwise */
    private String structured;
}
