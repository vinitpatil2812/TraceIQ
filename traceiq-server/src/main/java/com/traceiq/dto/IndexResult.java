package com.traceiq.dto;

import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class IndexResult {
    private String repoName;
    private int filesProcessed;
    private int methodsIndexed;
    private List<String> errors;
}
