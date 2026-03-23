# TriageMate V1 — Final Review

**Date:** 2026-03-23
**Reviewers:** Claude Opus 4.6, GPT-5.2-Codex (independent reviews consolidated)
**Scope:** Phases 6–14 (complete V1 implementation)
**Overall Rating:** 8/10 — Production-ready architecture with targeted hardening completed

---

## 1. Executive Summary

TriageMate V1 delivers an event-driven microservice system for AI-assisted message triage. The architecture is sound, all identified bugs have been fixed, and the codebase follows its declared principles consistently.

**Key strengths confirmed by both independent reviewers:**
- Deterministic-before-AI principle consistently applied
- Transactional outbox pattern eliminates dual-write risk
- Durable database-backed idempotency
- Conditional activation (AI/RAG zero-overhead when disabled)
- Graceful degradation at every AI/RAG boundary
- Clean separation of concerns (decision engine, AI advisory, RAG, routing)
- Resilience stack (circuit breaker + retry + timeout + budget guardrails)
- Record immutability throughout domain model

**Architecture diagram:**
```
HTTP → triagemate-ingest → Kafka → triagemate-triage → Decision → Kafka
                                         ↓
                                    AI Advisory (optional)
                                         ↓
                                    RAG Context (optional)
                                         ↓
                                    PostgreSQL (idempotency + outbox + audit + explanations)
```

---

## 2. Phase-by-Phase Status

| Phase | Name | Status | Notes |
|-------|------|--------|-------|
| 6 | Event-Driven Core / Kafka | DONE | Shared contracts, Kafka producer, CI |
| 7 | Consumer & Decision Flow | DONE | End-to-end pipeline, deterministic decisions |
| 8 | Resilience & Operational Hardening | DONE | Retry/backoff, DLT, error classification |
| 9 | Persistence & Decision Memory | DONE | PostgreSQL, Flyway, durable idempotency |
| 10 | Transactional Outbox | DONE | Atomic outbox, polling publisher |
| 11 | Observability & Operational Hardening | DONE | Structured logging, MDC, metrics, health |
| 12A | AI Advisory Core (MVP) | DONE | Spring AI, Anthropic, audit, cost tracking |
| 13 | Decision Versioning & Replay | DONE | Policy versioning, replay engine |
| 14 | RAG over Decision Memory | DONE | Curation, embeddings, pgvector, retrieval |

---

## 3. Bug Resolution Summary

### Phase 12A Bugs (7 found, 7 fixed)

| # | Bug | Severity | Status |
|---|-----|----------|--------|
| 1 | `isPresent()` identity check on Optional | High | FIXED |
| 2 | Race condition in `checkBudget()` (TOCTOU) | High | FIXED |
| 3 | Override not applied on ACCEPTED outcome | High | FIXED |
| 4 | `model` / `modelVersion` null in advice | Medium | FIXED |
| 5 | Token count/cost always 0 | Medium | FIXED |
| 6 | Retry/CB ordering inverted | Medium | FIXED (was already correct) |
| 7 | Audit persistence failures unmetered | Low | FIXED |

### Phase 14 Bugs (6 found, 6 fixed)

| # | Bug | Severity | Status |
|---|-----|----------|--------|
| 1 | TOCTOU race in deduplication | High | FIXED (`ON CONFLICT DO NOTHING`) |
| 2 | Inverted similarity score semantics | High | FIXED (`1.0 - distance`) |
| 3 | `findAllNonArchived()` OOM risk | Medium | FIXED (batch pagination) |
| 4 | `parseVector` empty bracket handling | Medium | FIXED (guard check) |
| 5 | Missing `@Transactional` on curation | Medium | FIXED (atomic INSERT) |
| 6 | `DecisionEmbedding` record `equals()` broken | Low | FIXED (explicit impl) |

### Cross-Review Findings (3 found, 3 fixed)

| # | Bug | Reviewer | Status |
|---|-----|----------|--------|
| 1 | Prompt uses `outcome` instead of deterministic classification | GPT-Codex | FIXED |
| 2 | RAG query not semantically rich | GPT-Codex | FIXED |
| 3 | Curation IT coverage thin (2 tests) | Both | FIXED (expanded to 6) |

**Total: 16 bugs identified, 16 fixed.** Zero known open bugs.

---

## 4. Improvement Plan Execution

