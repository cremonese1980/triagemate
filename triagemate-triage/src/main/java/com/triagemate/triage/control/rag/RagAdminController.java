package com.triagemate.triage.control.rag;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Guarded administrative endpoint for the RAG write path. It provides the production trigger for
 * {@link EmbeddingReindexService#reindex()}, which is otherwise only reachable from tests.
 *
 * <p>The endpoint is disabled by default and only registered when
 * {@code triagemate.rag.admin.enabled=true}, so it is never exposed unless explicitly opted in. The
 * reindex service is resolved lazily: when RAG is switched off or no embedding model is configured
 * the endpoint responds {@code 503 Service Unavailable} instead of failing to start the application.
 */
@RestController
@RequestMapping("/internal/rag")
@ConditionalOnProperty(name = "triagemate.rag.admin.enabled", havingValue = "true")
public class RagAdminController {

    private static final Logger log = LoggerFactory.getLogger(RagAdminController.class);

    private final ObjectProvider<EmbeddingReindexService> reindexServiceProvider;

    public RagAdminController(ObjectProvider<EmbeddingReindexService> reindexServiceProvider) {
        this.reindexServiceProvider = reindexServiceProvider;
    }

    @PostMapping("/reindex")
    public ResponseEntity<?> reindex() {
        EmbeddingReindexService service = reindexServiceProvider.getIfAvailable();
        if (service == null) {
            return ragUnavailable();
        }
        log.info("Admin-triggered embedding reindex requested");
        return ResponseEntity.ok(service.reindex());
    }

    @GetMapping("/reindex/status")
    public ResponseEntity<?> reindexStatus() {
        EmbeddingReindexService service = reindexServiceProvider.getIfAvailable();
        if (service == null) {
            return ragUnavailable();
        }
        return ResponseEntity.ok(Map.of("reindexNeeded", service.isReindexNeeded()));
    }

    private ResponseEntity<Map<String, String>> ragUnavailable() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("error",
                        "RAG embedding pipeline is not available; enable triagemate.rag.enabled "
                                + "and provide an EmbeddingModel."));
    }
}
