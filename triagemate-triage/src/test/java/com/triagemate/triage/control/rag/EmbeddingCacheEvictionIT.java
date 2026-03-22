package com.triagemate.triage.control.rag;

import com.triagemate.testsupport.JdbcIntegrationTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;

@Import(EmbeddingCacheEvictionIT.class)
class EmbeddingCacheEvictionIT extends JdbcIntegrationTestBase {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanTable() {
        jdbcTemplate.update("DELETE FROM embedding_cache");
    }

    @Test
    void eviction_deletesOldestEntries() {
        Instant now = Instant.now();
        for (int i = 0; i < 5; i++) {
            Instant accessTime = now.minus(5 - i, ChronoUnit.HOURS);
            insertCacheEntry("hash-" + i, "test-model", accessTime);
        }

        Integer count = jdbcTemplate.queryForObject("SELECT count(*) FROM embedding_cache", Integer.class);
        assertThat(count).isEqualTo(5);

        EmbeddingCacheEvictionService service = new EmbeddingCacheEvictionService(jdbcTemplate, 3);
        service.evict();

        Integer remaining = jdbcTemplate.queryForObject("SELECT count(*) FROM embedding_cache", Integer.class);
        assertThat(remaining).isEqualTo(3);

        // The 2 oldest (hash-0, hash-1) should be gone; hash-2, hash-3, hash-4 remain
        for (int i = 0; i < 2; i++) {
            Integer gone = jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM embedding_cache WHERE content_hash = ?",
                    Integer.class, "hash-" + i);
            assertThat(gone).isZero();
        }
        for (int i = 2; i < 5; i++) {
            Integer kept = jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM embedding_cache WHERE content_hash = ?",
                    Integer.class, "hash-" + i);
            assertThat(kept).isEqualTo(1);
        }
    }

    private void insertCacheEntry(String contentHash, String model, Instant lastAccessed) {
        // Simple 3-dim float array for test
        String vectorLiteral = "{0.1,0.2,0.3}";
        jdbcTemplate.update("""
                INSERT INTO embedding_cache
                    (content_hash, embedding_vector, embedding_model, dimension,
                     created_at, last_accessed_at, access_count)
                VALUES (?, ?::float8[], ?, ?, ?, ?, ?)
                """,
                contentHash, vectorLiteral, model, 3,
                Timestamp.from(Instant.now()), Timestamp.from(lastAccessed), 1);
    }
}
