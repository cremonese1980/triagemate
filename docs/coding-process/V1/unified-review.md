# TriageMate V1 — Unified Review & Improvement Plan

**Reviewers:** Claude Opus 4.6, GPT-5.2-Codex
**Date:** 2026-03-22
**Scope:** Full V1 codebase (Phases 6–14), with deep focus on Phase 12A (AI Advisory) and Phase 14 (RAG)
**Consolidates:** `phase14-review.md` (Claude), `phase14-gpt-review.md` (Codex), `phase12A-claude-review.md` (Claude)

---

## 1. Executive Summary

TriageMate V1 is architecturally sound. The core principle — "AI suggests. Policy validates. System decides." — is consistently respected across all phases. The transactional outbox, durable idempotency, deterministic-before-AI pipeline, and conditional feature activation are well-implemented and well-tested.

Two independent AI reviews (Claude, Codex) converged on the same structural strengths and identified complementary issues. This document collapses both analyses into a single actionable plan covering the entire project.

**Overall V1 verdict: 8/10** — Production-ready architecture with targeted hardening needed.

---

## 2. Architecture Assessment

### 2.1 Strengths Confirmed by Both Reviewers

| Aspect | Status | Evidence |
|--------|--------|----------|
| Deterministic-before-AI | Excellent | AI layer is decorator over `DefaultDecisionService`; curation post-persistence |
| Transactional outbox | Solid | Atomic writes: claim + decision + outbox in single TX; no dual-write hazard |
| Durable idempotency | Solid | DB-backed via `processed_events` with unique constraint |
| Conditional activation | Excellent | `@ConditionalOnProperty` on all AI and RAG beans; zero overhead when disabled |
| Graceful degradation | Excellent | Every RAG/AI operation wrapped in try-catch with deterministic fallback |
| Separation of concerns | Good | Clean decomposition: curation, hashing, embedding, caching, retrieval, formatting |
| Resilience stack | Complete | Resilience4j CB + retry (correct ordering), dedicated executor, timeout, budget |
| Record immutability | Good | Extensive use of Java records for value objects and properties |

### 2.2 Architectural Concerns

**ARCH-1: No automatic embedding trigger after curation (Medium Risk)**
Newly curated explanations are invisible to RAG retrieval until manual reindex. This is a known V1 limitation, acceptable for MVP but requires operational awareness.

**ARCH-2: IVFFLAT index with static `lists=10` (Low Risk)**
Reasonable for <10K rows. HNSW would be better for production scale. Also requires `VACUUM` after bulk inserts.

**ARCH-3: Embedding cache has no TTL/eviction (Low Risk)**
`embedding_cache` grows indefinitely. `purgeOldModelEmbeddings()` only cleans `decision_embeddings`, not the cache table.

**ARCH-4: 27 classes in flat `control.ai` package (Low Risk)**
Navigability would benefit from sub-packaging: `ai.adapter`, `ai.resilience`, `ai.audit`, `ai.metrics`.

**ARCH-5: `AiAdvisedDecisionService` has 10 constructor dependencies (Low Risk)**
Candidate for decomposition into an `AiAdvisoryExecutor` that encapsulates timeout/CB/retry orchestration.

---

## 3. Bug Status — Consolidated from All Reviews

### 3.1 Phase 12A Bugs (from Claude review)

All 7 bugs identified in `phase12A-claude-review.md` have been **resolved**:

| # | Bug | Status | How Fixed |
|---|-----|--------|-----------|
| 1 | `isPresent()` identity check | **FIXED** | Semantic check: `suggestedClassification != null` |
| 2 | Race condition in `checkBudget()` | **FIXED** | `synchronized checkAndReserveBudget()` replaces old method |
| 3 | Override not applied on ACCEPTED | **FIXED** | `assembleResult()` now applies AI classification when validated |
| 4 | model/modelVersion null | **FIXED** | `AiAdvisoryProperties` compact constructor defaults to `"unknown"` |
| 5 | Token count/cost always 0 | **FIXED** | `ChatResponse.getMetadata().getUsage()` properly extracted |
| 6 | Retry/CB ordering inverted | **FIXED** | CB wraps Retry (CB outer, Retry inner) — correct pattern |
| 7 | Audit persistence failures unmetered | **FIXED** | Counter `triagemate.ai.audit.persistence.failures.total` registered |

