package org.poscompiler.monitor.rest.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * REST projection of {@code PipelineItem}. See {@link PipelineRunResponse} for the DTO
 * separation rationale.
 */
public record PipelineItemResponse(
        String fileName,
        String correlationId,
        String entity,
        Parsed parsed,
        List<Response> responses,
        Integer responseCount,
        String status,
        Instant updatedAt) {

    public record Parsed(
            String messageId,
            String moduleName,
            Instant publishedAt,
            Map<String, Object> data) {
    }

    public record Response(
            String messageId,
            Instant publishedAt,
            Integer acceptedCount) {
    }
}
