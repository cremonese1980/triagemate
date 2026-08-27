package com.triagemate.triage.control.ai;

import com.triagemate.triage.control.ai.adapter.AiResponseParser;
import com.triagemate.triage.control.ai.adapter.PromptSanitizer;
import com.triagemate.triage.control.ai.adapter.PromptTemplateService;
import com.triagemate.triage.control.ai.audit.AiAuditService;
import com.triagemate.triage.control.ai.metrics.AiCostTracker;
import com.triagemate.triage.control.ai.metrics.AiMetrics;
import com.triagemate.triage.control.ai.resilience.AiAdvisoryExecutor;
import com.triagemate.triage.control.ai.resilience.AiExecutorConfig;
import com.triagemate.triage.control.ai.resilience.AiResilienceConfig;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that AI beans are correctly wired when triagemate.ai.enabled=true.
 * Uses @ContextConfiguration (not @SpringBootTest) since triagemate-triage is a library module.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = {
        AiAdvisoryConfig.class,
        AiResilienceConfig.class,
        AiExecutorConfig.class,
        AiWiringIT.TestConfig.class
})
@EnableConfigurationProperties(AiAdvisoryProperties.class)
@TestPropertySource(properties = {
        "triagemate.ai.enabled=true",
        "triagemate.ai.provider=test",
        "triagemate.ai.model=test-model",
        "triagemate.ai.model-version=1.0",
        "triagemate.ai.allowed-classifications=DEVICE_ERROR,NORMAL",
        "triagemate.ai.cost.max-per-decision-usd=0.05",
        "triagemate.ai.cost.max-daily-usd=100.0",
        "triagemate.ai.cost.estimated-cost-usd=0.003",
        "triagemate.ai.validation.min-confidence-for-suggestion=0.70",
        "triagemate.ai.validation.min-confidence-for-override=0.85",
        "triagemate.ai.timeouts.advisory=5s"
})
class AiWiringIT {

    @Autowired
    private ApplicationContext ctx;

    @Test
    void aiBeansCreated_whenAiEnabled() {
        // Config beans
        assertThat(ctx.getBean(AiAdvisoryProperties.class)).isNotNull();

        // Resilience beans
        assertThat(ctx.getBean("aiCircuitBreaker")).isNotNull();
        assertThat(ctx.getBean("aiRetry")).isNotNull();
        assertThat(ctx.getBean("aiExecutor")).isNotNull();

        // Component beans (auto-scanned via @Import TestConfig)
        assertThat(ctx.getBean(AiAdviceValidator.class)).isNotNull();
        assertThat(ctx.getBean(AiCostTracker.class)).isNotNull();
        assertThat(ctx.getBean(AiMetrics.class)).isNotNull();
        assertThat(ctx.getBean(PromptTemplateService.class)).isNotNull();
        assertThat(ctx.getBean(PromptSanitizer.class)).isNotNull();
        assertThat(ctx.getBean(AiResponseParser.class)).isNotNull();

        // Advisor, executor, and orchestrator beans from AiAdvisoryConfig
        assertThat(ctx.getBean(AiDecisionAdvisor.class)).isNotNull();
        assertThat(ctx.getBean(AiAdvisoryExecutor.class)).isNotNull();
        assertThat(ctx.getBean(AiAdvisedDecisionService.class)).isNotNull();
    }

    @Test
    void propertiesCorrectlyBound() {
        AiAdvisoryProperties props = ctx.getBean(AiAdvisoryProperties.class);
        assertThat(props.enabled()).isTrue();
        assertThat(props.provider()).isEqualTo("test");
        assertThat(props.cost().maxPerDecisionUsd()).isEqualTo(0.05);
        assertThat(props.cost().maxDailyUsd()).isEqualTo(100.0);
        assertThat(props.validation().minConfidenceForSuggestion()).isEqualTo(0.70);
        assertThat(props.validation().minConfidenceForOverride()).isEqualTo(0.85);
    }

    @Configuration
    @Import({
            AiAdviceValidator.class,
            AiCostTracker.class,
            AiMetrics.class,
            PromptTemplateService.class,
            PromptSanitizer.class,
            AiResponseParser.class
    })
    static class TestConfig {

        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }

        @Bean
        AiAuditService aiAuditService() {
            return new TestAiAuditService();
        }

        @Bean("deterministicDecisionService")
        com.triagemate.triage.control.decision.DecisionService deterministicDecisionService() {
            return context -> com.triagemate.triage.control.decision.DecisionResult.of(
                    com.triagemate.triage.control.decision.DecisionOutcome.ACCEPT,
                    "deterministic-stub",
                    java.util.Map.of("decisionId", "dec-stub", "strategy", "rules-v1"),
                    com.triagemate.triage.control.decision.ReasonCode.ACCEPTED_BY_DEFAULT,
                    "Stub decision"
            );
        }

        @Bean
        org.springframework.ai.chat.model.ChatModel chatModel() {
            return org.mockito.Mockito.mock(org.springframework.ai.chat.model.ChatModel.class);
        }
    }
}
