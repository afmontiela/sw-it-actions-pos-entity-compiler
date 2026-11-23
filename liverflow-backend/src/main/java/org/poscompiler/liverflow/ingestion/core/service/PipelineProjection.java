package org.poscompiler.liverflow.ingestion.core.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionContext.OrchestratorControlInput;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionContext.ParserTelemetryInput;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionContext.WorkerPersistenceInput;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.DlqResult;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.GcsUploadResult;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.MessagingResponseResult;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.MessagingResponseResult.IfResponseAdded;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.NoOpResult;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.OrchestratorControlResult;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.OrchestratorResult;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.ParserOutputResult;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.ParserTelemetryResult;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.WorkerPersistenceResult;
import org.poscompiler.liverflow.shared.core.model.ParsedXmlData;
import org.poscompiler.liverflow.shared.core.model.PipelineEvent;
import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PipelineItemStatus;
import org.poscompiler.liverflow.shared.core.model.PipelineRun;
import org.poscompiler.liverflow.shared.core.model.PipelineRunStatus;
import org.poscompiler.liverflow.shared.core.model.ResponseAck;
import org.poscompiler.liverflow.shared.core.model.UploadInfo;

/**
 * Pure domain projection: given a {@link PipelineEvent} and the {@link
 * PipelineProjectionContext} pre-loaded by the adapter, decides what the aggregate update
 * should be. Zero side effects, zero I/O, zero framework dependencies — the Fase 1 test
 * guard {@code CoreNoFrameworkImportsTest} enforces this architecturally.
 *
 * <p>Entry points:
 * <ul>
 *   <li>{@link #project(PipelineEvent, PipelineProjectionContext)} — main dispatch over
 *       {@link org.poscompiler.liverflow.shared.core.model.PipelineStage}, returning one of the
 *       sealed {@link PipelineProjectionResult} variants.</li>
 *   <li>{@link #nextItemStatusAfterResponse(PipelineItem, int)} — helper for the response
 *       branch, called by the adapter AFTER the push + readback so the status depends on
 *       the post-push state of the item.</li>
 *   <li>{@link #reconcileRunStatus(PipelineRun)} — helper called by the adapter AFTER the
 *       counter increments; the adapter applies the returned status only if present.</li>
 * </ul>
 *
 * <p>Stateless and thread-safe: all methods are deterministic functions of their inputs.
 * The Spring bean is wired in {@code persistence.PipelineProjectionConfig} (design D6)
 * because the class itself cannot carry {@code @Component} / {@code @Service} under the
 * core guard.
 */
public final class PipelineProjection {

    /** Maximum number of format error samples accumulated per run in {@code parserTelemetry.errorsSample}. */
    public static final int MAX_ERRORS_SAMPLE = 50;

    /** Shared attribute keys for GCS / orchestrator source metadata. */
    private static final String ATTR_GCS_MESSAGE_ID = "x-gcs-message-id";
    private static final String ATTR_SOURCE_BUCKET = "x-source-bucket";
    private static final String ATTR_SOURCE_OBJECT_ID = "x-source-object-id";
    private static final String ATTR_SOURCE_GENERATION = "x-source-generation";

    public PipelineProjection() {
        // No-op; stateless class.
    }

    /**
     * Dispatch on {@link PipelineEvent#stage()} and return the aggregate-level intent for
     * the adapter to execute. Pre-loaded Mongo readbacks and parsed payloads arrive via
     * {@code context}; the projection itself never contacts Mongo nor parses raw bytes.
     *
     * @throws IllegalStateException when the enum gains a new constant that is not
     *                               covered here — same contract as the adapter's own
     *                               switch pre-refactor.
     */
    public PipelineProjectionResult project(PipelineEvent event, PipelineProjectionContext context) {
        return switch (event.stage()) {
            case GCS_UPLOAD -> projectGcsUpload(event);
            case ORCHESTRATOR_CONTROL -> projectOrchestratorControl(event, context);
            case ORCHESTRATOR -> projectOrchestrator(event, context);
            case PARSER_TELEMETRY -> projectParserTelemetry(event, context);
            case WORKER_PERSISTENCE -> projectWorkerPersistence(event, context);
            case WORKER_MESSAGING_REQUEST -> projectParserOutput(event, context);
            case WORKER_MESSAGING_RESPONSE -> projectMessagingResponse(event, context);
            case DLQ -> projectDlq(event);
        };
    }

    // -- GCS upload ---------------------------------------------------------------------

    private PipelineProjectionResult projectGcsUpload(PipelineEvent event) {
        if (event.id() == null) {
            throw new IllegalArgumentException(
                    "GCS_UPLOAD event must have a non-null id (adapter must persist before projection). messageId="
                            + event.messageId());
        }
        return new GcsUploadResult(event.messageId(), event.id());
    }

