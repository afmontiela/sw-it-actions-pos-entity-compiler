package org.poscompiler.liverflow.query.rest;

import java.util.List;

import org.poscompiler.liverflow.query.core.port.in.QueryDomainSummariesUseCase;
import org.poscompiler.liverflow.query.rest.dto.DomainSummaryResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoint exposing the unified-commerce domain catalog and aggregated run counters:
 * {@code GET /api/pipeline/domains}.
 *
 * <p>Lives under {@code /api/pipeline/**} so it automatically inherits the CORS policy
 * configured by {@code PipelineCorsConfig} ({@code MONITOR_API_CORS_ORIGINS}).
 */
@RestController
@RequestMapping("/api/pipeline/domains")
public class PipelineDomainsController {

    private final QueryDomainSummariesUseCase useCase;

    public PipelineDomainsController(QueryDomainSummariesUseCase useCase) {
        this.useCase = useCase;
    }

    @GetMapping("")
    public List<DomainSummaryResponse> list() {
        return useCase.listDomainSummaries().stream()
                .map(DomainSummaryResponse::from)
                .toList();
    }
}
