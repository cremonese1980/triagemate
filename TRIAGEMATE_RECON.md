# TriageMate Recon — CV Cross-Check

**Date:** 2026-07-17 · **Branch:** `codex/update-architecture-and-coding-process-documents` @ `cb2ec7e` · **Last substantive code commit:** 2026-03-25 (repo has been docs-only for ~4 months)

**TL;DR:** The codebase is substantially *more* built than a skeptical reviewer would assume — including a real RAG implementation over pgvector that the recon brief assumed was absent. The honest gap is not architecture, it's **operational wiring**: the RAG write path is dead in every runnable environment due to a config-key mismatch, the embedding model only exists under the dev/Ollama profile, and the Docker demo path needs manual Kafka topic creation. There is also leftover noise (Java practice exercises, an Italian TODO file with a ChatGPT link) that would embarrass in a live screen-share.

---

## 1. Architecture inventory

### Modules

| Module | Responsibility | Evidence |
|---|---|---|
| `triagemate-contracts` | Versioned event envelope + v1 payload DTOs. Framework-free except Jackson/Jakarta validation. | `EventEnvelope.java`, `events/v1/{InputReceivedV1, DecisionMadeV1, OutcomeRecordedV1}.java` |
| `triagemate-ingest` (:8081) | HTTP → validation → `EventEnvelope<InputReceivedV1>` → Kafka. No business logic, no DB. | `TriagemateIngestController.java`, `KafkaIngestEventPublisher.java` |
| `triagemate-triage` (:8082) | Everything else: consumer, idempotency, policy engine, AI advisory, RAG, persistence, outbox, replay, metrics. | `com.triagemate.triage.*` (86 main classes) |
| `triagemate-test-support` | Testcontainers base classes (`pgvector/pgvector:pg16` container), Kafka test config, log capture. | `JdbcIntegrationTestBase.java`, `KafkaIntegrationTestBase.java` |

### End-to-end event flow (verified in code, not docs)

```
POST /api/ingest/messages  (ingest, TriagemateIngestController)
  → EventEnvelope<InputReceivedV1> → Kafka topic triagemate.ingest.input-received.v1
    (synchronous send with .get(); 502-style failure surfaces to caller)

InputReceivedConsumer.onMessage()  [@Transactional, one DB TX]:
  1. Bean-validate envelope
  2. JdbcEventIdIdempotencyGuard.tryMarkProcessed()   — INSERT..ON CONFLICT DO NOTHING on processed_events
  3. InputReceivedProcessor → DecisionService.decide()
       deterministic: DefaultDecisionService (policies → cost guard → accept)
       if triagemate.ai.enabled: AiAdvisedDecisionService decorator wraps it
  4. DefaultDecisionRouter.route():
       – DecisionPersistenceService → decisions table (input + attribute snapshots, JSONB)
       – ExplanationCurationService → decision_explanations (RAG memory; only if rag.enabled)
       – OutboxDecisionOutcomePublisher → outbox_events (same TX)
  5. Offset committed per record after listener returns (AckMode.RECORD, auto-commit off)
     Failures → DefaultErrorHandler with FixedBackOff → <topic>.dlt (KafkaErrorHandlingConfig)

OutboxPublisher (@Scheduled poll, SmartLifecycle graceful drain)
  → JdbcOutboxRepository claim batch with FOR UPDATE SKIP LOCKED (JdbcOutboxRepository.java:46)
  → Kafka triagemate.triage.decision-made.v1 → mark SENT / retry with backoff / FAILED
```

### External dependencies actually in the build (root + module poms)

