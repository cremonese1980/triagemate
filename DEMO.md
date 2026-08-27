# TriageMate — 5-minute demo (dev profile)

This walkthrough runs the full system locally with the `dev` profile: deterministic triage,
AI advisory (Ollama), the transactional outbox, durable idempotency, decision audit, replay, and
the **RAG write path** (curation → embedding into pgvector).

Everything below has been run end-to-end on this branch.

---

## 1. Prerequisites

- Java 21, Docker (with Compose v2)
- [Ollama](https://ollama.com) running locally, with two models pulled:

```bash
ollama serve                      # if not already running
ollama pull llama3                # chat model (AI advisory)
ollama pull nomic-embed-text      # embedding model — 768 dims, matches the vector(768) schema
```

> The `dev` profile defaults the chat model to `llama3`. To use a different local model, set
> `OLLAMA_MODEL` (e.g. `export OLLAMA_MODEL=llama3.1:8b-instruct-q4_0`). The embedding model is
> pinned to `nomic-embed-text` via `spring.ai.ollama.embedding.options.model`; it **must** be a
> 768-dimensional model to match the `decision_embeddings.embedding vector(768)` column.

---

## 2. Start infrastructure (Postgres + Kafka)

```bash
docker compose up -d zookeeper kafka postgres
```

Wait until both are healthy (Compose healthchecks are configured):

```bash
docker inspect --format '{{.State.Health.Status}}' triagemate-kafka triagemate-postgres
# both should print: healthy
```

---

## 3. Build and run the services (dev profile)

Build & install the modules once so `spring-boot:run` can resolve the reactor dependencies:

```bash
./mvnw -q -DskipTests install
```

Then start each service in its own terminal:

```bash
# Terminal A — triage (decision engine, AI, RAG, outbox) on :8082
./mvnw -pl triagemate-triage spring-boot:run -Dspring-boot.run.profiles=dev

# Terminal B — ingest (HTTP API, Kafka producer) on :8081
./mvnw -pl triagemate-ingest spring-boot:run -Dspring-boot.run.profiles=dev
```

On triage startup you should see the RAG guard confirm the embedding model is wired:

```
c.t.t.c.rag.RagEmbeddingModelGuard - RAG embedding model available: OllamaEmbeddingModel
```

The `dev` profile creates the Kafka topics automatically (`KafkaTopicsConfig`), enables AI
(`triagemate.ai.enabled=true`, Ollama), RAG with auto-embed
(`triagemate.rag.enabled=true`, `triagemate.rag.auto-embed.enabled=true`), the RAG admin endpoint
(`triagemate.rag.admin.enabled=true`), and the dev-only replay controller.

---

## 4. The walkthrough

Handy psql shortcut:

```bash
psql() { docker exec triagemate-postgres psql -U triagemate -d triagemate -c "$1"; }
```

### 4.1 Ingest a message → 202 Accepted

```bash
curl -s -X POST http://localhost:8081/api/ingest/messages \
  -H 'Content-Type: application/json' \
  -d '{"channel":"ticket","content":"the sensor is broken and not working, device error keeps repeating"}'
# → {"messageId":"...","eventId":"<EVENT_ID>","requestId":"...","publishedAt":"..."}
```

Copy the `eventId` from the response — call it `$EVENT_ID`.

### 4.2 Watch the triage pipeline (triage logs)

You will see, for that request id:

```
JdbcEventIdIdempotencyGuard - Event claimed for processing: eventId=<EVENT_ID>
SpringAiDecisionAdvisor      - Deterministic result: DecisionResult[outcome=REJECT, reason=RULE_ERROR_KEYWORDS, ...]
DefaultDecisionRouter        - Decision routed
DecisionPersistenceService   - Decision persisted decisionId=... outcome=REJECT
ExplanationCurationService   - Decision explanation curated id=... classification=POLICY_REJECTED
EmbeddingGenerationListener  - Auto-embedded explanation id=... model=nomic-embed-text
```

> AI advisory is **advisory only** and runs under a 5s timeout. On a CPU-only Ollama the call may
> time out and fall back to the deterministic decision (audited as `error_type=TIMEOUT`) — this is
> the designed guardrail. Give Ollama a warm/faster model, or raise
> `triagemate.ai.timeouts.advisory`, to see accepted advice.

### 4.3 Decision + AI audit trail (the wow moment)

```bash
psql "SELECT outcome, reason_code, policy_version FROM decisions ORDER BY created_at DESC LIMIT 5;"
psql "SELECT provider, model, confidence, cost_usd, error_type, left(prompt_hash,12) AS prompt_hash
      FROM ai_decision_audit ORDER BY created_at DESC LIMIT 5;"
```

Every AI interaction is recorded — success rows carry provider/model/confidence/cost/prompt-hash;
fallbacks carry `error_type` (e.g. `TIMEOUT`, `BUDGET_EXCEEDED`).

### 4.4 RAG write path — curation + embeddings

The decision is curated into `decision_explanations` and embedded into `decision_embeddings`
(768-dim pgvector) by the async, after-commit auto-embed listener:

```bash
psql "SELECT id, classification, policy_version, left(content_hash,12) FROM decision_explanations ORDER BY id;"
psql "SELECT e.id, e.decision_explanation_id, e.embedding_model, vector_dims(e.embedding) AS dims
      FROM decision_embeddings e ORDER BY e.id;"
# embedding_model = nomic-embed-text, dims = 768
```

**Backfill trigger** (guarded admin endpoint) — re-embeds any explanations missing an embedding for
the current model:

```bash
curl -s -X POST http://localhost:8082/internal/rag/reindex
# → {"created":N,"failed":0,"model":"nomic-embed-text","skipped":M}
curl -s http://localhost:8082/internal/rag/reindex/status
# → {"reindexNeeded":false}
```

> An optional scheduled backfill also exists, disabled by default; enable with
> `triagemate.rag.reindex.scheduled.enabled=true`.

### 4.5 Idempotency (live)

Re-produce the same event onto the topic and watch it get skipped:

```bash
TOPIC=triagemate.ingest.input-received.v1
MSG=$(docker exec triagemate-kafka kafka-console-consumer \
        --bootstrap-server localhost:9092 --topic "$TOPIC" \
        --from-beginning --max-messages 1 --timeout-ms 8000)
printf '%s' "$MSG" | docker exec -i triagemate-kafka kafka-console-producer \
        --bootstrap-server localhost:9092 --topic "$TOPIC"
```

Triage logs:

```
JdbcEventIdIdempotencyGuard - Duplicate event detected, skipping: eventId=<EVENT_ID>
```

### 4.6 Replay with drift detection (dev-only controller)

```bash
curl -s -X POST "http://localhost:8082/internal/replay/by-event/$EVENT_ID" | jq .
```

Re-runs the current deterministic policy against the stored input snapshot and diffs it against the
original decision (`driftDetected`, `attributeDifferences`, original vs new outcome/policyVersion).

### 4.7 Metrics

```bash
curl -s http://localhost:8082/actuator/prometheus | grep -E '^triagemate' | head -30
```

Includes decision latency SLO histograms, AI call/cost/latency counters, circuit-breaker state, and
outbox backlog gauges.

---

## 5. Teardown

```bash
# stop the two spring-boot:run processes (Ctrl-C in their terminals), then:
docker compose down          # add -v to also drop the postgres volume
```
