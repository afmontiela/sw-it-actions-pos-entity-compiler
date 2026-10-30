package org.poscompiler.liverflow.shared.persistence;

import org.poscompiler.liverflow.ingestion.core.service.PipelineProjection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring wiring for the core {@link PipelineProjection}. The projection cannot carry
 * {@code @Component} / {@code @Service} itself — the Fase 1 architectural guard
 * {@code CoreNoFrameworkImportsTest} forbids any {@code org.springframework.*} import under
 * {@code org.poscompiler.liverflow.core.*}. Design D6 picks a dedicated {@code @Configuration}
 * in {@code persistence} as the wiring home, keeping the core clean while still having a
 * singleton bean available for the adapter's constructor injection.
 */
@Configuration
public class PipelineProjectionConfig {

    @Bean
    public PipelineProjection pipelineProjection() {
        return new PipelineProjection();
    }
}
