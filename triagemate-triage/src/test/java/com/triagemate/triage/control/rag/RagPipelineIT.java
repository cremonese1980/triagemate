package com.triagemate.triage.control.rag;

import com.triagemate.testsupport.JdbcIntegrationTestBase;
import com.triagemate.triage.control.ai.HistoricalContextFormatter;
import com.triagemate.triage.control.decision.DecisionContext;
import com.triagemate.triage.control.decision.DecisionOutcome;
import com.triagemate.triage.control.decision.DecisionResult;
import com.triagemate.triage.control.decision.ReasonCode;
import com.triagemate.triage.control.policy.ConstantPolicyFamilyProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@Import({
        JdbcDecisionExplanationRepository.class,
        JdbcDecisionEmbeddingRepository.class,
        RagPipelineIT.TestConfig.class
})
class RagPipelineIT extends JdbcIntegrationTestBase {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ExplanationCurationService curationService;

    @Autowired
    private EmbeddingReindexService reindexService;

    @Autowired
    private DefaultDecisionMemoryService memoryService;

    @Autowired
    private JdbcDecisionEmbeddingRepository embeddingRepository;

    private final HistoricalContextFormatter formatter = new HistoricalContextFormatter();

    @BeforeEach
    void cleanTables() {
        jdbcTemplate.update("DELETE FROM decision_embeddings");
        jdbcTemplate.update("DELETE FROM decision_explanations");
    }

    @Test
    void fullPipeline_curateDecisions_reindex_retrieveSimilar_formatContext() {
        // Step A: Curate 3 decisions with distinct classifications
        curationService.curateFromDecision(
                decisionResult("dec-a", "DEVICE_ERROR", "sensor malfunction detected", "1.0.0"),
                decisionContext("evt-a", "sensor malfunction detected")
        );
        curationService.curateFromDecision(
                decisionResult("dec-b", "NORMAL", "routine maintenance check", "1.0.0"),
                decisionContext("evt-b", "routine maintenance check")
        );
        curationService.curateFromDecision(
                decisionResult("dec-c", "DEVICE_ERROR", "hardware failure on sensor", "1.0.0"),
                decisionContext("evt-c", "hardware failure on sensor")
        );

        // Step B: Run reindex
        ReindexResult reindexResult = reindexService.reindex();
        assertThat(reindexResult.created()).isEqualTo(3);
        assertThat(reindexResult.skipped()).isZero();
        assertThat(reindexResult.failed()).isZero();

        // Step C: Query with text similar to Decision A
        RetrievalFilters filters = new RetrievalFilters(List.of(), null, "basic-triage", null);
        List<DecisionExplanationContext> results =
                memoryService.findSimilarDecisions("sensor error detected", 2, filters);
        assertThat(results).hasSize(2);

        // Step D: Format context
        String formatted = formatter.format(results);
        assertThat(formatted).contains("SIMILAR HISTORICAL DECISIONS:");
        assertThat(formatted).contains("Consider these historical patterns");
    }

    @Test
    void pipeline_archivedExplanation_excludedFromRetrieval() {
        // Step A: Curate a decision and reindex
        curationService.curateFromDecision(
                decisionResult("dec-arch", "DEVICE_ERROR", "archived sensor fault", "1.0.0"),
                decisionContext("evt-arch", "archived sensor fault")
        );
        reindexService.reindex();

        // Step B: Archive it
        jdbcTemplate.update("UPDATE decision_explanations SET archived_at = NOW()");

        // Step C: Query — should return empty
        RetrievalFilters filters = new RetrievalFilters(List.of(), null, null, null);
        List<DecisionExplanationContext> results =
                memoryService.findSimilarDecisions("sensor fault", 5, filters);
        assertThat(results).isEmpty();
    }

    @Test
    void pipeline_reindex_idempotentOnSecondRun() {
        // Step A: Curate 2 decisions, reindex
        curationService.curateFromDecision(
                decisionResult("dec-i1", "DEVICE_ERROR", "idempotent test reason alpha", "1.0.0"),
                decisionContext("evt-i1", "idempotent test alpha")
        );
        curationService.curateFromDecision(
                decisionResult("dec-i2", "NORMAL", "idempotent test reason beta", "1.0.0"),
                decisionContext("evt-i2", "idempotent test beta")
        );

        ReindexResult first = reindexService.reindex();
        assertThat(first.created()).isEqualTo(2);

        // Step B: Reindex again — all should be skipped
        ReindexResult second = reindexService.reindex();
        assertThat(second.created()).isZero();
        assertThat(second.skipped()).isEqualTo(2);
    }

    // --- helpers ---

    private DecisionResult decisionResult(String decisionId, String classification,
                                           String reason, String policyVersion) {
        return DecisionResult.of(
                DecisionOutcome.ACCEPT, classification,
                Map.of("decisionId", decisionId),
                ReasonCode.POLICY_REJECTED, reason, policyVersion
        );
    }

    private DecisionContext<?> decisionContext(String eventId, String payload) {
        return DecisionContext.of(
                eventId, "InputReceived", 1, Instant.now(),
                Map.of("requestId", "req-" + eventId), payload
        );
    }

    // --- deterministic embedding service for tests ---

    static class DeterministicEmbeddingService implements EmbeddingService {
        @Override
        public float[] generateEmbedding(String text) {
            int hash = text.hashCode();
            float[] vector = new float[768];
            vector[0] = (hash & 0xFF) / 255f;
            vector[1] = ((hash >> 8) & 0xFF) / 255f;
            vector[2] = ((hash >> 16) & 0xFF) / 255f;
            return vector;
        }

        @Override
        public String getModelName() {
            return "test-deterministic";
        }
    }

    static class TestConfig {
        @Bean
        EmbeddingService embeddingService() {
            return new DeterministicEmbeddingService();
        }

        @Bean
        EmbeddingTextPreparer embeddingTextPreparer() {
            return new EmbeddingTextPreparer();
        }

        @Bean
        ContentHasher contentHasher() {
            return new ContentHasher();
        }

        @Bean
        ExplanationCurationService explanationCurationService(
                DecisionExplanationRepository repository
        ) {
            return new ExplanationCurationService(
                    repository, new ConstantPolicyFamilyProvider("basic-triage"),
                    new ContentHasher(), 0.5
            );
        }

        @Bean
        EmbeddingReindexService embeddingReindexService(
                EmbeddingService embeddingService,
                EmbeddingTextPreparer textPreparer,
                DecisionExplanationRepository explanationRepository,
                DecisionEmbeddingRepository embeddingRepository
        ) {
            return new EmbeddingReindexService(
                    embeddingService, textPreparer, explanationRepository, embeddingRepository
            );
        }

        @Bean
        DefaultDecisionMemoryService decisionMemoryService(
                EmbeddingService embeddingService,
                DecisionEmbeddingRepository embeddingRepository
        ) {
            return new DefaultDecisionMemoryService(embeddingService, embeddingRepository);
        }
    }
}
