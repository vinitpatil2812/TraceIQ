package com.traceiq.service;

import com.traceiq.constant.LogLevel;
import com.traceiq.contract.LogEvent;
import com.traceiq.config.properties.AppProperties;
import com.traceiq.validator.LogEventValidator;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class TraceBufferService {

    private final ConcurrentHashMap<String, TraceBufferEntry> buffer = new ConcurrentHashMap<>();

    private final AppProperties props;
    private final AnalyzerService analyzerService;
    private final MeterRegistry meterRegistry;
    private final LogEventValidator logEventValidator;

    private ThreadPoolTaskExecutor analyzerExecutor;
    private Counter dispatchedCounter;
    private Counter evictedCounter;

    @PostConstruct
    public void init() {
        analyzerExecutor = buildExecutor();
        meterRegistry.gauge("traceiq.buffer.traces", buffer, ConcurrentHashMap::size);
        meterRegistry.gauge("traceiq.buffer.events", buffer,
                b -> b.values().stream().mapToInt(e -> e.getEvents().size()).sum());
        dispatchedCounter = meterRegistry.counter("traceiq.buffer.dispatched");
        evictedCounter = meterRegistry.counter("traceiq.buffer.evicted");
    }

    public void add(LogEvent event) {
        log.info("Processing request to add event into buffer: traceId={}", event.getTraceId());
        if (!logEventValidator.isValid(event)) return;

        if (!buffer.containsKey(event.getTraceId()) && buffer.size() >= props.getBuffer().getMaxTraces()) {
            evictOldestNonError();
        }

        TraceBufferEntry entry = buffer.computeIfAbsent(event.getTraceId(), k -> {
            TraceBufferEntry e = new TraceBufferEntry();
            e.setFirstEventAtMs(System.currentTimeMillis());
            return e;
        });

        long now = System.currentTimeMillis();
        entry.setLastEventAtMs(now);

        if (LogLevel.ERROR.name().equalsIgnoreCase(event.getLevel())) {
            if (!entry.isErrorSeen()) {
                entry.setErrorSeen(true);
                entry.setErrorSeenAtMs(now);
            }
        }

        List<LogEvent> events = entry.getEvents();
        int maxEvents = props.getBuffer().getMaxEventsPerTrace();
        if (events.size() >= maxEvents) {
            synchronized (events) {
                trimEvents(events, maxEvents);
            }
        }
        events.add(event);
    }

    private void trimEvents(List<LogEvent> events, int maxEvents) {
        log.info("Processing trimEvents");
        try {
            for (int i = 0; i < events.size(); i++) {
                LogEvent e = events.get(i);
                if (!LogLevel.ERROR.name().equalsIgnoreCase(e.getLevel()) && e.getMarker() == null) {
                    events.remove(i);
                    return;
                }
            }
            if (!events.isEmpty()) events.removeFirst();
        } catch (Exception e) {
            log.error("Error processing trimEvents", e);
        }
    }

    @Scheduled(fixedDelay = 1000)
    public void sweep() {
        log.info("Processing sweep");
        try {
            long now = System.currentTimeMillis();
            long graceMs = props.getBuffer().getGraceMs();
            long idleEvictMs = props.getBuffer().getIdleEvictMs();

            for (Map.Entry<String, TraceBufferEntry> entry : buffer.entrySet()) {
                String traceId = entry.getKey();
                TraceBufferEntry tbe = entry.getValue();

                if (tbe.isErrorSeen()) {
                    long sinceError = now - tbe.getErrorSeenAtMs();
                    if (sinceError >= graceMs && tbe.getDispatched().compareAndSet(false, true)) {
                        buffer.remove(traceId);
                        List<LogEvent> snapshot = new ArrayList<>(tbe.getEvents());
                        snapshot.sort(Comparator
                                .comparing((LogEvent e) -> e.getTimestamp() != null ? e.getTimestamp().toEpochMilli() : 0L)
                                .thenComparingLong(LogEvent::getSeq));
                        analyzerExecutor.submit(() -> {
                            try {
                                analyzerService.processAnalytics(traceId, snapshot);
                            } catch (Exception ex) {
                                log.error("Analyzer failed for traceId={}: {}", traceId, ex.getMessage(), ex);
                            }
                        });
                        dispatchedCounter.increment();
                    }
                } else if (now - tbe.getLastEventAtMs() >= idleEvictMs) {
                    buffer.remove(traceId);
                    evictedCounter.increment();
                    log.debug("Evicted idle trace {}", traceId);
                }
            }
        } catch (Exception e) {
            log.error("Error processing sweep", e);
        }
    }

    private void evictOldestNonError() {
        log.info("Processing evictOldestNonError");
        try {
            buffer.entrySet().stream()
                    .filter(e -> !e.getValue().isErrorSeen())
                    .min(Comparator.comparingLong(e -> e.getValue().getFirstEventAtMs()))
                    .ifPresent(e -> {
                        buffer.remove(e.getKey());
                        evictedCounter.increment();
                        log.warn("Buffer full — evicted trace {}", e.getKey());
                    });
        } catch (Exception e) {
            log.error("Error occurred while processing evictOldestNonError", e);
        }
    }

    private ThreadPoolTaskExecutor buildExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(8);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("analyzer-");
        executor.setRejectedExecutionHandler(new java.util.concurrent.ThreadPoolExecutor.CallerRunsPolicy());
        executor.initialize();
        return executor;
    }
}
