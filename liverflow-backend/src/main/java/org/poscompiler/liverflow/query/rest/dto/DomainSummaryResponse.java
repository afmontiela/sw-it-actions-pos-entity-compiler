package org.poscompiler.liverflow.query.rest.dto;

import java.util.List;

import org.poscompiler.liverflow.shared.core.model.DomainRunCounters;
import org.poscompiler.liverflow.shared.core.model.DomainSummary;

/**
 * REST projection of a unified-commerce domain summary returned by
 * {@code GET /api/pipeline/domains}.
 */
public record DomainSummaryResponse(
        String id,
        String name,
        String description,
        List<String> entities,
        List<String> endpoints,
        Counters counters) {

    public record Counters(
            long inProgress,
            long completed,
            long failed,
            long total) {
    }

    public static DomainSummaryResponse from(DomainSummary summary) {
        DomainRunCounters c = summary.counters() == null ? DomainRunCounters.ZERO : summary.counters();
        return new DomainSummaryResponse(
                summary.id(),
                summary.name(),
                summary.description(),
                summary.entities(),
                summary.endpoints(),
                new Counters(c.inProgress(), c.completed(), c.failed(), c.total()));
    }
}
