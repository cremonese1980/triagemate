# TriageMate V1 — Implementation Plan (SSOT)

**Author:** Claude Opus 4.6
**Date:** 2026-03-22
**Derives from:** `unified-review.md`
**Status:** Active — tracks all improvement work post-review

---

## Overview

4 implementation passes + 3 excluded items (full phases, separate lifecycle).
Each pass is self-contained: it can be committed and tested independently.

| Pass | Theme | Items | Effort | Risk |
|------|-------|-------|--------|------|
| 1 | Test coverage gaps | I-2, I-3, I-4, S-6 | Medium | Zero (test-only) |
| 2 | Structural refactoring | S-1, S-2, S-4 | Medium | Low (behavior-preserving) |
| 3 | Operational features | S-3, M-1, M-2 | Medium | Low (new code, no behavior change) |
| 4 | Security hardening | M-3 | Medium | Low (additive) |

**Already done (removed from plan):**
- ~~I-1~~ Fix flaky MdcIsolationTest — done (`CopyOnWriteArrayList` in `LogCaptureExtension`)
- ~~S-5~~ Consolidate test audit stubs — already done (`TestAiAuditService` is the shared stub, used by 4 test classes)
- ~~S-7~~ Cache Counter/Timer in `AiMetrics` — already done (`ConcurrentHashMap.computeIfAbsent()` pattern in place)

**Excluded (separate lifecycle):**
- M-4 — Phase 11 (Observability): full phase, own design doc
- M-5 — Phase 13 (Decision Versioning): full phase, own design doc
- M-6 — Phase 15 (Production Hardening): V2 scope

---

## Pass 1 — Test Coverage Gaps

**Objective:** Add the missing test safety net *before* touching production code in Passes 2–3.
**Files touched:** Only `src/test/` — zero production code changes.
**Modules:** `triagemate-triage`

### 1.1 Concurrent Cost Tracker Unit Test (I-2)

**What:** Verify that `AiCostTracker.checkAndReserveBudget()` is thread-safe under contention.

**File:** `triagemate-triage/src/test/java/com/triagemate/triage/control/ai/AiCostTrackerConcurrencyTest.java` (new)

**Test design:**

```
Test: concurrentBudgetReservationsRespectDailyLimit
  - Properties: maxPerDecision=0.05, maxDaily=0.20
  - Spawn 20 threads, each calling checkAndReserveBudget(0.05)
  - Use CountDownLatch to synchronize start
  - Count successes + BudgetExceededException
  - Assert: exactly 4 succeed (4 * 0.05 = 0.20)
  - Assert: remaining 16 throw BudgetExceededException
  - Assert: getDailyCostUsd() == 0.20

Test: concurrentReservationsNeverExceedDailyLimit
  - Same setup but with fractional amounts (0.003)
  - Verify dailyCostUsd never exceeds maxDaily after all threads finish
```

**Dependencies:** `SimpleMeterRegistry` (already used in existing tests), no Spring context needed.

**Pattern:** Follow `AiAdvisedDecisionServiceTest` — pure unit test with `@BeforeEach` setup.

---

### 1.2 End-to-End RAG Pipeline Integration Test (I-3)

**What:** Test the full chain: Decision → Curation → Embedding → Retrieval → Prompt Enrichment.
Currently each layer is tested in isolation (curation IT, embedding repo IT, memory service IT) but the glue is untested.

**File:** `triagemate-triage/src/test/java/com/triagemate/triage/control/rag/RagPipelineIT.java` (new)

**Test design:**

