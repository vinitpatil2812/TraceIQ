package com.traceiq.domain;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "incident_details")
public class IncidentDetails {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "fingerprint", unique = true, length = 64)
    private String fingerprint;

    @Column(name = "service", length = 120)
    private String service;

    @Column(name = "environment", length = 20)
    private String environment;

    @Column(name = "exception_class", length = 300)
    private String exceptionClass;

    @Column(name = "ai_summary", columnDefinition = "TEXT")
    private String aiSummary;

    @Column(name = "root_cause", length = 1000)
    private String rootCause;

    @Column(name = "suggested_fix", length = 1000)
    private String suggestedFix;

    /** Stored as plain string for flexibility (HIGH/MEDIUM/LOW) */
    @Column(name = "severity", length = 10)
    private String severity;

    @Column(name = "business_flow", length = 300)
    private String businessFlow;

    @Column(name = "suspect_method_key", length = 700)
    private String suspectMethodKey;

    @Column(name = "execution_path_json", columnDefinition = "MEDIUMTEXT")
    private String executionPathJson;

    @Builder.Default
    @Column(name = "hit_count")
    private Integer hitCount = 1;

    @Column(name = "first_seen")
    private Instant firstSeen;

    @Column(name = "last_seen")
    private Instant lastSeen;

    @Builder.Default
    @Column(name = "status", length = 20)
    private String status = "OPEN";
}
