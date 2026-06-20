package com.traceiq.server;

import com.traceiq.contract.LogEvent;
import com.traceiq.server.analyze.AnalyzerService;
import com.traceiq.server.config.AppProperties;
import com.traceiq.server.ingest.TraceBuffer;
import com.traceiq.server.ingest.TraceBufferEntry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.Instant;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class TraceBufferTest {

    private TraceBuffer traceBuffer;
    private AnalyzerService analyzerService;

    @BeforeEach
    void setup() {
        AppProperties props = new AppProperties();
        props.getBuffer().setGraceMs(100);    // short grace for tests
        props.getBuffer().setIdleEvictMs(200);

        analyzerService = Mockito.mock(AnalyzerService.class);
        traceBuffer = new TraceBuffer(props, analyzerService, new SimpleMeterRegistry());
    }

    private LogEvent event(String traceId, String level, int seqNum) {
        // LogEvent is now a record — unused fields are null
        return new LogEvent(
                traceId, null, null,
                Instant.now(), seqNum,
                level, null, null, null, null,
                null, null, null,
                null, null);
    }

    @Test
    void errorEventDispatchedExactlyOnceAfterGrace() throws Exception {
        traceBuffer.add(event("t1", "INFO", 1));
        traceBuffer.add(event("t1", "ERROR", 2));

        // Wait for sweep to dispatch
        await().atMost(3, TimeUnit.SECONDS).untilAsserted(() ->
                Mockito.verify(analyzerService, Mockito.times(1)).process(Mockito.eq("t1"), Mockito.any())
        );
    }

    @Test
    void dispatchedOnlyOnce_casGuarantee() throws Exception {
        traceBuffer.add(event("t2", "ERROR", 1));

        // Let sweep run multiple times
        await().atMost(3, TimeUnit.SECONDS).untilAsserted(() ->
                Mockito.verify(analyzerService, Mockito.atLeastOnce()).process(Mockito.eq("t2"), Mockito.any())
        );

        // Should only be dispatched once regardless of how many sweeps ran
        Thread.sleep(500);
        Mockito.verify(analyzerService, Mockito.times(1)).process(Mockito.eq("t2"), Mockito.any());
    }

    @Test
    void idleEntryWithNoErrorIsEvicted() throws Exception {
        traceBuffer.add(event("t3", "INFO", 1));
        assertThat(traceBuffer.getBuffer()).containsKey("t3");

        // Wait for idle eviction
        await().atMost(2, TimeUnit.SECONDS).untilAsserted(() ->
                assertThat(traceBuffer.getBuffer()).doesNotContainKey("t3")
        );
        // Should never be dispatched
        Mockito.verify(analyzerService, Mockito.never()).process(Mockito.eq("t3"), Mockito.any());
    }
}
