-- Phase 14 improvement: switch from IVFFlat to HNSW for better recall at scale.
-- HNSW does not require VACUUM after bulk inserts (IVFFlat does).
-- Same <=> cosine distance operator works with both index types.
DROP INDEX IF EXISTS idx_embeddings_cosine;

CREATE INDEX idx_embeddings_cosine_hnsw
    ON decision_embeddings USING hnsw (embedding vector_cosine_ops)
    WITH (m = 16, ef_construction = 64);
