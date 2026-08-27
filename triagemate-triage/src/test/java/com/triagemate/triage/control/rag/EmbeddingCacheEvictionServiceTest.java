package com.triagemate.triage.control.rag;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EmbeddingCacheEvictionServiceTest {

    @Test
    void evict_whenUnderLimit_doesNothing() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject("SELECT count(*) FROM embedding_cache", Integer.class))
                .thenReturn(50);

        EmbeddingCacheEvictionService service = new EmbeddingCacheEvictionService(jdbc, 100);
        service.evict();

        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void evict_whenOverLimit_deletesOldest() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject("SELECT count(*) FROM embedding_cache", Integer.class))
                .thenReturn(150);
        when(jdbc.update(anyString(), eq(50))).thenReturn(50);

        EmbeddingCacheEvictionService service = new EmbeddingCacheEvictionService(jdbc, 100);
        service.evict();

        verify(jdbc).update(contains("DELETE FROM embedding_cache"), eq(50));
    }

    @Test
    void evict_whenExactlyAtLimit_doesNothing() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject("SELECT count(*) FROM embedding_cache", Integer.class))
                .thenReturn(100);

        EmbeddingCacheEvictionService service = new EmbeddingCacheEvictionService(jdbc, 100);
        service.evict();

        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }
}
