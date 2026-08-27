package com.triagemate.triage.control.rag;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Optional scheduled backfill for the RAG write path. Complements the synchronous auto-embed listener
 * by re-embedding any explanations that were curated while embedding was disabled or that failed to
 * embed at curation time (which is exactly what {@link EmbeddingGenerationListener} promises on error).
 *
 * <p>Disabled by default; enable with {@code triagemate.rag.reindex.scheduled.enabled=true}. The
 * cadence is controlled by {@code triagemate.rag.reindex.scheduled.interval-ms} (default 15 minutes)
 * and {@code triagemate.rag.reindex.scheduled.initial-delay-ms} (default 60 seconds). Each run first
 * checks {@link EmbeddingReindexService#isReindexNeeded()} to avoid needless database scans.
 */
@Component
@ConditionalOnProperty(name = "triagemate.rag.reindex.scheduled.enabled", havingValue = "true")
public class RagReindexScheduler {

    private static final Logger log = LoggerFactory.getLogger(RagReindexScheduler.class);

    private final ObjectProvider<EmbeddingReindexService> reindexServiceProvider;

    public RagReindexScheduler(ObjectProvider<EmbeddingReindexService> reindexServiceProvider) {
        this.reindexServiceProvider = reindexServiceProvider;
    }

    @Scheduled(
            fixedDelayString = "${triagemate.rag.reindex.scheduled.interval-ms:900000}",
            initialDelayString = "${triagemate.rag.reindex.scheduled.initial-delay-ms:60000}")
    public void backfill() {
        EmbeddingReindexService service = reindexServiceProvider.getIfAvailable();
        if (service == null) {
            log.debug("Scheduled RAG backfill skipped: embedding pipeline unavailable");
            return;
        }
        try {
            if (!service.isReindexNeeded()) {
                log.debug("Scheduled RAG backfill: nothing to reindex");
                return;
            }
            ReindexResult result = service.reindex();
            log.info("Scheduled RAG backfill complete model={} created={} skipped={} failed={}",
                    result.model(), result.created(), result.skipped(), result.failed());
        } catch (Exception e) {
            log.warn("Scheduled RAG backfill failed", e);
        }
    }
}
