package org.poscompiler.liverflow.query.core.port.in;

import java.util.List;

import org.poscompiler.liverflow.shared.core.model.DomainSummary;

/**
 * Inbound port (read side) for the domain dashboard (`GET /api/pipeline/domains`).
 * Returns all configured unified-commerce domains with their aggregated run counters.
 */
public interface QueryDomainSummariesUseCase {

    List<DomainSummary> listDomainSummaries();
}
