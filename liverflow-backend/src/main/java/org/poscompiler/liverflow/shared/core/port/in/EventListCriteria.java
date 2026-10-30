package org.poscompiler.liverflow.shared.core.port.in;

import java.time.Instant;

import org.poscompiler.liverflow.shared.core.model.PipelineStage;

/**
 * Query parameters for {@link QueryPipelineEventUseCase#list(EventListCriteria)} — the
 * paginated listing of pipeline events exposed as {@code GET /api/pipeline/events}.
 *
 * <p>This endpoint is <strong>always filtered</strong>: at least one of {@code correlationId},
 * {@code listener}, or {@code stage} MUST be present. The compact constructor enforces this
 * invariant with {@link IllegalArgumentException} (Fase 6 design D5 — defence in depth: the
 * REST controller validates first with a byte-exact {@code 400 "At least one filter is
 * required: correlationId, listener, or stage"} message, this record protects the domain
 * from any future producer that bypasses the controller). The reason is a hard product
 * constraint: {@code pipelineEvents} is append-only and grows unboundedly; a scan without
 * at least one high-cardinality filter would degrade the collection.
 *
 * <p><strong>Nullable fields = "no filter"</strong> per design D1. {@code stage} is typed
 * as the core enum {@link PipelineStage} per design D2 — controller parses
 * {@code ?stage=WORKER_MESSAGING_RESPONSE} → the enum and emits byte-exact
 * {@code 400 "Invalid stage: ..."} on parse failure.
 *
 * <p>Compact constructor normalisation:
 * <ul>
 *   <li>{@code correlationId}: blank or empty normalised to {@code null}.</li>
 *   <li>{@code listener}: blank or empty normalised to {@code null}.</li>
 *   <li>{@code page}: clamped to {@code Math.max(0, page)}.</li>
 *   <li>{@code pageSize}: clamped to {@code Math.max(1, pageSize)} (upper clamp in REST).</li>
 *   <li><strong>After</strong> the normalisation above, if all three of {@code correlationId},
 *       {@code listener}, {@code stage} are {@code null} → {@link IllegalArgumentException}.</li>
 * </ul>
 *
 * <p>{@code from}/{@code to} filter the {@code publishTime} field (which is also the sort
 * key for this listing, ascending); the adapter MUST apply them as {@code gte}/{@code lte}
 * inclusive on that path.
 *
 * @param correlationId optional {@code correlationId} filter; {@code null} or blank = no filter
 * @param listener      optional listener-name filter (e.g. {@code "gcs-upload"},
 *                      {@code "worker-messaging-response"}); {@code null} or blank = no filter
 * @param stage         optional stage filter; {@code null} = no filter
 * @param from          optional lower-bound filter on {@code publishTime} (inclusive);
 *                      {@code null} = no lower bound
 * @param to            optional upper-bound filter on {@code publishTime} (inclusive);
 *                      {@code null} = no upper bound
 * @param page          0-based page index (normalised to {@code >= 0})
 * @param pageSize      requested page size (normalised to {@code >= 1}; upper clamp in REST)
 * @throws IllegalArgumentException if, after blank-normalisation, all three of
 *                                  {@code correlationId}, {@code listener}, {@code stage}
 *                                  are {@code null}
 */
public record EventListCriteria(
        String correlationId,
        String listener,
        PipelineStage stage,
        Instant from,
        Instant to,
        int page,
        int pageSize) {

    public EventListCriteria {
        correlationId = (correlationId == null || correlationId.isBlank()) ? null : correlationId;
        listener = (listener == null || listener.isBlank()) ? null : listener;
        page = Math.max(0, page);
        pageSize = Math.max(1, pageSize);
        if (correlationId == null && listener == null && stage == null) {
            throw new IllegalArgumentException(
                    "EventListCriteria requires at least one of: correlationId, listener, stage");
        }
    }
}
