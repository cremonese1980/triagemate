# MS-ROADMAP

## Purpose

Create a repeatable, structured path to build and evolve microservices (ms1, ms2, …) with:

- Real-world Spring Boot best practices
- Production-grade architecture from day one
- AAA-ready, sellable systems — not demos

This roadmap avoids improvisation: **every service follows the same lifecycle, with increasing sophistication.**

---

## Guiding Principle (IMPORTANT)

> We build **real systems** with **correctness, clarity, and architectural discipline** as non-negotiable principles.

---

## PHASE 0 — Initial Setup

**Applies to every microservice**

### Objective

Establish the foundational project structure, build tooling, and local development environment.

### Deliverables

- Maven multi-module project (`triagemate-ingest`, `triagemate-triage`, `triagemate-contracts`, `triagemate-test-support`)
- Docker Compose for local development (PostgreSQL, Kafka, Zookeeper)
- GitHub Actions CI pipeline (build + test on every push)
- Spring Boot base configuration (profiles: dev, docker, test)
- Consistent code style and project conventions

### Outcome

Every service starts, responds, and is debuggable in isolation. CI is green from day one.

**✅ Status: DONE**

---

## PHASE 1 — Ingest Module in Place

### Objective

Build the HTTP ingestion entry point that normalizes incoming messages and publishes them to Kafka.

### Deliverables

- `triagemate-contracts` module with versioned event envelope (`EventEnvelope<T>`)
- `InputReceivedV1` DTO (channel, content, metadata)
- REST endpoint `POST /api/v1/messages` in `triagemate-ingest`
- Kafka producer publishing `triagemate.ingest.input-received.v1`
- Request validation and error handling
- Integration tests (Testcontainers Kafka, end-to-end POST → Kafka)

### Outcome

Messages enter the system via HTTP and are reliably published to Kafka as versioned events.

**✅ Status: DONE**

---

## PHASE 2 — Triage Module in Place

### Objective

Build the decision engine that consumes ingested events, applies deterministic rules, and produces decision outcomes.

### Deliverables

- Kafka consumer in `triagemate-triage` consuming `triagemate.ingest.input-received.v1`
- Domain model mapping (event → `DecisionContext`)
- Deterministic decision logic (`Policy` chain, `DecisionResult`)
- Decision routing and Kafka producer (`triagemate.triage.decision-made.v1`)
- Motivation and explainability primitives
- Error classification (retryable vs non-retryable)
- End-to-end tests green (local + CI)

### Outcome

Complete pipeline: HTTP → Kafka (input-received) → Consumer → Decision → Kafka (decision-made).

**✅ Status: DONE**

---

## PHASE 3 — Inter-service Communication

### Objective

Build realistic service-to-service interaction.

### Outcome

Predictable behavior under failure.

**✅ Status: DONE**

---

## PHASE 4 — Observability Foundations

### Objective

Make services debuggable in distributed systems.

### Outcome

Production-grade observability foundations.

**🟡 Status: IN PROGRESS** (minor hardening left)

---

## PHASE 5 — Git Versioning & Refactor Discipline

### Objective

Turn working code into portfolio-grade repositories.

### Outcome

Professional, review-ready codebase.

**🟡 Status: IN PROGRESS**

---

## PHASE 6 — Real-World Refactor (Domain-Driven)

### Objective

Stop looking like demos. Start looking like products.

### Applied

- Domain naming
- Real use cases
- Publicly defensible architecture

### Sub-phases (concrete deliverables)

#### PHASE 6.1 — Shared Contracts Module

- Versioned event contracts
- Stable EventEnvelope
- No framework dependencies

#### PHASE 6.2 — Messaging Backbone (Producer)

- HTTP ingest → Kafka
- Real Kafka producer
- Contracts-first payloads

#### PHASE 6.3 — CI & Multi-module Stability

- GitHub Actions
- Green builds locally and remotely

#### PHASE 6.4 — Integration Test Strategy

- Testcontainers Kafka
- End-to-end POST → Kafka
- Failure path mapped to HTTP 503

### Outcome

Systems that look **real, sellable, and defensible**.

**✅ Status: DONE**

---

## 🔴 PHASE 7 — Consumer & Decision Flow (CORE)

### Objective

Build the first **real decision pipeline** by consuming events and producing decisions.

This is where the system stops being "ingest-only" and becomes **decision-first**.

### Applied (delivered)

