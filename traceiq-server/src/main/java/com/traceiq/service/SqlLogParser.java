package com.traceiq.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Parses TIQ_SQL structured JSON payload. No Spring dependencies.
 */
public class SqlLogParser {

    private final ObjectMapper mapper;

    public SqlLogParser(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public record SqlInfo(String sql, Object params, Long durationMs, Object rows) {}

    /** Parse TIQ_SQL JSON → SqlInfo. Returns null on parse failure. */
    public SqlInfo parseSql(String structured) {
        if (structured == null || structured.isBlank()) return null;
        try {
            Map<String, Object> map = mapper.readValue(structured, new TypeReference<>() {});
            String sql = (String) map.get("sql");
            Object params = map.get("params");
            Long durationMs = map.get("durationMs") instanceof Number n ? n.longValue() : null;
            Object rows = map.get("rows");
            return new SqlInfo(sql, params, durationMs, rows);
        } catch (Exception e) {
            return null;
        }
    }
}
