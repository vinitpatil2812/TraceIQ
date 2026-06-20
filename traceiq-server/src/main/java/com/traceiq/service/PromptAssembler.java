package com.traceiq.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.traceiq.config.properties.AppProperties;
import com.traceiq.dto.ExecutionStep;
import com.traceiq.dto.StepType;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class PromptAssembler {

    private final int promptCharBudget;
    private final ObjectMapper objectMapper;

    public PromptAssembler(AppProperties props, ObjectMapper objectMapper) {
        this.promptCharBudget = props.getAi().getPromptCharBudget();
        this.objectMapper = objectMapper;
    }

    /**
     * Assembles the user message for Claude from the execution path.
     * Priority when trimming:
     *   1) ERROR step + stack + its source (never trim)
     *   2) suspect method + 3 nearest ancestors source
     *   3) SQL steps
     *   4) remaining METHOD source (body replaced with "// body omitted")
     *   5) LOG steps (oldest first)
     */
    public String assemble(String endpoint, String httpMethod, String userId, String service,
                           String environment, Long durationMs, List<ExecutionStep> path) {
        StringBuilder sb = new StringBuilder();
        sb.append("## Request Context\n");
        sb.append("- Service: ").append(service).append('\n');
        sb.append("- Environment: ").append(environment).append('\n');
        sb.append("- Endpoint: ").append(httpMethod).append(' ').append(endpoint).append('\n');
        sb.append("- User: ").append(userId).append('\n');
        if (durationMs != null) sb.append("- Duration: ").append(durationMs).append("ms\n");
        sb.append('\n');

        sb.append("## Execution Path\n");

        int budget = promptCharBudget - sb.length() - 500; // 500 chars reserved for framing

        // Find error step
        ExecutionStep errorStep = path.stream().filter(s -> s.getType() == StepType.ERROR).findFirst().orElse(null);

        for (ExecutionStep step : path) {
            String chunk = renderStep(step, budget, step == errorStep);
            if (chunk.length() > budget) break;
            sb.append(chunk);
            budget -= chunk.length();
        }

        return sb.toString();
    }

    private String renderStep(ExecutionStep step, int remainingBudget, boolean isError) {
        StringBuilder sb = new StringBuilder();
        sb.append("\n### Step ").append(step.getSequence())
          .append(" [").append(step.getType()).append("]");
        if (step.getRepeatCount() > 1) sb.append(" x").append(step.getRepeatCount());
        sb.append('\n');

        switch (step.getType()) {
            case METHOD -> {
                sb.append("- FQCN: ").append(step.getFqcn()).append('#').append(step.getMethod()).append('\n');
                if (step.getArgs() != null && !step.getArgs().isEmpty()) {
                    sb.append("- Args: ").append(step.getArgs()).append('\n');
                }
                if (step.getDurationMs() != null) sb.append("- Duration: ").append(step.getDurationMs()).append("ms\n");
                if (step.getOutcome() != null) sb.append("- Outcome: ").append(step.getOutcome()).append('\n');
                if (step.getExceptionClass() != null) {
                    sb.append("- Exception: ").append(step.getExceptionClass()).append(": ").append(step.getExceptionMessage()).append('\n');
                }
                if (step.getSourceCode() != null) {
                    int sourceLen = step.getSourceCode().length();
                    if (isError || sourceLen <= remainingBudget / 2) {
                        appendSourceBlock(sb, step);
                    } else {
                        sb.append("```java\n// body omitted (").append(step.getFqcn()).append('#').append(step.getMethod()).append(")\n```\n");
                    }
                }
                if (step.getLastCommitId() != null) {
                    sb.append("- Last commit: ").append(step.getLastCommitId())
                      .append(" by ").append(step.getLastCommitAuthor())
                      .append(": ").append(step.getLastCommitMessage()).append('\n');
                }
            }
            case SQL -> {
                sb.append("- SQL: `").append(step.getSql()).append("`\n");
                if (step.getDurationMs() != null) sb.append("- Duration: ").append(step.getDurationMs()).append("ms\n");
            }
            case LOG -> {
                sb.append("- Message: ").append(step.getLogMessage()).append('\n');
            }
            case ERROR -> {
                // Always include fully
                sb.append("- ExceptionClass: ").append(step.getExceptionClass()).append('\n');
                if (step.getExceptionMessage() != null) {
                    sb.append("- Message: ").append(step.getExceptionMessage()).append('\n');
                }
                if (step.getStackTraceTopFrames() != null) {
                    sb.append("```\n").append(step.getStackTraceTopFrames()).append("\n```\n");
                }
                if (step.getSourceCode() != null) {
                    appendSourceBlock(sb, step);
                }
            }
        }

        return sb.toString();
    }

    private void appendSourceBlock(StringBuilder sb, ExecutionStep step) {
        sb.append("```java\n// ").append(step.getFilePath()).append(':').append(step.getStartLine()).append('\n');
        sb.append(step.getSourceCode()).append("\n```\n");
    }
}