### 3.2 Phase 14 Bugs (from Claude review)

All 6 bugs identified in `phase14-review.md` have been **resolved**:

| # | Bug | Status | How Fixed |
|---|-----|--------|-----------|
| 1 | TOCTOU race in curation dedup | **FIXED** | `INSERT ON CONFLICT DO NOTHING RETURNING id`; `save()` returns -1 on duplicate |
| 2 | Similarity score semantics inverted | **FIXED** | `1.0 - (embedding <=> vec)` converts distance to similarity |
| 3 | `findAllNonArchived()` OOM risk | **FIXED** | Keyset pagination: `findNonArchivedBatch(long afterId, int batchSize)` |
| 4 | `parseVector` empty brackets | **FIXED** | Guard on `inner.isEmpty()` |
| 5 | Missing `@Transactional` on curation | **FIXED** | Atomic INSERT replaces check-then-act |
| 6 | `DecisionEmbedding` record `equals` | **FIXED** | Converted to class with `Arrays.equals/hashCode` |

### 3.3 Phase 14 Issues (from Codex review)

All 3 issues identified in `phase14-gpt-review.md` have been **resolved**:

| # | Issue | Status | How Fixed |
|---|-------|--------|-----------|
| 1 | Prompt uses outcome instead of classification | **FIXED** | `resolveDeterministicClassification()` with reasonCode → reason → outcome fallback |
| 2 | RAG query not semantically rich | **FIXED** | `buildHistoricalQuery()` combines classification + human-readable reason |
| 3 | Curation IT coverage thin | **FIXED** | Expanded from 2 to 6 tests (retry, generic reason, AI override, truncation) |

### 3.4 Cross-Cutting Bug: Flaky `MdcIsolationTest`

**Root cause:** `ListAppender.list` is a plain `ArrayList` in Logback. Kafka consumer threads append events concurrently while `getEventsWithMdc()` iterates via `.stream()`, causing `ConcurrentModificationException`.

**Fix applied:** `LogCaptureExtension.java` now uses `CopyOnWriteArrayList` for the appender's backing list, and `getEvents()` returns a defensive copy.

### 3.5 Additional Performance Issues Fixed

| Issue | How Fixed |
|-------|-----------|
| Double vector parse in `findSimilarWithFilters` | CTE: `WITH qv AS (SELECT ?::vector AS vec)` |
| N+1 in reindex (per-item `existsBy`) | Batch: `findIndexedExplanationIds(List<Long>, String)` |
| Lexicographic version comparison | `string_to_array(policy_version, '.')::int[]` |

---

## 4. Test Coverage Assessment

### 4.1 Unit Tests

| Area | Grade | Test Count (approx.) | Notes |
|------|-------|----------------------|-------|
| Phase 12A (AI Advisory) | **B+** | ~80 | Missing: concurrent cost tracker test, Spring wiring V6 |
| Phase 14 (RAG) | **B+** | ~60 | Good happy path; missing: concurrency, boundary values |
| Phases 6–10 (Core) | **A-** | ~50 | Solid Kafka, idempotency, outbox coverage |

### 4.2 Integration Tests

| Area | Grade | Notes |
|------|-------|-------|
| Repository layer (Phase 14) | **A-** | Excellent pgvector/JDBC coverage |
| Curation end-to-end | **B** | Improved from D to B after Codex additions |
| AI audit persistence | **B-** | Only 2 IT tests |
| Kafka consumer flow | **B+** | Testcontainers-based, restart scenarios covered |
| Full pipeline (Decision→Curation→Embedding→Retrieval→Prompt) | **D** | No end-to-end integration test exists |

