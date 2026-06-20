package com.traceiq.config;

import com.traceiq.config.properties.AppProperties;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component("qdrantHealth")
public class QdrantHealthIndicator implements HealthIndicator {

    private final RestClient restClient;

    public QdrantHealthIndicator(AppProperties props) {
        this.restClient = RestClient.builder()
                .baseUrl(props.getQdrant().getUrl())
                .build();
    }

    @Override
    public Health health() {
        try {
            restClient.get().uri("/healthz").retrieve().toBodilessEntity();
            return Health.up().build();
        } catch (Exception e) {
            return Health.down().withException(e).build();
        }
    }
}
