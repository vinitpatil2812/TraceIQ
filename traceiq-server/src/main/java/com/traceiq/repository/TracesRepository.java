package com.traceiq.repository;

import com.traceiq.domain.Traces;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface TracesRepository extends JpaRepository<Traces, Long> {

    Optional<Traces> findByTraceId(String traceId);

    List<Traces> findByIncidentIdOrderByErrorAtDesc(Long incidentId);

    Optional<Traces> findTopByIncidentIdOrderByErrorAtDesc(Long incidentId);
}
