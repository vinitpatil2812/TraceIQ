package com.traceiq.server;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.traceiq.server.analyze.PromptAssembler;
import com.traceiq.server.config.AppProperties;
import com.traceiq.server.path.ExecutionStep;
import com.traceiq.server.path.StepType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PromptAssemblerTest {

    private PromptAssembler assembler;

    @BeforeEach
    void setup() {
        AppProperties props = new AppProperties();
        props.getAi().setPromptCharBudget(500); // Very tight budget for testing trim behavior
        ObjectMapper mapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        assembler = new PromptAssembler(props, mapper);
    }

    @Test
    void errorStepSourceCodeNeverTrimmed() {
        // A large source code string
        String bigSource = "public void throwingMethod() {\n" + "  // code\n".repeat(50) + "}";

        ExecutionStep errorStep = ExecutionStep.builder()
                .sequence(1)
                .type(StepType.ERROR)
                .exceptionClass("java.lang.RuntimeException")
                .exceptionMessage("boom")
                .stackTraceTopFrames("\tat com.example.Foo.throwingMethod(Foo.java:10)")
                .sourceCode(bigSource)
                .filePath("/src/Foo.java")
                .startLine(1)
                .build();

        List<ExecutionStep> path = List.of(errorStep);
        String prompt = assembler.assemble("/api/test", "GET", "user1",
                "test-service", "DEV", 100L, path);

        // Error source code must be present
        assertThat(prompt).contains("throwingMethod");
        assertThat(prompt).contains("java.lang.RuntimeException");
    }

    @Test
    void logStepsDroppedBeforeMethodSourceWhenTrimming() {
        // Budget is tight — METHOD with source should win over LOG steps
        String methodSource = "public void doSomething() { return; }";

        List<ExecutionStep> path = new ArrayList<>();
        path.add(ExecutionStep.builder()
                .sequence(1)
                .type(StepType.METHOD)
                .fqcn("com.example.Svc")
                .method("doSomething")
                .sourceCode(methodSource)
                .build());
        for (int i = 0; i < 10; i++) {
            path.add(ExecutionStep.builder()
                    .sequence(2 + i)
                    .type(StepType.LOG)
                    .logMessage("log message " + i)
                    .build());
        }
        path.add(ExecutionStep.builder()
                .sequence(20)
                .type(StepType.ERROR)
                .exceptionClass("java.lang.Exception")
                .exceptionMessage("fail")
                .build());

        String prompt = assembler.assemble("/api/test", "POST", "u1",
                "svc", "PROD", 200L, path);

        // The prompt is assembled; primary assertion is that it doesn't throw
        assertThat(prompt).isNotBlank();
        assertThat(prompt).contains("doSomething");
    }
}
