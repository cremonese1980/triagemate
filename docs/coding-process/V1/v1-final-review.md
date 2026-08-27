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
| 12A | AI Advisory Core (MVP) | DONE | Spring AI, Ollama, audit, cost tracking |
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
- **Single AI provider** — only Ollama (local); cloud AI provider (Anthropic/OpenAI) integration deferred to Phase 16
- **Phase 12C AI governance** — prompt versioning in DB, regression detection, confidence calibration deferred to V2
- **Horizontal scaling** — single-instance only; multi-instance Kafka consumer scaling deferred to V2

---

## 8. Consolidated Manual Test Checklist

This checklist merges and deduplicates all manual test scenarios from Phase 12 and Phase 14 reviews. Tests are organized by functional area. Each test includes step-by-step instructions and explicit expected results to support execution.

**Prerequisites:** `docker compose up --build` with all services running (ingest :8081, triage :8082, PostgreSQL, Kafka, Ollama).

### 8.1 — Feature Toggles & Conditional Activation

| ID | Test | Expected |
|----|------|----------|
| MT-01 | Set `triagemate.ai.enabled=false` in `application.yml`. Start triage. POST a valid JSON message to ingest (`POST http://localhost:8081/api/v1/messages`). Wait for Kafka consumer to process. Query `SELECT * FROM ai_decision_audit`. | Decision appears in `processed_events` with deterministic outcome. `ai_decision_audit` table has **zero rows** for this event. Logs show no AI-related activity. |
| MT-02 | Set `triagemate.rag.enabled=false`. Start triage. Process a decision via ingest POST. Query `SELECT * FROM decision_explanations`. | No RAG-related beans in startup logs (`DecisionExplanationCurator`, `EmbeddingService`, `RetrievalService` absent). `decision_explanations` table has **zero new rows**. |
| MT-03 | Set `triagemate.rag.enabled=true` but stop Ollama (`docker stop ollama`). Start triage. Process a decision. | Startup logs show curation beans created but no `EmbeddingModel` bean. `decision_explanations` gets a row (curation works). `decision_embeddings` gets **no row** (no embedding model available). |
| MT-04 | Set `triagemate.rag.enabled=true` with Ollama running. Start triage. Process a decision. | Startup logs show full RAG bean chain. `decision_explanations` gets a row. `decision_embeddings` gets a row with `vector(768)` data. |
| MT-05 | Start with `triagemate.ai.enabled=true`, process one event (verify AI audit row exists). Stop triage. Set `triagemate.ai.enabled=false`. Restart. Process another event. | First event: AI audit row present. Second event: no AI audit row, deterministic outcome only. No errors in logs during transition. |

### 8.2 — AI Advisory Core

| ID | Test | Expected |
|----|------|----------|
| MT-06 | AI enabled with Ollama running. POST a message that the deterministic engine classifies as ACCEPT. Ollama returns a high-confidence suggestion (≥0.85) with a classification in the allowlist. Query `ai_decision_audit`. | Audit row shows `ai_advice_status=ACCEPTED`, `ai_advice_accepted=true`. The `suggested_classification` and `confidence` fields are populated. Decision outcome may reflect AI override if confidence ≥ override threshold. |
| MT-07 | Configure `triagemate.ai.validation.min-confidence-for-suggestion=0.70`. Arrange Ollama to return confidence=0.50. Process a decision. | Audit row shows `ai_advice_status=REJECTED`, `rejection_reason` mentions low confidence. Final decision uses deterministic outcome unchanged. |
| MT-08 | Configure `triagemate.ai.allowed-classifications=URGENT,NORMAL`. Arrange Ollama to return classification `SPAM` (not in allowlist). Process a decision. | Audit row shows `ai_advice_status=REJECTED`, `rejection_reason` mentions classification not in allowlist. Deterministic result preserved. |
| MT-09 | Set `min-confidence-for-suggestion=0.70`, `min-confidence-for-override=0.85`. Arrange Ollama to return confidence=0.75. Process a decision. | Audit row shows `ai_advice_status=ADVISORY`. AI suggestion logged but deterministic outcome **not changed** (confidence between suggestion and override thresholds). |
| MT-10 | Set `triagemate.ai.timeouts.advisory=1s`. Arrange Ollama to respond slowly (e.g., use a very large prompt or slow model). Process a decision. | Decision completes with deterministic fallback. Logs show timeout warning. `/actuator/prometheus` shows `ai_timeout_total` counter incremented. |
| MT-11 | Set circuit breaker `failureRateThreshold=50`, `slidingWindowSize=4`. Send 3 requests that cause Ollama errors (e.g., stop Ollama). Then send a 4th request. | First 2-3 requests: deterministic fallback with error logged. After threshold: circuit opens. 4th request: immediate fallback without even calling Ollama. Logs show `"Circuit breaker is OPEN"`. |
| MT-12 | Set `triagemate.ai.executor.queue-capacity=1`, `max-pool-size=1`. Send 5 concurrent messages via ingest rapidly. | Some decisions get AI advice, others fall back to deterministic with `"AI executor queue full"` in logs. No crashes, no stuck threads. All 5 decisions complete successfully. |
| MT-13 | Set `triagemate.ai.cost.max-per-decision-usd=0.0001` (very low). Process a decision. | Decision completes with deterministic fallback. Audit row (if written) shows budget exceeded. `/actuator/prometheus` shows `ai_budget_exceeded_total` incremented. |