    // -- Orchestrator Control -----------------------------------------------------------

    private PipelineProjectionResult projectOrchestratorControl(PipelineEvent event,
                                                                PipelineProjectionContext context) {
        String correlationId = event.correlationId();
        if (correlationId == null || correlationId.isBlank()) {
            return new NoOpResult("orchestrator-control event without correlationId");
        }
        OrchestratorControlInput input = context.orchestratorControl().orElse(null);
        if (input == null) {
            return new NoOpResult("orchestrator-control event without parsed payload");
        }

        var attrs = event.attributes() == null ? java.util.Map.<String, String>of() : event.attributes();
        String gcsMessageId = attrs.get(ATTR_GCS_MESSAGE_ID);
        String bucket = input.sourceBucket() != null ? input.sourceBucket() : attrs.get(ATTR_SOURCE_BUCKET);
        String objectId = input.sourceObjectId() != null ? input.sourceObjectId() : attrs.get(ATTR_SOURCE_OBJECT_ID);
        String generation = attrs.get(ATTR_SOURCE_GENERATION);

        String gsCandidate = input.filePath() != null ? input.filePath() : input.sourceUri();
        if ((bucket == null || objectId == null) && gsCandidate != null) {
            String[] parsedGs = parseGsFilePath(gsCandidate);
            if (parsedGs != null) {
                if (bucket == null) {
                    bucket = parsedGs[0];
                }
                if (objectId == null) {
                    objectId = parsedGs[1];
                }
            }
        }

        Optional<UploadInfo> uploadInfo = context.uploadInfo();
        if (gcsMessageId == null) {
            gcsMessageId = uploadInfo.map(UploadInfo::gcsMessageId).orElse(null);
        }
        if (generation == null) {
            generation = uploadInfo.map(UploadInfo::generation).orElse(null);
        }

        PipelineRun currentRun = context.currentRun().orElse(null);
        PipelineRun.Source existingSource = currentRun != null ? currentRun.source() : null;
        if (bucket == null && existingSource != null) {
            bucket = existingSource.bucket();
        }
        if (objectId == null && existingSource != null) {
            objectId = existingSource.objectId();
        }
        if (generation == null && existingSource != null) {
            generation = existingSource.generation();
        }
        if (gcsMessageId == null && existingSource != null) {
            gcsMessageId = existingSource.gcsMessageId();
        }

        String sourceType = input.sourceType();
        if (sourceType == null || sourceType.isBlank()) {
            sourceType = input.bigQuery() != null ? "BIGQUERY_VIEW" : "SAP_GCS_FILE";
        }
        String sourceUri = input.sourceUri();
        if ((sourceUri == null || sourceUri.isBlank()) && input.filePath() != null) {
            sourceUri = input.filePath();
        }
        if ((sourceUri == null || sourceUri.isBlank()) && bucket != null && objectId != null) {
            sourceUri = "gs://" + bucket + "/" + objectId;
        }

        Long size = uploadInfo.map(UploadInfo::size)
                .orElse(existingSource != null ? existingSource.size() : null);
        String md5Hash = uploadInfo.map(UploadInfo::md5Hash)
                .orElse(existingSource != null ? existingSource.md5Hash() : null);
        String uploadEventId = uploadInfo.map(UploadInfo::eventId)
                .orElse(existingSource != null ? existingSource.uploadEventId() : null);
        String orchestratorEventId = existingSource != null && existingSource.orchestratorEventId() != null
                ? existingSource.orchestratorEventId()
                : event.id();

        PipelineRun.Source source = new PipelineRun.Source(
                sourceType,
                sourceUri,
                bucket,
                objectId,
                generation,
                gcsMessageId,
                size,
                md5Hash,
                input.bigQuery(),
                uploadEventId,
                orchestratorEventId);

        String entity = input.entity();
        if (entity == null || entity.isBlank()) {
            entity = event.moduleName();
        }
        if (entity == null || entity.isBlank()) {
            entity = inferEntityFromObjectId(objectId);
        }
        if ((entity == null || entity.isBlank()) && currentRun != null) {
            entity = currentRun.entity();
        }

        PipelineRun.Control rawControl = input.control();
        Integer totalChunkCount = input.totalChunkCount();
        if (totalChunkCount == null && rawControl != null) {
            totalChunkCount = rawControl.totalChunkCount();
        }
        PipelineRun.Control control = rawControl == null
                ? null
                : new PipelineRun.Control(
                        rawControl.headerRaw(),
                        rawControl.expectedRecords(),
                        rawControl.physicalRecords(),
                        rawControl.matches(),
                        rawControl.discrepancy(),
                        rawControl.status(),
                        totalChunkCount,
                        event.id());

        Integer expectedItemsSet = control != null ? control.physicalRecords() : null;
        boolean aborted = control != null
                && control.status() != null
                && (control.status().startsWith("ABORTED") || Boolean.FALSE.equals(control.matches()));

        PipelineRunStatus nextStatus;
        if (aborted) {
            nextStatus = PipelineRunStatus.CONTROL_MISMATCH;
        } else if (currentRun != null
                && currentRun.status() != null
                && currentRun.status() != PipelineRunStatus.DISPATCHED) {
            nextStatus = currentRun.status();
        } else {
            nextStatus = PipelineRunStatus.DISPATCHED;
        }

        java.time.Instant uploadedAt = uploadInfo.map(UploadInfo::publishTime)
                .orElse(currentRun != null && currentRun.uploadedAt() != null
                        ? currentRun.uploadedAt()
                        : event.publishTime());

        return new OrchestratorControlResult(
                correlationId,
                entity,
                source,
                control,
                uploadedAt,
                event.publishTime(),
                event.publishTime(),
                expectedItemsSet,
                nextStatus);
    }

