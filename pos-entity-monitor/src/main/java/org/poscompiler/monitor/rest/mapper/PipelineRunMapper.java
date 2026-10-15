package org.poscompiler.monitor.rest.mapper;

import java.util.List;

import org.poscompiler.monitor.persistence.model.PipelineRun;
import org.poscompiler.monitor.rest.dto.PipelineRunResponse;

/**
 * Static mapper from the Mongo {@code PipelineRun} entity to its REST DTO. Deliberately
 * NOT a Spring bean — mappers are pure functions and keeping them as {@code static}
 * utilities avoids a layer of indirection and makes unit testing trivial.
 */
public final class PipelineRunMapper {

    private PipelineRunMapper() {
    }

    public static PipelineRunResponse toResponse(PipelineRun run) {
        if (run == null) {
            return null;
        }
        return new PipelineRunResponse(
                run.getCorrelationId(),
                run.getEntity(),
                toSource(run.getSource()),
                toChunks(run.getChunks()),
                toCounters(run.getCounters()),
                run.getStatus() == null ? null : run.getStatus().name(),
                run.getUploadedAt(),
                run.getDispatchedAt(),
                run.getLastEventAt(),
                run.getCompletedAt());
    }

    private static PipelineRunResponse.Source toSource(PipelineRun.Source source) {
        if (source == null) {
            return null;
        }
        return new PipelineRunResponse.Source(
                source.getBucket(),
                source.getObjectId(),
                source.getGeneration(),
                source.getGcsMessageId(),
                source.getSize(),
                source.getMd5Hash(),
                source.getUploadEventId() == null ? null : source.getUploadEventId().toHexString(),
                source.getOrchestratorEventId() == null ? null : source.getOrchestratorEventId().toHexString());
    }

    private static List<PipelineRunResponse.Chunk> toChunks(List<PipelineRun.Chunk> chunks) {
        if (chunks == null) {
            return List.of();
        }
        return chunks.stream()
                .map(c -> new PipelineRunResponse.Chunk(
                        c.getChunkIndex(),
                        c.getTotalChunkCount(),
                        c.getStartLine(),
                        c.getEndLine(),
                        c.getFilePath(),
                        c.getMessageId()))
                .toList();
    }

    private static PipelineRunResponse.Counters toCounters(PipelineRun.Counters counters) {
        if (counters == null) {
            return new PipelineRunResponse.Counters(null, 0, 0, 0);
        }
        return new PipelineRunResponse.Counters(
                counters.getExpectedItems(),
                counters.getParsed(),
                counters.getResponded(),
                counters.getAccepted());
    }
}