- Kafka consumer in `triagemate-triage`
- Consume `triagemate.ingest.input-received.v1`
- Map event → domain model (with trace propagation)
- Deterministic decision logic (no AI yet)
- Produce `triagemate.triage.decision-made.v1`
- Decision logging + motivation/explainability primitives
- Error classification primitives (retryable vs non-retryable at code level)
- End-to-end tests green (local + CI)

### Outcome

End-to-end flow:

```
HTTP ingest → Kafka (input-received) → Consumer (triage) → Kafka (decision-made)
```

**✅ Status: DONE** (core shipped in v0.5.0)

> **Note:** Production hardening is intentionally deferred to Phase 8.

---

## PHASE 8 — Resilience & Operational Hardening

### Objective

Make Phase 7 pipeline safe under failure, overload, and real ops constraints.

### Concepts / Deliverables

- **Retry policy strategy** (backoff, jitter) and *clear boundaries* on retries
- **DLQ design and implementation** (producer + consumer + retention rules)
- **Idempotency strategy** (keys, dedup, exactly-once *expectations vs reality*)
- **Consumer startup behavior** without Kafka (dev ergonomics, fail-fast vs degraded mode)
- **Replay strategy** beyond "NoOp" (operational workflow + minimal persistence hooks)
- **Observability hardening** (metrics, structured audit trails, alertable signals)

### Sub-phases (delivered)

#### PHASE 8.1 — In-Memory Idempotency

- Stopgap idempotency guard (ConcurrentHashMap)
- Duplicate detection
- Basic replay hooks

### Outcome

Failure-aware, production-safe pipelines.

**✅ Status: DONE** (v0.8.2 — error classification, retry/backoff, DLT, structured logging)

---

## PHASE 9 — Persistence & Decision Memory

### Objective

Persist the operational brain of the system.

### Concepts

- PostgreSQL + JPA
- Migrations (Flyway/Liquibase)
- Decision timeline
- Input → decision → outcome

### Sub-phases

#### PHASE 9.1 — Runtime Stabilization (Docker + DB wiring)

- PostgreSQL integration
- Profile discipline (dev/docker/test)
- Cold-start verification
- Health indicators

**✅ Status: DONE** (v0.9.1)

#### PHASE 9.2 — Durable Idempotency

- `processed_events` table
- DB-backed idempotency guard
- Race-condition validation
- Restart-safe duplicate detection

**✅ Status: DONE** (v0.9.2)

### Outcome

Restart-safe, duplicate-safe pipeline with persistent event memory.

**✅ Status: DONE** (v0.9.2)

---

## PHASE 10 — Transactional Outbox Pattern

### Objective

Eliminate dual-write risk and achieve consistency-safe event publication.

### Concepts

- Dual-write elimination
- `outbox_events` table
- Atomic business + outbox transaction
- Async publisher loop (polling-based)
- Retry semantics
- Exactly-once practical guarantees

### Outcome

Consistency-safe event publication. No lost events on crash.

**✅ Status: DONE** (v0.10.0)

---

## PHASE 11 — Observability & Operational Hardening

### Objective

Make the system production-observable and operationally mature.

### Concepts

- Structured JSON logging (all services)
- MDC correlation discipline (trace/span propagation)
- Business + outbox metrics (Prometheus/Micrometer)
- Health indicators (DB, Kafka, circuit breakers)
- Backlog guardrails (alert thresholds, auto-backpressure)

### Outcome

Full operational visibility and alertable signals.

**✅ Status: DONE**

---

# PHASE 12 — AI Decision Support Engine

## Objective

Introduce AI into TriageMate as a governed decision support layer while preserving the deterministic architecture of the system.

This phase transforms TriageMate from a purely deterministic pipeline into a **deterministic engine augmented by AI reasoning**, while maintaining replayability, auditability, and policy authority.

**This phase defines the core identity of TriageMate.**

---

## Architectural Principles

> **AI suggests. Policy validates. System decides.**

- **Deterministic-first:** The deterministic policy engine remains the authoritative decision maker.
- **AI as advisory layer:** AI produces suggestions but never executes decisions directly.
- **Validator-controlled overrides:** AI suggestions may influence the final outcome only after deterministic validation.
- **Replay-safe:** Decisions must remain reproducible even if AI behavior changes.
- **Bounded:** Every AI call has timeout, cost limit, circuit breaker, and schema validation.

---

## Structure

Phase 12 is split into three incremental sub-phases that each deliver standalone value:

### PHASE 12A — AI Advisory Core (MVP) `v0.12.0`

Working AI advisory pipeline with one provider, full auditability, deterministic fallback.