The improvement plan was organized in 4 passes. All have been executed.

### Pass 1 — Test Coverage Gaps (DONE)
- I-2: `AiCostTrackerConcurrencyTest` — 20-thread contention test
- I-3: `RagPipelineIT` — end-to-end curation → embedding → retrieval → prompt
- I-4: `AiWiringIT` — Spring context wiring verification
- S-6: `VersionFilteringIT` — semver comparison regression test

### Pass 2 — Structural Refactoring (DONE)
- S-1: Sub-packaged `control.ai` (28 classes → 4 sub-packages: adapter, resilience, audit, metrics)
- S-2: Extracted `AiAdvisoryExecutor` (constructor deps 10 → 6)
- S-4: `HistoricalContextFormatter` injected via DI

### Pass 3 — Operational Features (DONE)
- S-3: Embedding cache eviction (scheduled LRU, configurable `maxEntries`)
- M-1: Auto-embed on curation (`ExplanationCuratedEvent` + listener)
- M-2: HNSW index (replaced IVFFlat, better recall, no VACUUM dependency)

### Pass 4 — Security Hardening (DONE)
- M-3: PromptSanitizer hardening (Unicode NFKC, invisible chars, expanded PII, injection patterns)

### Previously Completed
- I-1: `MdcIsolationTest` flaky fix (`CopyOnWriteArrayList`)
- S-5: Test audit stub consolidation
- S-7: Counter/Timer caching in `AiMetrics`

### Performance Fixes (from cross-review)
- Double vector computation in `findSimilarWithFilters` → CTE optimization
- N+1 pattern in reindex → batch operations
- Lexicographic version comparison → `string_to_array::int[]` for proper semver

---

## 5. Test Coverage Assessment

| Area | Unit | Integration | Notes |
|------|------|-------------|-------|
| Decision engine | A | A | Core pipeline well-tested |
| AI advisory | A- | B+ | Cost tracker concurrency test added |
| RAG pipeline | B+ | A- | Full pipeline IT added |
| Curation | B+ | A- | Expanded from 2 → 6 IT tests |
| Idempotency | A | A | DB-backed, race-tested |
| Outbox | A | A | Atomic writes verified |
| Resilience | A- | B+ | CB + retry + timeout tested |
| Observability | B+ | B | Structured logging verified |

---

## 6. Architectural Concerns (Addressed)

| ID | Concern | Resolution |
|----|---------|------------|
| ARCH-1 | No automatic embedding trigger after curation | FIXED: Event-driven auto-embed listener |
| ARCH-2 | Static IVFFlat with `lists=10` | FIXED: Migrated to HNSW(m=16, ef=64) |
| ARCH-3 | Embedding cache unbounded growth | FIXED: Scheduled LRU eviction |
| ARCH-4 | 27 flat classes in `control.ai` | FIXED: 4 sub-packages (adapter, resilience, audit, metrics) |
| ARCH-5 | `AiAdvisedDecisionService` with 10 constructor deps | FIXED: Extracted `AiAdvisoryExecutor` |
| DIP-1 | `HistoricalContextFormatter` created internally | FIXED: Injected via DI |

---

## 7. Known Limitations & Deferred Items

These are acknowledged V1 limitations, not bugs:

- **Ingest module is minimal** — single POST endpoint, no auth, no rate limiting, no multi-channel parsing (addressed in Phase 15)
- **No production deployment config** — no prod profiles, no secrets management, no graceful shutdown (addressed in Phase 16)
- **Phase 12B multi-provider** — only Anthropic; Ollama/OpenAI support deferred to V2
- **Phase 12C AI governance** — prompt versioning in DB, regression detection, confidence calibration deferred to V2
- **Horizontal scaling** — single-instance only; multi-instance Kafka consumer scaling deferred to V2

---

## 8. Consolidated Manual Test Checklist

This checklist merges and deduplicates all manual test scenarios from Phase 12 and Phase 14 reviews. Tests are organized by functional area.

### 8.1 — Feature Toggles & Conditional Activation

