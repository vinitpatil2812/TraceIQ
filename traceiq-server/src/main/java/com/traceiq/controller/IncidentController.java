package com.traceiq.controller;

import com.traceiq.domain.IncidentDetails;
import com.traceiq.client.QdrantService;
import com.traceiq.repository.IncidentDetailsRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/incidents")
public class IncidentController {

    private final IncidentDetailsRepository incidentRepo;
    private final QdrantService qdrantService;

    @GetMapping
    public ResponseEntity<Page<IncidentDetails>> list(
            @RequestParam(required = false) String service,
            @RequestParam(required = false) String environment,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        log.info("Received request to list incidents: service={} environment={} severity={} status={}",
                service, environment, severity, status);

        Specification<IncidentDetails> spec = Specification.where(null);
        if (service != null) spec = spec.and((r, q, cb) -> cb.equal(r.get("service"), service));
        if (environment != null) spec = spec.and((r, q, cb) -> cb.equal(r.get("environment"), environment));
        if (severity != null) spec = spec.and((r, q, cb) -> cb.equal(r.get("severity"), severity));
        if (status != null) spec = spec.and((r, q, cb) -> cb.equal(r.get("status"), status));

        Page<IncidentDetails> result = incidentRepo.findAll(spec,
                PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "lastSeen")));
        return ResponseEntity.ok(result);
    }

    @PatchMapping("/{id}")
    public ResponseEntity<IncidentDetails> updateStatus(
            @PathVariable Long id,
            @RequestBody Map<String, String> body) {

        log.info("Received request to update incident status: id={}", id);

        String newStatus = body.get("status");
        if (newStatus == null || newStatus.isBlank()) {
            throw new IllegalArgumentException("status must be provided");
        }

        IncidentDetails incident = incidentRepo.findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Incident not found: " + id));
        incident.setStatus(newStatus.toUpperCase());
        incidentRepo.save(incident);

        try {
            qdrantService.updateStatus(id, newStatus.toUpperCase());
        } catch (Exception e) {
            log.warn("Qdrant status sync failed for incident {} (continuing): {}", id, e.getMessage());
        }

        return ResponseEntity.ok(incident);
    }
}