    // -- Orchestrator -------------------------------------------------------------------

    private PipelineProjectionResult projectOrchestrator(PipelineEvent event,
                                                         PipelineProjectionContext context) {
        String correlationId = event.correlationId();
        if (correlationId == null) {
            return new NoOpResult("orchestrator event without correlationId");
        }
        var attrs = event.attributes() == null ? java.util.Map.<String, String>of() : event.attributes();
        String gcsMessageId = attrs.get(ATTR_GCS_MESSAGE_ID);
        String bucket = attrs.get(ATTR_SOURCE_BUCKET);
        String objectId = attrs.get(ATTR_SOURCE_OBJECT_ID);
        String generation = attrs.get(ATTR_SOURCE_GENERATION);

        PipelineRun.Chunk chunk = context.orchestratorChunk().orElse(null);
        if ((bucket == null || objectId == null) && chunk != null && chunk.filePath() != null) {
            String[] parsedGs = parseGsFilePath(chunk.filePath());
            if (parsedGs != null) {
                if (bucket == null) {
                    bucket = parsedGs[0];
                }
                if (objectId == null) {
                    objectId = parsedGs[1];
                }
            }
        }

        Optional<UploadInfo> uploadInfo = context.uploadInfo();
        if (gcsMessageId == null) {
            gcsMessageId = uploadInfo.map(UploadInfo::gcsMessageId).orElse(null);
        }
        if (generation == null) {
            generation = uploadInfo.map(UploadInfo::generation).orElse(null);
        }

        String entity = inferEntityFromObjectId(objectId);
        if (entity == null) {
            entity = inferEntityFromListener(event.listener());
        }

        Long size = uploadInfo.map(UploadInfo::size).orElse(null);
        String md5Hash = uploadInfo.map(UploadInfo::md5Hash).orElse(null);
        String uploadEventId = uploadInfo.map(UploadInfo::eventId).orElse(null);
        java.time.Instant uploadedAt = uploadInfo.map(UploadInfo::publishTime)
                .orElse(event.publishTime());

        PipelineRun currentRun = context.currentRun().orElse(null);
        PipelineRun.Source existingSource = currentRun != null ? currentRun.source() : null;
        String sourceType = existingSource != null ? existingSource.type() : null;
        String sourceUri = existingSource != null ? existingSource.uri() : null;
        PipelineRun.BigQuerySource bigQuery = existingSource != null ? existingSource.bigQuery() : null;

        PipelineRun.Source source = new PipelineRun.Source(
                sourceType,
                sourceUri,
                bucket,
                objectId,
                generation,
                gcsMessageId,
                size,
                md5Hash,
                bigQuery,
                uploadEventId,
                event.id());

        boolean duplicateChunk = isDuplicateChunk(currentRun, chunk);
        boolean controlAlreadySetExpectedItems = currentRun != null
                && currentRun.control() != null
                && currentRun.control().physicalRecords() != null;

        int expectedItemsInc = (!duplicateChunk
                && !controlAlreadySetExpectedItems
                && chunk != null
                && chunk.startLine() != null
                && chunk.endLine() != null
                && chunk.endLine() >= chunk.startLine())
                ? (chunk.endLine() - chunk.startLine() + 1)
                : 0;

        if (entity == null && currentRun != null) {
            entity = currentRun.entity();
        }
        PipelineRunStatus nextStatus = (currentRun != null
                && currentRun.status() != null
                && currentRun.status() != PipelineRunStatus.DISPATCHED)
                ? currentRun.status()
                : PipelineRunStatus.DISPATCHED;

        return new OrchestratorResult(
                correlationId,
                entity,
                source,
                chunk,
                uploadedAt,
                event.publishTime(),
                event.publishTime(),
                expectedItemsInc,
                nextStatus);
    }

