package com.triagemate.triage.control.rag;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;

public class EmbeddingCacheEvictionService {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingCacheEvictionService.class);

    private final JdbcTemplate jdbcTemplate;
    private final int maxEntries;

    public EmbeddingCacheEvictionService(JdbcTemplate jdbcTemplate, int maxEntries) {
        this.jdbcTemplate = jdbcTemplate;
        this.maxEntries = maxEntries;
    }

    @Scheduled(fixedDelayString = "${triagemate.rag.cache.eviction-interval:PT1H}")
    public void evict() {
        Integer total = jdbcTemplate.queryForObject("SELECT count(*) FROM embedding_cache", Integer.class);
        if (total == null) {
            total = 0;
        }
        if (total <= maxEntries) {
            log.debug("Embedding cache within limits total={} max={}", total, maxEntries);
            return;
        }
        int toDelete = total - maxEntries;
        int deleted = jdbcTemplate.update("""
                DELETE FROM embedding_cache WHERE id IN (
                    SELECT id FROM embedding_cache
                    ORDER BY last_accessed_at ASC
                    LIMIT ?
                )""", toDelete);
        log.info("Embedding cache eviction complete deleted={} remaining={}", deleted, total - deleted);
    }
}
