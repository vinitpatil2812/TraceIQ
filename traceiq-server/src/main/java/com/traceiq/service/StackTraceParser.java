package com.traceiq.service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure utility for parsing Java stack traces. No Spring dependencies.
 */
public class StackTraceParser {

    private static final Pattern AT_LINE = Pattern.compile("^\\s*at ([\\w.$]+)\\.([\\w<>$]+)\\((.+):(\\d+)\\)$");

    public record FrameInfo(String fqcn, String method, String file, int line) {}

    /** Returns the exception class name (before ':') from the first line of a stack trace. */
    public String parseExceptionClass(String stackTrace) {
        if (stackTrace == null || stackTrace.isBlank()) return null;
        String firstLine = stackTrace.split("\\r?\\n")[0].trim();
        int colonIdx = firstLine.indexOf(':');
        return colonIdx > 0 ? firstLine.substring(0, colonIdx).trim() : firstLine.trim();
    }

    /** Returns the exception message (after ':') from the first line. */
    public String parseExceptionMessage(String stackTrace) {
        if (stackTrace == null || stackTrace.isBlank()) return null;
        String firstLine = stackTrace.split("\\r?\\n")[0].trim();
        int colonIdx = firstLine.indexOf(':');
        return colonIdx > 0 && colonIdx < firstLine.length() - 1
                ? firstLine.substring(colonIdx + 1).trim()
                : null;
    }

    /** Extracts up to {@code max} stack frame lines starting with "at " and returns them as text. */
    public String parseTopFrames(String stackTrace, int max) {
        if (stackTrace == null || stackTrace.isBlank()) return null;
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (String line : stackTrace.split("\\r?\\n")) {
            if (line.trim().startsWith("at ")) {
                sb.append(line).append('\n');
                if (++count >= max) break;
            }
        }
        return sb.isEmpty() ? null : sb.toString().stripTrailing();
    }

    /** Returns only frames whose FQCN starts with one of the given package prefixes. */
    public List<FrameInfo> parseInAppFrames(String stackTrace, List<String> packagePrefixes) {
        List<FrameInfo> result = new ArrayList<>();
        if (stackTrace == null || packagePrefixes == null || packagePrefixes.isEmpty()) return result;
        for (String line : stackTrace.split("\\r?\\n")) {
            Matcher m = AT_LINE.matcher(line);
            if (m.matches()) {
                String fqcn = m.group(1);
                if (packagePrefixes.stream().anyMatch(fqcn::startsWith)) {
                    result.add(new FrameInfo(fqcn, m.group(2), m.group(3), Integer.parseInt(m.group(4))));
                }
            }
        }
        return result;
    }
}
