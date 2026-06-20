package com.traceiq.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class ClaudeAnalysis {
    private String summary;
    private String rootCause;
    private String suggestedFix;
    private String severity;
    private String businessFlow;
    private String suspectMethodKey;
    private Double confidence;
}
