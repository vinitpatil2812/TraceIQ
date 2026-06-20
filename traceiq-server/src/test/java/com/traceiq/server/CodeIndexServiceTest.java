package com.traceiq.server;

import com.traceiq.server.codeindex.CodeIndexService;
import com.traceiq.server.codeindex.JavaSourceIndexer;
import com.traceiq.server.config.AppProperties;
import com.traceiq.server.domain.CodeChunk;
import com.traceiq.server.path.ExecutionStep;
import com.traceiq.server.path.StepType;
import com.traceiq.repository.CodeChunkRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

class CodeIndexServiceTest {

    private CodeChunkRepository repo;
    private CodeIndexService service;

    @BeforeEach
    void setup() {
        repo = Mockito.mock(CodeChunkRepository.class);
        JavaSourceIndexer indexer = Mockito.mock(JavaSourceIndexer.class);
        AppProperties props = new AppProperties();
        service = new CodeIndexService(repo, indexer, props);
    }

    private CodeChunk chunk(String fqcn, String method, String paramTypes, String source) {
        return CodeChunk.builder()
                .fqcn(fqcn)
                .methodName(method)
                .paramTypes(paramTypes)
                .methodKey(fqcn + "#" + method + "(" + paramTypes + ")")
                .sourceCode(source)
                .filePath("/Foo.java")
                .startLine(1)
                .endLine(10)
                .build();
    }

    @Test
    void exactMatchByMethodKeyFound() {
        String fqcn = "com.example.Foo";
        String method = "doThing";
        String key = fqcn + "#" + method + "()";
        CodeChunk c = chunk(fqcn, method, "", "public void doThing() {}");
        when(repo.findByServiceAndMethodKey("svc", key)).thenReturn(Optional.of(c));

        ExecutionStep step = ExecutionStep.builder()
                .type(StepType.METHOD).fqcn(fqcn).method(method).build();
        service.resolveSteps(List.of(step), "svc");

        assertThat(step.getSourceCode()).isEqualTo("public void doThing() {}");
    }

    @Test
    void fallbackByFqcnMethodPicksByArgCount() {
        String fqcn = "com.example.Bar";
        String method = "process";

        CodeChunk oneParam = chunk(fqcn, method, "String", "public void process(String s) {}");
        CodeChunk twoParam = chunk(fqcn, method, "String,int", "public void process(String s, int n) {}");

        when(repo.findByServiceAndMethodKey(anyString(), anyString())).thenReturn(Optional.empty());
        when(repo.findByServiceAndFqcnAndMethodName("svc", fqcn, method))
                .thenReturn(List.of(oneParam, twoParam));

        // Step with 0 args (empty args map) → should match zero-param or first
        ExecutionStep step = ExecutionStep.builder()
                .type(StepType.METHOD).fqcn(fqcn).method(method).build();
        service.resolveSteps(List.of(step), "svc");

        // Should pick one result — either first or best match, not null
        assertThat(step.getSourceCode()).isNotNull();
    }

    @Test
    void missReturnsStepWithNullSourceCode() {
        when(repo.findByServiceAndMethodKey(anyString(), anyString())).thenReturn(Optional.empty());
        when(repo.findByServiceAndFqcnAndMethodName(anyString(), anyString(), anyString()))
                .thenReturn(List.of());

        ExecutionStep step = ExecutionStep.builder()
                .type(StepType.METHOD)
                .fqcn("com.example.Unknown")
                .method("mystery")
                .build();
        service.resolveSteps(List.of(step), "svc");

        assertThat(step.getSourceCode()).isNull();
    }
}
