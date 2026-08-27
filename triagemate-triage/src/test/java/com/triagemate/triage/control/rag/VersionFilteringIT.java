package com.triagemate.triage.control.rag;

import com.triagemate.testsupport.JdbcIntegrationTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that semantic version filtering uses numeric (not lexicographic) comparison.
 * The SQL uses {@code string_to_array(policy_version, '.')::int[]} which correctly
 * treats 1.10.0 > 1.9.0. If someone reverts to lexicographic, these tests fail.
 */
@Import({JdbcDecisionEmbeddingRepository.class, JdbcDecisionExplanationRepository.class})
class VersionFilteringIT extends JdbcIntegrationTestBase {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JdbcDecisionEmbeddingRepository embeddingRepository;

    @Autowired
    private JdbcDecisionExplanationRepository explanationRepository;

    private long expId_1_0_0;
    private long expId_1_9_0;
    private long expId_1_10_0;
    private long expId_2_0_0;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM decision_embeddings");
        jdbcTemplate.update("DELETE FROM decision_explanations");

        expId_1_0_0 = explanationRepository.save(DecisionExplanation.create(
                "dec-v100", "1.0.0", "basic-triage",
                "DEVICE_ERROR", "ACCEPT",
                "Version 1.0.0 decision",
                "Context for v1.0.0",
                "hash-v100", 0.8
        ));
        expId_1_9_0 = explanationRepository.save(DecisionExplanation.create(
                "dec-v190", "1.9.0", "basic-triage",
                "DEVICE_ERROR", "ACCEPT",
                "Version 1.9.0 decision",
                "Context for v1.9.0",
                "hash-v190", 0.8
        ));
        expId_1_10_0 = explanationRepository.save(DecisionExplanation.create(
                "dec-v1100", "1.10.0", "basic-triage",
                "DEVICE_ERROR", "ACCEPT",
                "Version 1.10.0 decision",
                "Context for v1.10.0",
                "hash-v1100", 0.8
        ));
        expId_2_0_0 = explanationRepository.save(DecisionExplanation.create(
                "dec-v200", "2.0.0", "basic-triage",
                "DEVICE_ERROR", "ACCEPT",
                "Version 2.0.0 decision",
                "Context for v2.0.0",
                "hash-v200", 0.8
        ));

        // All embeddings use the same base vector so ordering is not a factor
        float[] vector = generateVector(768, 0.5f);
        embeddingRepository.save(DecisionEmbedding.create(expId_1_0_0, vector, "nomic-embed-text"));
        embeddingRepository.save(DecisionEmbedding.create(expId_1_9_0, vector, "nomic-embed-text"));
        embeddingRepository.save(DecisionEmbedding.create(expId_1_10_0, vector, "nomic-embed-text"));
        embeddingRepository.save(DecisionEmbedding.create(expId_2_0_0, vector, "nomic-embed-text"));
    }

    @Test
    void versionFilter_numericNotLexicographic() {
        // minPolicyVersion="1.10.0" should include 1.10.0 and 2.0.0, exclude 1.0.0 and 1.9.0
        // With lexicographic comparison, "1.9.0" > "1.10.0" so 1.9.0 would be INCORRECTLY included
        float[] query = generateVector(768, 0.5f);
        RetrievalFilters filters = new RetrievalFilters(List.of(), null, null, "1.10.0");

        List<DecisionExplanationContext> results =
                embeddingRepository.findSimilarWithFilters(query, "nomic-embed-text", 10, filters);

        Set<String> returnedVersions = results.stream()
                .map(DecisionExplanationContext::policyVersion)
                .collect(Collectors.toSet());

        assertThat(results).hasSize(2);
        assertThat(returnedVersions).containsExactlyInAnyOrder("1.10.0", "2.0.0");
        assertThat(returnedVersions).doesNotContain("1.9.0", "1.0.0");
    }

    @Test
    void versionFilter_matchesExactAndAbove() {
        // minPolicyVersion="1.9.0" should include 1.9.0, 1.10.0, 2.0.0; exclude 1.0.0
        float[] query = generateVector(768, 0.5f);
        RetrievalFilters filters = new RetrievalFilters(List.of(), null, null, "1.9.0");

        List<DecisionExplanationContext> results =
                embeddingRepository.findSimilarWithFilters(query, "nomic-embed-text", 10, filters);

        Set<String> returnedVersions = results.stream()
                .map(DecisionExplanationContext::policyVersion)
                .collect(Collectors.toSet());

        assertThat(results).hasSize(3);
        assertThat(returnedVersions).containsExactlyInAnyOrder("1.9.0", "1.10.0", "2.0.0");
        assertThat(returnedVersions).doesNotContain("1.0.0");
    }

    @Test
    void versionFilter_noFilter_returnsAll() {
        float[] query = generateVector(768, 0.5f);
        RetrievalFilters filters = new RetrievalFilters(List.of(), null, null, null);

        List<DecisionExplanationContext> results =
                embeddingRepository.findSimilarWithFilters(query, "nomic-embed-text", 10, filters);

        assertThat(results).hasSize(4);
    }

    private static float[] generateVector(int dimension, float baseValue) {
        float[] vector = new float[dimension];
        for (int i = 0; i < dimension; i++) {
            vector[i] = baseValue + (i * 0.0001f);
        }
        return vector;
    }
}
