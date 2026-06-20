package com.traceiq.repository;

import com.traceiq.domain.IncidentDetails;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface IncidentDetailsRepository extends JpaRepository<IncidentDetails, Long>,
        JpaSpecificationExecutor<IncidentDetails> {

    Optional<IncidentDetails> findByFingerprint(String fingerprint);

    Optional<IncidentDetails> findByFingerprintAndLastSeenAfter(String fingerprint, Instant since);

    List<IncidentDetails> findByServiceAndEnvironmentAndStatus(
            String service, String environment, String status, Pageable pageable);

    @Transactional
    @Modifying
    @Query("UPDATE IncidentDetails i SET i.hitCount = i.hitCount + 1, i.lastSeen = :now WHERE i.id = :id")
    void incrementHitCount(@Param("id") Long id, @Param("now") Instant now);

    Page<IncidentDetails> findAll(Specification<IncidentDetails> spec, Pageable pageable);
}