```
Extends: JdbcIntegrationTestBase
Imports: JdbcDecisionExplanationRepository, JdbcDecisionEmbeddingRepository,
         JdbcEmbeddingCacheRepository, ExplanationCurationService,
         EmbeddingReindexService, DefaultDecisionMemoryService,
         ContentHasher, EmbeddingTextPreparer, HistoricalContextFormatter

Setup:
  - Create a stub EmbeddingService that returns deterministic 3-dimension vectors
    (simple hash-based: same text → same vector, different text → different vector)
  - Wire all real JDBC repositories and services
  - Configure RagProperties with test-appropriate values

Test 1: fullPipeline_curateDecision_reindex_retrieveSimilar
  Step A — Curate 3 decisions with distinct classifications:
    - Decision A: classification="DEVICE_ERROR", reason="sensor malfunction detected"
    - Decision B: classification="NORMAL", reason="routine maintenance check"
    - Decision C: classification="DEVICE_ERROR", reason="hardware failure on sensor"
  Step B — Run reindex:
    - Assert ReindexResult: created=3, skipped=0, failed=0
  Step C — Query with text similar to Decision A:
    - Call memoryService.findSimilarDecisions("sensor error detected", topK=2, filters)
    - Assert: returns 2 results
    - Assert: Decision A or C ranked first (both DEVICE_ERROR + sensor-related)
  Step D — Format context:
    - Call formatter.format(results)
    - Assert: output contains "SIMILAR HISTORICAL DECISIONS:"
    - Assert: output contains decision classification and reason

Test 2: pipeline_archivedExplanation_excludedFromRetrieval
  Step A — Curate a decision, reindex
  Step B — Archive it (UPDATE SET archived_at = NOW())
  Step C — Query → assert empty results

Test 3: pipeline_curationFailure_doesNotBlockSubsequentCuration
  Step A — Curate Decision A (success)
  Step B — Curate Decision B with same content_hash as A (duplicate, returns -1)
  Step C — Curate Decision C (success, different content)
  Step D — Reindex → assert created=2 (A + C)

Test 4: pipeline_reindex_idempotent_afterSecondRun
  Step A — Curate 2 decisions, reindex (created=2)
  Step B — Reindex again → assert created=0, skipped=2
```

**Stub `EmbeddingService` design:**
```java
static class DeterministicEmbeddingService implements EmbeddingService {
    @Override
    public float[] generateEmbedding(String text) {
        // Simple hash-based: consistent, deterministic, different texts → different vectors
        int hash = text.hashCode();
        return new float[]{
            (hash & 0xFF) / 255f,
            ((hash >> 8) & 0xFF) / 255f,
            ((hash >> 16) & 0xFF) / 255f
        };
    }
    @Override
    public String getModelName() { return "test-model"; }
}
```

**Note:** This test uses `vector(3)` dimension which differs from production `vector(768)`. The Flyway migration creates the column as `vector(768)`. Two options:
- Option A: Use a test-specific Flyway migration that overrides the dimension → too fragile
- Option B: **Use 768-dimension vectors padded with zeros** → simpler, works with existing schema

Go with Option B: generate 768-dim vectors where only the first 3 components are meaningful, rest zeros. This works with the existing IVFFLAT index.

---

### 1.3 Spring Wiring Integration Test with AI Enabled (I-4)

**What:** Verify that when `triagemate.ai.enabled=true`, the full bean chain is created and correctly wired: properties → config → advisor → decorator → metrics → health indicator.

**File:** `triagemate-triage/src/test/java/com/triagemate/triage/control/ai/AiWiringIT.java` (new)

**Test design:**

```
@SpringBootTest(properties = {
    "triagemate.ai.enabled=true",
    "triagemate.ai.provider=test",
    "triagemate.ai.model=test-model",
    "triagemate.ai.model-version=1.0",
    "triagemate.ai.cost.max-per-decision-usd=0.05",
    "triagemate.ai.cost.max-daily-usd=100.0",
    "triagemate.ai.validation.min-confidence-for-suggestion=0.70",
    "triagemate.ai.validation.min-confidence-for-override=0.85",
    "triagemate.ai.timeouts.advisory=5s"
})
@Import(AiWiringIT.TestConfig.class)

TestConfig provides:
  - Mock ChatClient.Builder → ChatClient (no real AI calls)
  - DataSource from embedded H2 or Testcontainers

Test 1: aiBeansCreated_whenAiEnabled
  - @Autowired ApplicationContext ctx
  - Assert beans exist: AiAdvisedDecisionService, AiAdviceValidator,
    AiCostTracker, AiMetrics, AiHealthIndicator, AiAuditService,
    PromptTemplateService, PromptSanitizer, AiResponseParser
  - Assert AiAdvisedDecisionService is the primary DecisionService

Test 2: aiBeansMissing_whenAiDisabled
  - Separate nested @SpringBootTest with ai.enabled=false
  - Assert: none of the AI beans exist
  - Assert: DefaultDecisionService is the primary DecisionService

Test 3: metricsEndpoint_exposesAiMetrics
  - Trigger a mock decision through the service
  - Verify metrics are registered in MeterRegistry
```

