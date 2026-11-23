package org.poscompiler.liverflow.shared.core.port.out;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.poscompiler.liverflow.shared.core.model.EntityStatusCount;
import org.poscompiler.liverflow.shared.core.model.PipelineRun;
import org.poscompiler.liverflow.shared.core.model.PipelineRunCounter;
import org.poscompiler.liverflow.shared.core.model.PipelineRunStatus;
import org.poscompiler.liverflow.shared.core.port.in.PageOf;
import org.poscompiler.liverflow.shared.core.port.in.RunListCriteria;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult;

/**
 * Outbound port — persistence of {@link PipelineRun} aggregates. Fase 3 reemplaza el stub
 * {@code upsert(PipelineRun)} de Fase 1 por operaciones fine-grained que mapean 1:1 a las
 * variants de {@link PipelineProjectionResult} usadas por las ramas del service.
 *
 * <p>Cada método encapsula una operación Mongo atómica única (sin la secuencia
 * {@code read → modify in memory → save}, que sería un race condition contra los 4
 * handlers paralelos). Esto permite preservar invariantes clave: dedup por {@code $setOnInsert},
 * incremento atómico con {@code $inc}, promoción condicional de status con guard por
 * valor previo, y la distinción create-vs-update observable para que el service emita
 * {@code runCreated} o {@code runUpdated} sin re-leer el documento.
 */
public interface PipelineRunRepositoryPort {

    /**
     * Look up a run by its {@code correlationId} (Mongo {@code _id}; propagated by the
     * orchestrator). Empty {@link Optional} when not found.
     */
    Optional<PipelineRun> findById(String correlationId);

    /**
     * Atomic backfill of {@code source.uploadEventId} on a pre-existing run whose
     * {@code source.gcsMessageId} matches and whose {@code source.uploadEventId} is still
     * {@code null}. Resolves the reordering branch where the orchestrator event arrived
     * before its matching GCS upload.
     *
     * <p>The guard {@code source.uploadEventId == null} is applied inside the atomic
     * {@code findAndModify} so a re-delivery of the same upload cannot overwrite an
     * already-backfilled pointer.
     *
     * @param gcsMessageId  the Pub/Sub messageId of the GCS upload event (natural key for
     *                      the join)
     * @param uploadEventId hex string of the {@code pipelineEvents._id} of that upload
     * @return the {@code correlationId} of the matched run, or {@link Optional#empty()}
     *         if no run matched (either none exists yet, or all candidates already have
     *         the pointer set)
     */
    Optional<String> backfillUploadEventId(String gcsMessageId, String uploadEventId);

    /**
     * Fallback atomic backfill of {@code source.uploadEventId} and {@code source.gcsMessageId}
     * by {@code (source.bucket, source.objectId)} when the orchestrator event did not carry
     * {@code x-gcs-message-id} in its Pub/Sub attributes and arrived before the GCS upload.
     */
    default Optional<String> backfillUploadByBucketAndObjectId(
            String bucket, String objectId, String gcsMessageId, String uploadEventId) {
        return Optional.empty();
    }

    /**
     * Upsert a run from an {@code ORCHESTRATOR_CONTROL} projection result: seeds identity
     * and counters, sets polymorphic {@code source} and {@code control}, sets
     * {@code counters.expectedItems} directly when {@code expectedItemsSet} is non-null
     * (preventing double-counting with {@link #upsertFromOrchestrator}), and sets status
     * (including {@code CONTROL_MISMATCH} when aborted).
     *
     * @return {@code true} if the upsert inserted a brand-new document; {@code false} if
     *         it updated an existing one.
     */
    default boolean upsertFromOrchestratorControl(PipelineProjectionResult.OrchestratorControlResult result) {
        return false;
    }

    /**
     * Upsert a run from an orchestrator projection result: seeds the identity + counters,
     * sets the mutable fields ({@code entity}, {@code source}, {@code status},
     * {@code uploadedAt}, {@code dispatchedAt}, {@code lastEventAt}), appends the chunk,
     * and increments {@code counters.expectedItems} by the delta carried in the result.
     *
     * <p>The adapter is responsible for the {@code $setOnInsert}/{@code $set}/{@code $inc}/
     * {@code $addToSet} separation (Mongo error 40 — the same path cannot appear in both
     * {@code $setOnInsert} and {@code $inc}).
     *
     * @return {@code true} if the upsert INSERTED a brand-new document (service emits
     *         {@code runCreated}); {@code false} if it UPDATED an existing one (service
     *         emits {@code runUpdated}). Preserves the pre-Fase-3 distinction without
     *         exposing {@code UpdateResult} to the core.
     */
    boolean upsertFromOrchestrator(PipelineProjectionResult.OrchestratorResult result);

