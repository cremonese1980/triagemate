# MS-ROADMAP

## Purpose
Create a repeatable, structured path to build and evolve microservices (ms1, ms2, …) with production architecture, deterministic correctness, and progressive hardening.

---

## PHASE 0 — Initial Setup
**✅ Status: DONE**

## PHASE 1 — Ingest Module in Place
**✅ Status: DONE**

## PHASE 2 — Triage Module in Place
**✅ Status: DONE**

## PHASE 3 — Inter-service Communication
**✅ Status: DONE**

## PHASE 4 — Observability Foundations
**🟡 Status: IN PROGRESS**

## PHASE 5 — Git Versioning & Refactor Discipline
**🟡 Status: IN PROGRESS**

---

## PHASE 6 — Event-Driven Core (Kafka)

### Objective
Establish the event-driven core: contracts, topics, producer/consumer flow, minimal real error handling, and integration tests.

### SSOT structure
- 6.1 Infrastructure (Docker + Kafka)
- 6.2 Event contracts & topics
- 6.3 Ingest → Kafka producer
- 6.4 Kafka → Triage consumer
- 6.5 Minimal explicit error handling
- 6.6 Testcontainers integration tests
- 6.7 Documentation/positioning

### Outcome
Baseline event pipeline is real, testable, and documented.

**✅ Status: DONE**

---

## PHASE 7 — Consumer & Decision Flow (CORE)

### Objective
Deliver the first complete deterministic decision pipeline.

### Delivered (SSOT)
- Kafka consumer in triage
- Event → domain mapping with trace propagation
- Deterministic policy logic
- DecisionMade event publication
- Core error taxonomy and core logging/observability

### Explicit deferrals
Operational hardening items (advanced retries, DLQ strategy hardening, durable idempotency) are deferred to later phases.

### Outcome
End-to-end deterministic core shipped.

**✅ Status: DONE (core shipped in v0.5.0)**

---

## PHASE 8 — Minimal Resilience Hardening

### Objective
Add minimal operational safety without overengineering.

### Delivered (SSOT)
- Retryable vs non-retryable classification integrated
- Minimal DLT strategy
- Configurable retry/backoff
- Failure logging discipline
- Integration tests for hardening behavior

### Sub-phase notes from SSOT
- **8.1 (Kafka deserialization hardening): DONE**
- **8.2 document:** durable idempotency scope later absorbed by Phase 9.2; DLT wiring closed in 8.1

### Outcome
Failure-aware, minimally hardened pipeline.

**✅ Status: DONE**

---

## PHASE 9 — Persistence Infrastructure Layer

### Objective
Introduce DB-backed runtime discipline and durable idempotency foundations.

### SSOT structure
- 9.1 PostgreSQL runtime + profiles
- 9.2 Durable idempotency + message flow validation

### Outcome
Runtime is restart-safe with DB-backed idempotency (`processed_events`) and stabilized profile/DB wiring.

**✅ Status: DONE**

---

## PHASE 10 — Transactional Outbox & Exactly-Once Discipline

### Objective
Eliminate dual-write risk by making DB the source of truth for publish intent.

### Delivered (SSOT)
- `outbox_events` schema/entity/repository
- Atomic write of business effects + outbox record in one transaction
- Async publisher polling pending outbox records
- Retry/recovery semantics and verification coverage

### Outcome
Crash-safe, consistency-safe event publication via outbox pattern.

**✅ Status: DONE (target tag v0.10.0)**

---

## PHASE 11 — Observability & Operational Hardening

### Objective
Add audit-grade logging, correlation discipline, metrics, health indicators, and operational guardrails.

### SSOT planned scope
- 11.1 Structured logging discipline
- 11.2 Correlation & MDC hardening
- 11.3 Business metrics
- 11.4 Outbox metrics
- 11.5 Operational safety (health/backlog/shutdown)

### Outcome (target)
Full operational observability and guardrails.

**⚪ Status: NOT_STARTED (DoD not met in phase11.md)**

---

## PHASE 12 — AI Decision Support Engine

### Objective
Introduce bounded AI as advisory support while preserving deterministic authority.

### Phase 12A (AI Advisory Core)
- One-provider advisory integration
- Deterministic fallback
- Auditability and bounded execution
- **Status in SSOT:** NOT_MET / not implemented

### Phase 12B (RAG + Multi-provider)
- RAG + provider routing scope
- **Scope update:** RAG moved to Phase 14 for V1; multi-provider remains V2 scope
- **Status in SSOT:** NOT_MET / not implemented

### Phase 12C (Governance/Quality/Observability)
- Prompt governance, quality metrics, calibration, lifecycle
- **Status in SSOT:** NOT_MET / not implemented

### Outcome (target)
Deterministic engine augmented by governed AI advisory.

**⚪ Status: NOT_COMPLETE (12A/12B/12C state markers not met)**

---

## PHASE 13 — Decision Versioning & Replay Capability

### Objective
Persist full decision artifacts and enable deterministic replay/drift detection.

### SSOT scope
- `decisions` persistence model
- Policy version tracking
- Replay engine + comparison model
- Explainability hardening and compatibility checks

### Outcome (target)
Governance-grade auditability and replay foundation.

**⚪ Status: NOT_STARTED (phase13.md)**

---

## PHASE 14 — RAG over Decision Memory

### Objective
Enrich AI advisory via retrieval over curated historical decision explanations.

### SSOT scope
- Curated decision explanation dataset
- Embedding pipeline + cache
- pgvector storage + ANN indexing
- Retrieval service with policy-aware filtering
- Prompt context injection + reindex lifecycle

### State marker (phase14.md)
- Most technical workstreams marked implemented
- Unit/integration tests passing
- Manual verification pending

### Outcome
Context-aware advisory with graceful degradation.

**🟡 Status: PARTIALLY_MET (manual verification pending)**

---

## PHASE 15 — Ingest Module Hardening
**⏭ Status: Planned**

## PHASE 16 — Production Grade
**⏭ Status: Planned**

---

## V1 Completion Note
Per SSOT state markers in Phases 11–14, V1 governance/AI/replay closure is not uniformly complete yet. In particular:
- Phase 11 is still NOT_STARTED in `phase11.md`.
- Phase 12A/12B/12C are marked NOT_MET in their phase docs.
- Phase 13 is NOT_STARTED in `phase13.md`.
- Phase 14 is PARTIALLY_MET (manual verification pending).
