package com.traceiq.service;

import com.traceiq.contract.LogEvent;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

@Getter
public class TraceBufferEntry {

    private final List<LogEvent> events = Collections.synchronizedList(new ArrayList<>());
    @Setter private volatile long firstEventAtMs;
    @Setter private volatile long lastEventAtMs;
    @Setter private volatile boolean errorSeen;
    @Setter private volatile long errorSeenAtMs;
    private final AtomicBoolean dispatched = new AtomicBoolean(false);
}