**Challenge:** `@SpringBootTest` needs a full Spring context. `triagemate-triage` may not have a `@SpringBootApplication` for standalone startup (it's a library module, not a runnable app). If so, we need a `@SpringBootConfiguration` test class.

**Alternative approach (simpler, preferred if full context is problematic):**
Use `@ContextConfiguration` with manual config class that imports only the AI config chain:

```java
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = {
    AiAdvisoryConfig.class, AiResilienceConfig.class, AiExecutorConfig.class,
    AiWiringIT.TestConfig.class
})
@EnableConfigurationProperties(AiAdvisoryProperties.class)
@TestPropertySource(properties = {...})
```

This is more focused and faster than full `@SpringBootTest`.

---

### 1.4 Version Filtering Edge Case IT (S-6)

**What:** Verify that `string_to_array(policy_version, '.')::int[]` correctly handles semantic version comparison where lexicographic ordering fails.

**File:** `triagemate-triage/src/test/java/com/triagemate/triage/control/rag/VersionFilteringIT.java` (new)

**Test design:**

```
Extends: JdbcIntegrationTestBase
Imports: JdbcDecisionExplanationRepository, JdbcDecisionEmbeddingRepository

Setup:
  - Insert 4 explanations with different policy versions:
    - Explanation A: policyVersion="1.9.0"
    - Explanation B: policyVersion="1.10.0"
    - Explanation C: policyVersion="2.0.0"
    - Explanation D: policyVersion="1.0.0"
  - Generate and save embeddings for each (using deterministic vectors)

Test 1: versionFilter_numericNotLexicographic
  - Query with minPolicyVersion="1.10.0"
  - Assert: returns B (1.10.0) and C (2.0.0) only
  - Assert: A (1.9.0) excluded — would be included with lexicographic comparison!
  - Assert: D (1.0.0) excluded

Test 2: versionFilter_matchesExactVersion
  - Query with minPolicyVersion="1.9.0"
  - Assert: returns A, B, C (all >= 1.9.0)
  - Assert: D excluded

Test 3: versionFilter_noFilter_returnsAll
  - Query with no version filter
  - Assert: returns all 4
```

**This is the most important regression test** for the `string_to_array::int[]` fix. If someone reverts to lexicographic, Test 1 fails immediately because `"1.9.0" > "1.10.0"` lexicographically.

---

### Pass 1 — Execution Checklist

| Step | File | Action |
|------|------|--------|
| 1 | `AiCostTrackerConcurrencyTest.java` | Create, run locally |
| 2 | `RagPipelineIT.java` | Create with `DeterministicEmbeddingService` stub |
| 3 | `AiWiringIT.java` | Create with mock ChatClient |
| 4 | `VersionFilteringIT.java` | Create with direct JDBC setup |
| 5 | Run full suite | `./mvnw -pl triagemate-triage test` |
| 6 | Commit | `test(ai): add concurrency, pipeline, wiring, and version filtering tests` |

---

## Pass 2 — Structural Refactoring

**Objective:** Improve code organization without changing behavior. Tests from Pass 1 are the safety net.
**Risk:** Import paths change (all compilation errors, no runtime surprises).

### 2.1 Sub-Package `control.ai` (S-1)

**Current:** 28 classes in `com.triagemate.triage.control.ai` (flat).

**Target structure:**

```
control.ai/
  AiDecisionAdvisor.java              (interface)
  AiDecisionAdvice.java               (record)
  AiAdviceValidator.java
  ValidatedAdvice.java                 (record)
  AiAdvisedDecisionService.java        (orchestrator)
  AiAdvisoryConfig.java
  AiAdvisoryProperties.java            (record)
  AiClassificationResponse.java        (record)
  HistoricalContextFormatter.java

control.ai.adapter/
  SpringAiDecisionAdvisor.java
  AiResponseParser.java
  AiResponseParseException.java
  PromptTemplateService.java
  PromptSanitizer.java

control.ai.resilience/
  AiResilienceConfig.java
  AiExecutorConfig.java
  AiAdvisoryException.java
  TransientAiException.java
  PermanentAiException.java
  BudgetExceededException.java

control.ai.audit/
  AiAuditService.java
  AiAuditRepository.java              (interface)
  JdbcAiAuditRepository.java
  AiAuditRecord.java                  (record)

control.ai.metrics/
  AiMetrics.java
  AiHealthIndicator.java
  AiCostTracker.java
  AiCostResetScheduler.java
```

**Execution:**
1. Create sub-packages
2. Move files (IDE refactoring or `git mv` + import updates)
3. Update `@ComponentScan`/`@Import` references if any
4. Update all test imports
5. Run full test suite — no behavior change expected

**What stays in root `control.ai`:** Core abstractions and orchestration (9 classes). Domain-specific concerns move to sub-packages.

### 2.2 Extract `AiAdvisoryExecutor` (S-2)

**What:** The timeout/CB/retry orchestration in `AiAdvisedDecisionService.getAiAdvice()` (lines ~98-163) becomes its own class.

**Before:**
```
AiAdvisedDecisionService (10 deps)
  ├── delegateDecisionService
  ├── aiAdvisor
  ├── validator
  ├── auditService
  ├── costTracker
  ├── metrics
  ├── circuitBreaker
  ├── retry
  ├── aiExecutor
  └── properties
```

**After:**
```
AiAdvisedDecisionService (6 deps)
  ├── delegateDecisionService
  ├── advisoryExecutor  ←── NEW
  ├── validator
  ├── auditService
  ├── costTracker
  └── properties

AiAdvisoryExecutor (5 deps)
  ├── aiAdvisor
  ├── metrics
  ├── circuitBreaker
  ├── retry
  └── aiExecutor
```

**`AiAdvisoryExecutor` API:**
```java
public class AiAdvisoryExecutor {
    AiDecisionAdvice execute(DecisionContext<?> context, DecisionResult result, Duration timeout);
    // Encapsulates: CompletableFuture + CB + Retry + metrics timing
}
```

**Execution:**
1. Create `AiAdvisoryExecutor` in `control.ai.resilience` (or root `control.ai`)
2. Move `getAiAdvice()` internals to `AiAdvisoryExecutor.execute()`
3. Update `AiAdvisedDecisionService` to delegate
4. Update `AiResilienceConfig` or `AiAdvisoryConfig` to create the new bean
5. Update tests — stub `AiAdvisoryExecutor` instead of individual resilience components

### 2.3 Inject `HistoricalContextFormatter` via DI (S-4)

**What:** `SpringAiDecisionAdvisor` currently creates `HistoricalContextFormatter` via `new` internally. Move it to DI.

**Execution:**
1. Register `HistoricalContextFormatter` as `@Bean` in `RagConfig` (or `AiAdvisoryConfig`)
2. Add it as constructor parameter in `SpringAiDecisionAdvisor`
3. Remove internal `new HistoricalContextFormatter()`
4. Update tests to inject it

---

## Pass 3 — Operational Features

**Objective:** Add missing operational capabilities without changing existing behavior.

### 3.1 Embedding Cache Eviction (S-3)

**What:** `embedding_cache` table grows indefinitely. Add size-based eviction.

**Design:**
- Add Flyway migration `V9__add_embedding_cache_eviction.sql`:
  - Add index on `last_accessed_at` for efficient eviction queries
- Add `EmbeddingCacheEvictionService`:
  - Scheduled (`@Scheduled(fixedDelay = "1h")`)
  - Config: `triagemate.rag.cache.max-entries=10000`
  - Strategy: delete rows where `last_accessed_at` is oldest, keeping `max-entries`
  - SQL: `DELETE FROM embedding_cache WHERE id IN (SELECT id FROM embedding_cache ORDER BY last_accessed_at ASC LIMIT ?)`
    where `?` = `count(*) - maxEntries` (only if count > maxEntries)

**Test:**
- Unit test: verify eviction logic with mock repository
- IT: insert 5 entries, set max=3, verify 2 oldest deleted

### 3.2 Automatic Embedding Trigger (M-1)

**What:** After curation, automatically generate embeddings for new explanations without waiting for manual reindex.

**Design:**
- `ExplanationCurationService.curateFromDecision()` publishes a Spring `ApplicationEvent` (`ExplanationCuratedEvent`)
- New `EmbeddingGenerationListener` listens with `@Async @EventListener`
  - Receives `ExplanationCuratedEvent(long explanationId)`
  - Loads explanation, generates embedding, saves it
  - Wrapped in try-catch (failure = log warning, explanation waits for batch reindex)
- `EmbeddingReindexService.reindex()` remains as fallback/catch-up for missed events
- Config: `triagemate.rag.auto-embed.enabled=true` (default false for backward compatibility)

**Test:**
- Unit test: verify event is published after successful curation
- Unit test: verify listener generates embedding and saves
- Unit test: verify listener failure doesn't propagate
- IT: curate a decision → verify embedding exists without manual reindex

### 3.3 IVFFLAT → HNSW Index (M-2)

**What:** Replace `CREATE INDEX ... USING ivfflat ... WITH (lists = 10)` with HNSW.

**Design:**
- New Flyway migration `V10__switch_to_hnsw_index.sql`:
  ```sql
  DROP INDEX IF EXISTS idx_decision_embeddings_vector;
  CREATE INDEX idx_decision_embeddings_vector_hnsw
    ON decision_embeddings USING hnsw (embedding vector_cosine_ops)
    WITH (m = 16, ef_construction = 64);
  ```
- No code changes needed — same `<=>` operator works with both index types
- HNSW advantages: no `VACUUM` needed after bulk inserts, better recall at scale
- HNSW disadvantage: more memory for index — acceptable for V1 scale

**Test:**
- Existing `DecisionEmbeddingRepositoryIT` tests validate query behavior
- New: verify `EXPLAIN ANALYZE` shows HNSW index scan (optional, manual)

---

## Pass 4 — Security Hardening

### 4.1 PromptSanitizer Hardening (M-3)

**What:** Current `PromptSanitizer` uses regex-only patterns for PII detection. Bypasses are possible via unicode homoglyphs, zero-width characters, and normalization tricks.

**Design:**
1. Add Unicode normalization (`java.text.Normalizer`, NFKC form) as first step before regex
2. Strip zero-width characters (U+200B, U+200C, U+200D, U+FEFF)
3. Expand card number regex to handle spaces/dashes: `\b\d{4}[- ]?\d{4}[- ]?\d{4}[- ]?\d{4}\b`
4. Add prompt injection markers detection (common patterns: "ignore previous instructions", "system:", "```")

**Test:**
- Unit tests for each bypass vector
- Keep existing tests passing (backward compatible)

---

## Excluded Items (Separate Lifecycle)

### M-4 — Phase 11: Observability (Large)
Full phase requiring its own design document. Includes:
- Logback JSON encoder + logstash-logback-encoder
- MDC population discipline at Kafka consumer boundary
- SensitiveDataMasker utility
- Business metrics (Micrometer counters, histograms)
- Outbox metrics
- Health indicators
- Prometheus endpoint configuration

**Recommendation:** Proceed as its own phase when core V1 functionality is stable.

### M-5 — Phase 13: Decision Versioning & Replay (Large)
Full phase requiring its own design document. Includes:
- `decisions` table with complete artifacts
- Policy version tracking per decision
- Basic replay engine
- Drift detection
- Explainability hardening

**Prerequisite:** Phase 11 (need metrics/logging in place for replay auditing).

### M-6 — Phase 15: Production Hardening & Scale (Large)
V2 scope. Includes:
- Kafka consumer scaling with explicit concurrency
- Partition-aware scaling verification
- Consumer lag metrics
- Database idempotency under horizontal scale
- Race condition tests across multiple instances

**Prerequisite:** Phases 11 + 13.

---

## Tracking

| Pass | Status | Branch | Commit |
|------|--------|--------|--------|
| 1 | NOT STARTED | — | — |
| 2 | NOT STARTED | — | — |
| 3 | NOT STARTED | — | — |
| 4 | NOT STARTED | — | — |
