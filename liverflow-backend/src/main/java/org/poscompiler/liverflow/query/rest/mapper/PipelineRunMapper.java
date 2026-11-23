package org.poscompiler.liverflow.query.rest.mapper;

import java.util.List;

import org.poscompiler.liverflow.shared.core.model.PipelineRun;
import org.poscompiler.liverflow.query.rest.dto.PipelineRunResponse;

/**
 * Static mapper from the core {@link PipelineRun} aggregate (record) to its REST DTO. Fase
 * 6 of the hexagonal refactor re-points the mapper's input type from the legacy
 * {@code persistence.model.PipelineRun @Document} (mutable, Mongo-aware) to the core
 * record — the DTO shape stays byte-exact, so {@code PipelineRunsControllerTest} and
 * {@code PipelineMappersTest} assertions remain unchanged.
 *
 * <p>The hex {@code ObjectId} conversions for {@code source.uploadEventId} and
 * {@code source.orchestratorEventId} already happen at the Mongo adapter boundary (Fase
 * 3) — the core record exposes 24-char hex {@code String}s, so this mapper is a pure
 * field-by-field copy. Status is an enum with identical names core-side and DTO-side; a
 * trivial {@code .name()} translation.
 *
 * <p>Deliberately NOT a Spring bean — mappers are pure functions and keeping them as
 * {@code static} utilities avoids a layer of indirection and makes unit testing trivial.
 */
public final class PipelineRunMapper {

    private PipelineRunMapper() {
    }

    public static PipelineRunResponse toResponse(PipelineRun run) {
        if (run == null) {
            return null;
        }
        return new PipelineRunResponse(
                run.correlationId(),
                run.entity(),
                toSource(run.source()),
                toControl(run.control()),
                toParserTelemetry(run.parserTelemetry()),
                toWorkerPersistence(run.workerPersistence()),
                toChunks(run.chunks()),
                toCounters(run.counters()),
                run.status() == null ? null : run.status().name(),
                run.uploadedAt(),
                run.dispatchedAt(),
                run.lastEventAt(),
                run.completedAt());
    }

    private static PipelineRunResponse.Source toSource(PipelineRun.Source source) {
        if (source == null) {
            return null;
        }
        return new PipelineRunResponse.Source(
                source.type(),
                source.uri(),
                source.bucket(),
                source.objectId(),
                source.generation(),
                source.gcsMessageId(),
                source.size(),
                source.md5Hash(),
                toBigQuerySource(source.bigQuery()),
                source.uploadEventId(),
                source.orchestratorEventId());
    }

    private static PipelineRunResponse.BigQuerySource toBigQuerySource(PipelineRun.BigQuerySource bq) {
        if (bq == null) {
            return null;
        }
        return new PipelineRunResponse.BigQuerySource(
                bq.projectId(),
                bq.dataset(),
                bq.viewName(),
                bq.jobId(),
                bq.queryTimestamp(),
                bq.filterCriteria());
    }

    private static PipelineRunResponse.Control toControl(PipelineRun.Control control) {
        if (control == null) {
            return null;
        }
        return new PipelineRunResponse.Control(
                control.headerRaw(),
                control.expectedRecords(),
                control.physicalRecords(),
                control.matches(),
                control.discrepancy(),
                control.status(),
                control.totalChunkCount(),
                control.eventId());
    }

    private static PipelineRunResponse.ParserTelemetry toParserTelemetry(PipelineRun.ParserTelemetry pt) {
        if (pt == null) {
            return null;
        }
        List<PipelineRunResponse.ErrorSample> errors = pt.errorsSample() == null
                ? List.of()
                : pt.errorsSample().stream()
                        .map(e -> new PipelineRunResponse.ErrorSample(
                                e.chunkIndex(),
                                e.line(),
                                e.recordKey(),
                                e.errorCode(),
                                e.message()))
                        .toList();
        return new PipelineRunResponse.ParserTelemetry(
                pt.expectedChunkRecords(),
                pt.recordsRead(),
                pt.recordsValidFormat(),
                pt.recordsInvalidFormat(),
                pt.recordsFilteredOut(),
                pt.completedChunks(),
                pt.processedChunkIndices() == null ? List.of() : List.copyOf(pt.processedChunkIndices()),
                errors,
                pt.eventIds() == null ? List.of() : List.copyOf(pt.eventIds()));
    }

    private static PipelineRunResponse.WorkerPersistence toWorkerPersistence(PipelineRun.WorkerPersistence wp) {
        if (wp == null) {
            return null;
        }
        List<PipelineRunResponse.PersistedBatch> batches = wp.batches() == null
                ? List.of()
                : wp.batches().stream()
                        .map(b -> new PipelineRunResponse.PersistedBatch(
                                b.chunkIndex(),
                                b.batchSeq(),
                                b.batchKey(),
                                b.fileName(),
                                b.recordCount()))
                        .toList();
        return new PipelineRunResponse.WorkerPersistence(
                wp.stateCollection(),
                wp.batchesCollection(),
                wp.recordsEvaluated(),
                wp.recordsInserted(),
                wp.recordsUpdated(),
                wp.recordsUnchanged(),
                wp.recordsDbError(),
                wp.recordsToEmit(),
                wp.batchesSaved(),
                wp.completedChunks(),
                wp.processedChunkIndices() == null ? List.of() : List.copyOf(wp.processedChunkIndices()),
                batches,
                wp.eventIds() == null ? List.of() : List.copyOf(wp.eventIds()));
    }

    private static List<PipelineRunResponse.Chunk> toChunks(List<PipelineRun.Chunk> chunks) {
        if (chunks == null) {
            return List.of();
        }
        return chunks.stream()
                .map(c -> new PipelineRunResponse.Chunk(
                        c.chunkIndex(),
                        c.totalChunkCount(),
                        c.startLine(),
                        c.endLine(),
                        c.filePath(),
                        c.messageId()))
                .toList();
    }

    private static PipelineRunResponse.Counters toCounters(PipelineRun.Counters counters) {
        if (counters == null) {
            return new PipelineRunResponse.Counters(null, 0, 0, 0, 0);
        }
        return new PipelineRunResponse.Counters(
                counters.expectedItems(),
                counters.parsed() == null ? 0 : counters.parsed(),
                counters.responded() == null ? 0 : counters.responded(),
                counters.accepted() == null ? 0 : counters.accepted(),
                counters.dlq() == null ? 0 : counters.dlq());
    }
}