**Key deliverables:**
- `AiDecisionAdvisor` interface (provider-neutral)
- `AiAdvisedDecisionService` decorator wrapping existing `DefaultDecisionService`
- Spring AI integration with one provider (Ollama — local model)
- Versioned prompt template (classpath resource, hashed)
- Structured JSON output parsing with schema validation
- `AiAdviceValidator` — deterministic validation of AI advice
- Deterministic fallback for all failure modes
- Circuit breaker (Resilience4j) + dedicated executor (`AbortPolicy`)
- `ai_decision_audit` table for full AI traceability
- Cost tracking per decision with configurable limits
- Input sanitization (PII + prompt injection)
- AI metrics on `/actuator/prometheus`
- AI health indicator on `/actuator/health/ai`
- AI disableable via `triagemate.ai.enabled=false` (zero overhead)

**Integration approach:** Decorator pattern on `DecisionService`. Existing code (`Policy`, `CostGuard`, `DecisionRouter`, `OutboxPublisher`) remains **untouched**.

> Detailed spec: `docs/coding-process/V1/phase-12/phase12A.md`

---

### PHASE 12B — RAG + Multi-Provider `v0.12.1`

Historical context enrichment and provider flexibility.

> **Note:** The RAG scope (12B.1) has been promoted to a standalone **Phase 14** in V1.
> Multi-provider support (12B.2) remains in 12B for V2 implementation.

**Key deliverables:**
- Curated Decision Explanation dataset (not raw events)
- Embedding pipeline + embedding cache
- PostgreSQL pgvector for vector storage
- Retrieval service (top-k similarity search)
- Context injection into AI prompts (bounded token budget)
- Ollama integration (local model support)
- Hybrid provider routing (local/cloud based on privacy level)
- Advanced PII handling with privacy classification

> Detailed spec: `docs/coding-process/V1/phase-12/phase12B.md`

---

### PHASE 12C — AI Governance, Quality & Observability `v0.12.2`

Production hardening: make AI measurable, governable, and self-healing.

**Key deliverables:**
- Prompt governance (DB-stored, versioned, rollback-safe)
- Quality metrics (acceptance rate, fallback rate, cost per decision)
- Regression detection with automatic mitigation
- Confidence calibration (predicted vs actual accuracy)
- Model lifecycle (version tracking, drift detection, migration path)
- Sealed error type hierarchy with error budget tracking
- AI health endpoint with detailed subsystem status
- AI audit query interface for governance review

**Note:** Phase 12C can run after Phase 13 if needed. It does not add AI capabilities — it hardens existing ones.

> Detailed spec: `docs/coding-process/V1/phase-12/phase12C.md`

---

## Outcome

At the end of Phase 12 the system becomes:

- a **deterministic decision engine**
- enhanced by **bounded AI advisory reasoning**
- capable of **semantic retrieval** over historical decisions
- operating with **strict governance, safety, and auditability**
- **measurable** through quality metrics and calibration
- **self-healing** through circuit breakers, error budgets, and regression detection

AI improves the quality of decisions while the deterministic system preserves correctness and reproducibility.

---

**✅ Status: DONE** (12A shipped — 12B multi-provider and 12C governance deferred to V2)

---

## PHASE 13 — Decision Versioning & Replay

### Objective

Make decisions auditable, versioned, and replayable for governance.

### Concepts

- Persist full decision artifacts (input snapshot, policy version, outcome)
- Policy version tracking (semantic versioning)
- Replay engine (recalculate decisions with current policy)
- Drift detection (compare old vs new policy outcomes)
- Explainability persistence (human-readable reasons)

### Outcome

Governance-grade decision engine with replay capability.

**✅ Status: DONE**

---

## PHASE 14 — RAG over Decision Memory

### Objective

Enrich AI advisory with historical context through Retrieval-Augmented Generation (RAG) over curated decision explanations.

This phase transforms AI suggestions from stateless reasoning into **context-aware reasoning** grounded in real historical decisions.

> **Origin:** Promoted from Phase 12B.1. Multi-provider support (12B.2) remains in V2.

### Concepts

- **Curated Decision Explanation dataset** (not raw events — less noise, better semantics)
- **Embedding pipeline** with Spring AI integration
- **Embedding cache** (SHA-256 hash-based dedup)
- **PostgreSQL pgvector** for vector storage (operational simplicity, one DB)
- **Retrieval service** with policy-lineage filtering (prevents obsolete policy contamination)
- **Context injection** into AI prompts (bounded token budget, top-k = 3)
- **Embedding re-indexing lifecycle** (model change triggers background re-embedding)

### Key Design Decisions