    /**
     * Parses a {@code gs://<bucket>/<objectId>} URI into a two-element array
     * {@code [bucket, objectId]}, or returns {@code null} if the path does not match.
     */
    private String[] parseGsFilePath(String filePath) {
        if (filePath == null || !filePath.startsWith("gs://")) {
            return null;
        }
        String withoutScheme = filePath.substring("gs://".length());
        int slash = withoutScheme.indexOf('/');
        if (slash <= 0 || slash >= withoutScheme.length() - 1) {
            return null;
        }
        String bucket = withoutScheme.substring(0, slash);
        String objectId = withoutScheme.substring(slash + 1);
        return new String[]{bucket, objectId};
    }

    private boolean isDuplicateChunk(PipelineRun currentRun, PipelineRun.Chunk incoming) {
        if (currentRun == null || incoming == null || currentRun.chunks() == null) {
            return false;
        }
        for (PipelineRun.Chunk existing : currentRun.chunks()) {
            if (existing == null) {
                continue;
            }
            if (incoming.messageId() != null
                    && incoming.messageId().equals(existing.messageId())) {
                return true;
            }
            if (incoming.chunkIndex() != null
                    && incoming.chunkIndex().equals(existing.chunkIndex())) {
                return true;
            }
        }
        return false;
    }

    // -- Parser Telemetry ---------------------------------------------------------------

    private PipelineProjectionResult projectParserTelemetry(PipelineEvent event,
                                                            PipelineProjectionContext context) {
        String correlationId = event.correlationId();
        if (correlationId == null || correlationId.isBlank()) {
            return new NoOpResult("parser-telemetry event without correlationId");
        }
        ParserTelemetryInput input = context.parserTelemetry().orElse(null);
        if (input == null) {
            return new NoOpResult("parser-telemetry event without parsed payload");
        }

        PipelineRun currentRun = context.currentRun().orElse(null);
        PipelineRun.ParserTelemetry existing = currentRun != null ? currentRun.parserTelemetry() : null;
        if (existing != null
                && input.chunkIndex() != null
                && existing.processedChunkIndices() != null
                && existing.processedChunkIndices().contains(input.chunkIndex())) {
            return new NoOpResult("duplicate parser-telemetry chunkIndex=" + input.chunkIndex());
        }

        int expectedChunkRecords = (existing != null ? orZero(existing.expectedChunkRecords()) : 0)
                + input.expectedChunkRecords();
        int recordsRead = (existing != null ? orZero(existing.recordsRead()) : 0)
                + input.recordsRead();
        int recordsValidFormat = (existing != null ? orZero(existing.recordsValidFormat()) : 0)
                + input.recordsValidFormat();
        int recordsInvalidFormat = (existing != null ? orZero(existing.recordsInvalidFormat()) : 0)
                + input.recordsInvalidFormat();
        int recordsFilteredOut = (existing != null ? orZero(existing.recordsFilteredOut()) : 0)
                + input.recordsFilteredOut();
        int completedChunks = (existing != null ? orZero(existing.completedChunks()) : 0) + 1;

        List<Integer> processedChunkIndices = new ArrayList<>();
        if (existing != null && existing.processedChunkIndices() != null) {
            processedChunkIndices.addAll(existing.processedChunkIndices());
        }
        if (input.chunkIndex() != null) {
            processedChunkIndices.add(input.chunkIndex());
        }

        List<PipelineRun.ErrorSample> errorsSample = new ArrayList<>();
        if (existing != null && existing.errorsSample() != null) {
            errorsSample.addAll(existing.errorsSample());
        }
        if (input.errorsSample() != null && !input.errorsSample().isEmpty()
                && errorsSample.size() < MAX_ERRORS_SAMPLE) {
            int remaining = MAX_ERRORS_SAMPLE - errorsSample.size();
            errorsSample.addAll(input.errorsSample().subList(
                    0, Math.min(remaining, input.errorsSample().size())));
        }

        List<String> eventIds = new ArrayList<>();
        if (existing != null && existing.eventIds() != null) {
            eventIds.addAll(existing.eventIds());
        }
        if (event.id() != null && !eventIds.contains(event.id())) {
            eventIds.add(event.id());
        }

        PipelineRun.ParserTelemetry updatedTelemetry = new PipelineRun.ParserTelemetry(
                expectedChunkRecords,
                recordsRead,
                recordsValidFormat,
                recordsInvalidFormat,
                recordsFilteredOut,
                completedChunks,
                List.copyOf(processedChunkIndices),
                List.copyOf(errorsSample),
                List.copyOf(eventIds));

        String entity = input.entity();
        if (entity == null || entity.isBlank()) {
            entity = event.moduleName();
        }
        if ((entity == null || entity.isBlank()) && currentRun != null) {
            entity = currentRun.entity();
        }

        PipelineRunStatus nextStatus;
        if (currentRun != null && currentRun.status() == PipelineRunStatus.CONTROL_MISMATCH) {
            nextStatus = PipelineRunStatus.CONTROL_MISMATCH;
        } else {
            PipelineRun.Control effectiveControl = currentRun != null ? currentRun.control() : null;
            if (effectiveControl == null && input.totalChunkCount() != null) {
                effectiveControl = new PipelineRun.Control(
                        null, null, null, null, null, null, input.totalChunkCount(), null);
            }
            PipelineRun candidateRun = new PipelineRun(
                    correlationId,
                    entity,
                    currentRun != null ? currentRun.source() : null,
                    effectiveControl,
                    updatedTelemetry,
                    currentRun != null ? currentRun.workerPersistence() : null,
                    currentRun != null ? currentRun.chunks() : List.of(),
                    currentRun != null && currentRun.counters() != null
                            ? currentRun.counters()
                            : new PipelineRun.Counters(0, 0, 0, 0, 0),
                    currentRun != null && currentRun.status() != null
                            ? currentRun.status()
                            : PipelineRunStatus.IN_PROGRESS,
                    currentRun != null ? currentRun.uploadedAt() : event.publishTime(),
                    currentRun != null ? currentRun.dispatchedAt() : event.publishTime(),
                    event.publishTime(),
                    currentRun != null ? currentRun.completedAt() : null);
            PipelineRunStatus fallbackStatus = (currentRun != null
                    && currentRun.status() != null
                    && currentRun.status() != PipelineRunStatus.DISPATCHED)
                    ? currentRun.status()
                    : PipelineRunStatus.IN_PROGRESS;
            nextStatus = reconcileRunStatus(candidateRun).orElse(fallbackStatus);
        }

        return new ParserTelemetryResult(
                correlationId,
                entity,
                updatedTelemetry,
                event.publishTime(),
                nextStatus);
    }

