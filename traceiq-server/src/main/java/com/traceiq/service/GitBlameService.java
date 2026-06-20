package com.traceiq.service;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.blame.BlameResult;
import org.eclipse.jgit.revwalk.RevCommit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.File;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

@Slf4j
@Service
public class GitBlameService {

    public record CommitInfo(String shortId, String authorName, Instant commitTime, String message) {}

    // Cache per (repoPath, relativePath) per indexing run
    private final Map<String, BlameResult> blameCache = new HashMap<>();

    public void clearCache() {
        blameCache.clear();
    }

    public BlameResult blame(String repoPath, String relativePath) {
        String key = repoPath + "|" + relativePath;
        if (blameCache.containsKey(key)) return blameCache.get(key);
        try {
            Git git = Git.open(new File(repoPath));
            BlameResult result = git.blame()
                    .setFilePath(relativePath)
                    .call();
            if (result != null) result.computeAll();
            blameCache.put(key, result);
            git.close();
            return result;
        } catch (Exception e) {
            log.debug("Git blame unavailable for {}/{}: {}", repoPath, relativePath, e.getMessage());
            blameCache.put(key, null);
            return null;
        }
    }

    /**
     * Finds the most recent commit touching lines [startLine, endLine] (1-indexed).
     */
    public CommitInfo getMostRecentCommit(BlameResult result, int startLine, int endLine) {
        if (result == null) return null;
        RevCommit mostRecent = null;
        for (int i = startLine - 1; i < endLine && i < result.getResultContents().size(); i++) {
            RevCommit commit = result.getSourceCommit(i);
            if (commit == null) continue;
            if (mostRecent == null || commit.getCommitterIdent().getWhen().after(
                    mostRecent.getCommitterIdent().getWhen())) {
                mostRecent = commit;
            }
        }
        if (mostRecent == null) return null;
        String shortId = mostRecent.getName().substring(0, Math.min(12, mostRecent.getName().length()));
        String author = mostRecent.getAuthorIdent().getName();
        Instant time = mostRecent.getCommitterIdent().getWhenAsInstant();
        // Use first line of commit message
        String msg = mostRecent.getFullMessage();
        if (msg != null) {
            int nl = msg.indexOf('\n');
            msg = nl > 0 ? msg.substring(0, nl) : msg;
        }
        return new CommitInfo(shortId, author, time, msg);
    }
}