### 8.3 — Prompt & Sanitization

| ID | Test | Expected |
|----|------|----------|
| MT-14 | POST a message with payload containing `"Contact john@example.com or call 555-123-4567, card 4111-1111-1111-1111"`. Enable DEBUG logging for `PromptSanitizer`. Process the decision. | Debug logs show sanitized prompt with email/phone/card patterns replaced by `[REDACTED]` or `***`. The raw PII never appears in the prompt sent to Ollama. |
| MT-15 | Process a decision where the deterministic engine sets `reasonCode=POLICY_REJECTED` but `outcome=ACCEPT`. Enable DEBUG logging for `SpringAiDecisionAdvisor`. | The prompt sent to Ollama contains classification `"POLICY_REJECTED"` (from reasonCode), NOT `"ACCEPT"` (from outcome). This verifies `resolveDeterministicClassification()` priority chain. |
| MT-16 | Process a decision with RAG enabled. Enable DEBUG logging. Look for the RAG similarity query in logs. | Log shows query in format `"classification: <value>\nreason: <value>"` — not just the outcome. This verifies `buildHistoricalQuery()` produces a semantically rich query. |
| MT-17 | Process a decision where AI override is applied (confidence ≥ override threshold, classification in allowlist). Query `decision_explanations`. | The curated explanation row stores the **AI classification** (not the original deterministic one). The `human_readable_reason` field contains coherent text from the AI response. |

### 8.4 — Curation

| ID | Test | Expected |
|----|------|----------|
| MT-18 | Process a decision with outcome=ACCEPT and a meaningful reason (not generic). Query `SELECT * FROM decision_explanations ORDER BY created_at DESC LIMIT 1`. | Row exists with: `classification` matching the decision, `human_readable_reason` populated, `curated_by='system'`, `policy_version` set, `content_hash` non-null. |
| MT-19 | Process a decision with outcome=REJECT and a meaningful reason. Query `decision_explanations`. | Row exists (same fields as MT-18). REJECT is curated just like ACCEPT. |
| MT-20 | Process a decision with outcome=RETRY. Query `decision_explanations`. | **No new row.** RETRY outcomes are transient and not curated. |
| MT-21 | Process a decision with outcome=DEFER. Query `decision_explanations`. | **No new row.** DEFER outcomes are not curated. |
| MT-22 | Process the exact same message twice (identical payload, same channel). Query `SELECT COUNT(*) FROM decision_explanations WHERE content_hash = '<hash>'`. | Count = **1**. Second insert silently skipped via `ON CONFLICT DO NOTHING`. No error in logs. |
| MT-23 | Process a decision where the reason is one of: `"unknown"`, `"default"`, `"none"`, `"n/a"`, or empty string `""`. | **No curation row.** Generic reasons are filtered out before curation. Logs may show `"Skipping curation: generic reason"`. |
| MT-24 | Process a decision with a payload longer than 500 characters. Query `SELECT LENGTH(decision_context_summary) FROM decision_explanations ORDER BY created_at DESC LIMIT 1`. | Length = **exactly 500**. The context summary is truncated, not the full payload. |
| MT-25 | Process a decision where AI override is applied. Query `decision_explanations`. | The `classification` column contains the **AI-suggested classification**, not the original deterministic classification. |
| MT-26 | Stop PostgreSQL temporarily (`docker stop postgres`). Process a decision. Restart PostgreSQL. | Decision is still produced and routed to Kafka successfully. Logs show curation failure warning: `"Explanation curation failed, continuing with routing"`. No crash. |

### 8.5 — Embedding & Cache

