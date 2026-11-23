package org.poscompiler.liverflow.ingestion.core.service;

import java.util.List;
import java.util.Optional;

import org.poscompiler.liverflow.shared.core.model.ParsedXmlData;
import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PipelineRun;
import org.poscompiler.liverflow.shared.core.model.ResponseAck;
import org.poscompiler.liverflow.shared.core.model.UploadInfo;

/**
 * Read-only context the adapter pre-loads for the projection. Design D3.
 *
 * <p>Every slot is an {@link Optional} because each stage uses a different subset:
 * <ul>
 *   <li>{@code GCS_UPLOAD} uses none — purely event-driven.</li>
 *   <li>{@code ORCHESTRATOR_CONTROL} uses {@link #uploadInfo}, {@link #orchestratorControl},
 *       and optionally {@link #currentRun}.</li>
 *   <li>{@code ORCHESTRATOR} uses {@link #uploadInfo} (parsed from the joined
 *       {@code GCS_UPLOAD} event), {@link #orchestratorChunk} (parsed from the
 *       orchestrator payload), and optionally {@link #currentRun} (for multi-chunk runs).</li>
 *   <li>{@code PARSER_TELEMETRY} uses {@link #parserTelemetry} and {@link #currentRun}.</li>
 *   <li>{@code WORKER_PERSISTENCE} uses {@link #workerPersistence} and {@link #currentRun}.</li>
 *   <li>{@code WORKER_MESSAGING_REQUEST} uses {@link #currentItem} (pre-read via
 *       {@code findById} to detect {@code PARSED_PENDING}) and {@link #parsedXml}.</li>
 *   <li>{@code WORKER_MESSAGING_RESPONSE} uses {@link #responseAck}.</li>
 * </ul>
 *
 * <p>The projection never contacts Mongo nor parses raw payloads itself — those are
 * adapter responsibilities (design D9). The context is the single boundary where the
 * adapter hands over pre-digested domain data.
 */
public record PipelineProjectionContext(
        Optional<PipelineItem> currentItem,
        Optional<UploadInfo> uploadInfo,
        Optional<ParsedXmlData> parsedXml,
        Optional<ResponseAck> responseAck,
        Optional<PipelineRun.Chunk> orchestratorChunk,
        Optional<PipelineRun> currentRun,
        Optional<OrchestratorControlInput> orchestratorControl,
        Optional<ParserTelemetryInput> parserTelemetry,
        Optional<WorkerPersistenceInput> workerPersistence) {

    /**
     * Pre-parsed payload of an {@code ORCHESTRATOR_CONTROL} event.
     */
    public record OrchestratorControlInput(
            String entity,
            Integer totalChunkCount,
            String filePath,
            String sourceType,
            String sourceUri,
            String sourceBucket,
            String sourceObjectId,
            PipelineRun.BigQuerySource bigQuery,
            PipelineRun.Control control) {
    }

    /**
     * Pre-parsed payload of a {@code PARSER_TELEMETRY} event (one per chunk).
     */
    public record ParserTelemetryInput(
            String entity,
            Integer chunkIndex,
            Integer totalChunkCount,
            int expectedChunkRecords,
            int recordsRead,
            int recordsValidFormat,
            int recordsInvalidFormat,
            int recordsFilteredOut,
            List<PipelineRun.ErrorSample> errorsSample) {
    }

    /**
     * Pre-parsed payload of a {@code WORKER_PERSISTENCE} event (one per chunk).
     */
    public record WorkerPersistenceInput(
            String entity,
            Integer chunkIndex,
            Integer totalChunkCount,
            String stateCollection,
            String batchesCollection,
            int recordsEvaluated,
            int recordsInserted,
            int recordsUpdated,
            int recordsUnchanged,
            int recordsDbError,
            int recordsToEmit,
            int batchesSaved,
            List<PipelineRun.PersistedBatch> batches) {
    }

    /**
     * Backwards-compatible 5-argument constructor for callers that do not supply
     * {@code currentRun} or the stage-specific telemetry inputs.
     */
    public PipelineProjectionContext(
            Optional<PipelineItem> currentItem,
            Optional<UploadInfo> uploadInfo,
            Optional<ParsedXmlData> parsedXml,
            Optional<ResponseAck> responseAck,
            Optional<PipelineRun.Chunk> orchestratorChunk) {
        this(currentItem, uploadInfo, parsedXml, responseAck, orchestratorChunk,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    /**
     * Backwards-compatible 6-argument constructor for callers that supply {@code currentRun}
     * without the stage-specific telemetry inputs.
     */
    public PipelineProjectionContext(
            Optional<PipelineItem> currentItem,
            Optional<UploadInfo> uploadInfo,
            Optional<ParsedXmlData> parsedXml,
            Optional<ResponseAck> responseAck,
            Optional<PipelineRun.Chunk> orchestratorChunk,
            Optional<PipelineRun> currentRun) {
        this(currentItem, uploadInfo, parsedXml, responseAck, orchestratorChunk,
                currentRun, Optional.empty(), Optional.empty(), Optional.empty());
    }

    /**
     * Compact canonical constructor — normalises {@code null} slots to {@link
     * Optional#empty()}. Simplifies adapter call-sites (they can pass {@code null}
     * directly instead of wrapping every argument).
     */
    public PipelineProjectionContext {
        if (currentItem == null) {
            currentItem = Optional.empty();
        }
        if (uploadInfo == null) {
            uploadInfo = Optional.empty();
        }
        if (parsedXml == null) {
            parsedXml = Optional.empty();
        }
        if (responseAck == null) {
            responseAck = Optional.empty();
        }
        if (orchestratorChunk == null) {
            orchestratorChunk = Optional.empty();
        }
        if (currentRun == null) {
            currentRun = Optional.empty();
        }
        if (orchestratorControl == null) {
            orchestratorControl = Optional.empty();
        }
        if (parserTelemetry == null) {
            parserTelemetry = Optional.empty();
        }
        if (workerPersistence == null) {
            workerPersistence = Optional.empty();
        }
    }

    /** Convenience factory for stages that need no context (e.g. {@code GCS_UPLOAD}). */
    public static PipelineProjectionContext empty() {
        return new PipelineProjectionContext(
                Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty());
    }

    /** Convenience factory for {@code ORCHESTRATOR_CONTROL}. */
    public static PipelineProjectionContext forOrchestratorControl(
            Optional<UploadInfo> uploadInfo,
            OrchestratorControlInput input,
            Optional<PipelineRun> currentRun) {
        return new PipelineProjectionContext(
                Optional.empty(), uploadInfo, Optional.empty(),
                Optional.empty(), Optional.empty(), currentRun,
                Optional.ofNullable(input), Optional.empty(), Optional.empty());
    }

    /** Convenience factory for {@code PARSER_TELEMETRY}. */
    public static PipelineProjectionContext forParserTelemetry(
            ParserTelemetryInput input,
            Optional<PipelineRun> currentRun) {
        return new PipelineProjectionContext(
                Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), currentRun,
                Optional.empty(), Optional.ofNullable(input), Optional.empty());
    }

    /** Convenience factory for {@code WORKER_PERSISTENCE}. */
    public static PipelineProjectionContext forWorkerPersistence(
            WorkerPersistenceInput input,
            Optional<PipelineRun> currentRun) {
        return new PipelineProjectionContext(
                Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), currentRun,
                Optional.empty(), Optional.empty(), Optional.ofNullable(input));
    }
}