    // -- Worker Persistence -------------------------------------------------------------

    private PipelineProjectionResult projectWorkerPersistence(PipelineEvent event,
                                                              PipelineProjectionContext context) {
        String correlationId = event.correlationId();
        if (correlationId == null || correlationId.isBlank()) {
            return new NoOpResult("worker-persistence event without correlationId");
        }
        WorkerPersistenceInput input = context.workerPersistence().orElse(null);
        if (input == null) {
            return new NoOpResult("worker-persistence event without parsed payload");
        }

        PipelineRun currentRun = context.currentRun().orElse(null);
        PipelineRun.WorkerPersistence existing = currentRun != null ? currentRun.workerPersistence() : null;
        if (existing != null
                && input.chunkIndex() != null
                && existing.processedChunkIndices() != null
                && existing.processedChunkIndices().contains(input.chunkIndex())) {
            return new NoOpResult("duplicate worker-persistence chunkIndex=" + input.chunkIndex());
        }

        String stateCollection = input.stateCollection() != null
                ? input.stateCollection()
                : (existing != null ? existing.stateCollection() : null);
        String batchesCollection = input.batchesCollection() != null
                ? input.batchesCollection()
                : (existing != null ? existing.batchesCollection() : null);

        int recordsEvaluated = (existing != null ? orZero(existing.recordsEvaluated()) : 0)
                + input.recordsEvaluated();
        int recordsInserted = (existing != null ? orZero(existing.recordsInserted()) : 0)
                + input.recordsInserted();
        int recordsUpdated = (existing != null ? orZero(existing.recordsUpdated()) : 0)
                + input.recordsUpdated();
        int recordsUnchanged = (existing != null ? orZero(existing.recordsUnchanged()) : 0)
                + input.recordsUnchanged();
        int recordsDbError = (existing != null ? orZero(existing.recordsDbError()) : 0)
                + input.recordsDbError();
        int recordsToEmit = (existing != null ? orZero(existing.recordsToEmit()) : 0)
                + input.recordsToEmit();
        int batchesSaved = (existing != null ? orZero(existing.batchesSaved()) : 0)
                + input.batchesSaved();
        int completedChunks = (existing != null ? orZero(existing.completedChunks()) : 0) + 1;

        List<Integer> processedChunkIndices = new ArrayList<>();
        if (existing != null && existing.processedChunkIndices() != null) {
            processedChunkIndices.addAll(existing.processedChunkIndices());
        }
        if (input.chunkIndex() != null) {
            processedChunkIndices.add(input.chunkIndex());
        }

        List<PipelineRun.PersistedBatch> batches = new ArrayList<>();
        if (existing != null && existing.batches() != null) {
            batches.addAll(existing.batches());
        }
        if (input.batches() != null) {
            batches.addAll(input.batches());
        }

        List<String> eventIds = new ArrayList<>();
        if (existing != null && existing.eventIds() != null) {
            eventIds.addAll(existing.eventIds());
        }
        if (event.id() != null && !eventIds.contains(event.id())) {
            eventIds.add(event.id());
        }

        PipelineRun.WorkerPersistence updatedPersistence = new PipelineRun.WorkerPersistence(
                stateCollection,
                batchesCollection,
                recordsEvaluated,
                recordsInserted,
                recordsUpdated,
                recordsUnchanged,
                recordsDbError,
                recordsToEmit,
                batchesSaved,
                completedChunks,
                List.copyOf(processedChunkIndices),
                List.copyOf(batches),
                List.copyOf(eventIds));

        String entity = input.entity();
        if (entity == null || entity.isBlank()) {
            entity = event.moduleName();
        }
        if ((entity == null || entity.isBlank()) && currentRun != null) {
            entity = currentRun.entity();
        }

        PipelineRunStatus nextStatus;
        if (currentRun != null && currentRun.status() == PipelineRunStatus.CONTROL_MISMATCH) {
            nextStatus = PipelineRunStatus.CONTROL_MISMATCH;
        } else {
            PipelineRun.Control effectiveControl = currentRun != null ? currentRun.control() : null;
            if (effectiveControl == null && input.totalChunkCount() != null) {
                effectiveControl = new PipelineRun.Control(
                        null, null, null, null, null, null, input.totalChunkCount(), null);
            }
            PipelineRun candidateRun = new PipelineRun(
                    correlationId,
                    entity,
                    currentRun != null ? currentRun.source() : null,
                    effectiveControl,
                    currentRun != null ? currentRun.parserTelemetry() : null,
                    updatedPersistence,
                    currentRun != null ? currentRun.chunks() : List.of(),
                    currentRun != null && currentRun.counters() != null
                            ? currentRun.counters()
                            : new PipelineRun.Counters(0, 0, 0, 0, 0),
                    currentRun != null && currentRun.status() != null
                            ? currentRun.status()
                            : PipelineRunStatus.IN_PROGRESS,
                    currentRun != null ? currentRun.uploadedAt() : event.publishTime(),
                    currentRun != null ? currentRun.dispatchedAt() : event.publishTime(),
                    event.publishTime(),
                    currentRun != null ? currentRun.completedAt() : null);
            nextStatus = reconcileRunStatus(candidateRun).orElse(PipelineRunStatus.IN_PROGRESS);
        }

        return new WorkerPersistenceResult(
                correlationId,
                entity,
                updatedPersistence,
                event.publishTime(),
                nextStatus);
    }

