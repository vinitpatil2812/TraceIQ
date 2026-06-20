package com.traceiq.dto;

import lombok.Data;

import java.util.List;

@Data
public class IndexJobStatus {
    public enum Status { RUNNING, COMPLETED, FAILED }

    private Status status = Status.RUNNING;
    private int filesProcessed;
    private int methodsIndexed;
    private List<String> errors;
}