| Dependency | Version | Notes |
|---|---|---|
| Spring Boot | 3.4.0 | parent |
| Java | 21 | |
| Spring AI | **1.0.0-M6** (milestone) | `spring-ai-anthropic-spring-boot-starter` + `spring-ai-ollama-spring-boot-starter`. **No OpenAI starter**, despite README claiming OpenAI support. |
| Resilience4j | 2.2.0 | circuitbreaker + retry only |
| spring-kafka | managed by Boot | + spring-kafka-test |
| PostgreSQL driver | managed | runtime |
| Flyway | managed | core + postgresql; 10 migrations V1–V10 |
| Testcontainers | 1.21.4 | postgresql + kafka + junit-jupiter |
| logstash-logback-encoder | 7.4 | structured JSON logging |
| Micrometer Prometheus | managed | `/actuator/prometheus` |
| pgvector | via `pgvector/pgvector:pg16` image + `CREATE EXTENSION vector` (V8) | **No Java vector library** — vectors serialized as string literals (`JdbcDecisionEmbeddingRepository.toVectorLiteral`) |
| H2 | test scope | present in triage pom but Testcontainers PG is what ITs use |

### Architectural patterns actually present (with evidence)

| Pattern | Verdict | Evidence |
|---|---|---|
| Transactional outbox | **Real** | `InputReceivedConsumer` javadoc + `@Transactional` spanning idempotency claim + outbox insert; `OutboxPublisher` + `JdbcOutboxRepository` (`FOR UPDATE SKIP LOCKED`); retry/backoff/FAILED states; `OutboxBacklogHealthIndicator`; concurrency ITs (`OutboxPublisherConcurrencyIT`, `JdbcOutboxRepositoryLockingIT`) |
| Durable idempotency | **Real** | `JdbcEventIdIdempotencyGuard` (atomic `INSERT..ON CONFLICT..RETURNING`), `ConcurrentKafkaIdempotencyIT`, `TriageDuplicateEventIdTest` |
| Ports & adapters (informal hexagonal) | **Mostly** | Interfaces at every seam: `DecisionService`, `Policy`, `CostGuard`, `AiDecisionAdvisor`, `EmbeddingService`, `DecisionMemoryService`, `DecisionOutcomePublisher`, repositories. Not enforced by module boundaries (all in one module), but the seams are clean and test doubles exist for each. |
| Decorator for AI | **Real** | `AiAdvisedDecisionService implements DecisionService` wrapping `@Qualifier("deterministicDecisionService")` (`AiAdvisoryConfig`) |
| Policy versioning | **Label only** | `ConstantPolicyVersionProvider` reads `triagemate.policy.version: "1.0.0"` from YAML; version stamped on every `DecisionResult` and `decisions` row. There is no store of policy *implementations* by version — see §2. |
| Decision logging | **Real** | `decisions` table (V5: input_snapshot JSONB, attributes, reason_code, policy_version) + structured `DecisionLogEntry` log line + `ai_decision_audit` table (V4) for every AI call incl. errors, tokens, cost, prompt hash |
| Replay with drift detection | **Real but overstated in README** | `ReplayService` re-runs the *current* deterministic policy on the stored input snapshot and diffs outcome/policyVersion (`ReplayResult.compare`). README claims replay "re-executes historical decisions against their **original** policy" — the code cannot do that; only one policy version exists at a time. Dev-profile-only controller (`ReplayController`, `@Profile("dev")`). |
| Prompt versioning | **Real** | `prompts/advisory/v1.0.1…` and `v1.1.0-decision-advisor.txt`; `PromptTemplateService` pins version + SHA-256 hash, both persisted to audit table |
| Kafka DLT + retry | **Real** | `KafkaErrorHandlingConfig` (`DeadLetterPublishingRecoverer` → `<topic>.dlt`), `TriageDltIntegrationTest`, `TriageRetryThenSuccessTest` |
| Manual/controlled offset commit | **Approximately as claimed** | `enable-auto-commit: false` + `AckMode.RECORD` (`KafkaListenerConfig`) — commit after listener returns per record. CLAUDE.md calls this "manual commit"; it's container-managed RECORD ack, functionally equivalent for the routing-succeeds guarantee but not `Acknowledgment`-style manual ack. |