    // -- Parser output (worker-messaging-request) ---------------------------------------

    private PipelineProjectionResult projectParserOutput(PipelineEvent event,
                                                         PipelineProjectionContext context) {
        String fileName = event.fileName();
        if (fileName == null) {
            return new NoOpResult("worker-messaging-request event without fileName");
        }
        String correlationId = event.correlationId();
        ParsedXmlData parsedXml = context.parsedXml().orElse(new ParsedXmlData(null, java.util.Map.of()));
        PipelineItem.Parsed parsed = new PipelineItem.Parsed(
                event.messageId(),
                event.moduleName(),
                event.publishTime(),
                parsedXml.data(),
                event.id());

        PipelineItem current = context.currentItem().orElse(null);
        PipelineItemStatus nextStatus;
        if (current != null && current.status() == PipelineItemStatus.PARSED_PENDING) {
            nextStatus = PipelineItemStatus.ACCEPTED;
        } else if (current != null && current.status() == PipelineItemStatus.ACCEPTED) {
            nextStatus = PipelineItemStatus.ACCEPTED;
        } else {
            nextStatus = PipelineItemStatus.PARSED;
        }

        String resolvedEntity = resolveParsedEntity(parsedXml);

        return new ParserOutputResult(
                fileName,
                correlationId,
                resolvedEntity,
                parsed,
                nextStatus,
                event.publishTime());
    }

    private String resolveParsedEntity(ParsedXmlData parsedXml) {
        if (parsedXml == null) {
            return null;
        }
        String entity = parsedXml.entity();
        if ("Batch".equalsIgnoreCase(entity) && parsedXml.data() != null) {
            Object itemEl = parsedXml.data().get("itemElement");
            if (itemEl instanceof String itemElement && !itemElement.isBlank()) {
                return "productPrice".equalsIgnoreCase(itemElement) ? "prices" : itemElement;
            }
        }
        return entity;
    }

    // -- Messaging response -------------------------------------------------------------

