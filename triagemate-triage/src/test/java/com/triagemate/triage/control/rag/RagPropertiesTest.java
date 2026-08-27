package com.triagemate.triage.control.rag;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RagPropertiesTest {

    @Test
    void defaultValues() {
        RagProperties props = new RagProperties(false, null, null, 0, 0, 0.0, null, null);

        assertFalse(props.enabled());
        assertNotNull(props.autoEmbed());
        assertFalse(props.autoEmbed().enabled());
        assertEquals("nomic-embed-text", props.embeddingModel());
        assertEquals(768, props.embeddingDimension());
        assertEquals(500, props.maxContextSummaryLength());
        assertEquals(0.5, props.defaultQualityScore());
        assertNotNull(props.retrieval());
        assertEquals(3, props.retrieval().topK());
        assertEquals(0.5, props.retrieval().minQualityScore());
        assertNull(props.retrieval().minPolicyVersion());
        assertNotNull(props.cache());
        assertEquals(10000, props.cache().maxEntries());
    }

    @Test
    void customValues() {
        RagProperties.Retrieval retrieval = new RagProperties.Retrieval(5, 0.7, "2.0.0");
        RagProperties.Cache cache = new RagProperties.Cache(5000);
        RagProperties.AutoEmbed autoEmbed = new RagProperties.AutoEmbed(true);
        RagProperties props = new RagProperties(true, autoEmbed, "text-embedding-3-small", 1536, 800, 0.7, retrieval, cache);

        assertTrue(props.enabled());
        assertTrue(props.autoEmbed().enabled());
        assertEquals("text-embedding-3-small", props.embeddingModel());
        assertEquals(1536, props.embeddingDimension());
        assertEquals(800, props.maxContextSummaryLength());
        assertEquals(0.7, props.defaultQualityScore());
        assertEquals(5, props.retrieval().topK());
        assertEquals(0.7, props.retrieval().minQualityScore());
        assertEquals("2.0.0", props.retrieval().minPolicyVersion());
        assertEquals(5000, props.cache().maxEntries());
    }

    @Test
    void cacheDefaults() {
        RagProperties.Cache cache = new RagProperties.Cache(0);
        assertEquals(10000, cache.maxEntries());

        RagProperties.Cache custom = new RagProperties.Cache(500);
        assertEquals(500, custom.maxEntries());
    }

    @Test
    void retrievalDefaults() {
        RagProperties.Retrieval retrieval = new RagProperties.Retrieval(0, 0.0, null);

        assertEquals(3, retrieval.topK());
        assertEquals(0.5, retrieval.minQualityScore());
        assertNull(retrieval.minPolicyVersion());
    }
}
