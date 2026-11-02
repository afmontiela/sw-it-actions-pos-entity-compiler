package org.poscompiler.liverflow.shared.core.model;

import java.util.List;

/**
 * Pure domain definition for a unified-commerce domain in the LiverFlow catalog
 * (configured under {@code monitor.domains.<id>}).
 */
public record DomainDefinition(
        String id,
        String name,
        String description,
        List<String> entities,
        List<String> endpoints,
        boolean defaultDomain) {

    public DomainDefinition {
        entities = entities == null ? List.of() : List.copyOf(entities);
        endpoints = endpoints == null ? List.of() : List.copyOf(endpoints);
    }
}