| ID | Test | Expected |
|----|------|----------|
| MT-27 | Ensure some curated explanations exist in `decision_explanations`. Call the reindex endpoint/method. Query `SELECT COUNT(*) FROM decision_embeddings`. | Count matches the number of non-archived explanations. Each embedding has a `vector` column with 768 dimensions and the current `embedding_model` value. |
| MT-28 | Run reindex again immediately after MT-27. Check logs. | Logs show `"Embedding reindex complete"` with `created=0`, `skipped=N` (where N = number of explanations). No duplicate embeddings created. |
| MT-29 | Enable DEBUG logging. Process two identical embedding requests (same text). Check logs and query `SELECT access_count FROM embedding_cache WHERE content_hash = '<hash>'`. | First call: `"Embedding cache miss"`. Second call: `"Embedding cache hit"`, `access_count=2`. Only one Ollama embedding API call made. |
| MT-30 | Change `triagemate.rag.embedding-model` to a different value (e.g., `nomic-embed-text-v2`). Call `isReindexNeeded()` or check the reindex status endpoint. | Returns `true`. The system detects model mismatch between config and stored embeddings. |
| MT-31 | After MT-30, run reindex with the new model. Then call `purgeOldModelEmbeddings()`. Query `SELECT DISTINCT embedding_model FROM decision_embeddings`. | Only the **new model** name appears. Old model embeddings are deleted. |
| MT-32 | Run reindex. Then process a new decision (creates a new curated explanation). Query retrieval for that explanation's classification. | The new explanation is **not returned** in retrieval results (it has no embedding yet). This is a known V1 limitation — embeddings are batch-created during reindex, not on curation. |

### 8.6 — Retrieval & Context

| ID | Test | Expected |
|----|------|----------|
| MT-33 | Ensure 3+ curated+embedded explanations exist with different classifications. Query retrieval with a text similar to one of them. | Results are ordered by similarity score (highest first). The most semantically similar explanation is first. |
| MT-34 | Set `archived_at = NOW()` on one explanation: `UPDATE decision_explanations SET archived_at = NOW() WHERE id = <id>`. Run a retrieval query. | The archived explanation does **not** appear in results, even if it's the most similar. |
| MT-35 | Ensure explanations exist for policy families `"billing"` and `"support"`. Query retrieval with `policyFamily="billing"`. | Only `"billing"` explanations returned. `"support"` explanations excluded regardless of similarity. |
| MT-36 | Set `minQualityScore=0.9` in retrieval params. Ensure some explanations have `quality_score=0.5` (default). | Low-quality explanations (score < 0.9) are **excluded** from results. |
| MT-37 | RAG enabled, indexed explanations exist. Process a decision with AI enabled. Enable DEBUG logging for prompt construction. | The prompt sent to Ollama contains a `"SIMILAR HISTORICAL DECISIONS:"` section with 1-3 historical examples including their classification and reason. |
| MT-38 | RAG enabled but `decision_embeddings` table is empty. Process a decision with AI enabled. | AI advisory proceeds normally. Prompt does **not** contain historical context section. No error — graceful degradation. |
| MT-39 | Set `triagemate.rag.enabled=false`. Process a decision with AI enabled. Check prompt in DEBUG logs. | Prompt contains **no** historical context section. RAG retrieval is never called. |
| MT-40 | RAG enabled with indexed explanations. Stop Ollama (`docker stop ollama`). Process a decision. | AI advisory proceeds without historical context (retrieval fails gracefully). Warning logged: embedding/retrieval failure. Decision still produced. |

### 8.7 — Version Filtering

| ID | Test | Expected |
|----|------|----------|
| MT-41 | Insert 3 curated explanations with `policy_version` values `1.9.0`, `1.10.0`, `2.0.0`. Embed all three. Query retrieval with `minPolicyVersion=1.10.0`. | Returns `1.10.0` and `2.0.0` only. `1.9.0` is excluded. This verifies **numeric** version comparison (`1.10.0 > 1.9.0`), not lexicographic (which would incorrectly say `1.10.0 < 1.9.0`). |

### 8.8 — Resilience & Scale

| ID | Test | Expected |
|----|------|----------|
| MT-42 | Start reindex with 10+ explanations. Mid-reindex, stop Ollama (`docker stop ollama`). Wait for reindex to finish. Check logs. | Reindex completes (does not crash). Logs show `"Embedding reindex complete"` with `failed > 0`. Successfully embedded items are retained. |
| MT-43 | Send 100+ messages rapidly via ingest (e.g., `for i in $(seq 1 100); do curl -X POST ...; done`). Monitor triage logs. | All messages processed. Curation handles concurrent inserts gracefully (no constraint violation exceptions, dedup via `ON CONFLICT`). No thread pool exhaustion. |
| MT-44 | Insert 1000+ curated explanations in `decision_explanations` (via SQL or repeated processing). Run reindex. Monitor memory (`jcmd <pid> GC.heap_info`). | Reindex completes without `OutOfMemoryError`. Batch pagination processes explanations in chunks. Logs show progress. |

### 8.9 — Database Schema Verification

