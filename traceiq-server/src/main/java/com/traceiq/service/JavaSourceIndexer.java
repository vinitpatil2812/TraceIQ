package com.traceiq.service;

import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.CallableDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.traceiq.config.properties.AppProperties;
import com.traceiq.domain.CodeChunk;
import com.traceiq.repository.CodeChunkRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.jgit.blame.BlameResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
@Service
@RequiredArgsConstructor
public class JavaSourceIndexer {

    private final CodeChunkRepository codeChunkRepository;
    private final GitBlameService gitBlameService;

    @Transactional
    public IndexResult indexRepo(AppProperties.RepoConfig repo) {
        gitBlameService.clearCache();
        List<String> errors = new ArrayList<>();
        int filesProcessed = 0;
        int methodsIndexed = 0;
        Set<String> seenFilePaths = new HashSet<>();

        try (Stream<Path> walk = Files.walk(Path.of(repo.getLocalPath()))) {
            List<Path> javaFiles = walk
                    .filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> {
                        String s = p.toString();
                        return !s.contains("/target/") && !s.contains("/build/") && !s.contains("/test/");
                    })
                    .collect(Collectors.toList());

            for (Path filePath : javaFiles) {
                try {
                    String absolutePath = filePath.toAbsolutePath().toString();
                    String relativePath = Path.of(repo.getLocalPath()).relativize(filePath).toString();
                    seenFilePaths.add(absolutePath);

                    CompilationUnit cu = StaticJavaParser.parse(filePath.toFile());
                    String packageName = cu.getPackageDeclaration()
                            .map(pd -> pd.getNameAsString()).orElse("");

                    // Collect imports as text
                    String classImports = cu.getImports().stream()
                            .map(Object::toString)
                            .collect(Collectors.joining("\n"));

                    // Pre-compute blame for this file
                    BlameResult blameResult = gitBlameService.blame(repo.getLocalPath(), relativePath);

                    int indexed = indexMethods(cu, repo, packageName, classImports, absolutePath,
                            relativePath, blameResult);
                    methodsIndexed += indexed;
                    filesProcessed++;
                } catch (Exception e) {
                    errors.add("Error parsing " + filePath + ": " + e.getMessage());
                    log.warn("Failed to parse {}: {}", filePath, e.getMessage());
                }
            }

            // Delete chunks for files no longer present
            deleteStaleChunks(repo.getService(), seenFilePaths);

        } catch (Exception e) {
            errors.add("Failed to walk repo " + repo.getLocalPath() + ": " + e.getMessage());
        }

        return IndexResult.builder()
                .repoName(repo.getName())
                .filesProcessed(filesProcessed)
                .methodsIndexed(methodsIndexed)
                .errors(errors)
                .build();
    }

    private int indexMethods(CompilationUnit cu, AppProperties.RepoConfig repo,
                              String packageName, String classImports,
                              String absolutePath, String relativePath,
                              BlameResult blameResult) {
        int count = 0;
        Instant now = Instant.now();

        // Process method declarations
        for (MethodDeclaration md : cu.findAll(MethodDeclaration.class)) {
            try {
                count += upsertCallable(md, repo, packageName, classImports,
                        absolutePath, relativePath, blameResult, now) ? 1 : 0;
            } catch (Exception e) {
                log.debug("Failed to index method {}: {}", md.getNameAsString(), e.getMessage());
            }
        }

        // Process constructors
        for (ConstructorDeclaration cd : cu.findAll(ConstructorDeclaration.class)) {
            try {
                count += upsertCallable(cd, repo, packageName, classImports,
                        absolutePath, relativePath, blameResult, now) ? 1 : 0;
            } catch (Exception e) {
                log.debug("Failed to index constructor {}: {}", cd.getNameAsString(), e.getMessage());
            }
        }

        return count;
    }

    @SuppressWarnings("unchecked")
    private boolean upsertCallable(CallableDeclaration<?> decl, AppProperties.RepoConfig repo,
                                    String packageName, String classImports,
                                    String absolutePath, String relativePath,
                                    BlameResult blameResult, Instant now) {
        // Build FQCN from enclosing type chain
        List<String> typeParts = new ArrayList<>();
        Optional<ClassOrInterfaceDeclaration> ancestor = decl.findAncestor(ClassOrInterfaceDeclaration.class);
        while (ancestor.isPresent()) {
            typeParts.add(0, ancestor.get().getNameAsString());
            ancestor = ancestor.get().findAncestor(ClassOrInterfaceDeclaration.class);
        }
        if (typeParts.isEmpty()) return false;
        String fqcn = packageName.isEmpty() ? String.join(".", typeParts)
                : packageName + "." + String.join(".", typeParts);

        String methodName = decl.getNameAsString();

        // Parameter types — simple names only
        String paramTypes = decl.getParameters().stream()
                .map(p -> {
                    String t = p.getType().asString();
                    int dot = t.lastIndexOf('.');
                    return dot >= 0 ? t.substring(dot + 1) : t;
                })
                .collect(Collectors.joining(","));

        String methodKey = fqcn + "#" + methodName + "(" + paramTypes + ")";

        if (!decl.getRange().isPresent()) return false;
        int startLine = decl.getRange().get().begin.line;
        int endLine = decl.getRange().get().end.line;

        // Build source code (prepend javadoc if present)
        StringBuilder source = new StringBuilder();
        decl.getComment().ifPresent(c -> source.append(c.toString()).append("\n"));
        source.append(decl.toString());

        // Git blame
        GitBlameService.CommitInfo commitInfo = gitBlameService.getMostRecentCommit(blameResult, startLine, endLine);

        // Upsert
        Optional<CodeChunk> existing = codeChunkRepository.findByServiceAndMethodKey(repo.getService(), methodKey);
        CodeChunk chunk;
        if (existing.isPresent()) {
            chunk = existing.get();
            chunk.setSourceCode(source.toString());
            chunk.setStartLine(startLine);
            chunk.setEndLine(endLine);
            chunk.setClassImports(classImports);
            chunk.setIndexedAt(now);
        } else {
            chunk = CodeChunk.builder()
                    .repoName(repo.getName())
                    .service(repo.getService())
                    .fqcn(fqcn)
                    .methodName(methodName)
                    .paramTypes(paramTypes)
                    .methodKey(methodKey)
                    .filePath(absolutePath)
                    .startLine(startLine)
                    .endLine(endLine)
                    .sourceCode(source.toString())
                    .classImports(classImports)
                    .indexedAt(now)
                    .build();
        }

        if (commitInfo != null) {
            chunk.setLastCommitId(commitInfo.shortId());
            chunk.setLastCommitAuthor(commitInfo.authorName());
            chunk.setLastCommitAt(commitInfo.commitTime());
            chunk.setLastCommitMessage(commitInfo.getMessage());
        }

        codeChunkRepository.save(chunk);
        return true;
    }

    private void deleteStaleChunks(String service, Set<String> seenFilePaths) {
        // TIQ-DECISION: Load all file paths for service, delete those no longer present
        codeChunkRepository.findAll().stream()
                .filter(c -> service.equals(c.getService()))
                .filter(c -> !seenFilePaths.contains(c.getFilePath()))
                .forEach(c -> codeChunkRepository.deleteByServiceAndFilePath(service, c.getFilePath()));
    }
}
