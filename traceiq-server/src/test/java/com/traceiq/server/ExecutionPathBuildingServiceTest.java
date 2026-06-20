package com.traceiq.server;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.traceiq.contract.LogEvent;
import com.traceiq.contract.LogEventMarkers;
import com.traceiq.server.path.ExecutionPathBuilder;
import com.traceiq.server.path.ExecutionStep;
import com.traceiq.server.path.StepType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;

class ExecutionPathBuildingServiceTest {

    private ExecutionPathBuilder builder;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setup() {
        objectMapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        builder = new ExecutionPathBuilder(objectMapper, List.of("com.example"));
    }

    // --- Helpers ---

    // LogEvent is now a record — use the canonical constructor.
    // Unused fields are passed as null for clarity.

    private LogEvent entryEvent(String fqcn, String method, int depth, int seqNum) throws Exception {
        Map<String, Object> payload = Map.of(
                "fqcn", fqcn, "method", method,
                "args", Map.of(), "argTypes", new String[0], "depth", depth);
        return new LogEvent(
                "trace-1", null, null,
                Instant.ofEpochMilli(seqNum), seqNum,
                null, null, "main", null, null,
                LogEventMarkers.TIQ_ENTRY.name(), null, null,
                LogEventMarkers.TIQ_ENTRY.name(),
                objectMapper.writeValueAsString(payload));
    }

    private LogEvent exitEvent(String fqcn, String method, long durationMs, String outcome, int seqNum) throws Exception {
        Map<String, Object> payload = Map.of(
                "fqcn", fqcn, "method", method,
                "durationMs", durationMs, "outcome", outcome);
        return new LogEvent(
                "trace-1", null, null,
                Instant.ofEpochMilli(seqNum), seqNum,
                null, null, "main", null, null,
                LogEventMarkers.TIQ_EXIT.name(), null, null,
                LogEventMarkers.TIQ_EXIT.name(),
                objectMapper.writeValueAsString(payload));
    }

    private LogEvent sqlEvent(String sql, long durationMs, int seqNum) throws Exception {
        Map<String, Object> payload = Map.of("sql", sql, "durationMs", durationMs, "params", List.of(), "rows", 1);
        return new LogEvent(
                "trace-1", null, null,
                Instant.ofEpochMilli(seqNum), seqNum,
                null, null, null, null, null,
                LogEventMarkers.TIQ_SQL.name(), null, null,
                LogEventMarkers.TIQ_SQL.name(),
                objectMapper.writeValueAsString(payload));
    }

    private LogEvent errorEvent(String message, String stackTrace, int seqNum) {
        return new LogEvent(
                "trace-1", null, null,
                Instant.ofEpochMilli(seqNum), seqNum,
                "ERROR", "com.example.Foo", null, null, null,
                message, stackTrace, null,
                null, null);
    }

    // --- Tests ---

    @Test
    void entryExitPairingSetsDurationAndOutcome() throws Exception {
        List<LogEvent> events = List.of(
                entryEvent("com.example.Foo", "doThing", 0, 1),
                exitEvent("com.example.Foo", "doThing", 42L, "OK", 2)
        );

        List<ExecutionStep> path = builder.build(events);

        assertThat(path).hasSize(1);
        ExecutionStep step = path.get(0);
        assertThat(step.getType()).isEqualTo(StepType.METHOD);
        assertThat(step.getDurationMs()).isEqualTo(42L);
        assertThat(step.getOutcome()).isEqualTo("OK");
    }

    @Test
    void nestedCallsProduceCorrectDepth() throws Exception {
        List<LogEvent> events = List.of(
                entryEvent("com.example.Foo", "outer", 0, 1),
                entryEvent("com.example.Bar", "inner", 1, 2),
                exitEvent("com.example.Bar", "inner", 10L, "OK", 3),
                exitEvent("com.example.Foo", "outer", 50L, "OK", 4)
        );

        List<ExecutionStep> path = builder.build(events);

        assertThat(path).hasSize(2);
        assertThat(path.get(0).getDepth()).isEqualTo(0); // outer
        assertThat(path.get(1).getDepth()).isEqualTo(1); // inner
    }

    @Test
    void sqlStepAppearsAtCorrectPosition() throws Exception {
        List<LogEvent> events = List.of(
                entryEvent("com.example.Repo", "findById", 0, 1),
                sqlEvent("SELECT * FROM orders WHERE id=?", 5L, 2),
                exitEvent("com.example.Repo", "findById", 10L, "OK", 3)
        );

        List<ExecutionStep> path = builder.build(events);

        assertThat(path).hasSize(2);
        assertThat(path.get(0).getType()).isEqualTo(StepType.METHOD);
        assertThat(path.get(1).getType()).isEqualTo(StepType.SQL);
        assertThat(path.get(1).getSql()).isEqualTo("SELECT * FROM orders WHERE id=?");
    }

    @Test
    void stackTraceFallbackSynthesizesMethodSteps() {
        String stackTrace = "java.lang.RuntimeException: boom\n" +
                "\tat com.example.ServiceA.callB(ServiceA.java:42)\n" +
                "\tat com.example.ServiceB.doWork(ServiceB.java:10)\n" +
                "\tat org.springframework.web.Foo.bar(Foo.java:1)\n";

        LogEvent error = errorEvent("boom", stackTrace, 1);
        List<ExecutionStep> path = builder.build(List.of(error));

        // Should have ERROR step + synthesized METHOD steps for in-app frames
        assertThat(path).hasSizeGreaterThanOrEqualTo(1);
        assertThat(path.stream().anyMatch(s -> s.getType() == StepType.ERROR)).isTrue();
        assertThat(path.stream()
                .filter(s -> s.getType() == StepType.METHOD && s.isInferredFromStackTrace())
                .count()).isGreaterThan(0);
    }

    @Test
    void consecutiveDuplicatesCollapsedWithRepeatCount() throws Exception {
        List<LogEvent> events = List.of(
                sqlEvent("SELECT 1", 1L, 1),
                sqlEvent("SELECT 1", 1L, 2),
                sqlEvent("SELECT 1", 1L, 3)
        );

        List<ExecutionStep> path = builder.build(events);

        assertThat(path).hasSize(1);
        assertThat(path.get(0).getRepeatCount()).isEqualTo(3);
    }

    @Test
    void exitWithoutEntryIsTolerated() throws Exception {
        // Should not throw
        List<LogEvent> events = List.of(
                exitEvent("com.example.Foo", "phantom", 10L, "OK", 1)
        );
        assertThatNoException().isThrownBy(() -> builder.build(events));
    }
}
