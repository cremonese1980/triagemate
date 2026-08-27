package com.triagemate.triage.control.ai.resilience;

import com.triagemate.triage.control.ai.AiDecisionAdvice;
import com.triagemate.triage.control.ai.AiDecisionAdvisor;
import com.triagemate.triage.control.ai.metrics.AiMetrics;
import com.triagemate.triage.control.decision.DecisionContext;
import com.triagemate.triage.control.decision.DecisionResult;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Executes AI advisory calls with full resilience wrapping:
 * CompletableFuture on dedicated executor, circuit breaker, retry, metrics timing.
 */
public class AiAdvisoryExecutor {

    private static final Logger log = LoggerFactory.getLogger(AiAdvisoryExecutor.class);

    private final AiDecisionAdvisor aiAdvisor;
    private final AiMetrics metrics;
    private final CircuitBreaker circuitBreaker;
    private final Retry retry;
    private final Executor aiExecutor;

    public AiAdvisoryExecutor(
            AiDecisionAdvisor aiAdvisor,
            AiMetrics metrics,
            CircuitBreaker circuitBreaker,
            Retry retry,
            Executor aiExecutor
    ) {
        this.aiAdvisor = aiAdvisor;
        this.metrics = metrics;
        this.circuitBreaker = circuitBreaker;
        this.retry = retry;
        this.aiExecutor = aiExecutor;
    }

    /**
     * Executes the AI advisory call with full resilience wrapping.
     *
     * @throws AiAdvisoryException on transient/permanent failure
     * @throws RejectedExecutionException if executor queue is full
     */
    public AiDecisionAdvice execute(
            DecisionContext<?> context,
            DecisionResult deterministicResult,
            Duration timeout) {

        long start = System.nanoTime();
        CompletableFuture<AiDecisionAdvice> future = null;
        AtomicReference<Thread> aiThread = new AtomicReference<>();

        try {
            future = CompletableFuture.supplyAsync(
                    () -> {
                        aiThread.set(Thread.currentThread());
                        return CircuitBreaker.decorateSupplier(circuitBreaker,
                                Retry.decorateSupplier(retry,
                                        () -> aiAdvisor.advise(context, deterministicResult))
                        ).get();
                    },
                    aiExecutor
            );

            AiDecisionAdvice advice = future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            long latencyMs = (System.nanoTime() - start) / 1_000_000;
            metrics.recordCall(advice.provider(), "success", latencyMs);
            return advice;

        } catch (TimeoutException e) {
            long latencyMs = (System.nanoTime() - start) / 1_000_000;
            metrics.recordCall(null, "timeout", latencyMs);
            cancelFuture(future, aiThread);
            throw new TransientAiException("AI advisory timed out after " + timeout, e);

        } catch (ExecutionException e) {
            long latencyMs = (System.nanoTime() - start) / 1_000_000;
            Throwable cause = e.getCause();
            if (cause instanceof AiAdvisoryException ae) {
                String status = ae instanceof TransientAiException ? "transient_error" : "permanent_error";
                metrics.recordCall(null, status, latencyMs);
                throw ae;
            }
            metrics.recordCall(null, "error", latencyMs);
            throw new TransientAiException("AI advisory failed", cause);

        } catch (RejectedExecutionException e) {
            metrics.recordCall(null, "rejected", 0);
            throw e;

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new TransientAiException("AI advisory interrupted", e);
        }
    }

    private void cancelFuture(CompletableFuture<?> future, AtomicReference<Thread> aiThread) {
        if (future != null && !future.isDone()) {
            future.cancel(true);
        }
        Thread t = aiThread.get();
        if (t != null) {
            t.interrupt();
        }
    }
}
