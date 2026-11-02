package org.poscompiler.liverflow.shared.util;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Enables the timestamp normalization support. Registers {@link TimestampsProperties}
 * so {@code monitor.timestamps.zones.*} bindings become available at runtime, and keeps
 * {@link TimestampNormalizer} discoverable to component scanning.
 */
@Configuration
@EnableConfigurationProperties(TimestampsProperties.class)
public class TimestampsAutoConfiguration {
}
