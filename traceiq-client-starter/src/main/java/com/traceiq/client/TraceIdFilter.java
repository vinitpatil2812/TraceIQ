package com.traceiq.client;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Runs at HIGHEST_PRECEDENCE to set up MDC keys before any other processing.
 * Reads X-Trace-Id header (or generates a UUID), sets traceId, endpoint, httpMethod, userId.
 */
public class TraceIdFilter extends OncePerRequestFilter implements Ordered {

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String traceId = request.getHeader("X-Trace-Id");
        if (traceId == null || traceId.isBlank()) {
            traceId = UUID.randomUUID().toString();
        }
        String userId = request.getHeader("X-User-Id");
        if (userId == null || userId.isBlank()) {
            userId = "anonymous";
        }
        String endpoint = request.getMethod() + " " + request.getRequestURI();

        MDC.put("traceId", traceId);
        MDC.put("endpoint", endpoint);
        MDC.put("httpMethod", request.getMethod());
        MDC.put("userId", userId);

        response.setHeader("X-Trace-Id", traceId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove("traceId");
            MDC.remove("endpoint");
            MDC.remove("httpMethod");
            MDC.remove("userId");
        }
    }
}
