package com.traceiq.repository;

import com.traceiq.domain.CodeChunk;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Repository
public interface CodeChunkRepository extends JpaRepository<CodeChunk, Long> {

    Optional<CodeChunk> findByServiceAndMethodKey(String service, String methodKey);

    List<CodeChunk> findByServiceAndFqcnAndMethodName(String service, String fqcn, String methodName);

    @Transactional
    void deleteByServiceAndFilePath(String service, String filePath);
}