### 4.3 Missing Test Coverage (Prioritized)

**HIGH priority:**

1. **End-to-end RAG pipeline IT** — Decision → Curation → Reindex → Retrieval → Prompt enrichment. Each layer tested in isolation but the glue is untested.

2. **Concurrent cost tracker test** — `checkAndReserveBudget()` under multi-thread contention to verify the synchronized fix holds.

3. **Spring wiring IT with AI enabled** — `@SpringBootTest(properties = {"triagemate.ai.enabled=true"})` verifying the full bean chain: properties → config → advisor → decorator → metrics.

**MEDIUM priority:**

4. **`SpringAiDecisionAdvisor` direct test** — `buildPrompt()` variable resolution, `classifyException()` chain walk, full prompt→ChatClient→parse flow (currently only tested indirectly via stubs).

5. **Reindex mixed success/failure IT** — Some explanations fail embedding generation while others succeed; verify partial progress is preserved.

6. **Version filtering edge cases IT** — `1.9.0` vs `1.10.0` semver comparison to confirm `string_to_array::int[]` works correctly.

**LOW priority:**

7. **Prompt template with missing variables** — What happens when `{{foo}}` has no match in the Map?

8. **Unicode/special character handling in `EmbeddingTextPreparer`**

9. **Cache poisoning scenario for `CachedEmbeddingService`**

---

## 5. Manual Test Checklist

This checklist merges and deduplicates the manual tests from all three reviews. Tests marked with source indicate which review originally proposed them.

### 5.1 Feature Toggle & Wiring

- [ ] **MT-01** — Start with `rag.enabled=false`. Verify no RAG beans created, no `decision_explanations` entries on decision. *(Claude)*
- [ ] **MT-02** — Start with `rag.enabled=true` but no `EmbeddingModel` bean. Verify curation occurs but no embeddings. *(Claude)*
- [ ] **MT-03** — Start with `rag.enabled=true` + Ollama. Verify full bean chain created. *(Claude)*

### 5.2 Explanation Curation

- [ ] **MT-04** — ACCEPT outcome → row in `decision_explanations` with correct fields. *(Claude)*
- [ ] **MT-05** — REJECT outcome → row in `decision_explanations`. *(Claude)*
- [ ] **MT-06** — RETRY outcome → no curation. *(Claude + Codex)*
- [ ] **MT-07** — DEFER outcome → no curation. *(Claude)*
- [ ] **MT-08** — Duplicate (same content_hash) → only one row (dedup via `ON CONFLICT`). *(Claude)*
- [ ] **MT-09** — Generic reason ("unknown", "default", "none", "n/a", empty) → no curation. *(Claude + Codex)*
- [ ] **MT-10** — Payload >500 chars → `decision_context_summary` truncated to 500. *(Claude + Codex)*
- [ ] **MT-11** — Curation DB failure → decision still routed to Kafka. *(Claude)*

### 5.3 AI Prompt Correctness

- [ ] **MT-12** — Decision with `reasonCode` → prompt shows deterministic classification (e.g. `POLICY_REJECTED`), not outcome (`ACCEPT`). *(Codex)*
- [ ] **MT-13** — RAG query includes both classification and human-readable reason (verify via debug log). *(Codex)*

### 5.4 Embedding & Retrieval

- [ ] **MT-14** — Trigger reindex → embeddings created for all non-archived explanations. *(Claude)*
- [ ] **MT-15** — Reindex again → idempotent (created=0). *(Claude)*
- [ ] **MT-16** — Cache hit on repeated embedding text (check `access_count` increment). *(Claude)*
- [ ] **MT-17** — Change embedding model → `isReindexNeeded()=true` → reindex → purge old. *(Claude)*
- [ ] **MT-18** — Similarity query returns results ordered by relevance. *(Claude)*
- [ ] **MT-19** — Archive explanation → excluded from retrieval. *(Claude)*
- [ ] **MT-20** — Filter by `policyFamily` → only matching explanations returned. *(Claude)*
- [ ] **MT-21** — `minQualityScore=0.9` → low-quality explanations excluded. *(Claude)*

