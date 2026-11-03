package org.poscompiler.liverflow.query.rest;

import java.time.Instant;
import java.util.List;

import org.poscompiler.liverflow.query.core.port.in.QueryPipelineItemUseCase;
import org.poscompiler.liverflow.query.core.port.in.QueryPipelineRunUseCase;
import org.poscompiler.liverflow.query.rest.dto.PageResponse;
import org.poscompiler.liverflow.query.rest.dto.PipelineItemResponse;
import org.poscompiler.liverflow.query.rest.dto.PipelineRunResponse;
import org.poscompiler.liverflow.query.rest.dto.PriceBatchXmlResponse;
import org.poscompiler.liverflow.query.rest.dto.PriceSkuDetailResponse;
import org.poscompiler.liverflow.query.rest.mapper.PipelineItemMapper;
import org.poscompiler.liverflow.query.rest.mapper.PipelineRunMapper;
import org.poscompiler.liverflow.shared.PipelineRestProperties;
import org.poscompiler.liverflow.shared.core.model.PipelineItemStatus;
import org.poscompiler.liverflow.shared.core.model.PipelineRunStatus;
import org.poscompiler.liverflow.shared.core.port.in.ItemListCriteria;
import org.poscompiler.liverflow.shared.core.port.in.PageOf;
import org.poscompiler.liverflow.shared.core.port.in.RunListCriteria;
import org.poscompiler.liverflow.shared.core.service.PipelineRunNotFoundException;
import org.springframework.beans.factory.annotation.Autowired;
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
 *   <li>{@code GET /api/pipeline/runs/{correlationId}/items/{fileName:.+}} — detail of a
 *       single item within that run</li>
 *   <li>{@code GET /api/pipeline/runs/{correlationId}/items/{fileName:.+}/xml} — on-demand
 *       XML payload of a price batch from {@code priceBatches}</li>
 *   <li>{@code GET /api/pipeline/runs/{correlationId}/items/{fileName:.+}/skus} — on-demand
 *       individual SKU prices ({@code epl}/{@code eplf}) from {@code prices}</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/pipeline/runs")
public class PipelineRunsController {

    private final QueryPipelineRunUseCase useCase;
    private final QueryPipelineItemUseCase itemUseCase;
    private final PipelineRestProperties properties;

    @Autowired
    public PipelineRunsController(
            QueryPipelineRunUseCase useCase,
            QueryPipelineItemUseCase itemUseCase,
            PipelineRestProperties properties) {
        this.useCase = useCase;
        this.itemUseCase = itemUseCase;
        this.properties = properties;
    }

    public PipelineRunsController(
            QueryPipelineRunUseCase useCase,
            PipelineRestProperties properties) {
        this(useCase, null, properties);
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

    @GetMapping("/{correlationId}/items/{fileName:.+}")
    public PipelineItemResponse itemDetailOfRun(
            @PathVariable String correlationId,
            @PathVariable String fileName) {
        return itemUseCase.findByCorrelationIdAndFileName(correlationId, fileName)
                .map(PipelineItemMapper::toResponse)
                .orElseThrow(() -> PipelineNotFoundException.forItem(fileName));
    }

    @GetMapping("/{correlationId}/items/{fileName:.+}/xml")
    public PriceBatchXmlResponse itemBatchXml(
            @PathVariable String correlationId,
            @PathVariable String fileName) {
        return itemUseCase.findBatchDetail(correlationId, fileName)
                .map(PipelineItemMapper::toBatchXmlResponse)
                .orElseThrow(() -> PipelineNotFoundException.forItem(fileName));
    }

    @GetMapping("/{correlationId}/items/{fileName:.+}/skus")
    public List<PriceSkuDetailResponse> itemBatchSkus(
            @PathVariable String correlationId,
            @PathVariable String fileName) {
        return itemUseCase.findBatchSkus(correlationId, fileName).stream()
                .map(PipelineItemMapper::toSkuDetailResponse)
                .toList();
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
