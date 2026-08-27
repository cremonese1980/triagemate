package com.triagemate.triage.control.rag;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;

/**
 * Startup guard that fails fast when RAG is enabled but no {@link EmbeddingModel} bean is available.
 *
 * <p>The Anthropic Spring AI starter provides a chat model only — it has no embedding model — so with
 * the default (Anthropic) profile the entire RAG write and read path would be silently disabled:
 * {@link SpringAiEmbeddingService} and its dependents are {@code @ConditionalOnBean(EmbeddingModel.class)}
 * and the advisor resolves decision memory through {@code ObjectProvider.getIfAvailable()}. Rather than
 * boot into a state where RAG appears enabled but never stores or retrieves anything, we stop startup
 * with an actionable message.
 *
 * <p>The check inspects bean presence only; it never contacts the embedding backend, so a legitimately
 * configured but temporarily unreachable model does not prevent startup.
 */
public class RagEmbeddingModelGuard {

    private static final Logger log = LoggerFactory.getLogger(RagEmbeddingModelGuard.class);

    public RagEmbeddingModelGuard(ObjectProvider<EmbeddingModel> embeddingModelProvider) {
        EmbeddingModel embeddingModel = embeddingModelProvider.getIfAvailable();
        if (embeddingModel == null) {
            throw new IllegalStateException(
                    "RAG is enabled (triagemate.rag.enabled=true) but no EmbeddingModel bean is present. "
                            + "The Anthropic provider does not supply embeddings; activate a profile that "
                            + "provides one (e.g. 'dev', which enables the Ollama embedding model "
                            + "'nomic-embed-text'), configure another EmbeddingModel, or disable RAG "
                            + "(triagemate.rag.enabled=false).");
        }
        log.info("RAG embedding model available: {}", embeddingModel.getClass().getSimpleName());
    }
}
