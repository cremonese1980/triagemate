package com.triagemate.triage.control.rag;

import com.triagemate.triage.control.ai.HistoricalContextFormatter;
import com.triagemate.triage.control.policy.PolicyFamilyProvider;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration
@ConditionalOnProperty(name = "triagemate.rag.enabled", havingValue = "true")
@EnableConfigurationProperties(RagProperties.class)
public class RagConfig {

    /**
     * Fails startup fast when RAG is enabled without an {@link EmbeddingModel}, instead of silently
     * booting a RAG pipeline that can never store or retrieve anything. Declared first so the failure
     * surfaces before the rest of the RAG beans initialize.
     */
    @Bean
    public RagEmbeddingModelGuard ragEmbeddingModelGuard(
            ObjectProvider<EmbeddingModel> embeddingModelProvider
    ) {
        return new RagEmbeddingModelGuard(embeddingModelProvider);
    }

    @Bean
    public HistoricalContextFormatter historicalContextFormatter() {
        return new HistoricalContextFormatter();
    }

    @Bean
    public ContentHasher contentHasher() {
        return new ContentHasher();
    }

    @Bean
    public JdbcDecisionExplanationRepository decisionExplanationRepository(JdbcTemplate jdbcTemplate) {
        return new JdbcDecisionExplanationRepository(jdbcTemplate);
    }

    @Bean
    public ExplanationCurationService explanationCurationService(
            DecisionExplanationRepository repository,
            PolicyFamilyProvider policyFamilyProvider,
            ContentHasher contentHasher,
            RagProperties properties,
            ObjectProvider<ApplicationEventPublisher> eventPublisherProvider
    ) {
        return new ExplanationCurationService(
                repository, policyFamilyProvider, contentHasher,
                properties.defaultQualityScore(), eventPublisherProvider.getIfAvailable()
        );
    }

    @Bean
    public EmbeddingTextPreparer embeddingTextPreparer() {
        return new EmbeddingTextPreparer();
    }

    @Bean
    public JdbcEmbeddingCacheRepository embeddingCacheRepository(JdbcTemplate jdbcTemplate) {
        return new JdbcEmbeddingCacheRepository(jdbcTemplate);
    }

    /**
     * Depends on the {@link EmbeddingModel} directly rather than via {@code @ConditionalOnBean}:
     * the model is auto-configured (e.g. Ollama), so its bean definition is registered after this
     * user configuration is parsed, which means {@code @ConditionalOnBean(EmbeddingModel.class)}
     * would evaluate to false and silently disable the whole RAG chain even when a model is present.
     * {@link RagEmbeddingModelGuard} (declared first, enforced via {@code @DependsOn}) already fails
     * fast when no model is available, so a plain constructor dependency is safe here.
     */
    @Bean
    @DependsOn("ragEmbeddingModelGuard")
    public SpringAiEmbeddingService springAiEmbeddingService(
            EmbeddingModel embeddingModel,
            RagProperties properties
    ) {
        return new SpringAiEmbeddingService(embeddingModel, properties.embeddingModel());
    }

    @Bean
    public JdbcDecisionEmbeddingRepository decisionEmbeddingRepository(JdbcTemplate jdbcTemplate) {
        return new JdbcDecisionEmbeddingRepository(jdbcTemplate);
    }

    @Bean
    @ConditionalOnBean(SpringAiEmbeddingService.class)
    public CachedEmbeddingService embeddingService(
            SpringAiEmbeddingService springAiEmbeddingService,
            EmbeddingCacheRepository cacheRepository,
            ContentHasher contentHasher
    ) {
        return new CachedEmbeddingService(springAiEmbeddingService, cacheRepository, contentHasher);
    }

    @Bean
    @ConditionalOnBean(CachedEmbeddingService.class)
    public DefaultDecisionMemoryService decisionMemoryService(
            CachedEmbeddingService embeddingService,
            DecisionEmbeddingRepository embeddingRepository
    ) {
        return new DefaultDecisionMemoryService(embeddingService, embeddingRepository);
    }

    @Bean
    @ConditionalOnBean(CachedEmbeddingService.class)
    public EmbeddingReindexService embeddingReindexService(
            CachedEmbeddingService embeddingService,
            EmbeddingTextPreparer textPreparer,
            DecisionExplanationRepository explanationRepository,
            DecisionEmbeddingRepository embeddingRepository
    ) {
        return new EmbeddingReindexService(embeddingService, textPreparer, explanationRepository, embeddingRepository);
    }

    @Bean
    public EmbeddingCacheEvictionService embeddingCacheEvictionService(
            JdbcTemplate jdbcTemplate,
            RagProperties properties
    ) {
        return new EmbeddingCacheEvictionService(jdbcTemplate, properties.cache().maxEntries());
    }

    @Bean
    @ConditionalOnBean(CachedEmbeddingService.class)
    @ConditionalOnProperty(name = "triagemate.rag.auto-embed.enabled", havingValue = "true")
    public EmbeddingGenerationListener embeddingGenerationListener(
            DecisionExplanationRepository explanationRepository,
            DecisionEmbeddingRepository embeddingRepository,
            CachedEmbeddingService embeddingService,
            EmbeddingTextPreparer textPreparer
    ) {
        return new EmbeddingGenerationListener(
                explanationRepository, embeddingRepository, embeddingService, textPreparer);
    }
}