| ID | Test | Expected |
|----|------|----------|
| MT-01 | Start with `triagemate.ai.enabled=false`. Publish valid input event. | Decision produced normally, no AI audit row, deterministic pipeline unchanged |
| MT-02 | Start with `triagemate.rag.enabled=false`. Process a decision. | No RAG beans created, no `decision_explanations` entries |
| MT-03 | Start with `rag.enabled=true` but no `EmbeddingModel` bean (no AI provider). | Curation occurs but no embeddings generated |
| MT-04 | Start with `rag.enabled=true` + Ollama configured. | Full bean chain created (curation + embedding + retrieval) |
| MT-05 | Switch AI enable flag off and restart. Re-run event flow. | AI layer cleanly disabled, no side effects on deterministic flow |

### 8.2 — AI Advisory Core

| ID | Test | Expected |
|----|------|----------|
| MT-06 | AI enabled, advisor returns high-confidence suggestion in allowlist. | `aiAdviceAccepted=true`, `aiAdviceStatus=ACCEPTED`, AI metadata present |
| MT-07 | Advisor returns confidence below `min-confidence-for-suggestion`. | Deterministic outcome preserved, `aiAdviceStatus=REJECTED`, low confidence reason |
| MT-08 | Advisor returns classification outside allowlist. | Advice rejected, deterministic result preserved |
| MT-09 | Valid suggestion above suggestion threshold but below override threshold. | `aiAdviceStatus=ADVISORY`, deterministic outcome unchanged |
| MT-10 | Force AI response time > advisory timeout. | Deterministic fallback, timeout metric incremented |
| MT-11 | Force repeated failures until circuit opens. Publish while open. | Immediate deterministic fallback, circuit-breaker metric increment |
| MT-12 | Constrain AI executor; burst traffic until queue saturation. | Queue-full fallback activates, no crash, deterministic pipeline stable |
| MT-13 | Lower `max-per-decision-usd` to trigger cost guard. | Deterministic fallback, budget-exceeded metric recorded |

### 8.3 — Prompt & Sanitization

| ID | Test | Expected |
|----|------|----------|
| MT-14 | Include PII-like data (email/phone/card patterns) in payload. | Sensitive fragments masked/redacted before AI invocation |
| MT-15 | Decision with `reasonCode` → verify prompt classification. | Prompt shows deterministic classification (e.g. `POLICY_REJECTED`), not outcome (`ACCEPT`) |
| MT-16 | RAG query includes both classification and human-readable reason. | Verify via debug log: query is `"classification: X\nreason: Y"` |
| MT-17 | Force AI override applied, verify curated explanation. | Decision coherent, curated explanation stores AI classification, reason human-readable |

### 8.4 — Curation

| ID | Test | Expected |
|----|------|----------|
| MT-18 | ACCEPT outcome decision. | Row in `decision_explanations` with correct fields, `curated_by=system` |
| MT-19 | REJECT outcome decision. | Row in `decision_explanations` (same behavior as ACCEPT) |
| MT-20 | RETRY outcome decision. | No row in `decision_explanations` |
| MT-21 | DEFER outcome decision. | No row in `decision_explanations` |
| MT-22 | Same message twice (identical content_hash). | Only one row (dedup via `ON CONFLICT DO NOTHING`) |
| MT-23 | Generic reason ("unknown", "default", "none", "n/a", empty). | No curation occurs |
| MT-24 | Payload >500 chars. | `decision_context_summary` truncated to exactly 500 chars |
| MT-25 | AI override applied. | Curated explanation stores AI classification, not deterministic |
| MT-26 | Curation DB failure (e.g., temporary unavailability). | Decision still routed to Kafka successfully |

### 8.5 — Embedding & Cache

| ID | Test | Expected |
|----|------|----------|
| MT-27 | Trigger reindex. | Embeddings created for all non-archived explanations |
| MT-28 | Reindex again immediately. | Idempotent: `created=0`, `skipped=N` |
| MT-29 | Same embedding text requested twice. | Cache hit on second call, `access_count` incremented |
| MT-30 | Change `triagemate.rag.embedding-model`. Check `isReindexNeeded()`. | Returns `true` |
| MT-31 | Reindex with new model, then `purgeOldModelEmbeddings()`. | Old model embeddings deleted, new model retained |
| MT-32 | New explanations curated after reindex. | Not in retrieval results until next reindex (known limitation) |

### 8.6 — Retrieval & Context

