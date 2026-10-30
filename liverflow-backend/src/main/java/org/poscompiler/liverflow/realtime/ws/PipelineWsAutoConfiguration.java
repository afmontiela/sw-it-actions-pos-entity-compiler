package org.poscompiler.liverflow.realtime.ws;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Container {@code @Configuration} for the pipeline WebSocket layer. Deliberately kept
 * minimal: it just enables {@link PipelineWsProperties}. The actual WebSocket endpoint
 * registration lives in {@link PipelineWebSocketConfig}, which is {@code @ConditionalOnProperty}
 * on the same key — so flipping {@code monitor.ws.enabled=false} disables the endpoint
 * without disabling the properties binding (the no-op broadcaster still needs to read it).
 */
@Configuration
@EnableConfigurationProperties(PipelineWsProperties.class)
public class PipelineWsAutoConfiguration {
}
