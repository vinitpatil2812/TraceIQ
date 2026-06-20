package com.traceiq.domain;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "traces")
public class Traces {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "trace_id", unique = true, length = 64)
    private String traceId;

    /** FK stored as plain Long — no @ManyToOne to keep things simple */
    @Column(name = "incident_id")
    private Long incidentId;

    @Column(name = "user_id", length = 120)
    private String userId;

    @Column(name = "endpoint", length = 400)
    private String endpoint;

    @Column(name = "http_method", length = 10)
    private String httpMethod;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Column(name = "s3_path", length = 600)
    private String s3Path;

    @Column(name = "error_at")
    private Instant errorAt;
}