- **Curated, not raw:** RAG operates on curated decision explanations, not raw events — better semantic quality, lower embedding waste, cleaner governance
- **pgvector, not a separate vector DB:** Operational simplicity for V1 scale (< 100K decisions)
- **Policy-lineage aware retrieval:** Decisions from obsolete policies are excluded to prevent semantic conflicts with the deterministic pipeline

### Outcome

AI advisory enriched with relevant historical context. Graceful degradation when RAG is unavailable.

**✅ Status: DONE**

> Detailed spec: `docs/coding-process/V1/phase-14/phase14.md`

---

## PHASE 15 — Ingest Module Hardening

### Objective

Transform the ingest module from a barebones HTTP-to-Kafka relay into a production-worthy message ingestion gateway.

The current ingest module (Phase 6.2) is a minimal skeleton: single POST endpoint, no authentication, no rate limiting, `subject`/`from` fields always null, playground dead code in tests. For V1 release this must become a proper entry point.

### Concepts

- **Input validation & sanitization** (content length limits, channel whitelist, payload sanitization)
- **Multi-channel message normalization** (extract subject/from from structured formats, channel-specific parsers)
- **API key authentication** (minimum viable protection — not exposed to the public internet)
- **Observability alignment** (structured logging discipline matching triage module, ingest-specific metrics)
- **Code hygiene** (remove playground dead code, proper test coverage, error handling)

### Sub-phases

#### PHASE 15.1 — Input Validation & Sanitization

- Content length limits (max payload size)
- Channel whitelist/validation
- Request body sanitization
- Basic rate limiting

#### PHASE 15.2 — Multi-Channel Message Normalization

- Extract `subject` and `from` from structured JSON payloads
- Channel-specific parsers (email-like, ticket-like, raw message)
- Normalize to `InputReceivedV1` format

#### PHASE 15.3 — API Authentication

- API key authentication filter
- Per-key channel permissions
- Authentication failure metrics

#### PHASE 15.4 — Observability & Cleanup

- Structured logging aligned with triage module
- Ingest-specific metrics (messages/sec, channel distribution, validation failures)
- Health checks (Kafka connectivity)
- Remove playground dead code from tests
- Expand test coverage

### Outcome

Production-worthy message ingestion gateway with validation, authentication, and observability.

**⏭ Status: Planned**

---

## PHASE 16 — Production Grade

### Objective

Everything required to deploy TriageMate V1 to a real environment with confidence.

While earlier phases focus on correctness and architecture, this phase focuses on **operational readiness** for actual deployment.

### Concepts

- **Configuration discipline** (production Spring profiles, externalized secrets, configuration validation on startup)
- **Deployment readiness** (Docker Compose production-ready, health/readiness probes, resource limits)
- **Graceful lifecycle** (ordered shutdown — drain Kafka consumers, complete in-flight work; startup ordering — DB ready before consumers)
- **Cloud AI provider integration** (Anthropic Claude or OpenAI as alternative/hybrid to local Ollama, provider routing by privacy level)
- **Security hardening** (HTTPS/TLS termination, CORS configuration, end-to-end API authentication)
- **Operational baseline** (performance benchmark, alerting thresholds, operational runbook)

### Sub-phases

#### PHASE 16.1 — Configuration & Secrets

- Production Spring profile (`application-prod.yml`)
- Externalized secrets (environment variables / vault integration)
- Configuration validation on startup (fail-fast on missing required config)
- Environment-specific Kafka and DB settings

#### PHASE 16.2 — Deployment

- Production Docker Compose (resource limits, restart policies, networking)
- Health and readiness probes for all services
- Database migration strategy (Flyway in production)
- Container image optimization

#### PHASE 16.3 — Graceful Lifecycle

- Shutdown hooks (wait for message processing + DB transaction completion)
- Kafka consumer pause before shutdown
- Startup ordering (DB health → Kafka health → consumer start)
- No partially processed events on restart

#### PHASE 16.4 — Cloud AI Provider

- Cloud AI integration (Anthropic Claude and/or OpenAI)
- Hybrid provider routing (local Ollama for sensitive data, cloud for general)
- Privacy classification per message channel
- Provider failover (cloud → local fallback)
- Cost tracking per provider

#### PHASE 16.5 — Security

- HTTPS/TLS termination (reverse proxy or embedded)
- CORS configuration
- API authentication end-to-end (ingest → triage if needed)
- Input validation hardening across both modules

#### PHASE 16.6 — Operational Readiness

- Performance baseline (throughput, latency under load)
- Alerting thresholds (lag, error rate, circuit breaker state)
- Minimal operational runbook (startup, shutdown, common issues, log queries)
- Backup/restore procedures for PostgreSQL

