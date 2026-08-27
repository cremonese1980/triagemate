-- Phase 14 follow-up: one embedding per (explanation, model). Concurrent reindex runs and the
-- async auto-embed listener could each observe an explanation as unindexed and insert it twice
-- (check-then-insert without a constraint); duplicates inflated countByModel and precedents.
-- Keep the oldest row per pair, then enforce uniqueness so inserts can be conflict-safe.
DELETE FROM decision_embeddings d
 USING decision_embeddings k
 WHERE d.decision_explanation_id = k.decision_explanation_id
   AND d.embedding_model = k.embedding_model
   AND d.id > k.id;

CREATE UNIQUE INDEX ux_embeddings_explanation_model
    ON decision_embeddings(decision_explanation_id, embedding_model);
