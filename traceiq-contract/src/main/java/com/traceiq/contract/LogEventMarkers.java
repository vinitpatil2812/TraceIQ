package com.traceiq.contract;

import java.util.Optional;

public enum LogEventMarkers {
    TIQ_ENTRY, TIQ_EXIT, TIQ_SQL;

    public static Optional<LogEventMarkers> find(String name) {
        if (name == null) return Optional.empty();
        try {
            return Optional.of(valueOf(name));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    public static boolean isKnown(String name) {
        return find(name).isPresent();
    }
}
