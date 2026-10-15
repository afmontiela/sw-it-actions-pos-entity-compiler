package org.poscompiler.monitor.rest;

import java.time.Instant;
import java.util.List;

import org.bson.types.ObjectId;
import org.poscompiler.monitor.persistence.PipelineEventRepository;
import org.poscompiler.monitor.persistence.model.PipelineEvent;
import org.poscompiler.monitor.persistence.model.PipelineStage;
import org.poscompiler.monitor.rest.dto.PageResponse;
import org.poscompiler.monitor.rest.dto.PipelineEventResponse;
import org.poscompiler.monitor.rest.mapper.PipelineEventMapper;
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
 * REST endpoint for raw pipeline events. One listing endpoint — intentionally no detail
 * endpoint by {@code ObjectId} because the UI is only expected to show events in context
 * of a run (filter by {@code correlationId}) or when hunting a specific message
 * (filter by {@code messageId} on a specific listener).
 *
 * <p><strong>At least one filter is mandatory</strong>: without a filter the collection
 * would be forced into a full scan over append-only history (potentially millions of
 * documents once the pipeline has been running for a while). The validation lives in the
 * controller and raises {@link IllegalArgumentException} → {@code 400} via
 * {@link GlobalExceptionHandler}; this is cheaper than relying on Mongo to time out.
 */
@RestController
@RequestMapping("/api/pipeline/events")
public class PipelineEventsController {

    private final PipelineEventRepository repository;
    private final MongoTemplate mongoTemplate;
    private final PipelineRestProperties properties;

    public PipelineEventsController(PipelineEventRepository repository,
                                    MongoTemplate mongoTemplate,
                                    PipelineRestProperties properties) {
        this.repository = repository;
        this.mongoTemplate = mongoTemplate;
        this.properties = properties;
    }

    /**
     * Fetch a single event by its Mongo {@code _id}. The {@code eventId} is validated as
     * an {@link ObjectId} hex string before the lookup so malformed input returns
     * {@code 400} (via {@link GlobalExceptionHandler}'s {@link IllegalArgumentException}
     * mapping) rather than a 500 from the driver. A well-formed but missing id maps to
     * {@code 404} via {@link PipelineNotFoundException#forEvent(String)}.
     *
     * <p>Deliberately mirrors the shape of {@code GET /api/pipeline/items/{fileName}} and
     * {@code GET /api/pipeline/runs/{correlationId}}: a single detail endpoint keyed by
     * the natural id of the collection, no envelope, no paging.
     */
    @GetMapping("/{eventId}")
    public PipelineEventResponse detail(@PathVariable String eventId) {
        if (!ObjectId.isValid(eventId)) {
            throw new IllegalArgumentException(
                    "Invalid eventId: '" + eventId + "'. Expected a 24-character hex string.");
        }
        return repository.findById(new ObjectId(eventId))
                .map(PipelineEventMapper::toResponse)
                .orElseThrow(() -> PipelineNotFoundException.forEvent(eventId));
    }

    @GetMapping("")
    public PageResponse<PipelineEventResponse> list(
            @RequestParam(required = false) String correlationId,
            @RequestParam(required = false) String listener,
            @RequestParam(required = false) String stage,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize) {

        boolean hasFilter = (correlationId != null && !correlationId.isBlank())
                || (listener != null && !listener.isBlank())
                || (stage != null && !stage.isBlank());
        if (!hasFilter) {
            throw new IllegalArgumentException(
                    "At least one filter is required: correlationId, listener, or stage");
        }

        int resolvedPage = resolvePage(page);
        int resolvedPageSize = properties.resolvePageSize(pageSize);

        Query query = new Query();
        if (correlationId != null && !correlationId.isBlank()) {
            query.addCriteria(Criteria.where("correlationId").is(correlationId));
        }
        if (listener != null && !listener.isBlank()) {
            query.addCriteria(Criteria.where("listener").is(listener));
        }
        if (stage != null && !stage.isBlank()) {
            query.addCriteria(Criteria.where("stage").is(parseStage(stage)));
        }
        if (from != null || to != null) {
            Criteria range = Criteria.where("publishTime");
            if (from != null) {
                range = range.gte(from);
            }
            if (to != null) {
                range = range.lte(to);
            }
            query.addCriteria(range);
        }

        long total = mongoTemplate.count(query, PipelineEvent.class);

        query.with(Sort.by(Sort.Direction.ASC, "publishTime"))
                .skip((long) resolvedPage * resolvedPageSize)
                .limit(resolvedPageSize);

        List<PipelineEventResponse> items = mongoTemplate.find(query, PipelineEvent.class).stream()
                .map(PipelineEventMapper::toResponse)
                .toList();

        return PageResponse.of(items, total, resolvedPage, resolvedPageSize);
    }

    private static int resolvePage(Integer page) {
        if (page == null || page < 0) {
            return 0;
        }
        return page;
    }

    private static PipelineStage parseStage(String raw) {
        try {
            return PipelineStage.valueOf(raw.toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid stage: '" + raw + "'. "
                    + "Expected one of: GCS_UPLOAD, ORCHESTRATOR, WORKER_MESSAGING_REQUEST, WORKER_MESSAGING_RESPONSE");
        }
    }
}
