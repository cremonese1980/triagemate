package com.triagemate.triage.control.rag;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Instant;
import java.util.List;
import java.util.Set;

public class EmbeddingGenerationListener {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingGenerationListener.class);

    private final DecisionExplanationRepository explanationRepo;
    private final DecisionEmbeddingRepository embeddingRepo;
    private final EmbeddingService embeddingService;
    private final EmbeddingTextPreparer textPreparer;

    public EmbeddingGenerationListener(
            DecisionExplanationRepository explanationRepo,
            DecisionEmbeddingRepository embeddingRepo,
            EmbeddingService embeddingService,
            EmbeddingTextPreparer textPreparer
    ) {
        this.explanationRepo = explanationRepo;
        this.embeddingRepo = embeddingRepo;
        this.embeddingService = embeddingService;
        this.textPreparer = textPreparer;
    }

    // AFTER_COMMIT: the explanation is curated inside the consumer's transaction, so the row is only
    // visible to this async listener's own connection once that transaction has committed. Firing on
    // publish (plain @EventListener) races the commit and finds no row.
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onExplanationCurated(ExplanationCuratedEvent event) {
        try {
            DecisionExplanation explanation = explanationRepo.findById(event.explanationId())
                    .orElse(null);
            if (explanation == null) {
                log.warn("Explanation not found for auto-embedding id={}", event.explanationId());
                return;
            }

            String model = embeddingService.getModelName();
            Set<Long> indexed = embeddingRepo.findIndexedExplanationIds(
                    List.of(event.explanationId()), model);
            if (!indexed.isEmpty()) {
                log.debug("Explanation already indexed id={} model={}", event.explanationId(), model);
                return;
            }

            String text = textPreparer.prepare(
                    explanation.decisionReason(), explanation.classification(),
                    explanation.decisionContextSummary());
            float[] embedding = embeddingService.generateEmbedding(text);
            if (embedding == null || embedding.length == 0) {
                log.warn("Empty embedding for explanation id={}", event.explanationId());
                return;
            }

            embeddingRepo.save(new DecisionEmbedding(
                    null, event.explanationId(), embedding, model, Instant.now()));
            log.info("Auto-embedded explanation id={} model={}", event.explanationId(), model);

        } catch (Exception e) {
            log.warn("Auto-embedding failed for explanation id={}, will be caught by reindex",
                    event.explanationId(), e);
        }
    }
}
