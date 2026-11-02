package org.poscompiler.liverflow.query.rest.dto;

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

    /**
     * {@link #eventId} is the 24-char hex representation of the {@code pipelineEvents._id}
     * of the parser-request event (stage {@code WORKER_MESSAGING_REQUEST}) whose XML
     * populated this {@code parsed} block. May be {@code null} for legacy items written
     * before the pointer field existed.
     */
    public record Parsed(
            String messageId,
            String moduleName,
            Instant publishedAt,
            Map<String, Object> data,
            String eventId) {
    }

    /**
     * {@link #eventId} is the 24-char hex representation of the {@code pipelineEvents._id}
     * of the response event (stage {@code WORKER_MESSAGING_RESPONSE}) that produced this
     * array entry. May be {@code null} for legacy entries written before the pointer field
     * existed.
     */
    public record Response(
            String messageId,
            Instant publishedAt,
            Integer acceptedCount,
            String eventId) {
    }
}