### 5.5 AI Advisory Integration

- [ ] **MT-22** — RAG enabled + indexed → prompt contains "SIMILAR HISTORICAL DECISIONS:" section. *(Claude)*
- [ ] **MT-23** — RAG enabled but no index → prompt proceeds without historical context. *(Claude)*
- [ ] **MT-24** — RAG disabled → no historical context in prompt. *(Claude)*
- [ ] **MT-25** — Ollama down → advisory proceeds without context, warning logged. *(Claude)*
- [ ] **MT-26** — AI override applied → curated explanation stores AI classification. *(Codex)*

### 5.6 Resilience

- [ ] **MT-27** — Kill Ollama during reindex → completes with `failed > 0`, no crash. *(Claude)*
- [ ] **MT-28** — 100+ rapid decisions → concurrent curation handles gracefully. *(Claude)*
- [ ] **MT-29** — Reindex >1000 explanations → no OOM (batch pagination). *(Claude)*

### 5.7 Database Integrity

- [ ] **MT-30** — Unique index on `content_hash WHERE archived_at IS NULL` exists. *(Claude)*
- [ ] **MT-31** — `vector(768)` column, FK to `decision_explanations(id)`, IVFFLAT index exist. *(Claude)*
- [ ] **MT-32** — `embedding_cache` UNIQUE(content_hash, embedding_model) constraint exists. *(Claude)*

### 5.8 Version & Policy Filtering

- [ ] **MT-33** — Explanations with versions `1.9.0`, `1.10.0`, `2.0.0` → version filtering respects numeric ordering (not lexicographic). *(Codex)*
- [ ] **MT-34** — New explanations curated after reindex → NOT in retrieval until next reindex. *(Codex)*

### 5.9 Observability

- [ ] **MT-35** — Structured logs for curation: `"Decision explanation curated"`. *(Claude)*
- [ ] **MT-36** — Structured logs for cache: `"Embedding cache hit"` / `"miss"`. *(Claude)*
- [ ] **MT-37** — Structured logs for reindex: `"Embedding reindex complete"`. *(Claude)*
- [ ] **MT-38** — Warning logs on curation failure: `"Explanation curation failed"`. *(Claude)*
- [ ] **MT-39** — Full nominal flow (ingest → triage → AI → RAG) → log volume at INFO level is sustainable. *(Codex)*

---

## 6. Improvement Plan

### 6.1 Immediate (Before Production)

| # | Action | Effort | Impact |
|---|--------|--------|--------|
| I-1 | ~~Fix flaky `MdcIsolationTest`~~ | Done | Thread safety in `LogCaptureExtension` |
| I-2 | Add concurrent cost tracker unit test | Small | Validates synchronized fix |
| I-3 | Add end-to-end RAG pipeline IT | Medium | Covers the untested glue between layers |
| I-4 | Add `@SpringBootTest` with AI enabled | Medium | Validates full wiring: properties → beans → decorator |

### 6.2 Short-Term (V1 Hardening)

| # | Action | Effort | Impact |
|---|--------|--------|--------|
| S-1 | Sub-package `control.ai` into domain areas | Medium | Navigability for 27+ classes |
| S-2 | Extract `AiAdvisoryExecutor` from `AiAdvisedDecisionService` | Medium | Reduces constructor from 10 to ~6 deps |
| S-3 | Add embedding cache eviction (TTL or LRU) | Small | Prevents unbounded `embedding_cache` growth |
| S-4 | Inject `HistoricalContextFormatter` via DI in `SpringAiDecisionAdvisor` | Small | Consistency with project DI pattern |
| S-5 | Consolidate test audit stubs (3+ → 1 shared `TestAiAuditService`) | Small | Reduces test code duplication |
| S-6 | Add version filtering edge case IT (`1.9.0` vs `1.10.0`) | Small | Validates `string_to_array::int[]` correctness |
| S-7 | Cache `Counter`/`Timer` references in `AiMetrics` instead of recreating | Small | Reduces garbage under high throughput |

