# TriageMate — event-driven triage of incoming messages, deterministic first, AI as advisor

[![CI](https://github.com/cremonese1980/triagemate/actions/workflows/ci.yml/badge.svg)](https://github.com/cremonese1980/triagemate/actions/workflows/ci.yml)
Java 21 · Spring Boot 3 · Spring AI · Kafka · PostgreSQL + pgvector · Testcontainers

TriageMate takes any inbound stream of messages (support tickets, alerts, requests — the domain
is deliberately open), turns each message into an auditable event, decides what to do with it
through a **deterministic, versioned policy**, and lets an LLM **advise but never decide**.
Every decision is persisted with its policy version and input snapshot, audited, embedded into a
**decision memory** (pgvector) so future cases can be reasoned against precedent, and can be
**replayed** under the current policy.

The pattern in one line: **the model proposes, deterministic code disposes.**

## Architecture

```text
┌───────────────┐   HTTP POST /api/ingest/messages   ┌───────────────────┐
│ External App  ├───────────────────────────────────►│ triagemate-ingest │  :8081
└───────────────┘                                    └─────────┬─────────┘
                                                               │ Kafka: triagemate.ingest.input-received.v1
                                                               ▼
                                                        ┌──────────────┐
                                                        │    Kafka     │
                                                        └──────┬───────┘
                                                               │ consume (manual ack, one DB tx)
                                                               ▼
   ┌───────────────────────────────────────────────────────────────────────────────┐
   │ triagemate-triage                                                       :8082 │
   │                                                                               │
   │  idempotency claim ──► deterministic policy ──► AI advisor (optional) ──►     │
   │  (processed_events)    (versioned)              validated, budgeted,          │
   │                                                 audited, fallback             │
   │        │                                                                      │
   │        ├──► decisions (policy_version + input snapshot)  ──► replay endpoint  │
   │        ├──► decision memory: explanation ──► embedding ──► pgvector (HNSW)    │
   │        └──► outbox_events ──► OutboxPublisher ──► Kafka: decision-made.v1     │
   └───────────────────────────────────────────────────────────────────────────────┘
```

## What is in the box

**Deterministic before AI** ([ADR-003](docs/adr/ADR-003-deterministic-before-ai.md)). The
policy layer decides first; the AI layer can only *advise* within the outcomes the policy allows.
Policies are versioned (`triagemate.policy.version`) and the version is stamped on every decision.

**AI advisory layer** (`control/ai`, opt-in via `triagemate.ai.enabled`). Spring AI adapters —
Anthropic in production, Ollama locally — behind a single `AiDecisionAdvisor` port. The model's
answer is bound to a structured JSON contract (classification + confidence) and **parsed and
validated, never trusted**; prompts are sanitised against injection; every call is metered with a
per-inference cost tracker and a **budget-exceeded deterministic fallback**; every interaction
(success, timeout, parse failure, fallback) is written to `ai_decision_audit`.

**Decision memory / RAG** (`control/rag`, opt-in via `triagemate.rag.enabled`). Each decision
produces a curated explanation, which is embedded (`nomic-embed-text`, 768 dims, cached by
content hash) and stored in pgvector with an HNSW index (V8/V10). New cases retrieve the most
similar past decisions by cosine similarity, so the advisor reasons over the system's own
precedent instead of in a vacuum. Retrieval depth is configurable (`triagemate.rag.retrieval.top-k`). Reindexing and cache
eviction are administrative operations (`/internal/rag/reindex`, enabled only with
`triagemate.rag.admin.enabled=true`).

**Durable idempotency** ([ADR-005](docs/adr/ADR-005-durable-idempotency-via-relational-db.md)).
Claim-first, database-backed: `INSERT … ON CONFLICT DO NOTHING RETURNING 1` on
`processed_events`, so duplicates and restarts are safe across concurrent consumers with no
in-memory state.

**Transactional outbox** ([ADR-006](docs/adr/ADR-006-transactional-outbox-pattern.md)). The
business transaction writes `processed_events` + `decisions` + `outbox_events` atomically; an
async publisher drains PENDING rows (`FOR UPDATE SKIP LOCKED`, exponential backoff, graceful
shutdown drain). No `kafkaTemplate.send()` inside business transactions — no dual-write window.

**Replay** (`/internal/replay/{decisionId}`, `/internal/replay/by-event/{eventId}`,
`/internal/replay/batch`, dev-only). Re-runs a persisted decision from its input snapshot under
the current policy and reports whether the outcome changed — the audit answer to "what would we
decide today?".

**Observability.** Structured JSON logs with request/event correlation (MDC propagated across
async executors), Micrometer metrics for AI calls/cost/fallbacks, health indicators for the AI
provider, Kafka and the outbox backlog; a startup guard verifies the configured embedding model.

## Event flow

1. `POST /api/ingest/messages` → validation → `EventEnvelope<InputReceivedV1>` → Kafka.
2. Triage consumer claims the event id (idempotency), builds the `DecisionContext`, runs the
   deterministic `DecisionService`; if AI is enabled, `AiAdvisedDecisionService` decorates it.
3. The router persists the decision, curates the explanation (RAG write path), and enqueues
   `decision-made.v1` in the outbox — all in the same transaction.
4. Offsets are committed per record only after the transaction commits; failures go to
   `<topic>.dlt` after bounded retries.
5. The outbox publisher emits `triagemate.triage.decision-made.v1` for downstream consumers.

Contracts are append-only; breaking payload changes bump the event version
([ADR-002](docs/adr/ADR-002-versioned-event-envelope.md)).

## Modules

| Module | Responsibility |
|---|---|
| `triagemate-contracts` | Versioned `EventEnvelope` + v1 payloads (framework-free) |
| `triagemate-ingest` | HTTP API, validation, envelope creation, Kafka publish — no business logic, no DB |
| `triagemate-triage` | Consumer, idempotency, policy engine, AI advisory, decision memory, persistence, outbox, replay, metrics |
| `triagemate-test-support` | Testcontainers bases (PostgreSQL `pgvector/pgvector:pg16`, Kafka), log capture |

## Try it in five minutes

```bash
cp .env.example .env
docker compose up -d zookeeper kafka postgres        # infra
./mvnw -q -DskipTests install
./mvnw -pl triagemate-triage spring-boot:run -Dspring-boot.run.profiles=dev   # terminal A, :8082
./mvnw -pl triagemate-ingest spring-boot:run -Dspring-boot.run.profiles=dev   # terminal B, :8081

curl -s -X POST http://localhost:8081/api/ingest/messages \
  -H 'Content-Type: application/json' \
  -d '{"channel":"ticket","content":"the sensor is broken and not working, device error keeps repeating"}'
```

Then look at `decisions` and `ai_decision_audit` in Postgres, or replay the decision. The full
walkthrough — including local Ollama models for the AI and embedding layers, the audit trail and
the RAG write path — is in [DEMO.md](DEMO.md). The `dev` profile turns AI and RAG **on** (Ollama expected); to run the same quick start
deterministic-only without Ollama, export `AI_ENABLED=false RAG_ENABLED=false` before
starting triage (they are the defaults of the base profile, not of `dev`).

## Tests

```bash
./mvnw -B test                       # unit tests
./mvnw -B verify                     # unit + Failsafe integration tests (Testcontainers, Docker required)
```

CI runs `verify` per module (unit + integration tests) on every push and pull request (GitHub Actions + Qodana).

## Documentation

- Architecture: [`docs/architecture.md`](docs/architecture.md)
- Decisions: [`docs/adr/`](docs/adr/) (Kafka over REST, versioned envelope, deterministic before AI, manual commit, durable idempotency, transactional outbox)
- Delivery process and roadmap: [`docs/coding-process/`](docs/coding-process/) · [`docs/coding-process/ms-roadmap.md`](docs/coding-process/ms-roadmap.md)
- Logging rules: [`docs/logging.md`](docs/logging.md) · Contracts: [`docs/contracts.md`](docs/contracts.md)
- Demo walkthrough: [`DEMO.md`](DEMO.md)
