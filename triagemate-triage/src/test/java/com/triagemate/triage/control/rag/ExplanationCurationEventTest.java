package com.triagemate.triage.control.rag;

import com.triagemate.triage.control.decision.DecisionContext;
import com.triagemate.triage.control.decision.DecisionOutcome;
import com.triagemate.triage.control.decision.DecisionResult;
import com.triagemate.triage.control.decision.ReasonCode;
import com.triagemate.triage.control.policy.PolicyFamilyProvider;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.time.Instant;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ExplanationCurationEventTest {

    @Test
    void curateFromDecision_publishesEvent_onSuccess() {
        ExplanationCurationServiceTest.InMemoryExplanationRepository repo =
                new ExplanationCurationServiceTest.InMemoryExplanationRepository();
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        PolicyFamilyProvider familyProvider = () -> "basic-triage";

        ExplanationCurationService service = new ExplanationCurationService(
                repo, familyProvider, new ContentHasher(), 0.5, publisher);

        service.curateFromDecision(acceptResult(), testContext());

        verify(publisher).publishEvent(any(ExplanationCuratedEvent.class));
    }

    @Test
    void curateFromDecision_noEvent_onDuplicate() {
        ExplanationCurationServiceTest.InMemoryExplanationRepository repo =
                new ExplanationCurationServiceTest.InMemoryExplanationRepository();
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        PolicyFamilyProvider familyProvider = () -> "basic-triage";

        ExplanationCurationService service = new ExplanationCurationService(
                repo, familyProvider, new ContentHasher(), 0.5, publisher);

        service.curateFromDecision(acceptResult(), testContext());
        reset(publisher);

        // Second call — duplicate
        service.curateFromDecision(acceptResult(), testContext());

        verify(publisher, never()).publishEvent(any());
    }

    @Test
    void curateFromDecision_noEvent_onFilteredOutcome() {
        ExplanationCurationServiceTest.InMemoryExplanationRepository repo =
                new ExplanationCurationServiceTest.InMemoryExplanationRepository();
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        PolicyFamilyProvider familyProvider = () -> "basic-triage";

        ExplanationCurationService service = new ExplanationCurationService(
                repo, familyProvider, new ContentHasher(), 0.5, publisher);

        DecisionResult retryResult = DecisionResult.of(
                DecisionOutcome.RETRY, "retry-reason", Map.of("decisionId", "test-id"),
                ReasonCode.RETRYABLE_CONDITION, "Retryable condition detected", "1.0.0"
        );
        service.curateFromDecision(retryResult, testContext());

        verify(publisher, never()).publishEvent(any());
    }

    private DecisionResult acceptResult() {
        return DecisionResult.of(
                DecisionOutcome.ACCEPT, "RULE_ERROR_KEYWORDS", Map.of("decisionId", "test-id"),
                ReasonCode.POLICY_REJECTED, "Error keywords detected in message", "1.0.0"
        );
    }

    private DecisionContext<?> testContext() {
        return DecisionContext.of(
                "evt-1", "InputReceived", 1, Instant.now(),
                Map.of("requestId", "req-1"), "test payload"
        );
    }
}
