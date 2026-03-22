package com.triagemate.triage.control.ai;


import com.triagemate.triage.control.ai.adapter.PromptSanitizer;
import com.triagemate.triage.control.ai.adapter.PromptTemplateService;
import com.triagemate.triage.control.ai.adapter.SpringAiDecisionAdvisor;

import com.triagemate.triage.control.decision.DecisionContext;
import com.triagemate.triage.control.decision.DecisionOutcome;
import com.triagemate.triage.control.decision.DecisionResult;
import com.triagemate.triage.control.decision.ReasonCode;
import com.triagemate.triage.control.policy.ConstantPolicyFamilyProvider;
import com.triagemate.triage.control.rag.DecisionExplanationContext;
import com.triagemate.triage.control.rag.DecisionMemoryService;
import com.triagemate.triage.control.rag.RagProperties;
import com.triagemate.triage.control.rag.RetrievalFilters;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SpringAiDecisionAdvisorRagTest {

    private PromptTemplateService promptTemplateService;
    private PromptSanitizer promptSanitizer;
    private DecisionMemoryService memoryService;
    private SpringAiDecisionAdvisor advisor;

    @BeforeEach
    void setUp() {
        promptTemplateService = mock(PromptTemplateService.class);
        promptSanitizer = new PromptSanitizer();
        memoryService = mock(DecisionMemoryService.class);

        AiAdvisoryProperties properties = new AiAdvisoryProperties(
                true,
                "anthropic",
                "claude",
                "v1",
                Set.of("RULE_ERROR_KEYWORDS"),
                new AiAdvisoryProperties.Timeouts(java.time.Duration.ofSeconds(5)),
                new AiAdvisoryProperties.Cost(0.05, 100.0, 0.003),
                new AiAdvisoryProperties.Validation(0.7, 0.85)
        );

        RagProperties ragProperties = new RagProperties(

                true, "nomic-embed-text", 768, 800, 0.5,
                new RagProperties.Retrieval(3, 0.7, "2.0.0"),
                null

        );

        advisor = new SpringAiDecisionAdvisor(
                null,
                promptTemplateService,
                null,
                promptSanitizer,
                properties,
                memoryService,
                new ConstantPolicyFamilyProvider("basic-triage"),
                ragProperties
        );
    }

    @Test
    void buildPromptUsesDeterministicClassificationInsteadOfOutcome() {
        when(promptTemplateService.render(any())).thenAnswer(invocation -> {
            Map<String, String> vars = invocation.getArgument(0);
            return vars.get("classification") + "|" + vars.get("outcome");
        });
        when(memoryService.findSimilarDecisions(any(), eq(3), any())).thenReturn(List.of());

        String prompt = ReflectionTestUtils.invokeMethod(
                advisor,
                "buildPrompt",
                context("payload"),
                decisionResult()
        );

        assertThat(prompt).isEqualTo("POLICY_REJECTED|ACCEPT");
    }

    @Test
    void retrieveHistoricalContextBuildsSemanticQueryWithClassificationAndReason() {
        when(memoryService.findSimilarDecisions(any(), eq(3), any())).thenReturn(List.of(
                new DecisionExplanationContext(1L, "RULE_ERROR_KEYWORDS", "ACCEPT",
                        "Historical reason", "ctx", "2.1.0", "basic-triage", 0.9, 0.95)
        ));

        String context = ReflectionTestUtils.invokeMethod(
                advisor,
                "retrieveHistoricalContext",
                decisionResult()
        );

        verify(memoryService).findSimilarDecisions(
                eq("classification: POLICY_REJECTED\nreason: Human readable reason"),
                eq(3),
                eq(new RetrievalFilters(List.of(), 0.7, "basic-triage", "2.0.0"))
        );
        assertThat(context).contains("SIMILAR HISTORICAL DECISIONS");
    }

    private DecisionContext<?> context(String payload) {
        return DecisionContext.of("evt-1", "InputReceived", 1, Instant.now(), Map.of(), payload);
    }

    private DecisionResult decisionResult() {
        return DecisionResult.of(
                DecisionOutcome.ACCEPT,
                "RULE_ERROR_KEYWORDS",
                Map.of(),
                ReasonCode.POLICY_REJECTED,
                "Human readable reason",
                "2.1.0"
        );
    }
}