    private PipelineProjectionResult projectMessagingResponse(PipelineEvent event,
                                                              PipelineProjectionContext context) {
        String fileName = event.fileName();
        if (fileName == null) {
            return new NoOpResult("worker-messaging-response event without fileName");
        }
        String correlationId = event.correlationId();
        int acceptedCount = context.responseAck()
                .map(ResponseAck::acceptedCount)
                .orElse(0);
        boolean callAccepted = context.responseAck()
                .map(ResponseAck::callAccepted)
                .orElse(false);
        int acceptedInc = callAccepted ? Math.max(acceptedCount, 1) : 0;

        PipelineItem.Response response = new PipelineItem.Response(
                event.messageId(),
                event.publishTime(),
                acceptedCount,
                event.id());

        IfResponseAdded ifAdded = new IfResponseAdded(
                1,
                acceptedInc,
                correlationId != null,
                event.publishTime());

        return new MessagingResponseResult(
                fileName,
                response,
                correlationId,
                event.publishTime(),
                ifAdded,
                callAccepted);
    }

    // -- Dead-Letter Queue (DLQ) --------------------------------------------------------

    private PipelineProjectionResult projectDlq(PipelineEvent event) {
        String correlationId = event.correlationId();
        if (correlationId == null || correlationId.isBlank()) {
            return new NoOpResult("dlq event without correlationId");
        }
        String entity = event.moduleName();
        if (entity == null || entity.isBlank()) {
            entity = inferEntityFromListener(event.listener());
        }
        return new DlqResult(
                correlationId,
                entity,
                event.publishTime());
    }

    // -- Helpers (public: adapter calls them for post-write status decisions) -----------

    /**
     * Decide the next status of a {@link PipelineItem} after a response push + readback.
     * Pure function of the post-push state and the response's {@code acceptedCount}.
     *
     * <ul>
     *   <li>{@code parsed == null} → {@link PipelineItemStatus#PARSED_PENDING} (response
     *       arrived before parse).</li>
     *   <li>{@code acceptedCount > 0} or {@code callAccepted} → {@link PipelineItemStatus#ACCEPTED}.</li>
     *   <li>otherwise → {@link PipelineItemStatus#REJECTED}.</li>
     * </ul>
     *
     * @throws NullPointerException if {@code itemPostPush} is null.
     */
    public PipelineItemStatus nextItemStatusAfterResponse(PipelineItem itemPostPush, int acceptedCount) {
        return nextItemStatusAfterResponse(itemPostPush, acceptedCount, acceptedCount > 0);
    }

    public PipelineItemStatus nextItemStatusAfterResponse(
            PipelineItem itemPostPush,
            int acceptedCount,
            boolean callAccepted) {
        if (itemPostPush.parsed() == null) {
            return PipelineItemStatus.PARSED_PENDING;
        }
        return callAccepted || acceptedCount > 0
                ? PipelineItemStatus.ACCEPTED
                : PipelineItemStatus.REJECTED;
    }

