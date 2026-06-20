package com.traceiq.domain;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "code_chunk")
public class CodeChunk {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "repo_name", length = 120)
    private String repoName;

    @Column(name = "service", length = 120)
    private String service;

    @Column(name = "fqcn", length = 400)
    private String fqcn;

    @Column(name = "method_name", length = 200)
    private String methodName;

    @Column(name = "param_types", length = 600)
    private String paramTypes;

    @Column(name = "method_key", length = 700)
    private String methodKey;

    @Column(name = "file_path", length = 600)
    private String filePath;

    @Column(name = "start_line")
    private Integer startLine;

    @Column(name = "end_line")
    private Integer endLine;

    @Column(name = "source_code", columnDefinition = "MEDIUMTEXT")
    private String sourceCode;

    @Column(name = "class_imports", columnDefinition = "TEXT")
    private String classImports;

    @Column(name = "last_commit_id", length = 64)
    private String lastCommitId;

    @Column(name = "last_commit_author", length = 200)
    private String lastCommitAuthor;

    @Column(name = "last_commit_at")
    private Instant lastCommitAt;

    @Column(name = "last_commit_message", length = 500)
    private String lastCommitMessage;

    @Column(name = "indexed_at")
    private Instant indexedAt;
}
