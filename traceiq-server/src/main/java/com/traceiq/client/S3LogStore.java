package com.traceiq.client;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.traceiq.contract.LogEvent;
import com.traceiq.config.properties.AppProperties;
import com.traceiq.dto.ExecutionStep;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.net.URI;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class S3LogStore {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC);

    private final S3Client s3Client;
    private final String bucket;
    private final ObjectMapper objectMapper;

    public S3LogStore(AppProperties props, ObjectMapper objectMapper) {
        this.bucket = props.getS3().getBucket();
        this.objectMapper = objectMapper;

        S3ClientBuilder builder = S3Client.builder()
                .region(Region.of(props.getS3().getRegion()))
                .credentialsProvider(DefaultCredentialsProvider.create());

        String endpoint = props.getS3().getEndpoint();
        if (endpoint != null && !endpoint.isBlank()) {
            // TIQ-DECISION: path-style access for LocalStack compatibility
            builder.endpointOverride(URI.create(endpoint))
                    .forcePathStyle(true);
        }

        this.s3Client = builder.build();
    }

    /**
     * Uploads trace data to S3 and returns the S3 key.
     */
    public String upload(String traceId, String service, String environment, Instant at,
                         List<LogEvent> events, List<ExecutionStep> path) {
        try {
            String dateStr = DATE_FMT.format(at);
            String key = "traceiq-logs/" + environment + "/" + service + "/" + dateStr + "/" + traceId + ".json";

            Map<String, Object> body = new LinkedHashMap<>();
            body.put("traceId", traceId);
            body.put("events", events);
            body.put("executionPath", path);
            byte[] bytes = objectMapper.writeValueAsBytes(body);

            s3Client.putObject(PutObjectRequest.builder()
                    .bucket(bucket)
                    .key(key)
                    .contentType("application/json")
                    .build(), RequestBody.fromBytes(bytes));

            return key;
        } catch (Exception e) {
            throw new S3StoreException("Failed to upload trace " + traceId + " to S3", e);
        }
    }

    public S3TraceData download(String s3Key) {
        try {
            byte[] bytes = s3Client.getObjectAsBytes(
                    GetObjectRequest.builder().bucket(bucket).key(s3Key).build()
            ).asByteArray();

            Map<String, Object> map = objectMapper.readValue(bytes, new TypeReference<>() {});
            List<LogEvent> events = objectMapper.convertValue(map.get("events"), new TypeReference<>() {});
            List<ExecutionStep> path = objectMapper.convertValue(map.get("executionPath"), new TypeReference<>() {});
            return new S3TraceData(events, path);
        } catch (Exception e) {
            throw new S3StoreException("Failed to download trace from S3 key " + s3Key, e);
        }
    }

    public record S3TraceData(List<LogEvent> events, List<ExecutionStep> executionPath) {}
}
