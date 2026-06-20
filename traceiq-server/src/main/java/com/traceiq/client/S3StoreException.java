package com.traceiq.client;

public class S3StoreException extends RuntimeException {
    public S3StoreException(String message, Throwable cause) {
        super(message, cause);
    }
}