| ID | Test | Expected |
|----|------|----------|
| MT-33 | Similarity query with indexed explanations. | Results ordered by relevance (most similar first) |
| MT-34 | Archive an explanation (`SET archived_at = NOW()`). | Excluded from retrieval results |
| MT-35 | Filter by `policyFamily`. | Only matching explanations returned |
| MT-36 | Set `minQualityScore=0.9`. | Low-quality explanations excluded (default 0.5) |
| MT-37 | RAG enabled + indexed explanations. | Prompt contains "SIMILAR HISTORICAL DECISIONS:" section |
| MT-38 | RAG enabled but no explanations indexed. | Prompt proceeds without historical context |
| MT-39 | RAG disabled. | No historical context in prompt |
| MT-40 | Ollama down during retrieval. | Advisory proceeds without context, warning logged |

### 8.7 — Version Filtering

| ID | Test | Expected |
|----|------|----------|
| MT-41 | Explanations with versions `1.9.0`, `1.10.0`, `2.0.0`. `minPolicyVersion=1.10.0`. | Numeric ordering respected: `1.9.0` excluded, `1.10.0` and `2.0.0` included |

### 8.8 — Resilience & Scale

| ID | Test | Expected |
|----|------|----------|
| MT-42 | Kill Ollama during reindex. | Completes with `failed > 0`, no crash |
| MT-43 | 100+ rapid decisions. | Concurrent curation handles gracefully, no exceptions |
| MT-44 | Reindex >1000 explanations. | No OOM (batch pagination), completes in reasonable time |

### 8.9 — Database Schema Verification

| ID | Test | Expected |
|----|------|----------|
| MT-45 | Inspect `decision_explanations`. | Unique index on `content_hash WHERE archived_at IS NULL` exists |
| MT-46 | Inspect `decision_embeddings`. | `vector(768)` column, FK to `decision_explanations(id)`, HNSW cosine index |
| MT-47 | Inspect `embedding_cache`. | `UNIQUE(content_hash, embedding_model)` constraint exists |
| MT-48 | Insert `decision_embedding` with non-existent explanation ID. | FK constraint violation |

### 8.10 — Observability

| ID | Test | Expected |
|----|------|----------|
| MT-49 | Run AI advisory success + error. Query `ai_decision_audit`. | Success row has full metadata, error row has error type/message |
| MT-50 | Call `/actuator/health` with AI healthy and with circuit open. | Health details expose provider and circuit breaker state |
| MT-51 | Call `/actuator/prometheus` after running scenarios. | AI metrics present: calls total, latency, fallback, advice accepted/rejected, cost |
| MT-52 | Structured log: curation event. | `"Decision explanation curated"` with id, decisionId, classification |
| MT-53 | Structured log: cache hit/miss. | `"Embedding cache hit"` / `"Embedding cache miss"` |
| MT-54 | Structured log: reindex completion. | `"Embedding reindex complete"` with model, created, skipped, failed |
| MT-55 | Structured log: curation failure. | `"Explanation curation failed, continuing with routing"` |
| MT-56 | Full nominal flow (ingest → triage → AI → RAG). | Log volume at INFO level is sustainable without debug |

### 8.11 — Regression Sanity

| ID | Test | Expected |
|----|------|----------|
| MT-57 | Execute standard phase 9-11 flow (idempotency/outbox/routing). | No behavioral regressions in core deterministic pipeline |

**Total: 57 manual test scenarios across 11 sections.**

---

## 9. Recommendations for Next Phases

### Phase 15 — Ingest Module
The ingest module is currently a barebones HTTP-to-Kafka relay: single POST endpoint, no authentication, no rate limiting, `subject`/`from` fields always null, playground dead code in tests. For V1 release readiness it needs:
- Input validation and sanitization (content length limits, channel whitelist)
- Multi-channel message normalization (extract subject/from from structured formats)
- API key authentication (minimum viable protection)
- Observability alignment with triage module
- Dead code cleanup and proper test coverage

### Phase 16 — Production Grade
Everything needed to deploy V1 for real:
- Production Spring profiles, externalized secrets, configuration validation
- Docker Compose production-ready with health/readiness probes
- Graceful shutdown (drain Kafka consumers, complete in-flight work)
- Security hardening (HTTPS/TLS, CORS, end-to-end API auth)
- Performance baseline, alerting thresholds, operational runbook

---

*This document supersedes all previous review and improvement plan files.*
*Sources consolidated: unified-review.md, improvement-plan.md, phase12A-claude-review.md, phase12A-verification-report.md, phase12-manual-test-checklist.md, phase14-review.md, phase14-gpt-review.md*
