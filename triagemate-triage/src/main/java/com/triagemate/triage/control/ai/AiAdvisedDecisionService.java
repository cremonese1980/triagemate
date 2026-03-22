package com.triagemate.triage.control.ai;

import com.triagemate.triage.control.ai.audit.AiAuditService;
import com.triagemate.triage.control.ai.metrics.AiCostTracker;
import com.triagemate.triage.control.ai.metrics.AiMetrics;
import com.triagemate.triage.control.ai.resilience.AiAdvisoryExecutor;
import com.triagemate.triage.control.ai.resilience.BudgetExceededException;

import com.triagemate.triage.control.decision.DecisionContext;
import com.triagemate.triage.control.decision.DecisionResult;
import com.triagemate.triage.control.decision.DecisionService;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeoutException;

/**
 * Decorator around {@link DecisionService} that adds an AI advisory layer.
 * <p>
 * Flow: deterministic decision -> AI advisory -> validate -> audit -> assemble final result.
 * If AI fails for any reason, the deterministic result is returned unchanged.
 */
public class AiAdvisedDecisionService implements DecisionService {

    private static final Logger log = LoggerFactory.getLogger(AiAdvisedDecisionService.class);

    private final DecisionService delegate;
    private final AiAdvisoryExecutor advisoryExecutor;
    private final AiAdviceValidator adviceValidator;
    private final AiAuditService auditService;
    private final AiCostTracker costTracker;
    private final AiMetrics metrics;
    private final AiAdvisoryProperties properties;

    public AiAdvisedDecisionService(
            DecisionService delegate,
            AiAdvisoryExecutor advisoryExecutor,
            AiAdviceValidator adviceValidator,
            AiAuditService auditService,
            AiCostTracker costTracker,
            AiMetrics metrics,
            AiAdvisoryProperties properties
    ) {
        this.delegate = delegate;
        this.advisoryExecutor = advisoryExecutor;
        this.adviceValidator = adviceValidator;
        this.auditService = auditService;
        this.costTracker = costTracker;
        this.metrics = metrics;
        this.properties = properties;
    }

    @Override
    public DecisionResult decide(DecisionContext<?> context) {
        // Step 1: Deterministic decision (existing pipeline)
        DecisionResult deterministicResult = delegate.decide(context);

        // Step 2: AI advisory (optional, bounded)
        AiDecisionAdvice advice = getAiAdvice(context, deterministicResult);

        // Step 3: Validate AI advice against policy
        ValidatedAdvice validated = adviceValidator.validate(deterministicResult, advice);

        // Step 4: Audit
        if (advice.isPresent()) {
            auditService.record(context, deterministicResult, advice, validated);
            metrics.recordCall(advice.provider(), "success", advice.latencyMs());
            if (advice.costUsd() > 0) {
                costTracker.recordActualCost(properties.cost().estimatedCostUsd(), advice.costUsd());
                metrics.recordCost(advice.provider(), advice.costUsd());
            }
        }

        // Step 5: Record validation outcome metrics
        if (validated.isAccepted()) {
            metrics.recordAdviceAccepted();
        } else if (validated.status() == ValidatedAdvice.Status.REJECTED) {
            metrics.recordAdviceRejected();
        }

        // Step 6: Assemble final result
        return assembleResult(deterministicResult, validated);
    }

    private AiDecisionAdvice getAiAdvice(DecisionContext<?> context, DecisionResult deterministicResult) {
        try {
            costTracker.checkAndReserveBudget(properties.cost().estimatedCostUsd());
            return advisoryExecutor.execute(context, deterministicResult, properties.timeouts().advisory());

        } catch (RejectedExecutionException e) {
            log.warn("AI executor queue full, falling back to deterministic decision");
            metrics.recordFallback("queue_full");
            auditService.recordError(context, deterministicResult, "QUEUE_FULL", e.getMessage());
            return AiDecisionAdvice.NONE;

        } catch (CallNotPermittedException e) {
            log.warn("AI circuit breaker open, falling back to deterministic decision");
            metrics.recordFallback("circuit_breaker_open");
            auditService.recordError(context, deterministicResult, "CIRCUIT_BREAKER_OPEN", e.getMessage());
            return AiDecisionAdvice.NONE;

        } catch (BudgetExceededException e) {
            log.warn("AI budget exceeded: {}", e.getMessage());
            metrics.recordFallback("budget_exceeded");
            auditService.recordError(context, deterministicResult, "BUDGET_EXCEEDED", e.getMessage());
            return AiDecisionAdvice.NONE;

        } catch (Exception e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;

            if (cause instanceof CallNotPermittedException) {
                log.warn("AI circuit breaker open, falling back to deterministic decision");
                metrics.recordFallback("circuit_breaker_open");
                auditService.recordError(context, deterministicResult, "CIRCUIT_BREAKER_OPEN", cause.getMessage());
                return AiDecisionAdvice.NONE;
            }

            String errorType = cause instanceof TimeoutException ? "TIMEOUT" : "ERROR";
            String errorMessage = cause.getMessage() != null ? cause.getMessage()
                    : errorType + " after " + properties.timeouts().advisory().toMillis() + "ms";
            log.warn("AI advisory failed ({}): {}", errorType, errorMessage);
            metrics.recordFallback(errorType.toLowerCase());
            metrics.recordCall(properties.provider(), "error", 0);
            auditService.recordError(context, deterministicResult, errorType, errorMessage);
            return AiDecisionAdvice.NONE;
        }
    }

    private DecisionResult assembleResult(DecisionResult deterministicResult, ValidatedAdvice validated) {
        Map<String, Object> enrichedAttributes = new HashMap<>(deterministicResult.attributes());

        enrichedAttributes.put("aiAdvicePresent", validated.advice().isPresent());
        enrichedAttributes.put("aiAdviceAccepted", validated.isAccepted());
        enrichedAttributes.put("aiAdviceStatus", validated.status().name());

        if (validated.rejectionReason() != null) {
            enrichedAttributes.put("aiAdviceRejectedReason", validated.rejectionReason());
        }

        if (validated.advice().isPresent()) {
            enrichedAttributes.put("aiConfidence", validated.advice().confidence());
            enrichedAttributes.put("aiModelVersion", validated.advice().modelVersion());
            enrichedAttributes.put("aiPromptVersion", validated.advice().promptVersion());
            enrichedAttributes.put("aiSuggestedClassification", validated.advice().suggestedClassification());
        }

        if (validated.isAccepted()) {
            enrichedAttributes.put("aiOverrideApplied", true);
            enrichedAttributes.put("originalOutcome", deterministicResult.outcome().name());
            enrichedAttributes.put("strategy", "ai-override");
            return DecisionResult.of(
                    deterministicResult.outcome(),
                    validated.advice().suggestedClassification(),
                    enrichedAttributes,
                    deterministicResult.reasonCode(),
                    "AI override: " + validated.advice().reasoning(),
                    deterministicResult.policyVersion()
            );
        }

        return DecisionResult.of(
                deterministicResult.outcome(),
                deterministicResult.reason(),
                enrichedAttributes,
                deterministicResult.reasonCode(),
                deterministicResult.humanReadableReason(),
                deterministicResult.policyVersion()
        );
    }
}