    /**
     * Upsert/update {@code parserTelemetry} on the run for {@code result.correlationId()}.
     */
    default void updateFromParserTelemetry(PipelineProjectionResult.ParserTelemetryResult result) {
    }

    /**
     * Upsert/update {@code workerPersistence} on the run for {@code result.correlationId()}.
     */
    default void updateFromWorkerPersistence(PipelineProjectionResult.WorkerPersistenceResult result) {
    }

    /**
     * Atomic increment of a single counter. If the run does not exist yet, the upsert
     * seeds {@code _id} and the OTHER counters to {@code 0} via {@code $setOnInsert}
     * (never the target counter — that would conflict with the {@code $inc}, Mongo error
     * 40). Sets {@code lastEventAt} if non-null.
     *
     * <p>Side effect: when {@code counter} is {@link PipelineRunCounter#PARSED} or
     * {@link PipelineRunCounter#RESPONDED}, the adapter also performs a conditional
     * {@code updateFirst} that promotes {@code status} from {@code DISPATCHED} to
     * {@code IN_PROGRESS}. This mirrors the pre-Fase-3 behaviour embedded in
     * {@code PipelineRunService.incrementRunCounter}.
     *
     * @param correlationId run identity
     * @param counter       which counter path to increment
     * @param delta         signed increment (typically {@code 1})
     * @param lastEventAt   optional refresh of {@code lastEventAt}; {@code null} leaves
     *                      it untouched
     */
    void incrementCounter(String correlationId, PipelineRunCounter counter, int delta,
                          Instant lastEventAt);

    /**
     * Atomic increment of a single counter with optional {@code entity} seeded via
     * {@code $setOnInsert} when the run document does not exist yet (e.g. a DLQ event
     * arriving before or instead of an orchestrator event).
     */
    default void incrementCounter(String correlationId, PipelineRunCounter counter, int delta,
                                  Instant lastEventAt, String entityOnInsert) {
        incrementCounter(correlationId, counter, delta, lastEventAt);
    }

    /**
     * Set {@code status} and {@code completedAt} atomically. Used by the reconciliation
     * at the end of the messaging-response branch when the projection decides the run has
     * reached {@code COMPLETED} or {@code PARTIAL}.
     *
     * @param correlationId run identity
     * @param status        the new status
     * @param completedAt   timestamp to persist in {@code completedAt}; typically the
     *                      {@code updatedAt} of the triggering response event
     */
    void updateStatus(String correlationId, PipelineRunStatus status, Instant completedAt);

    /**
     * Paginated listing of runs for the read side (Fase 6 — route of
     * {@code GET /api/pipeline/runs}). Sort order is {@code lastEventAt DESC} (newest
     * activity first). Filters are applied only when the matching {@link RunListCriteria}
     * field is non-null — see the criteria javadoc for per-field semantics.
     *
     * <p>The adapter is responsible for counting + fetching the page atomically-ish
     * (same session is not required; the two calls can race against ingest without
     * harm — the UI reconciles via WebSocket invalidation anyway). The returned
     * {@link PageOf#totalCount()} is the global count matching the filters (not just
     * {@code items.size()}), computed <em>before</em> paging is applied.
     *
     * @param criteria filter + pagination; never {@code null}
     * @return a non-null {@link PageOf} of {@link PipelineRun} core records (translated
     *         from the {@code @Document} via the Fase 3 mapper)
     */
    PageOf<PipelineRun> findRuns(RunListCriteria criteria);

    /**
     * Aggregated count of runs grouped by {@code (entity, status)} over the
     * {@code pipelineRuns} collection. Used by the domain dashboard read side to compute
     * per-domain run counters ({@code inProgress}, {@code completed}, {@code failed})
     * without maintaining stateful in-memory counters.
     *
     * @return non-null list of {@link EntityStatusCount} buckets (empty when no runs exist)
     */
    List<EntityStatusCount> countRunsByEntityAndStatus();
}
