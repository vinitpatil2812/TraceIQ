package com.traceiq.client;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

@Data
@ConfigurationProperties(prefix = "traceiq.client")
public class TraceIqClientProperties {
    private String kafkaBootstrap = "localhost:9092";
    private String topic = "traceiq.logs.v1";
    private String serviceName = "unknown-service";
    private String environment = "DEV";
    private List<String> tracePackages = new ArrayList<>();
    /** If true, ship log lines even when no traceId is in MDC (unless no marker present) */
    private boolean shipUntraced = false;
}
