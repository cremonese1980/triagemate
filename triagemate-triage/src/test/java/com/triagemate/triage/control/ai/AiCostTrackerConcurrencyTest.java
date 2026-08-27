package com.triagemate.triage.control.ai;

import com.triagemate.triage.control.ai.metrics.AiCostTracker;
import com.triagemate.triage.control.ai.resilience.BudgetExceededException;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class AiCostTrackerConcurrencyTest {

    private SimpleMeterRegistry meterRegistry;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
    }

    @Test
    void concurrentBudgetReservationsRespectDailyLimit() throws InterruptedException {
        AiAdvisoryProperties properties = new AiAdvisoryProperties(
                true, "test", null, null,
                Set.of(),
                new AiAdvisoryProperties.Timeouts(Duration.ofSeconds(5)),
                new AiAdvisoryProperties.Cost(0.05, 0.20),
                new AiAdvisoryProperties.Validation(0.70, 0.85)
        );

        AiCostTracker tracker = new AiCostTracker(properties, meterRegistry);

        int threadCount = 20;
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);
        AtomicInteger successes = new AtomicInteger(0);
        AtomicInteger budgetExceeded = new AtomicInteger(0);

        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        for (int i = 0; i < threadCount; i++) {
            executor.submit(() -> {
                try {
                    startLatch.await();
                    tracker.checkAndReserveBudget(0.05);
                    successes.incrementAndGet();
                } catch (BudgetExceededException e) {
                    budgetExceeded.incrementAndGet();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown();
        doneLatch.await();
        executor.shutdown();

        assertThat(successes.get()).isEqualTo(4);
        assertThat(budgetExceeded.get()).isEqualTo(16);
        assertThat(tracker.getDailyCostUsd()).isEqualTo(0.20);
    }

    @Test
    void concurrentReservationsNeverExceedDailyLimit() throws InterruptedException {
        AiAdvisoryProperties properties = new AiAdvisoryProperties(
                true, "test", null, null,
                Set.of(),
                new AiAdvisoryProperties.Timeouts(Duration.ofSeconds(5)),
                new AiAdvisoryProperties.Cost(0.01, 0.10),
                new AiAdvisoryProperties.Validation(0.70, 0.85)
        );

        AiCostTracker tracker = new AiCostTracker(properties, meterRegistry);

        int threadCount = 100;
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);

        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        for (int i = 0; i < threadCount; i++) {
            executor.submit(() -> {
                try {
                    startLatch.await();
                    tracker.checkAndReserveBudget(0.003);
                } catch (BudgetExceededException e) {
                    // expected for threads that exceed the budget
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown();
        doneLatch.await();
        executor.shutdown();

        assertThat(tracker.getDailyCostUsd()).isLessThanOrEqualTo(0.10);
    }
}
