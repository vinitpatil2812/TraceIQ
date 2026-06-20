package com.traceiq.client;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.traceiq.config.properties.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.*;

@Slf4j
@Service
public class ClaudeClient {
    private static final String ANTHROPIC_API_URL = "https://api.anthropic.com/v1/messages";
    private static final Set<String> VALID_SEVERITIES = Set.of("HIGH", "MEDIUM", "LOW");

    static final String SYSTEM_PROMPT = """
You are TraceIQ, an expert production-debugging analyst for Java/Spring backends.
You receive: (1) the reconstructed execution path of one failed HTTP request, in order,
with method arguments; (2) the source code of the methods involved; (3) git blame info;
(4) the error and stack trace. Analyze ONLY this evidence. Do not speculate beyond it.
Respond with ONLY a single JSON object, no markdown fences, no prose, matching exactly:
{
 "summary": "<=3 sentences, plain English, what happened to the request",
 "rootCause": "one line, the precise technical cause",
 "suggestedFix": "one line, concrete code-level fix",
 "severity": "HIGH|MEDIUM|LOW",
 "businessFlow": "short label e.g. 'Order placement', 'Payout webhook processing'",
 "suspectMethodKey": "fqcn#method(paramTypes) of the most likely faulty method, or null",
 "confidence": 0.0-1.0
}
Severity rubric: HIGH = data loss/money movement/user-facing 5xx on core flow;
MEDIUM = degraded or retried flow; LOW = cosmetic or known-transient.
""";

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final String model;
    private final int maxTokens;

    public ClaudeClient(AppProperties props, ObjectMapper objectMapper,
                        @Value("${ANTHROPIC_API_KEY:}") String apiKey) {
        this.objectMapper = objectMapper;
        this.model = props.getAi().getModel();
        this.maxTokens = props.getAi().getMaxTokens();

        this.restClient = RestClient.builder()
                .baseUrl(ANTHROPIC_API_URL)
                .defaultHeader("x-api-key", apiKey)
                .defaultHeader("anthropic-version", "2023-06-01")
                .defaultHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    public ClaudeAnalysis analyze(String userMessage) {
        int[] backoffSeconds = {1, 2, 4};
        Exception lastException = null;

        for (int attempt = 0; attempt <= backoffSeconds.length; attempt++) {
            if (attempt > 0) {
                try {
                    Thread.sleep(Duration.ofSeconds(backoffSeconds[attempt - 1]).toMillis());
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            try {
                return callClaude(userMessage);
            } catch (Exception e) {
                lastException = e;
                log.warn("Claude API attempt {} failed: {}", attempt + 1, e.getMessage());
            }
        }

        // All retries exhausted
        String reason = lastException != null ? lastException.getMessage() : "unknown";
        ClaudeAnalysis fallback = new ClaudeAnalysis();
        fallback.setSummary("AI analysis failed: " + reason);
        fallback.setSeverity("MEDIUM");
        return fallback;
    }

    @SuppressWarnings("unchecked")
    private ClaudeAnalysis callClaude(String userMessage) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("max_tokens", maxTokens);
        body.put("temperature", 0);
        body.put("system", SYSTEM_PROMPT);
        body.put("messages", List.of(Map.of("role", "user", "content", userMessage)));

        String responseJson = restClient.post()
                .body(body)
                .retrieve()
                .body(String.class);

        Map<String, Object> response = objectMapper.readValue(responseJson, new TypeReference<>() {});
        List<Map<String, Object>> content = (List<Map<String, Object>>) response.get("content");
        if (content == null || content.isEmpty()) {
            throw new RuntimeException("Empty content in Claude response");
        }
        String text = (String) content.get(0).get("text");

        // Strip ```json fences if present
        text = text.trim();
        if (text.startsWith("```json")) text = text.substring(7);
        if (text.startsWith("```")) text = text.substring(3);
        if (text.endsWith("```")) text = text.substring(0, text.length() - 3);
        text = text.trim();

        ClaudeAnalysis analysis = objectMapper.readValue(text, ClaudeAnalysis.class);

        // Validate severity
        if (analysis.getSeverity() == null || !VALID_SEVERITIES.contains(analysis.getSeverity().toUpperCase())) {
            analysis.setSeverity("MEDIUM");
        } else {
            analysis.setSeverity(analysis.getSeverity().toUpperCase());
        }

        return analysis;
    }
}