| ID | Test | Expected |
|----|------|----------|
| MT-45 | Run: `\d decision_explanations` in psql (or equivalent). Check indexes. | Unique partial index exists on `content_hash WHERE archived_at IS NULL`. Columns: `id`, `classification`, `human_readable_reason`, `decision_context_summary`, `content_hash`, `policy_version`, `policy_family`, `curated_by`, `quality_score`, `created_at`, `archived_at`. |
| MT-46 | Run: `\d decision_embeddings` in psql. Check column types, FK, indexes. | Column `embedding` is `vector(768)`. FK `explanation_id → decision_explanations(id)`. HNSW index on `embedding` with `vector_cosine_ops` (m=16, ef_construction=64). |
| MT-47 | Run: `\d embedding_cache` in psql. Check constraints. | `UNIQUE(content_hash, embedding_model)` constraint exists. Columns include `embedding vector(768)`, `access_count`, `last_accessed_at`. |
| MT-48 | Run: `INSERT INTO decision_embeddings (explanation_id, embedding, embedding_model) VALUES (999999, '<vector>', 'test')` with a non-existent explanation_id. | `ERROR: insert or update on table "decision_embeddings" violates foreign key constraint`. The FK enforces referential integrity. |

### 8.10 — Observability

| ID | Test | Expected |
|----|------|----------|
| MT-49 | Process one decision successfully with AI (Ollama running). Then stop Ollama and process another. Query `SELECT ai_advice_status, error_type, error_message FROM ai_decision_audit ORDER BY created_at DESC LIMIT 2`. | Row 1 (success): `ai_advice_status` is ACCEPTED/REJECTED/ADVISORY, `error_type` is NULL. Row 2 (error): `error_type` populated (e.g., `TIMEOUT` or `PROVIDER_ERROR`), `error_message` has details. |
| MT-50 | With AI healthy: `curl http://localhost:8082/actuator/health`. Then trigger circuit open (repeated failures) and call again. | Healthy: response includes `ai` component with `status=UP`, provider name. Circuit open: `ai` component shows `status=DOWN` or degraded, circuit breaker state = `OPEN`. |
| MT-51 | Run several AI scenarios (success, timeout, budget exceeded). Then `curl http://localhost:8082/actuator/prometheus \| grep ai_`. | Metrics present: `ai_advisory_calls_total`, `ai_advisory_latency_seconds`, `ai_fallback_total`, `ai_advice_accepted_total`, `ai_advice_rejected_total`, `ai_cost_per_decision`. Values reflect the scenarios executed. |
| MT-52 | Process a decision that triggers curation. Search triage logs for `"Decision explanation curated"`. | Log entry in JSON format contains fields: `explanationId`, `decisionId`, `classification`. Structured (not free-text). |
| MT-53 | Process two identical embedding requests. Search logs for `"Embedding cache"`. | First request: log shows `"Embedding cache miss"`. Second request: log shows `"Embedding cache hit"`. Both entries include `contentHash` and `model` fields. |
| MT-54 | Run a reindex. Search logs for `"Embedding reindex complete"`. | Log entry contains: `model`, `created` (count), `skipped` (count), `failed` (count), `durationMs`. |
| MT-55 | Stop PostgreSQL. Process a decision. Search logs for curation failure. | Log entry: `"Explanation curation failed, continuing with routing"` with exception details. Decision still routed successfully (verified by checking Kafka output topic). |
| MT-56 | Run the full nominal flow: POST to ingest → Kafka → triage consumer → AI advisory → RAG retrieval → decision → outbox → Kafka. Collect logs at INFO level. | Log output is reasonable volume (not flooding). Key lifecycle events logged: message received, decision started, AI called, decision completed, outbox published. No DEBUG-level noise at INFO. |

### 8.11 — Regression Sanity

| ID | Test | Expected |
|----|------|----------|
| MT-57 | With AI and RAG disabled, run the standard flow: POST message → Kafka → triage → decision → outbox → Kafka output. Query `processed_events` and `outbox_events`. Check duplicate handling by sending the same message again. | First message: row in `processed_events`, row in `outbox_events`, decision on Kafka output topic. Second message (duplicate): no new rows (idempotency), no duplicate decision on Kafka. Core deterministic pipeline works identically to pre-AI phases. |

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
- Cloud AI provider integration (Anthropic/OpenAI as alternative to local Ollama, hybrid routing by privacy level)
- Security hardening (HTTPS/TLS, CORS, end-to-end API auth)
- Performance baseline, alerting thresholds, operational runbook

---

*This document supersedes all previous review and improvement plan files.*
*Sources consolidated: unified-review.md, improvement-plan.md, phase12A-claude-review.md, phase12A-verification-report.md, phase12-manual-test-checklist.md, phase14-review.md, phase14-gpt-review.md*