Test suite: **75 unit test classes + 22 integration test classes** (Testcontainers PG with pgvector, embedded/containerized Kafka). This is the strongest part of the repo — with one big asterisk: **no Failsafe plugin is configured anywhere, and Surefire's default includes skip `*IT.java`, so all 22 integration test classes are silently excluded from `mvnw test`, `mvnw verify`, and CI** (verified: zero `*IT` reports after a full `clean verify`; CI runs `./mvnw -B test`). Every Testcontainers proof of the flagship claims — pgvector RAG pipeline, outbox locking, concurrent idempotency, audit completeness — only runs when someone launches it manually from the IDE.

---

## 2. CV claims verification

| Claim | Verdict |
|---|---|
| Event-driven ingestion via Kafka | **PRESENT** |
| Idempotent event processing | **PRESENT** |
| Policy engine with versioned policies | **PARTIAL** |
| Decision logging / decision memory | **PRESENT** |
| RAG over decision memory | **PARTIAL — code complete, operationally dead** |
| AI reasoning step | **PRESENT** |
| Cost control / LLM orchestration | **PRESENT (single-instance, in-memory)** |

### Detail

**Event-driven ingestion via Kafka — PRESENT.**
`TriagemateIngestController` → `KafkaIngestEventPublisher` publishes a versioned `EventEnvelope<InputReceivedV1>` with trace propagation (requestId/correlationId); triage consumes with validation, retry, DLT. Caveat honesty note: ingest hardcodes `subject=null, from=null` with the comment *"subject not available in fake ingest"* (`KafkaIngestEventPublisher.java`) — so `BasicTriagePolicy`'s RULE 2 (urgent-email-by-subject) is unreachable from the real API.

**Idempotent event processing — PRESENT.**
Database-backed, race-safe, and *tested for concurrency* (`ConcurrentIdempotencyGuardTest`, `ConcurrentKafkaIdempotencyIT`). Claim is fully defensible in an interview.

**Policy engine with versioned policies — PARTIAL.**
What exists: a `Policy` SPI (`Policy`, `PolicyResult`, `PolicyConfig`), two implementations (`BasicTriagePolicy` — three keyword rules; `AcceptAllPolicy`), a `PolicyVersionProvider`/`PolicyFamilyProvider` abstraction, and the version label stamped through decisions, explanations, and retrieval filters (`RetrievalFilters.minPolicyVersion` with semver-array comparison in SQL).
What's missing: any actual *versioning of policy behavior*. `ConstantPolicyVersionProvider` returns one config string. You cannot register v1.1 alongside v1.0, route by version, or replay under an old version. If the CV says "policy engine with versioned policies", expect the follow-up "show me two versions" — there is no good answer today. Accurate phrasing: *"policy-version lineage tracked end-to-end (decisions, audit, RAG filters) with drift detection on replay."* That is true and still impressive.

**Decision logging / decision memory — PRESENT.**
Two layers: (a) full decision artifacts — `decisions` table with input snapshot (JSONB) enabling replay, plus `ai_decision_audit` capturing *every* AI interaction including fallbacks/errors, token counts, cost, prompt hash (`AiAuditService`, `AuditCompletenessIT`); (b) curated decision memory for RAG — `decision_explanations` (V6) with dedup by content hash, quality score, policy lineage, archival (`ExplanationCurationService`).

**RAG over decision memory — PARTIAL. This needs the honest asterisk.** See §3.
The entire pipeline is implemented and integration-tested: embedding generation with a DB-backed cache (`CachedEmbeddingService`, `embedding_cache` table V7, eviction service V9), pgvector storage `vector(768)` with HNSW cosine index (V8→V10), filtered similarity retrieval (`JdbcDecisionEmbeddingRepository.findSimilarWithFilters` — model, policy family, min policy version, classification, quality score, `archived_at IS NULL`), graceful degradation, and injection into the LLM prompt via `{{historicalContext}}` (`SpringAiDecisionAdvisor.retrieveHistoricalContext` → `HistoricalContextFormatter`, asserted in `SpringAiDecisionAdvisorRagTest` and `RagPipelineIT`).
**But in any actually-running environment, the vector index never gets populated** (three independent reasons, §3), so retrieval always returns empty and the prompt never contains historical context. RAG works in tests; it has never worked in a deployed instance of this system as configured.

