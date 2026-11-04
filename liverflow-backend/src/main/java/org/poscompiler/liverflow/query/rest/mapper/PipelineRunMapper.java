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
                source.bucket(),
                source.objectId(),
                source.generation(),
                source.gcsMessageId(),
                source.size(),
                source.md5Hash(),
                source.uploadEventId(),
                source.orchestratorEventId());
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
