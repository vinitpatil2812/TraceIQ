package com.traceiq.dto;

import lombok.Data;

import java.util.List;

@Data
public class SearchFilters {
    private String service;
    private String environment;
    private List<String> severity;
    private List<String> status;
}