### 6.3 Medium-Term (V2 Readiness)

| # | Action | Effort | Impact |
|---|--------|--------|--------|
| M-1 | Automatic embedding trigger on curation (event listener or @Async) | Medium | Eliminates manual reindex requirement |
| M-2 | Switch IVFFLAT → HNSW index for production scale | Small | Better query performance at scale |
| M-3 | Implement `PromptSanitizer` hardening (unicode normalization, homoglyphs) | Medium | Defense-in-depth for prompt injection |
| M-4 | Phase 11 implementation (structured logging, MDC, metrics, health) | Large | Full observability stack |
| M-5 | Phase 13 implementation (decision versioning, replay) | Large | Audit-grade explainability |
| M-6 | Phase 15 implementation (Kafka scaling, idempotency under scale) | Large | Horizontal scaling readiness |

---

## 7. Cross-Reviewer Agreement Matrix

| Topic | Claude | Codex | Consensus |
|-------|--------|-------|-----------|
| Architecture quality | 8.5/10 | "Coerente" | Both positive |
| Deterministic-before-AI | Confirmed | Confirmed | Strong agreement |
| Phase 12A bugs found | 7 (all now fixed) | 0 (missed all) | Claude more thorough |
| Phase 14 bugs found | 6 (all now fixed) | 3 (complementary) | Complementary findings |
| Curation IT gap | Critical (2 tests) | Critical (expanded to 6) | Strong agreement |
| Prompt classification bug | Not found | Found and fixed | Codex found it first |
| RAG query semantics | Not flagged | Found and fixed | Codex found it first |
| TOCTOU race | Found | "Already mitigated" | Both aware; Claude proposed atomic fix |
| Test depth vs breadth | Broad but shallow | Adequate | Similar assessment |
| DI violations | `HistoricalContextFormatter` | Same | Agreement |
| CB/Retry ordering | Found inverted | Confirmed correct | Was already fixed before Codex review |

---

## 8. Phase Implementation Status

| Phase | Status | Verdict |
|-------|--------|---------|
| 6 — Kafka Core | Done | Stable |
| 7 — Consumer & Decision | Done | Stable |
| 8 — Resilience | Done | Stable |
| 9 — Persistence | Done | Stable |
| 10 — Transactional Outbox | Done | Stable |
| 11 — Observability | Design only | Not started |
| 12A — AI Advisory MVP | Done | All review bugs fixed |
| 12B — AI Extensions | Partial | Some features in Phase 14 |
| 12C — AI Refinements | Partial | Some features in Phase 14 |
| 13 — Decision Versioning | Design only | Not started |
| 14 — RAG Decision Memory | Done | All review bugs fixed |
| 14.7 — Embedding Reindex | Done | Batch pagination implemented |
| 15 — Production Hardening | Design only | V2 scope |

---

## 9. Conclusion

The combined analysis from two independent AI reviewers (Claude Opus 4.6, GPT-5.2-Codex) confirms that TriageMate V1 has a **strong architectural foundation**. The key patterns — deterministic-before-AI, transactional outbox, durable idempotency, graceful degradation — are consistently applied across all phases.

All identified bugs (13 from Phase 12A, 6 from Phase 14, 3 from Codex) have been resolved. The flaky `MdcIsolationTest` root cause has been identified and fixed.

The primary areas for improvement are:
1. **Test depth** — End-to-end pipeline test and concurrency tests
2. **Code organization** — Sub-packaging the flat `control.ai` package
3. **Operational readiness** — Embedding cache eviction, automatic reindex trigger
4. **Remaining phases** — 11 (observability), 13 (versioning), 15 (scaling)

This document supersedes `phase14-review.md`, `phase14-gpt-review.md`, and the Phase 14-specific sections of `phase12A-claude-review.md`. Those files are retained for historical traceability.
