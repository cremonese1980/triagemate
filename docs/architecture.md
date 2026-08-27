# Triagemate Architecture

## Canonical scope (SSOT)
This architecture summary is aligned to the V1 phase documents from **Phase 6 to Phase 14** (`docs/coding-process/V1/phase-*/*.md`).

## Runtime backbone (implemented core)

### Sequence: HTTP → Kafka → Consumer → DB (idempotency + outbox) → Kafka

```text
Client -> Ingest API: POST /api/ingest/messages
Ingest API -> Kafka: publish EventEnvelope<InputReceivedV1>
Kafka -> Triage Consumer: deliver triagemate.ingest.input-received.v1
Triage Consumer -> Idempotency Guard (DB): insert/check processed_events(event_id)
Triage Consumer -> Decision Service: deterministic decisioning
Decision Service -> Outbox Writer (same TX): store outbox_events(PENDING)
Triage Consumer -> Kafka consumer offset: manual ack after successful transaction
Outbox Publisher (async) -> outbox_events: poll PENDING
Outbox Publisher -> Kafka: publish EventEnvelope<DecisionMadeV1>
Outbox Publisher -> outbox_events: mark SENT (or retry/FAILED policy)
```

## Event contract
- Cross-service messaging is versioned through `EventEnvelope<T>`.
- Envelope fields include: `eventId`, `eventType`, `eventVersion`, `occurredAt`, `trace`, `payload`.
- `trace` propagates at least `requestId`, `correlationId`, `causationId`.

## Deterministic pipeline invariants
1. Envelope validation at ingress/consumer boundary.
2. Durable idempotency based on `event_id` persistence (`processed_events`) — not in-memory stopgaps.
3. Deterministic policy evaluation remains authoritative.
4. Decision publication uses transactional outbox (no direct dual-write DB+Kafka in decision transaction).
5. Retry semantics are explicit (retryable vs non-retryable + DLT strategy introduced in Phase 8 hardening).

## AI/RAG positioning (phase-driven)
- **Phase 12A/12B/12C docs define AI advisory architecture** as deterministic-first (`AI suggests, policy validates, system decides`).
- **Phase 14 doc defines RAG over curated decision explanations** with pgvector, embedding cache, policy-lineage filtering, and graceful degradation.
- Architectural rule remains: deterministic path must remain valid even when AI/RAG is unavailable.

## Governance and replay
- **Phase 13 specification** defines decision artifact persistence + replay/versioning as governance baseline.
- **Phase 14** depends on Phase 13 artifacts for retrieval quality and policy-aware context.

## Notes on status alignment
- Earlier architecture text that described an **in-memory idempotency guard as current** is no longer aligned with SSOT phase docs (durable idempotency + outbox are the canonical baseline).
