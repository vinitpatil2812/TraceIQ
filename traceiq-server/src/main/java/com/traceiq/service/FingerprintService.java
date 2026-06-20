package com.traceiq.service;

import com.traceiq.dto.ExecutionStep;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.regex.Pattern;

@Service
public class FingerprintService {

    private static final Pattern UUID_PATTERN =
            Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private static final Pattern DIGIT_PATTERN = Pattern.compile("\\d+");
    private static final Pattern SINGLE_QUOTED = Pattern.compile("'[^']*'");
    private static final Pattern DOUBLE_QUOTED = Pattern.compile("\"[^\"]*\"");

    /**
     * Computes a stable SHA-256 fingerprint from an ERROR step.
     * UUID/numbers/quoted strings are normalized so the same logical error
     * produces the same fingerprint regardless of runtime IDs.
     */
    public String compute(ExecutionStep errorStep) {
        String exceptionClass = errorStep.getExceptionClass() != null ? errorStep.getExceptionClass() : "";
        String frame = buildTopFrame(errorStep);
        String message = normalizeMessage(errorStep.getExceptionMessage());

        String input = exceptionClass + "|" + frame + "|" + message;
        return sha256hex(input);
    }

    private String buildTopFrame(ExecutionStep step) {
        // Use fqcn#method if available; otherwise parse from stackTraceTopFrames
        if (step.getFqcn() != null && step.getMethod() != null) {
            return step.getFqcn() + "#" + step.getMethod();
        }
        String frames = step.getStackTraceTopFrames();
        if (frames == null) return "";
        // Extract the first "at" frame
        for (String line : frames.split("\\r?\\n")) {
            line = line.trim();
            if (line.startsWith("at ")) {
                // "at com.example.Foo.method(Foo.java:42)"
                String bare = line.substring(3);
                int paren = bare.indexOf('(');
                return paren > 0 ? bare.substring(0, paren) : bare;
            }
        }
        return "";
    }

    private String normalizeMessage(String message) {
        if (message == null) return "";
        String s = message.toLowerCase();
        s = UUID_PATTERN.matcher(s).replaceAll("<uuid>");
        s = DIGIT_PATTERN.matcher(s).replaceAll("<n>");
        s = SINGLE_QUOTED.matcher(s).replaceAll("<str>");
        s = DOUBLE_QUOTED.matcher(s).replaceAll("<str>");
        s = s.replaceAll("\\s+", " ").trim();
        return s;
    }

    private String sha256hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (Exception e) {
            throw new RuntimeException("SHA-256 not available", e);
        }
    }
}
