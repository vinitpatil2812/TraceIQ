package com.traceiq.client.annotation;

import java.lang.annotation.*;

/**
 * Suppresses TraceIQ tracing on a method even if the enclosing type is instrumented.
 */
@Target({ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface NoTrace {
}
