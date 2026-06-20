package com.traceiq.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.traceiq.config.properties.AppProperties;
import com.traceiq.constant.LogLevel;
import com.traceiq.contract.LogEvent;
import com.traceiq.contract.LogEventMarkers;
import com.traceiq.dto.ExecutionStep;
import com.traceiq.dto.StepType;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class ExecutionPathBuildingService {

    private final ObjectMapper objectMapper;
    private final AppProperties appProperties;

    private final StackTraceParser stackTraceParser = new StackTraceParser();
    private SqlLogParser sqlLogParser;

    private static final int MAX_LOG_STEPS = 30;

    @PostConstruct
    public void init() {
        sqlLogParser = new SqlLogParser(objectMapper);
    }

    public List<ExecutionStep> buildExecutionPath(List<LogEvent> sortedEvents) {
        log.info("Processing buildExecutionPath");
        try {
            Map<String, Deque<ExecutionStep>> threadStacks = new HashMap<>();
            List<ExecutionStep> path = new ArrayList<>();
            List<ExecutionStep> logSteps = new ArrayList<>();
            boolean hasEntryMarkers = sortedEvents.stream()
                    .anyMatch(e -> LogEventMarkers.TIQ_ENTRY == LogEventMarkers.find(e.getMarker()).orElse(null));

            for (LogEvent event : sortedEvents) {
                String thread = event.getThreadName() != null ? event.getThreadName() : "main";
                LogEventMarkers marker = LogEventMarkers.find(event.getMarker()).orElse(null);

                if (marker == LogEventMarkers.TIQ_ENTRY) {
                    path.add(parseEntryStep(event, thread, threadStacks));

                } else if (marker == LogEventMarkers.TIQ_EXIT) {
                    handleExit(event, thread, threadStacks);

                } else if (marker == LogEventMarkers.TIQ_SQL) {
                    path.add(parseSqlStep(event));

                } else if (marker == null && LogLevel.ERROR.name().equalsIgnoreCase(event.getLevel())) {
                    path.add(buildErrorStep(event));

                    if (!hasEntryMarkers && event.getStackTrace() != null) {
                        List<StackTraceParser.FrameInfo> frames =
                                stackTraceParser.parseInAppFrames(event.getStackTrace(), indexedPackages());
                        Collections.reverse(frames);
                        for (int i = 0; i < frames.size(); i++) {
                            StackTraceParser.FrameInfo f = frames.get(i);
                            path.add(ExecutionStep.builder()
                                    .type(StepType.METHOD)
                                    .fqcn(f.fqcn())
                                    .method(f.method())
                                    .depth(i)
                                    .at(event.getTimestamp())
                                    .inferredFromStackTrace(true)
                                    .build());
                        }
                    }

                } else if (marker == null) {
                    String level = event.getLevel();
                    if ((LogLevel.WARN.name().equalsIgnoreCase(level) || LogLevel.INFO.name().equalsIgnoreCase(level))
                            && isFromIndexedPackage(event)) {
                        logSteps.add(ExecutionStep.builder()
                                .type(StepType.LOG)
                                .logMessage(event.getMessage())
                                .at(event.getTimestamp())
                                .build());
                    }
                }
            }

            ExecutionStep firstError = path.stream()
                    .filter(s -> s.getType() == StepType.ERROR)
                    .findFirst().orElse(null);
            if (!logSteps.isEmpty()) {
                path.addAll(selectLogSteps(logSteps, firstError));
            }

            List<ExecutionStep> collapsed = collapseConsecutive(path);
            for (int i = 0; i < collapsed.size(); i++) {
                collapsed.get(i).setSequence(i + 1);
            }

            return collapsed;
        } catch (Exception e) {
            log.error("Error occurred while processing buildExecutionPath", e);
            return null;
        }
    }

    private ExecutionStep parseEntryStep(LogEvent event, String thread,
                                         Map<String, Deque<ExecutionStep>> threadStacks) {
        Map<String, Object> structured = parseStructured(event.getStructured());
        String fqcn = (String) structured.getOrDefault("fqcn", event.getLoggerName());
        String method = (String) structured.getOrDefault("method", "?");
        Object argsObj = structured.get("args");
        Map<String, Object> args = null;
        if (argsObj instanceof Map<?, ?> m) {
            //noinspection unchecked
            args = (Map<String, Object>) m;
        }
        Number depthNum = (Number) structured.get("depth");
        Integer depth = depthNum != null ? depthNum.intValue() : 0;

        List<String> argTypes = null;
        Object argTypesObj = structured.get("argTypes");
        if (argTypesObj instanceof List<?> list) {
            argTypes = list.stream().map(Object::toString).toList();
        }

        ExecutionStep step = ExecutionStep.builder()
                .type(StepType.METHOD)
                .fqcn(fqcn)
                .method(method)
                .args(args)
                .argTypes(argTypes)
                .depth(depth)
                .at(event.getTimestamp())
                .build();

        threadStacks.computeIfAbsent(thread, k -> new ArrayDeque<>()).push(step);
        return step;
    }

    private void handleExit(LogEvent event, String thread,
                             Map<String, Deque<ExecutionStep>> threadStacks) {
        Map<String, Object> structured = parseStructured(event.getStructured());
        String fqcn = (String) structured.getOrDefault("fqcn", "");
        String method = (String) structured.getOrDefault("method", "");
        Number durationNum = (Number) structured.get("durationMs");
        Long durationMs = durationNum != null ? durationNum.longValue() : null;
        String outcome = (String) structured.getOrDefault("outcome", "OK");
        String exceptionClass = (String) structured.get("exceptionClass");
        String exceptionMessage = (String) structured.get("exceptionMessage");

        Deque<ExecutionStep> stack = threadStacks.get(thread);
        if (stack == null || stack.isEmpty()) return;

        ExecutionStep matched = null;
        Deque<ExecutionStep> temp = new ArrayDeque<>();
        while (!stack.isEmpty()) {
            ExecutionStep s = stack.pop();
            if (fqcn.equals(s.getFqcn()) && method.equals(s.getMethod())) {
                matched = s;
                break;
            }
            temp.push(s);
        }
        while (!temp.isEmpty()) {
            stack.push(temp.pop());
        }

        if (matched != null) {
            matched.setDurationMs(durationMs);
            matched.setOutcome(outcome);
            matched.setExceptionClass(exceptionClass);
            matched.setExceptionMessage(exceptionMessage);
        }
    }

    private ExecutionStep parseSqlStep(LogEvent event) {
        SqlLogParser.SqlInfo sqlInfo = sqlLogParser.parseSql(event.getStructured());
        ExecutionStep.ExecutionStepBuilder builder = ExecutionStep.builder()
                .type(StepType.SQL)
                .at(event.getTimestamp());
        if (sqlInfo != null) {
            builder.sql(sqlInfo.sql()).durationMs(sqlInfo.durationMs());
        }
        return builder.build();
    }

    private ExecutionStep buildErrorStep(LogEvent event) {
        String st = event.getStackTrace();
        return ExecutionStep.builder()
                .type(StepType.ERROR)
                .exceptionClass(stackTraceParser.parseExceptionClass(st))
                .exceptionMessage(stackTraceParser.parseExceptionMessage(st))
                .stackTraceTopFrames(stackTraceParser.parseTopFrames(st, 15))
                .logMessage(event.getMessage())
                .at(event.getTimestamp())
                .build();
    }

    private boolean isFromIndexedPackage(LogEvent event) {
        List<String> packages = indexedPackages();
        if (packages.isEmpty()) return true;
        String logger = event.getLoggerName();
        if (logger == null) return false;
        return packages.stream().anyMatch(logger::startsWith);
    }

    private List<ExecutionStep> selectLogSteps(List<ExecutionStep> logSteps, ExecutionStep errorStep) {
        if (logSteps.size() <= MAX_LOG_STEPS) return logSteps;
        if (errorStep == null || errorStep.getAt() == null) {
            return logSteps.subList(logSteps.size() - MAX_LOG_STEPS, logSteps.size());
        }
        long errorMs = errorStep.getAt().toEpochMilli();
        logSteps.sort(Comparator.comparingLong(
                s -> s.getAt() != null ? Math.abs(s.getAt().toEpochMilli() - errorMs) : Long.MAX_VALUE));
        return logSteps.subList(0, MAX_LOG_STEPS);
    }

    private List<ExecutionStep> collapseConsecutive(List<ExecutionStep> steps) {
        if (steps.isEmpty()) return steps;
        List<ExecutionStep> result = new ArrayList<>();
        ExecutionStep prev = null;
        for (ExecutionStep curr : steps) {
            if (prev != null && isSameStep(prev, curr)) {
                prev.setRepeatCount(prev.getRepeatCount() + 1);
            } else {
                result.add(curr);
                prev = curr;
            }
        }
        return result;
    }

    private boolean isSameStep(ExecutionStep a, ExecutionStep b) {
        if (a.getType() != b.getType()) return false;
        return Objects.equals(a.getFqcn(), b.getFqcn())
                && Objects.equals(a.getMethod(), b.getMethod())
                && Objects.equals(a.getLogMessage(), b.getLogMessage())
                && Objects.equals(a.getSql(), b.getSql());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseStructured(String json) {
        if (json == null || json.isBlank()) return Collections.emptyMap();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return Collections.emptyMap();
        }
    }

    private List<String> indexedPackages() {
        return appProperties.getCodeindex().getIndexedPackages();
    }
}
