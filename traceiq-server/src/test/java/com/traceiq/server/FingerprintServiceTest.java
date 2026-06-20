package com.traceiq.server;

import com.traceiq.server.analyze.FingerprintService;
import com.traceiq.server.path.ExecutionStep;
import com.traceiq.server.path.StepType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FingerprintServiceTest {

    private final FingerprintService service = new FingerprintService();

    private ExecutionStep errorStep(String exceptionClass, String message, String fqcn, String method) {
        return ExecutionStep.builder()
                .type(StepType.ERROR)
                .exceptionClass(exceptionClass)
                .exceptionMessage(message)
                .fqcn(fqcn)
                .method(method)
                .build();
    }

    @Test
    void sameExceptionDifferentUUIDsProduceSameFingerprint() {
        ExecutionStep s1 = errorStep("java.util.NoSuchElementException",
                "No value present for id 550e8400-e29b-41d4-a716-446655440000",
                "com.example.Service", "findOrder");
        ExecutionStep s2 = errorStep("java.util.NoSuchElementException",
                "No value present for id 6ba7b810-9dad-11d1-80b4-00c04fd430c8",
                "com.example.Service", "findOrder");

        assertThat(service.compute(s1)).isEqualTo(service.compute(s2));
    }

    @Test
    void sameExceptionDifferentNumbersProduceSameFingerprint() {
        ExecutionStep s1 = errorStep("java.lang.ArithmeticException",
                "Order 12345 has balance 99.99", "com.example.Calc", "divide");
        ExecutionStep s2 = errorStep("java.lang.ArithmeticException",
                "Order 67890 has balance 1.00", "com.example.Calc", "divide");

        assertThat(service.compute(s1)).isEqualTo(service.compute(s2));
    }

    @Test
    void differentExceptionClassProducesDifferentFingerprint() {
        ExecutionStep s1 = errorStep("java.lang.NullPointerException",
                "Cannot invoke method on null", "com.example.Foo", "bar");
        ExecutionStep s2 = errorStep("java.lang.IllegalStateException",
                "Cannot invoke method on null", "com.example.Foo", "bar");

        assertThat(service.compute(s1)).isNotEqualTo(service.compute(s2));
    }
}
