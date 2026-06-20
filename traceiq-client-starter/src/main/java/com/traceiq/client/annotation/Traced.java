package com.traceiq.client.annotation;

import java.lang.annotation.*;

/**
 * Marks a method or type for TraceIQ execution-path tracing regardless of package config.
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Traced {
}
