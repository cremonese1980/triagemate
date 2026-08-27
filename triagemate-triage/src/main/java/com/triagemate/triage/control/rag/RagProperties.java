package com.triagemate.triage.control.rag;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Objects;

@ConfigurationProperties(prefix = "triagemate.rag")
public record RagProperties(
        boolean enabled,
        AutoEmbed autoEmbed,
        String embeddingModel,
        int embeddingDimension,
        int maxContextSummaryLength,
        double defaultQualityScore,
        Retrieval retrieval,
        Cache cache
) {

    /**
     * Controls the synchronous, event-driven write path that embeds explanations as soon as they
     * are curated. Bound from {@code triagemate.rag.auto-embed.enabled}; when disabled, embeddings
     * are only produced by an explicit reindex.
     */
    public record AutoEmbed(boolean enabled) {
    }

    public record Retrieval(int topK, double minQualityScore, String minPolicyVersion) {
        public Retrieval {
            if (topK <= 0) topK = 3;
            if (minQualityScore <= 0.0 || minQualityScore > 1.0) minQualityScore = 0.5;
        }
    }

    public record Cache(int maxEntries) {
        public Cache {
            if (maxEntries <= 0) maxEntries = 10000;
        }
    }

    public RagProperties {
        if (autoEmbed == null) autoEmbed = new AutoEmbed(false);
        embeddingModel = Objects.requireNonNullElse(embeddingModel, "nomic-embed-text");
        if (embeddingDimension <= 0) embeddingDimension = 768;
        if (maxContextSummaryLength <= 0) maxContextSummaryLength = 500;
        if (defaultQualityScore <= 0.0 || defaultQualityScore > 1.0) defaultQualityScore = 0.5;
        if (retrieval == null) retrieval = new Retrieval(3, 0.5, null);
        if (cache == null) cache = new Cache(10000);
    }
}
