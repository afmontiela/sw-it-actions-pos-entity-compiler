package org.poscompiler.liverflow.query.rest;
import org.poscompiler.liverflow.shared.PipelineRestProperties;


import java.time.Instant;
import java.util.List;

import org.poscompiler.liverflow.shared.core.model.PipelineItemStatus;
import org.poscompiler.liverflow.shared.core.model.PipelineRunStatus;
import org.poscompiler.liverflow.shared.core.port.in.ItemListCriteria;
import org.poscompiler.liverflow.shared.core.port.in.PageOf;
import org.poscompiler.liverflow.query.core.port.in.QueryPipelineRunUseCase;
import org.poscompiler.liverflow.shared.core.port.in.RunListCriteria;
import org.poscompiler.liverflow.shared.core.service.PipelineRunNotFoundException;
import org.poscompiler.liverflow.query.rest.dto.PageResponse;
import org.poscompiler.liverflow.query.rest.dto.PipelineItemResponse;
import org.poscompiler.liverflow.query.rest.dto.PipelineRunResponse;
import org.poscompiler.liverflow.query.rest.mapper.PipelineItemMapper;
import org.poscompiler.liverflow.query.rest.mapper.PipelineRunMapper;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for pipeline runs — one URI tree per level of the hierarchy:
 * <ul>
 *   <li>{@code GET /api/pipeline/runs} — paginated listing with optional filters</li>
 *   <li>{@code GET /api/pipeline/runs/{correlationId}} — detail of a single run</li>
 *   <li>{@code GET /api/pipeline/runs/{correlationId}/items} — the items that belong
 *       to that run (paginated, with optional {@code status} filter)</li>
 * </ul>
 *
 * <p>Fase 6 of the hexagonal refactor re-cables this controller onto the inbound port
 * {@link QueryPipelineRunUseCase}: zero {@link org.springframework.data.mongodb.core.MongoTemplate},
 * zero {@code Criteria}/{@code Query} composition, zero import of
 * {@code org.poscompiler.liverflow.shared.persistence.*}. The query DSL now lives in
 * {@code infra.mongo.MongoPipelineRunRepositoryAdapter.findRuns} and
 * {@code MongoPipelineItemRepositoryAdapter.findItemsByRun}; this controller is just an
 * HTTP ↔ use-case translator.
 *
 * <p>Byte-exact preservation of pre-Fase-6 contract:
 * <ul>
 *   <li>{@code pageSize} clamping lives here (design D4) via
 *       {@link PipelineRestProperties#resolvePageSize(Integer)}.</li>
 *   <li>Enum parsing (String → {@link PipelineRunStatus} / {@link PipelineItemStatus})
 *       lives here with the same error message formats pinned by
 *       {@code PipelineRunsControllerTest} (design D2).</li>
 *   <li>{@code PipelineRunNotFoundException} from the application service is translated to
 *       {@code 404} via {@code PipelineNotFoundException.forRun(cid)}.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/pipeline/runs")
public class PipelineRunsController {

    private final QueryPipelineRunUseCase useCase;
    private final PipelineRestProperties properties;

    public PipelineRunsController(QueryPipelineRunUseCase useCase,
                                  PipelineRestProperties properties) {
        this.useCase = useCase;
        this.properties = properties;
    }

    @GetMapping("")
    public PageResponse<PipelineRunResponse> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String entity,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize) {

        int resolvedPage = resolvePage(page);
        int resolvedPageSize = properties.resolvePageSize(pageSize);
        PipelineRunStatus parsedStatus = parseRunStatus(status);

        RunListCriteria criteria = new RunListCriteria(
                parsedStatus, entity, from, to, resolvedPage, resolvedPageSize);

        PageOf<org.poscompiler.liverflow.shared.core.model.PipelineRun> result = useCase.list(criteria);

        List<PipelineRunResponse> items = result.items().stream()
                .map(PipelineRunMapper::toResponse)
                .toList();

        return PageResponse.of(items, result.totalCount(), result.page(), result.pageSize());
    }

    @GetMapping("/{correlationId}")
    public PipelineRunResponse detail(@PathVariable String correlationId) {
        return useCase.findById(correlationId)
                .map(PipelineRunMapper::toResponse)
                .orElseThrow(() -> PipelineNotFoundException.forRun(correlationId));
    }

    @GetMapping("/{correlationId}/items")
    public PageResponse<PipelineItemResponse> itemsOfRun(
            @PathVariable String correlationId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize) {

        int resolvedPage = resolvePage(page);
        int resolvedPageSize = properties.resolvePageSize(pageSize);
        PipelineItemStatus parsedStatus = parseItemStatus(status);

        ItemListCriteria criteria = new ItemListCriteria(parsedStatus, resolvedPage, resolvedPageSize);

        PageOf<org.poscompiler.liverflow.shared.core.model.PipelineItem> result;
        try {
            result = useCase.listItemsOfRun(correlationId, criteria);
        } catch (PipelineRunNotFoundException ex) {
            throw PipelineNotFoundException.forRun(ex.correlationId());
        }

        List<PipelineItemResponse> items = result.items().stream()
                .map(PipelineItemMapper::toResponse)
                .toList();

        return PageResponse.of(items, result.totalCount(), result.page(), result.pageSize());
    }

    private static int resolvePage(Integer page) {
        if (page == null || page < 0) {
            return 0;
        }
        return page;
    }

    private static PipelineRunStatus parseRunStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return PipelineRunStatus.valueOf(raw.toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid run status: '" + raw + "'. "
                    + "Expected one of: UPLOADED, DISPATCHED, IN_PROGRESS, COMPLETED, PARTIAL, STALLED");
        }
    }

    private static PipelineItemStatus parseItemStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return PipelineItemStatus.valueOf(raw.toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid item status: '" + raw + "'. "
                    + "Expected one of: PARSED, PARSED_PENDING, ACCEPTED, REJECTED");
        }
    }
}
