package com.triagemate.triage.control.ai;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * Supplies an in-memory {@link MeterRegistry} for {@code @JdbcTest} slices that import
 * metrics-aware collaborators (e.g. {@code AiAuditService}). The slice does not auto-configure
 * Micrometer, so without this the imported bean cannot be constructed.
 */
@TestConfiguration
public class TestMeterRegistryConfig {

    @Bean
    MeterRegistry meterRegistry() {
        return new SimpleMeterRegistry();
    }
}
