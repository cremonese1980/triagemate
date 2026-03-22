package com.triagemate.triage.control.ai.resilience;

import com.triagemate.triage.control.ai.AiDecisionAdvice;
import com.triagemate.triage.control.ai.AiDecisionAdvisor;
import com.triagemate.triage.control.ai.metrics.AiMetrics;
import com.triagemate.triage.control.decision.DecisionContext;
import com.triagemate.triage.control.decision.DecisionOutcome;
import com.triagemate.triage.control.decision.DecisionResult;
import com.triagemate.triage.control.decision.ReasonCode;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

import static org.junit.jupiter.api.Assertions.*;

class AiAdvisoryExecutorTest {

    private SimpleMeterRegistry meterRegistry;
    private AiMetrics metrics;
    private CircuitBreaker cb;
    private Retry noRetry;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        metrics = new AiMetrics(meterRegistry);
        cb = CircuitBreakerRegistry.of(CircuitBreakerConfig.ofDefaults()).circuitBreaker("test");
        noRetry = RetryRegistry.of(RetryConfig.custom().maxAttempts(1).build()).retry("test");
    }

    @Test
    void execute_success_returnsAdviceAndRecordsMetrics() {
        AiDecisionAdvice expected = validAdvice();
        AiDecisionAdvisor stubAdvisor = (ctx, det) -> expected;

        AiAdvisoryExecutor executor = new AiAdvisoryExecutor(
                stubAdvisor, metrics, cb, noRetry, Executors.newSingleThreadExecutor());

        AiDecisionAdvice result = executor.execute(createContext(), deterministicResult(), Duration.ofSeconds(5));

        assertSame(expected, result);
        assertTrue(meterRegistry.find("triagemate.ai.calls.total")
                .tag("status", "success").counter().count() >= 1.0);
    }

    @Test
    void execute_timeout_throwsTransientAndRecordsMetrics() {
        AiDecisionAdvisor slowAdvisor = (ctx, det) -> {
            try { Thread.sleep(5000); } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return validAdvice();
        };

        AiAdvisoryExecutor executor = new AiAdvisoryExecutor(
                slowAdvisor, metrics, cb, noRetry, Executors.newSingleThreadExecutor());

        TransientAiException ex = assertThrows(TransientAiException.class,
                () -> executor.execute(createContext(), deterministicResult(), Duration.ofMillis(50)));

        assertTrue(ex.getMessage().contains("timed out"));
        assertTrue(meterRegistry.find("triagemate.ai.calls.total")
                .tag("status", "timeout").counter().count() >= 1.0);
    }

    @Test
    void execute_transientFailure_propagatesAndRecordsMetrics() {
        TransientAiException failure = new TransientAiException("network error");
        AiDecisionAdvisor failAdvisor = (ctx, det) -> { throw failure; };

        AiAdvisoryExecutor executor = new AiAdvisoryExecutor(
                failAdvisor, metrics, cb, noRetry, Executors.newSingleThreadExecutor());

        TransientAiException ex = assertThrows(TransientAiException.class,
                () -> executor.execute(createContext(), deterministicResult(), Duration.ofSeconds(5)));

        assertSame(failure, ex);
        assertTrue(meterRegistry.find("triagemate.ai.calls.total")
                .tag("status", "transient_error").counter().count() >= 1.0);
    }

    @Test
    void execute_permanentFailure_propagatesAndRecordsMetrics() {
        PermanentAiException failure = new PermanentAiException("bad request");
        AiDecisionAdvisor failAdvisor = (ctx, det) -> { throw failure; };

        AiAdvisoryExecutor executor = new AiAdvisoryExecutor(
                failAdvisor, metrics, cb, noRetry, Executors.newSingleThreadExecutor());

        PermanentAiException ex = assertThrows(PermanentAiException.class,
                () -> executor.execute(createContext(), deterministicResult(), Duration.ofSeconds(5)));

        assertSame(failure, ex);
        assertTrue(meterRegistry.find("triagemate.ai.calls.total")
                .tag("status", "permanent_error").counter().count() >= 1.0);
    }

    @Test
    void execute_rejectedExecution_throwsAndRecordsMetrics() {
        AiDecisionAdvisor advisor = (ctx, det) -> validAdvice();
        Executor rejectingExecutor = command -> {
            throw new RejectedExecutionException("queue full");
        };

        AiAdvisoryExecutor executor = new AiAdvisoryExecutor(
                advisor, metrics, cb, noRetry, rejectingExecutor);

        assertThrows(RejectedExecutionException.class,
                () -> executor.execute(createContext(), deterministicResult(), Duration.ofSeconds(5)));

        assertTrue(meterRegistry.find("triagemate.ai.calls.total")
                .tag("status", "rejected").counter().count() >= 1.0);
    }

    private AiDecisionAdvice validAdvice() {
        return new AiDecisionAdvice(
                "DEVICE_ERROR", 0.92, "High confidence", true,
                "test", "model", "v1", "1.0.0", "hash",
                10, 20, 0.001, 50
        );
    }

    private DecisionContext<?> createContext() {
        return DecisionContext.of(
                "evt-exec-test", "device.telemetry", 1,
                Instant.now(), Map.of(), "test-payload"
        );
    }

    private DecisionResult deterministicResult() {
        return DecisionResult.of(
                DecisionOutcome.ACCEPT, "deterministic-test",
                Map.of("decisionId", "dec-stub", "strategy", "rules-v1"),
                ReasonCode.ACCEPTED_BY_DEFAULT, "All policies passed"
        );
    }
}
