package org.poscompiler.monitor.rest;

import java.time.Instant;
import java.util.List;

import org.poscompiler.monitor.persistence.PipelineItemRepository;
import org.poscompiler.monitor.persistence.PipelineRunRepository;
import org.poscompiler.monitor.persistence.model.PipelineItem;
import org.poscompiler.monitor.persistence.model.PipelineRun;
import org.poscompiler.monitor.rest.dto.PageResponse;
import org.poscompiler.monitor.rest.dto.PipelineItemResponse;
import org.poscompiler.monitor.rest.dto.PipelineRunResponse;
import org.poscompiler.monitor.rest.mapper.PipelineItemMapper;
import org.poscompiler.monitor.rest.mapper.PipelineRunMapper;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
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
 * <p>Dynamic filter composition goes through {@link MongoTemplate} (not derived
 * {@code findByXxx} methods on the repository): combining 4 optional filters
 * ({@code status}, {@code entity}, {@code from}, {@code to}) via derived names would need
 * 16 method variants, so the controller builds the {@link Query} on the fly with
 * {@link Criteria}. The repository is still used for the typed {@code findById} lookup.
 */
@RestController
@RequestMapping("/api/pipeline/runs")
public class PipelineRunsController {

    private final PipelineRunRepository runRepository;
    private final PipelineItemRepository itemRepository;
    private final MongoTemplate mongoTemplate;
    private final PipelineRestProperties properties;

    public PipelineRunsController(PipelineRunRepository runRepository,
                                  PipelineItemRepository itemRepository,
                                  MongoTemplate mongoTemplate,
                                  PipelineRestProperties properties) {
        this.runRepository = runRepository;
        this.itemRepository = itemRepository;
        this.mongoTemplate = mongoTemplate;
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

        Query query = new Query();
        if (status != null && !status.isBlank()) {
            query.addCriteria(Criteria.where("status").is(parseRunStatus(status)));
        }
        if (entity != null && !entity.isBlank()) {
            query.addCriteria(Criteria.where("entity").is(entity));
        }
        if (from != null || to != null) {
            Criteria range = Criteria.where("lastEventAt");
            if (from != null) {
                range = range.gte(from);
            }
            if (to != null) {
                range = range.lte(to);
            }
            query.addCriteria(range);
        }

        long total = mongoTemplate.count(query, PipelineRun.class);

        query.with(Sort.by(Sort.Direction.DESC, "lastEventAt"))
                .skip((long) resolvedPage * resolvedPageSize)
                .limit(resolvedPageSize);

        List<PipelineRunResponse> items = mongoTemplate.find(query, PipelineRun.class).stream()
                .map(PipelineRunMapper::toResponse)
                .toList();

        return PageResponse.of(items, total, resolvedPage, resolvedPageSize);
    }

    @GetMapping("/{correlationId}")
    public PipelineRunResponse detail(@PathVariable String correlationId) {
        return runRepository.findById(correlationId)
                .map(PipelineRunMapper::toResponse)
                .orElseThrow(() -> PipelineNotFoundException.forRun(correlationId));
    }

    @GetMapping("/{correlationId}/items")
    public PageResponse<PipelineItemResponse> itemsOfRun(
            @PathVariable String correlationId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize) {

        if (runRepository.findById(correlationId).isEmpty()) {
            throw PipelineNotFoundException.forRun(correlationId);
        }

        int resolvedPage = resolvePage(page);
        int resolvedPageSize = properties.resolvePageSize(pageSize);

        Query query = new Query(Criteria.where("correlationId").is(correlationId));
        if (status != null && !status.isBlank()) {
            query.addCriteria(Criteria.where("status").is(parseItemStatus(status)));
        }

        long total = mongoTemplate.count(query, PipelineItem.class);

        query.with(Sort.by(Sort.Direction.ASC, "fileName"))
                .skip((long) resolvedPage * resolvedPageSize)
                .limit(resolvedPageSize);

        List<PipelineItemResponse> items = mongoTemplate.find(query, PipelineItem.class).stream()
                .map(PipelineItemMapper::toResponse)
                .toList();

        return PageResponse.of(items, total, resolvedPage, resolvedPageSize);
    }

    private static int resolvePage(Integer page) {
        if (page == null || page < 0) {
            return 0;
        }
        return page;
    }

    private static PipelineRun.Status parseRunStatus(String raw) {
        try {
            return PipelineRun.Status.valueOf(raw.toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid run status: '" + raw + "'. "
                    + "Expected one of: UPLOADED, DISPATCHED, IN_PROGRESS, COMPLETED, PARTIAL, STALLED");
        }
    }

    private static PipelineItem.Status parseItemStatus(String raw) {
        try {
            return PipelineItem.Status.valueOf(raw.toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid item status: '" + raw + "'. "
                    + "Expected one of: PARSED, PARSED_PENDING, ACCEPTED, REJECTED");
        }
    }
}
