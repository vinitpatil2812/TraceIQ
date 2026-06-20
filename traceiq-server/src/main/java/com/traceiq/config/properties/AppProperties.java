package com.traceiq.config.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Data
@Component
@ConfigurationProperties(prefix = "traceiq")
public class AppProperties {

    private BufferProps buffer = new BufferProps();
    private DedupProps dedup = new DedupProps();
    private AiProps ai = new AiProps();
    private EmbeddingProps embedding = new EmbeddingProps();
    private QdrantProps qdrant = new QdrantProps();
    private S3Props s3 = new S3Props();
    private CodeIndexProps codeindex = new CodeIndexProps();
    private String kafkaTopic = "traceiq.logs.v1";

    @Data
    public static class BufferProps {
        private long graceMs = 5000;
        private long idleEvictMs = 120000;
        private int maxEventsPerTrace = 10000;
        private int maxTraces = 50000;
    }

    @Data
    public static class DedupProps {
        private int windowMinutes = 60;
    }

    @Data
    public static class AiProps {
        private String model = "claude-sonnet-4-5";
        private int maxTokens = 1500;
        private int promptCharBudget = 60000;
    }

    @Data
    public static class EmbeddingProps {
        private String model = "text-embedding-3-small";
    }

    @Data
    public static class QdrantProps {
        private String url = "http://localhost:6333";
        private String collection = "incidents";
    }

    @Data
    public static class S3Props {
        private String bucket = "traceiq-logs";
        private String region = "ap-south-1";
        private String endpoint = "";
    }

    @Data
    public static class CodeIndexProps {
        private boolean indexOnStartup = false;
        private List<RepoConfig> repos = new ArrayList<>();
        private List<String> indexedPackages = new ArrayList<>();
    }

    @Data
    public static class RepoConfig {
        private String name;
        private String service;
        private String localPath;
        private String packagesPrefix;
    }
}
