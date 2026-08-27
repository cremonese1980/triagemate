package com.triagemate.triage.control.rag;

import com.triagemate.triage.control.policy.ConstantPolicyFamilyProvider;
import com.triagemate.triage.control.policy.PolicyFamilyProvider;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.boot.context.annotation.UserConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Wiring tests for {@link RagConfig}: they pin down the auto-embed config key and the fail-fast
 * behaviour when RAG is enabled without an embedding model. They exercise the real configuration with
 * stubbed infrastructure ({@link JdbcTemplate}, {@link PolicyFamilyProvider}, {@link EmbeddingModel}),
 * so a regression in the property name or the guard is caught by the build rather than in production.
 */
class RagConfigWiringTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(UserConfigurations.of(RagConfig.class))
            // A JdbcTemplate needs a non-null DataSource to pass afterPropertiesSet; the repositories
            // only touch it at query time, which the context startup never reaches.
            .withBean(JdbcTemplate.class, () -> new JdbcTemplate(Mockito.mock(DataSource.class)))
            .withBean(PolicyFamilyProvider.class, () -> new ConstantPolicyFamilyProvider("basic-triage"))
            .withPropertyValues("triagemate.rag.enabled=true");

    private ApplicationContextRunner withEmbeddingModel() {
        return runner.withBean(EmbeddingModel.class, () -> Mockito.mock(EmbeddingModel.class));
    }

    @Test
    void autoEmbedListener_registered_whenNestedFlagEnabled() {
        withEmbeddingModel()
                .withPropertyValues("triagemate.rag.auto-embed.enabled=true")
                .run(context -> assertThat(context)
                        .hasNotFailed()
                        .hasSingleBean(EmbeddingGenerationListener.class)
                        // and the nested property actually bound
                        .getBean(RagProperties.class)
                        .satisfies(props -> assertThat(props.autoEmbed().enabled()).isTrue()));
    }

    @Test
    void autoEmbedListener_absent_whenNestedFlagDisabled() {
        withEmbeddingModel()
                .withPropertyValues("triagemate.rag.auto-embed.enabled=false")
                .run(context -> assertThat(context)
                        .hasNotFailed()
                        .doesNotHaveBean(EmbeddingGenerationListener.class));
    }

    @Test
    void startupFailsFast_whenRagEnabledWithoutEmbeddingModel() {
        // No EmbeddingModel bean supplied: the guard must stop startup with an actionable message.
        runner.run(context -> assertThat(context)
                .hasFailed()
                .getFailure()
                .hasMessageContaining("no EmbeddingModel bean is present"));
    }
}
