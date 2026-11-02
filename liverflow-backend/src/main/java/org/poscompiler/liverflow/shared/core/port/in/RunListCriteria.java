package org.poscompiler.liverflow.shared.core.port.in;

import java.time.Instant;

import org.poscompiler.liverflow.shared.core.model.PipelineRunStatus;

/**
 * Query parameters for {@link QueryPipelineRunUseCase#list(RunListCriteria)} — the
 * paginated listing of pipeline runs exposed as {@code GET /api/pipeline/runs}.
 *
 * <p><strong>Nullable fields = "no filter"</strong> (Fase 6 design D1). A {@code null}
 * {@code status}, {@code entity}, {@code from}, or {@code to} means "do not filter by this
 * dimension" — the adapter composes the Mongo {@code Query} by appending only the
 * {@link org.springframework.data.mongodb.core.query.Criteria} clauses whose source value
 * is present. Rationale (D1): consistent with how fields like {@code md5Hash},
 * {@code completedAt}, {@code source.uploadEventId} already model optionality in the core
 * aggregates, avoids the verbosity of {@code Optional<T>} fields in a record, and sidesteps
 * the Jackson/record-deserializer gotchas around {@code Optional} payloads.
 *
 * <p>Compact constructor normalisation (defensive, mirrors what the REST controller
 * already does today, so a producer that forgets to clamp cannot smuggle garbage in):
 * <ul>
 *   <li>{@code entity}: blank or empty normalised to {@code null}.</li>
 *   <li>{@code page}: clamped to {@code Math.max(0, page)} (negative → 0).</li>
 *   <li>{@code pageSize}: clamped to {@code Math.max(1, pageSize)} (zero/negative → 1).
 *       Upper bound is a REST concern ({@code monitor.api.max-page-size}) and lives in
 *       the controller — see design D4.</li>
 * </ul>
 *
 * <p>The {@code status} dimension is typed as the core enum {@link PipelineRunStatus} (not
 * {@code String}), per design D2: upstream HTTP parsing (controller) is responsible for
 * translating {@code ?status=COMPLETED} → {@code PipelineRunStatus.COMPLETED} and emitting
 * byte-exact the {@code 400 "Invalid run status: '...'. Expected one of: ..."} message
 * that pre-Fase-6 tests pin. Once the enum crosses this boundary, the compiler guarantees
 * no further string-based bugs can slip through.
 *
 * <p>{@code from}/{@code to} filter the {@code lastEventAt} field (the sort key for the
 * listing); the adapter MUST apply them as {@code gte}/{@code lte} inclusive on that path.
 *
 * @param status   optional run status filter; {@code null} = no filter
 * @param entity   optional entity name filter (e.g. {@code "exrates"}); {@code null} or
 *                 blank = no filter
 * @param from     optional lower-bound filter on {@code lastEventAt} (inclusive);
 *                 {@code null} = no lower bound
 * @param to       optional upper-bound filter on {@code lastEventAt} (inclusive);
 *                 {@code null} = no upper bound
 * @param page     0-based page index (normalised to {@code >= 0})
 * @param pageSize requested page size (normalised to {@code >= 1}; upper clamp happens in
 *                 the REST controller)
 */
public record RunListCriteria(
        PipelineRunStatus status,
        String entity,
        Instant from,
        Instant to,
        int page,
        int pageSize) {

    public RunListCriteria {
        entity = (entity == null || entity.isBlank()) ? null : entity;
        page = Math.max(0, page);
        pageSize = Math.max(1, pageSize);
    }
}