**AI reasoning step — PRESENT.**
- **Models:** Anthropic `claude-sonnet-4-20250514` (base profile, `application.yml`) or Ollama `llama3` (dev profile). Provider-agnostic via Spring AI `ChatClient` (`AiAdvisoryConfig.aiChatClient`).
- **Orchestration:** decorator pattern; deterministic-first; `AiAdvisoryExecutor` runs the call on a bounded pool (core 3 / max 10 / queue 50, AbortPolicy → clean `queue_full` fallback) with timeout (5s), Resilience4j retry (3 attempts) and circuit breaker (50% failure rate, window 10, 30s open) — `AiExecutorConfig`, `AiResilienceConfig`.
- **Prompt management:** versioned template files on classpath, version + SHA-256 hash recorded per call; `PromptSanitizer` with unicode/injection hardening (commit `798e57b`); strict JSON response contract parsed by `AiResponseParser` with classification allow-list.
- **Governance:** `AiAdviceValidator` — confidence < 0.70 rejected, override applied only if `recommendsOverride && confidence ≥ 0.85`, and even then only the *classification/reason* changes — the deterministic `outcome` is never overridden (`AiAdvisedDecisionService.assembleResult`). Note: README's "AI … never overrides" is slightly stronger than the code, which does apply an `aiOverrideApplied` classification override; know this distinction cold before an interview.

**Cost control / LLM orchestration — PRESENT with caveats.**
`AiCostTracker`: synchronized reserve-then-adjust (explicitly TOCTOU-safe), per-decision + daily caps, `BudgetExceededException` → deterministic fallback (tested end-to-end in `BudgetExceededFallbackIT`), midnight reset scheduler, Prometheus counters, cost computed from real token usage.
Caveats a reviewer will find in five minutes: the daily total is **in-memory** — restarts zero it and N instances get N budgets; pricing is hardcoded Sonnet rates in `SpringAiDecisionAdvisor.estimateCost` regardless of provider (Ollama calls get billed at Claude prices in the metrics).

---

## 3. RAG gap analysis

### What exists (build on this — do not rebuild)

Everything. Schema (V6/V7/V8/V9/V10 with HNSW), repositories, embedding cache with eviction, curation with dedup/quality/lineage, retrieval with filters, prompt injection, degradation paths, and 20 RAG test classes including `RagPipelineIT` (curate → reindex → retrieve → format, on a real pgvector container) and `VersionFilteringIT`. The docker-compose Postgres is already `pgvector/pgvector:pg16`.

### The actual gaps — all wiring, ranked

1. **Auto-embed is gated on a config key that nothing sets — the write path is dead. (Bug, 0.5 h)**
   `RagConfig:113` conditions `EmbeddingGenerationListener` on `triagemate.rag.auto-embed.enabled=true`, but every YAML writes the scalar `triagemate.rag.auto-embed: true|false` (`application-dev.yml:19`, `application.yml:69`), which does *not* satisfy that condition, and `RagProperties` has no `autoEmbed` field at all. No test covers the conditional either (zero grep hits for `auto-embed` under `src/test`). Net effect: even in the dev profile with RAG "on", curated explanations are never embedded.
   **Fix:** change the condition to `name = "triagemate.rag.auto-embed"` (or add a proper nested property) in `RagConfig`; add a wiring test.

