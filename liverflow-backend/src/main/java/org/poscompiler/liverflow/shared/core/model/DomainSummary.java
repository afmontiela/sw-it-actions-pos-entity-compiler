package org.poscompiler.liverflow.shared.core.model;

import java.util.List;

/**
 * Core summary of a unified-commerce domain combining its catalog metadata with its
 * aggregated run counters.
 */
public record DomainSummary(
        String id,
        String name,
        String description,
        List<String> entities,
        List<String> endpoints,
        DomainRunCounters counters) {

    public DomainSummary {
        entities = entities == null ? List.of() : List.copyOf(entities);
        endpoints = endpoints == null ? List.of() : List.copyOf(endpoints);
        counters = counters == null ? DomainRunCounters.ZERO : counters;
    }
}
