-- Phase 14 improvement: efficient eviction query for LRU cache cleanup
CREATE INDEX idx_embedding_cache_lru ON embedding_cache (last_accessed_at ASC);
