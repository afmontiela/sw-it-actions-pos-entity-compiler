package org.poscompiler.liverflow.shared;

import java.util.List;

import org.poscompiler.liverflow.shared.core.model.DomainDefinition;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Registers {@link DomainCatalogProperties} and exposes the immutable list of
 * {@link DomainDefinition} beans for the query application layer without leaking Spring
 * {@code @ConfigurationProperties} into {@code core/} or {@code application/}.
 */
@Configuration
@EnableConfigurationProperties(DomainCatalogProperties.class)
public class DomainCatalogConfig {

    @Bean
    public List<DomainDefinition> domainDefinitions(DomainCatalogProperties properties) {
        return properties.toDefinitions();
    }
}