2. **`EmbeddingReindexService.reindex()` has no production trigger. (2–3 h)**
   The backfill service is registered as a bean and fully tested, but nothing calls it outside tests — no scheduler, no endpoint. `EmbeddingGenerationListener` even logs "will be caught by reindex" on failure, which is currently a false promise.
   **Fix:** add `RagAdminController` (mirror `ReplayController`'s dev-profile pattern) exposing `POST /internal/rag/reindex`; optionally a startup or scheduled reindex.

3. **No `EmbeddingModel` bean outside the dev profile. (1–2 h config + docs)**
   Base `application.yml` excludes `OllamaAutoConfiguration`; the Anthropic Spring AI M6 starter provides no embedding model. So with the default profile, `SpringAiEmbeddingService` → `CachedEmbeddingService` → `DefaultDecisionMemoryService` are never created (`@ConditionalOnBean(EmbeddingModel.class)` chain in `RagConfig`), and the advisor silently runs without memory (`ObjectProvider.getIfAvailable()` → null). RAG is de facto **dev-profile + Ollama only** (`nomic-embed-text`, 768-dim, matching the hard `vector(768)` column).
   **Fix:** decide the story — either "RAG requires the Ollama embedding sidecar" (document it, add profile that enables Ollama embeddings alongside Anthropic chat) or add an OpenAI-compatible embedding starter. Note the schema pins 768 dims; `RAG_EMBEDDING_DIMENSION` config is cosmetic.

4. **Docker demo path doesn't enable any of it. (2–3 h)**
   `application-docker.yml` sets no RAG/AI env; compose passes no `AI_ENABLED`/`RAG_ENABLED`/`ANTHROPIC_API_KEY`/`OLLAMA_BASE_URL`; there is no Ollama service in `docker-compose.yml`.
   **Fix:** add an `ollama` service (pull `llama3` + `nomic-embed-text`), plumb env vars, set triage `depends_on: postgres`.

5. **Seed data for a convincing demo. (1–2 h)**
   Memory retrieval is only impressive with history in it. Write a seed script (loop of `curl` posts against ingest, or SQL inserts into `decision_explanations` + reindex call).

**Total to a live, end-to-end RAG demo: roughly 1–1.5 focused days.** No structural obstacle exists — the ports are clean, prompts are templated with an injection point already in place, and the schema is right.

### Minor structural flags (worth knowing, not blocking)

- `RetrievalFilters.minPolicyVersion` SQL (`string_to_array(policy_version,'.')::int[]`) throws on any non-numeric version string — fine today ("1.0.0"), fragile later.
- Curated `classification` values are `ReasonCode` names (`POLICY_REJECTED`, `ACCEPTED_BY_DEFAULT`) unless an AI override supplied a domain label — the memory mixes rule IDs and domain classifications in one column, which will dilute retrieval quality.
- Vectors round-trip as string literals; acceptable at demo scale, but no binary protocol.
- `EmbeddingCacheEvictionService` uses raw `JdbcTemplate` inline SQL instead of a repository (the author already flagged this in TODO.txt).

---

## 4. Demo readiness

### Can it run end-to-end locally right now?

**Build/tests:** `./mvnw clean verify` was run as part of this recon: **BUILD SUCCESS** (exit 0). 376 tests, 0 failures — contracts 6, ingest 11, triage 359. One cosmetic Surefire warning ("going to kill self fork JVM… elapsed 30 seconds after System.exit(0)" — slow Testcontainers JVM teardown, harmless). **However**, none of the 22 `*IT.java` integration classes executed: no Failsafe plugin exists and Surefire's default include patterns skip the `IT` suffix. The green build proves less than it appears to.

**Docker path (`docker compose up --build`): NO, not without manual steps.**
- Kafka has `KAFKA_AUTO_CREATE_TOPICS_ENABLE: "false"`, and the `NewTopic` beans live in `KafkaTopicsDevConfig` which is **`@Profile("dev")`** — the docker profile creates no topics. The consumer will find nothing and ingest publishes will fail until you create `triagemate.ingest.input-received.v1` (+ `.dlt`, + `decision-made.v1`) by hand. The author's own crib sheet for this lives in `notversioning/docker kafka commands.txt` (and its paths reference `/opt/kafka/...`, which doesn't match the Confluent image layout — the commands as written likely fail too).
- `triage` has `depends_on: [kafka]` only — Postgres races the app on cold start (restart usually saves it).
- Services run via `mvn spring-boot:run` inside a stock Maven image — first start downloads the world (minutes) unless the m2 cache volume is warm.
- AI and RAG are **off** in the docker profile with no env plumbing to turn them on.