    /**
     * Compute the terminal status of a {@link PipelineRun} after a counter increment or
     * {@code WORKER_PERSISTENCE} event.
     * Returns {@link Optional#empty()} when reconciliation is premature; otherwise returns
     * the {@code COMPLETED} / {@code PARTIAL} status that the adapter should {@code $set}.
     */
    public Optional<PipelineRunStatus> reconcileRunStatus(PipelineRun run) {
        if (run == null || run.counters() == null) {
            return Optional.empty();
        }
        if (run.status() == PipelineRunStatus.CONTROL_MISMATCH) {
            return Optional.empty();
        }
        PipelineRun.Counters c = run.counters();
        if (run.workerPersistence() != null) {
            PipelineRun.WorkerPersistence wp = run.workerPersistence();
            int parsed = c.parsed() == null ? 0 : c.parsed();
            int responded = c.responded() == null ? 0 : c.responded();
            int accepted = c.accepted() == null ? 0 : c.accepted();
            if ((run.status() == PipelineRunStatus.COMPLETED || run.status() == PipelineRunStatus.PARTIAL)
                    && parsed > responded) {
                return Optional.of(PipelineRunStatus.IN_PROGRESS);
            }
            int expectedChunks = resolveExpectedChunkCount(run);
            if (orZero(wp.completedChunks()) < expectedChunks) {
                return Optional.empty();
            }
            int invalidFormat = run.parserTelemetry() != null
                    ? Math.max(
                            orZero(run.parserTelemetry().recordsInvalidFormat()),
                            run.parserTelemetry().errorsSample() != null
                                    ? run.parserTelemetry().errorsSample().size()
                                    : 0)
                    : 0;
            int dbErrors = orZero(wp.recordsDbError());
            int dlq = c.dlq() == null ? 0 : c.dlq();
            boolean hasWorkerErrors = invalidFormat > 0 || dbErrors > 0 || dlq > 0;

            int batchesSaved = orZero(wp.batchesSaved());
            if (batchesSaved == 0) {
                return Optional.of(hasWorkerErrors
                        ? PipelineRunStatus.PARTIAL
                        : PipelineRunStatus.COMPLETED);
            }
            if (responded < batchesSaved || parsed > responded) {
                return Optional.empty();
            }
            return Optional.of((accepted >= batchesSaved && !hasWorkerErrors)
                    ? PipelineRunStatus.COMPLETED
                    : PipelineRunStatus.PARTIAL);
        }
        if (run.parserTelemetry() != null) {
            PipelineRun.ParserTelemetry pt = run.parserTelemetry();
            int expectedChunks = resolveExpectedChunkCount(run);
            int validFormat = orZero(pt.recordsValidFormat());
            int invalidFormat = Math.max(
                    orZero(pt.recordsInvalidFormat()),
                    pt.errorsSample() != null ? pt.errorsSample().size() : 0);
            int filteredOut = orZero(pt.recordsFilteredOut());
            int parsed = c.parsed() == null ? 0 : c.parsed();
            if (orZero(pt.completedChunks()) >= expectedChunks && validFormat == 0 && parsed == 0) {
                if (invalidFormat > 0) {
                    return Optional.of(PipelineRunStatus.PARTIAL);
                }
                if (filteredOut > 0) {
                    return Optional.of(PipelineRunStatus.COMPLETED);
                }
            }
        }
        if (isBatchEntity(run.entity())) {
            int parsed = c.parsed() == null ? 0 : c.parsed();
            int responded = c.responded() == null ? 0 : c.responded();
            int accepted = c.accepted() == null ? 0 : c.accepted();
            if ((run.status() == PipelineRunStatus.COMPLETED || run.status() == PipelineRunStatus.PARTIAL)
                    && parsed > responded) {
                return Optional.of(PipelineRunStatus.IN_PROGRESS);
            }
            if (!allExpectedChunksReceived(run)) {
                return Optional.empty();
            }
            if (parsed <= 0 || responded < parsed) {
                return Optional.empty();
            }
            return Optional.of(accepted >= parsed
                    ? PipelineRunStatus.COMPLETED
                    : PipelineRunStatus.PARTIAL);
        }
        Integer expected = c.expectedItems();
        if (expected == null || expected <= 0) {
            return Optional.empty();
        }
        int responded = c.responded() == null ? 0 : c.responded();
        int accepted = c.accepted() == null ? 0 : c.accepted();
        if (responded < expected) {
            return Optional.empty();
        }
        return Optional.of(accepted >= expected
                ? PipelineRunStatus.COMPLETED
                : PipelineRunStatus.PARTIAL);
    }

    private int resolveExpectedChunkCount(PipelineRun run) {
        if (run.control() != null
                && run.control().totalChunkCount() != null
                && run.control().totalChunkCount() > 0) {
            return run.control().totalChunkCount();
        }
        int maxTotalChunks = 0;
        if (run.chunks() != null) {
            for (PipelineRun.Chunk chunk : run.chunks()) {
                if (chunk != null && chunk.totalChunkCount() != null && chunk.totalChunkCount() > maxTotalChunks) {
                    maxTotalChunks = chunk.totalChunkCount();
                }
            }
        }
        return Math.max(1, maxTotalChunks);
    }

    private boolean isBatchEntity(String entity) {
        return "prices".equalsIgnoreCase(entity) || "productPrice".equalsIgnoreCase(entity);
    }

    private boolean allExpectedChunksReceived(PipelineRun run) {
        int expectedChunks = resolveExpectedChunkCount(run);
        if (expectedChunks <= 1) {
            return true;
        }
        List<PipelineRun.Chunk> chunks = run.chunks();
        return chunks != null && chunks.size() >= expectedChunks;
    }

    // -- Pure helpers -------------------------------------------------------------------

    private static int orZero(Integer value) {
        return value == null ? 0 : value;
    }

    /**
     * Infer the entity name from a GCS {@code objectId}. Mirrors the pre-refactor
     * behaviour of {@code PipelineRunService.inferEntityFromObjectId}: takes the prefix
     * before the first {@code '/'} (e.g. {@code "exrates/abc.dat" → "exrates"}); returns
     * the input unchanged when there is no slash; returns {@code null} on null input.
     */
    private String inferEntityFromObjectId(String objectId) {
        if (objectId == null) {
            return null;
        }
        int slash = objectId.indexOf('/');
        return slash > 0 ? objectId.substring(0, slash) : objectId;
    }

    private String inferEntityFromListener(String listener) {
        if (listener == null) {
            return null;
        }
        String prefix = "orchestrator-";
        if (listener.startsWith(prefix) && listener.length() > prefix.length()) {
            String suffix = listener.substring(prefix.length());
            if (suffix.endsWith("-dlq") && suffix.length() > "-dlq".length()) {
                suffix = suffix.substring(0, suffix.length() - "-dlq".length());
            }
            return suffix;
        }
        return null;
    }
}
