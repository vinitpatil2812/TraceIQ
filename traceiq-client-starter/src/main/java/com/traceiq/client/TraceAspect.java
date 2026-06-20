package com.traceiq.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.traceiq.client.annotation.NoTrace;
import com.traceiq.client.annotation.Traced;
import com.traceiq.contract.LogEventMarkers;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.MarkerFactory;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Intercepts Spring-managed beans in configured packages to emit TIQ_ENTRY / TIQ_EXIT markers.
 */
@Aspect
public class TraceAspect {

    private static final Logger log = LoggerFactory.getLogger(TraceAspect.class);
    private static final Pattern SENSITIVE_PARAM = Pattern.compile(
            "password|secret|token|authorization|cardNumber|cvv|pan|apiKey",
            Pattern.CASE_INSENSITIVE);

    // TIQ-DECISION: callDepth is thread-local to track nesting without passing context
    private static final ThreadLocal<Integer> callDepth = ThreadLocal.withInitial(() -> 0);

    private final List<String> tracePackages;
    private final ObjectMapper mapper;

    public TraceAspect(List<String> tracePackages) {
        this.tracePackages = tracePackages;
        this.mapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    @Around("(within(@org.springframework.stereotype.Service *) " +
            "|| within(@org.springframework.stereotype.Component *) " +
            "|| within(@org.springframework.stereotype.Repository *) " +
            "|| within(@org.springframework.web.bind.annotation.RestController *) " +
            "|| @annotation(com.traceiq.client.annotation.Traced)) " +
            "&& execution(* *(..))")
    public Object trace(ProceedingJoinPoint pjp) throws Throwable {
        MethodSignature sig = (MethodSignature) pjp.getSignature();
        Method method = sig.getMethod();
        String fqcn = pjp.getTarget().getClass().getName();

        // Skip if excluded
        if (isExcluded(method, fqcn)) {
            return pjp.proceed();
        }

        int depth = callDepth.get();
        callDepth.set(depth + 1);

        long startMs = System.currentTimeMillis();
        try {
            emitEntry(pjp, sig, method, fqcn, depth);
            Object result = pjp.proceed();
            long durationMs = System.currentTimeMillis() - startMs;
            emitExit(fqcn, method, durationMs, "OK", null, null);
            return result;
        } catch (Throwable t) {
            long durationMs = System.currentTimeMillis() - startMs;
            emitExit(fqcn, method, durationMs, "EXCEPTION",
                    t.getClass().getName(), t.getMessage());
            throw t;
        } finally {
            callDepth.set(callDepth.get() - 1);
        }
    }

    private boolean isExcluded(Method method, String fqcn) {
        // Exclude @NoTrace
        if (method.isAnnotationPresent(NoTrace.class)) return true;

        // Exclude utility methods
        String name = method.getName();
        if (name.startsWith("get") || name.startsWith("set") || name.startsWith("is")
                || name.equals("equals") || name.equals("hashCode") || name.equals("toString")) {
            return true;
        }

        // If @Traced present on the method, always include (skip package filter)
        if (method.isAnnotationPresent(Traced.class)) return false;

        // Check package filter
        if (tracePackages == null || tracePackages.isEmpty()) return false;
        return tracePackages.stream().noneMatch(fqcn::startsWith);
    }

    private void emitEntry(ProceedingJoinPoint pjp, MethodSignature sig,
                           Method method, String fqcn, int depth) {
        try {
            String[] paramNames = sig.getParameterNames();
            Object[] args = pjp.getArgs();
            Class<?>[] paramTypes = method.getParameterTypes();

            Map<String, Object> argsMap = new LinkedHashMap<>();
            String[] argTypes = new String[paramTypes.length];
            for (int i = 0; i < paramTypes.length; i++) {
                argTypes[i] = paramTypes[i].getSimpleName();
                String pName = (paramNames != null && i < paramNames.length) ? paramNames[i] : "arg" + i;
                Object value = args[i];
                if (SENSITIVE_PARAM.matcher(pName).find()) {
                    argsMap.put(pName, "***masked***");
                } else {
                    argsMap.put(pName, truncate(safeSerialize(value)));
                }
            }

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("fqcn", fqcn);
            payload.put("method", method.getName());
            payload.put("args", argsMap);
            payload.put("argTypes", argTypes);
            payload.put("depth", depth);

            log.debug(MarkerFactory.getMarker(LogEventMarkers.TIQ_ENTRY.name()),
                    mapper.writeValueAsString(payload));
        } catch (Exception ignored) {
        }
    }

    private void emitExit(String fqcn, Method method, long durationMs,
                          String outcome, String exceptionClass, String exceptionMessage) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("fqcn", fqcn);
            payload.put("method", method.getName());
            payload.put("durationMs", durationMs);
            payload.put("outcome", outcome);
            if (exceptionClass != null) {
                payload.put("exceptionClass", exceptionClass);
                payload.put("exceptionMessage", exceptionMessage);
            }

            log.debug(MarkerFactory.getMarker(LogEventMarkers.TIQ_EXIT.name()),
                    mapper.writeValueAsString(payload));
        } catch (Exception ignored) {
        }
    }

    private String safeSerialize(Object value) {
        if (value == null) return "null";
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception e) {
            return value.toString();
        }
    }

    private String truncate(String s) {
        if (s == null) return null;
        return s.length() > 500 ? s.substring(0, 500) + "..." : s;
    }
}