**Dev path (recommended): YES, mostly.** `docker compose up kafka zookeeper postgres`, then run both apps with `-Dspring-boot.run.profiles=dev`. Dev profile enables AI (Ollama/llama3) + RAG, auto-creates topics, and exposes the replay controller. Requires local Ollama with `llama3` pulled. RAG retrieval will silently return nothing until gap #1/#2 above is fixed and something populates embeddings.

### 5-minute screen-share path (current code, no fixes)

1. **(Pre-warmed)** Kafka+Postgres up, both apps running with `dev` profile, Ollama serving llama3.
2. `POST :8081/api/ingest/messages` with `{"channel":"ticket","content":"the sensor is broken and not working"}` → 202 with eventId/requestId.
3. Show triage logs: idempotency claim → policy REJECT (`RULE_ERROR_KEYWORDS`) → AI advisory raw response + validation → "Decision routed" structured log line.
4. `psql`: `SELECT outcome, reason_code, policy_version FROM decisions;` and `SELECT provider, confidence, cost_usd, prompt_hash FROM ai_decision_audit;` — the audit trail is the wow moment.
5. Re-send the *same* eventId via Kafka console producer → "Duplicate event detected" (idempotency, live).
6. `POST :8082/internal/replay/by-event/{eventId}` → drift-detection JSON comparing original vs replayed decision.
7. `curl :8082/actuator/prometheus | grep triagemate` — decision latency SLOs, AI cost counters, outbox backlog.
   *Do not demo RAG retrieval unless you've seeded embeddings — it will return empty and inject nothing.*

### Top 3 live-walkthrough embarrassments

1. **`triagemate-ingest/src/test/java/playground/`** — 1,406 lines of Java practice exercises (`Excersise7.java` [sic], `Ex8`, `Ex9`, `StreamTest`…) sitting inside the product's test tree. Instantly visible in any IDE file explorer. Delete or move out of the repo.
2. **`TODO.txt` at repo root** — Italian working notes, "57 manual tests pending", and a personal ChatGPT/Codex task URL. Also `notversioning/` (which *is* versioned). One `git rm` fixes both.
3. **The RAG write path being dead** (auto-embed key mismatch + no reindex trigger) — if an interviewer asks "show me a decision getting embedded", the system cannot do it as configured; the flag in the YAML that appears to enable it does nothing. Fix is 30 minutes; being caught explaining it live is much more expensive.

Runners-up: **the 22 integration tests never run in CI or `mvnw verify`** (no Failsafe; a reviewer running the build will notice `*IT` classes are dark — 30-minute fix: add failsafe with `*IT` includes); README claims OpenAI support (not in the pom) and "replay against the **original** policy" (replay uses the current policy and diffs); docs say `POST /api/v1/messages`, actual route is `/api/ingest/messages`; commented-out code in `PolicyConfig` violates the repo's own Definition of Done; `SpringAiDecisionAdvisor` logs full raw AI responses and `ExplanationCurationService` logs at INFO on every decision — debug leftovers in the hot path.

---

## Bottom line for the CV

Defensible as written: Kafka event-driven architecture, durable idempotency, transactional outbox, decision audit trail, AI advisory with cost/resilience governance. Needs reframing: "versioned policies" → "policy-version lineage + replay drift detection"; "RAG over decision memory" → true of the *code*, false of any *running instance* until ~1.5 days of wiring (auto-embed key fix, reindex trigger, Ollama embedding path, compose plumbing, seed data) is done. Do the cleanup pass (playground/, TODO.txt, failsafe) before letting anyone clone the repo.
