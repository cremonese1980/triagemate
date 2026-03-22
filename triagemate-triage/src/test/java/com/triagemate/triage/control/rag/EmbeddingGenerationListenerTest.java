package com.triagemate.triage.control.rag;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EmbeddingGenerationListenerTest {

    private DecisionExplanationRepository explanationRepo;
    private DecisionEmbeddingRepository embeddingRepo;
    private EmbeddingService embeddingService;
    private EmbeddingTextPreparer textPreparer;
    private EmbeddingGenerationListener listener;

    @BeforeEach
    void setUp() {
        explanationRepo = mock(DecisionExplanationRepository.class);
        embeddingRepo = mock(DecisionEmbeddingRepository.class);
        embeddingService = mock(EmbeddingService.class);
        textPreparer = new EmbeddingTextPreparer();
        listener = new EmbeddingGenerationListener(explanationRepo, embeddingRepo, embeddingService, textPreparer);

        when(embeddingService.getModelName()).thenReturn("test-model");
    }

    @Test
    void onCurated_generatesAndSavesEmbedding() {
        DecisionExplanation explanation = testExplanation(42L);
        when(explanationRepo.findById(42L)).thenReturn(Optional.of(explanation));
        when(embeddingRepo.findIndexedExplanationIds(List.of(42L), "test-model")).thenReturn(Set.of());
        when(embeddingService.generateEmbedding(anyString())).thenReturn(new float[]{0.1f, 0.2f, 0.3f});

        listener.onExplanationCurated(new ExplanationCuratedEvent(42L));

        verify(embeddingRepo).save(argThat(e ->
                e.decisionExplanationId() == 42L && e.embeddingModel().equals("test-model")));
    }

    @Test
    void onCurated_alreadyIndexed_skips() {
        when(explanationRepo.findById(42L)).thenReturn(Optional.of(testExplanation(42L)));
        when(embeddingRepo.findIndexedExplanationIds(List.of(42L), "test-model")).thenReturn(Set.of(42L));

        listener.onExplanationCurated(new ExplanationCuratedEvent(42L));

        verify(embeddingService, never()).generateEmbedding(anyString());
        verify(embeddingRepo, never()).save(any());
    }

    @Test
    void onCurated_explanationNotFound_logsWarning() {
        when(explanationRepo.findById(99L)).thenReturn(Optional.empty());

        listener.onExplanationCurated(new ExplanationCuratedEvent(99L));

        verify(embeddingService, never()).generateEmbedding(anyString());
        verify(embeddingRepo, never()).save(any());
    }

    @Test
    void onCurated_embeddingFailure_logsWarningAndContinues() {
        when(explanationRepo.findById(42L)).thenReturn(Optional.of(testExplanation(42L)));
        when(embeddingRepo.findIndexedExplanationIds(List.of(42L), "test-model")).thenReturn(Set.of());
        when(embeddingService.generateEmbedding(anyString())).thenThrow(new RuntimeException("model unavailable"));

        listener.onExplanationCurated(new ExplanationCuratedEvent(42L));

        verify(embeddingRepo, never()).save(any());
    }

    @Test
    void onCurated_emptyEmbedding_logsWarning() {
        when(explanationRepo.findById(42L)).thenReturn(Optional.of(testExplanation(42L)));
        when(embeddingRepo.findIndexedExplanationIds(List.of(42L), "test-model")).thenReturn(Set.of());
        when(embeddingService.generateEmbedding(anyString())).thenReturn(new float[0]);

        listener.onExplanationCurated(new ExplanationCuratedEvent(42L));

        verify(embeddingRepo, never()).save(any());
    }

    private DecisionExplanation testExplanation(long id) {
        return new DecisionExplanation(
                id, "dec-1", "1.0.0", "basic-triage",
                "DEVICE_ERROR", "ACCEPT", "Error keywords detected",
                "test context summary", "hash-" + id,
                0.5, "system", Instant.now(), null
        );
    }
}
