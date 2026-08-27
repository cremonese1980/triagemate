package com.triagemate.triage.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.config.TopicBuilder;

/**
 * Declares the Kafka topics (and their dead-letter topics) as {@link NewTopic} beans so
 * {@code KafkaAdmin} creates them on startup. Active in the {@code dev} and {@code docker}
 * profiles — the environments that run against a broker with auto-topic-creation disabled. Tests
 * use their own broker setup and do not activate these profiles.
 */
@Configuration
@Profile({"dev", "docker"})
public class KafkaTopicsConfig {

    @Bean
    public NewTopic inputReceivedTopic(
            @Value("${triagemate.kafka.topics.input-received}") String name
    ) {
        return TopicBuilder
                .name(name)
                .partitions(3)
                .replicas(1)
                .build();
    }

    @Bean
    public NewTopic inputReceivedDltTopic(
            @Value("${triagemate.kafka.topics.input-received}") String name
    ) {
        return TopicBuilder
                .name(name + ".dlt")
                .partitions(3)
                .replicas(1)
                .build();
    }

    @Bean
    public NewTopic decisionMadeTopic(
            @Value("${triagemate.kafka.topics.decision-made}") String name
    ) {
        return TopicBuilder
                .name(name)
                .partitions(3)
                .replicas(1)
                .build();
    }

    @Bean
    public NewTopic decisionMadeDltTopic(
            @Value("${triagemate.kafka.topics.decision-made}") String name
    ) {
        return TopicBuilder
                .name(name + ".dlt")
                .partitions(3)
                .replicas(1)
                .build();
    }
}
