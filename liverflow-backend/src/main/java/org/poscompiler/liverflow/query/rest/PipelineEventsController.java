package org.poscompiler.liverflow.query.rest;
import org.poscompiler.liverflow.shared.PipelineRestProperties;


import java.time.Instant;
import java.util.List;

import org.bson.types.ObjectId;
import org.poscompiler.liverflow.shared.core.model.PipelineStage;
import org.poscompiler.liverflow.shared.core.port.in.EventListCriteria;
import org.poscompiler.liverflow.shared.core.port.in.PageOf;
import org.poscompiler.liverflow.query.core.port.in.QueryPipelineEventUseCase;
import org.poscompiler.liverflow.query.rest.dto.PageResponse;
import org.poscompiler.liverflow.query.rest.dto.PipelineEventResponse;
import org.poscompiler.liverflow.query.rest.mapper.PipelineEventMapper;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoint for raw pipeline events. Fase 6 re-cables the controller onto
 * {@link QueryPipelineEventUseCase}; zero direct Mongo access.
 *
 * <p>One listing endpoint — intentionally no detail endpoint by {@code ObjectId} would
 * exist alone, but we DO expose {@code GET /events/{eventId}} because the UI deep-links
 * into raw payloads from {@code RunDetail} + {@code ItemDetail} views. The listing is
 * always filtered: without a filter the collection would be forced into a full scan over
 * append-only history. Validation lives TWICE — in the controller (byte-exact 400 message
 * pinned by {@code PipelineEventsControllerTest}) AND in {@link EventListCriteria}'s
 * compact constructor (defence in depth, see Fase 6 design D5).
 *
 * <p>The {@code eventId} path variable is validated as a 24-char hex string here (not in
 * the use case) because the error message format is a wire contract:
 * {@code "Invalid eventId: '...'. Expected a 24-character hex string."}. The use case can
 * assume a syntactically valid hex id by the time it is called.
 */
@RestController
@RequestMapping("/api/pipeline/events")
public class PipelineEventsController {

    private final QueryPipelineEventUseCase useCase;
    private final PipelineRestProperties properties;

    public PipelineEventsController(QueryPipelineEventUseCase useCase,
                                    PipelineRestProperties properties) {
        this.useCase = useCase;
        this.properties = properties;
    }

    /**
     * Fetch a single event by its hex id. The id is validated as a 24-character hex
     * string before the lookup so malformed input returns {@code 400} (via
     * {@link GlobalExceptionHandler}'s {@link IllegalArgumentException} mapping) rather
     * than a 500 from the driver. A well-formed but missing id maps to {@code 404} via
     * {@link PipelineNotFoundException#forEvent(String)}.
     */
    @GetMapping("/{eventId}")
    public PipelineEventResponse detail(@PathVariable String eventId) {
        if (!ObjectId.isValid(eventId)) {
            throw new IllegalArgumentException(
                    "Invalid eventId: '" + eventId + "'. Expected a 24-character hex string.");
        }
        return useCase.findById(eventId)
                .map(PipelineEventMapper::toResponse)
                .orElseThrow(() -> PipelineNotFoundException.forEvent(eventId));
    }

    /**
     * Republishes a DLQ event back to its originating principal topic and records audit
     * metadata ({@code republishedAt}, {@code republishedMessageId}, {@code republishCount}).
     */
    @PostMapping("/{eventId}/republish")
    public PipelineEventResponse republish(@PathVariable String eventId) {
        if (!ObjectId.isValid(eventId)) {
            throw new IllegalArgumentException(
                    "Invalid eventId: '" + eventId + "'. Expected a 24-character hex string.");
        }
        return useCase.republishDlqEvent(eventId)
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

        // Explicit "at least one filter" check with the byte-exact pinned message —
        // runs BEFORE the criteria constructor so the user sees this error instead of
        // the generic "EventListCriteria requires at least one of: ..." from the record.
        boolean hasFilter = (correlationId != null && !correlationId.isBlank())
                || (listener != null && !listener.isBlank())
                || (stage != null && !stage.isBlank());
        if (!hasFilter) {
            throw new IllegalArgumentException(
                    "At least one filter is required: correlationId, listener, or stage");
        }

        int resolvedPage = resolvePage(page);
        int resolvedPageSize = properties.resolvePageSize(pageSize);
        PipelineStage parsedStage = parseStage(stage);

        EventListCriteria criteria = new EventListCriteria(
                correlationId, listener, parsedStage, from, to, resolvedPage, resolvedPageSize);

        PageOf<org.poscompiler.liverflow.shared.core.model.PipelineEvent> result = useCase.list(criteria);

        List<PipelineEventResponse> items = result.items().stream()
                .map(PipelineEventMapper::toResponse)
                .toList();

        return PageResponse.of(items, result.totalCount(), result.page(), result.pageSize());
    }

    private static int resolvePage(Integer page) {
        if (page == null || page < 0) {
            return 0;
        }
        return page;
    }

    private static PipelineStage parseStage(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return PipelineStage.valueOf(raw.toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid stage: '" + raw + "'. "
                    + "Expected one of: GCS_UPLOAD, ORCHESTRATOR, WORKER_MESSAGING_REQUEST, WORKER_MESSAGING_RESPONSE, DLQ");
        }
    }
}
