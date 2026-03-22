package com.triagemate.triage.control.ai;

import com.triagemate.triage.control.ai.adapter.AiResponseParser;
import com.triagemate.triage.control.ai.adapter.PromptSanitizer;
import com.triagemate.triage.control.ai.adapter.PromptTemplateService;
import com.triagemate.triage.control.ai.adapter.SpringAiDecisionAdvisor;
import com.triagemate.triage.control.ai.audit.AiAuditService;
import com.triagemate.triage.control.ai.metrics.AiCostTracker;
import com.triagemate.triage.control.ai.metrics.AiMetrics;
import com.triagemate.triage.control.ai.resilience.AiAdvisoryExecutor;

import com.triagemate.triage.control.decision.DecisionService;
import com.triagemate.triage.control.policy.PolicyFamilyProvider;
import com.triagemate.triage.control.rag.DecisionMemoryService;
import com.triagemate.triage.control.rag.RagProperties;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import java.util.concurrent.Executor;

@Configuration
@ConditionalOnProperty(name = "triagemate.ai.enabled", havingValue = "true")
public class AiAdvisoryConfig {

    @Bean
    public ChatClient aiChatClient(ChatModel chatModel) {
        return ChatClient.create(chatModel);
    }

    @Bean
    public AiDecisionAdvisor aiDecisionAdvisor(
            ChatClient aiChatClient,
            PromptTemplateService promptTemplateService,
            AiResponseParser responseParser,
            PromptSanitizer promptSanitizer,
            AiAdvisoryProperties properties,
            ObjectProvider<DecisionMemoryService> memoryServiceProvider,
            ObjectProvider<PolicyFamilyProvider> policyFamilyProvider,
            ObjectProvider<RagProperties> ragPropertiesProvider,
            ObjectProvider<HistoricalContextFormatter> contextFormatterProvider
    ) {
        return new SpringAiDecisionAdvisor(
                aiChatClient, promptTemplateService, responseParser,
                promptSanitizer, properties,
                memoryServiceProvider.getIfAvailable(),
                policyFamilyProvider.getIfAvailable(),
                ragPropertiesProvider.getIfAvailable(),
                contextFormatterProvider.getIfAvailable()
        );
    }

    @Bean
    public AiAdvisoryExecutor aiAdvisoryExecutor(
            AiDecisionAdvisor advisor,
            AiMetrics metrics,
            CircuitBreaker aiCircuitBreaker,
            Retry aiRetry,
            @Qualifier("aiExecutor") Executor executor
    ) {
        return new AiAdvisoryExecutor(advisor, metrics, aiCircuitBreaker, aiRetry, executor);
    }

    @Bean
    @Primary
    public DecisionService aiAdvisedDecisionService(
            @Qualifier("deterministicDecisionService") DecisionService decisionService,
            AiAdvisoryExecutor advisoryExecutor,
            AiAdviceValidator adviceValidator,
            AiAuditService auditService,
            AiCostTracker costTracker,
            AiMetrics metrics,
            CircuitBreaker aiCircuitBreaker,
            AiAdvisoryProperties properties
    ) {
        metrics.registerCircuitBreakerStateGauge(aiCircuitBreaker, properties.provider());

        return new AiAdvisedDecisionService(
                decisionService, advisoryExecutor, adviceValidator,
                auditService, costTracker, metrics, properties
        );
    }
}