### Outcome

TriageMate V1 deployable to a real environment with confidence.

**⏭ Status: Planned**

---

# 🎯 TRIAGEMATE V1.0 COMPLETION POINT

**TriageMate V1.0 is considered complete at the end of Phase 16.**

At that point the system guarantees:

✅ **Durable idempotency** (Phase 9.2)
✅ **Transactional consistency** (Phase 10 — Outbox pattern)
✅ **Production-grade observability** (Phase 11)
✅ **AI-powered decision support** (Phase 12 — Core identity)
✅ **Decision versioning & replay** (Phase 13 — Governance)
✅ **RAG over decision memory** (Phase 14 — Context-aware AI)
✅ **Production-ready ingestion** (Phase 15 — Ingest module)
✅ **Deployment readiness** (Phase 16 — Production grade)

**V1.0 is production-ready for:**
- Single-region deployment
- Moderate load (thousands of decisions/day)
- Governance & audit requirements
- AI-assisted intelligent routing with historical context
- Authenticated API ingestion with multi-channel support

> Detailed review: `docs/coding-process/V1/v1-final-review.md`

---

# 🚀 TRIAGEMATE V2.0 (FUTURE)

**Phases 17–21 extend the system into a full distributed governance platform.**

---

## PHASE 17 — Horizontal Scalability & Concurrency Control (HARDCORE)

### Objective

Production-grade horizontal scaling with correctness under extreme load.

### Concepts

- **Multi-instance consumer discipline** (partition ownership, rebalancing)
- **DB race validation** (concurrent duplicate handling)
- **SELECT FOR UPDATE SKIP LOCKED** (outbox concurrent publish)
- **Backpressure tuning** (batch sizing, poll intervals)
- **Spike simulation** (1000+ events, memory safety)
- **Resource hardening** (JVM tuning, pool exhaustion prevention)

### Outcome

System scales horizontally to **tens of thousands of decisions/day** with correctness guarantees.

**⏭ Status: V2.0 — Planned**

> Detailed spec: `docs/coding-process/V2/phase-17/phase17.md`

---

## PHASE 18 — Policy Engine Isolation & Versioned Rule Sets

### Objective

Separate policy logic from execution engine for hot-swappable rule sets.

### Concepts

- Policy DSL or rules engine (Drools/custom)
- Hot reload of policy versions
- A/B testing framework
- Policy simulation sandbox

### Outcome

Non-developers can author and test policies.

**⏭ Status: V2.0 — Planned**

---

## PHASE 19 — Multi-Tenant Governance

### Objective

Support multiple organizations with isolated decision contexts.

### Concepts

- Tenant isolation (DB, Kafka topics)
- Per-tenant policy versions
- Tenant-specific AI models
- Billing & usage tracking

### Outcome

SaaS-ready TriageMate.

**⏭ Status: V2.0 — Planned**

---

## PHASE 20 — Tamper-Proof Audit Ledger

### Objective

Immutable audit trail for regulatory compliance.

### Concepts

- Event sourcing
- Append-only decision log
- Cryptographic signing
- Blockchain integration (optional)

### Outcome

Regulatory-grade audit trail.

**⏭ Status: V2.0 — Planned**

---

## PHASE 21 — Decision Simulation Sandbox

### Objective

Test policies on historical data without affecting production.

### Concepts

- Replay engine at scale
- What-if analysis
- Policy impact prediction
- Drift analytics dashboard

### Outcome

Risk-free policy evolution.

**⏭ Status: V2.0 — Planned**

---

## AAA TRACK (PARALLEL, IMPORTANT)

### AAA Project — TriageMate (ACTIVE)

AI-driven message triage for SMEs.

- Real product, not a demo
- Decision-first architecture
- Event-driven
- Audit & explainability by default

**This project validates the entire roadmap.**

---

## Rules

1. Phases can overlap
2. Learning depth > speed
3. Refactors are intentional
4. **This file is the single source of truth**
5. **V1.0 scope is frozen at Phase 16**
6. **V2.0 phases (17–21) are aspirational, not committed**

---

## Quick Reference: Phase Status Legend

| Symbol | Status | Meaning |
|--------|--------|---------|
| ✅ | DONE | Complete and stable |
| 🟡 | IN PROGRESS | Active work |
| 🔴 | CORE | Critical current focus |
| ⏭ | Planned | Future work |

---

**Document Version:** 4.0
**Last Updated:** 2026-03-23
**V1.0 Target Completion:** Phase 16
**Next Milestone:** Phase 15 (Ingest Module Hardening)