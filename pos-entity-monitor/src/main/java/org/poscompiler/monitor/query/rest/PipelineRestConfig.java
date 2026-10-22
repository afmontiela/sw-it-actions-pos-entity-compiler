package org.poscompiler.monitor.query.rest;
import org.poscompiler.monitor.shared.PipelineRestProperties;


import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Container {@code @Configuration} for the pipeline REST layer. Deliberately kept
 * minimal: it just enables {@link PipelineRestProperties}. The controllers,
 * {@link GlobalExceptionHandler} and {@link PipelineCorsConfig} are picked up by Spring's
 * component scan directly from the {@code rest/*} package.
 */
@Configuration
@EnableConfigurationProperties(PipelineRestProperties.class)
public class PipelineRestConfig {
}
