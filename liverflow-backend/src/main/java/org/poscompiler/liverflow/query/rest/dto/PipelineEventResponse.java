package org.poscompiler.liverflow.query.rest.dto;

import java.time.Instant;
import java.util.Map;

/**
 * REST projection of {@code PipelineEvent}. {@link #id} is the hex representation
 * (24 chars) of the Mongo {@code ObjectId} — never the opaque {@code {$oid: "..."}}
 * wrapper the driver produces by default.
 *
 * <p>{@link #payloadRaw} is forwarded verbatim: if the writer stored a UTF-8 string
 * (normal case) it goes out as text; if the writer stored the {@code 0x<hex>} fallback
 * (non-UTF-8 payload) it goes out as that same string without re-decoding.
 */
public record PipelineEventResponse(
        String id,
        String listener,
        String stage,
        String messageId,
        String correlationId,
        String fileName,
        String moduleName,
        Map<String, String> attributes,
        String payloadRaw,
        Instant publishTime,
        Instant receivedAt,
        Instant republishedAt,
        String republishedMessageId,
        Integer republishCount) {

    public PipelineEventResponse(
            String id,
            String listener,
            String stage,
            String messageId,
            String correlationId,
            String fileName,
            String moduleName,
            Map<String, String> attributes,
            String payloadRaw,
            Instant publishTime,
            Instant receivedAt) {
        this(id, listener, stage, messageId, correlationId, fileName, moduleName, attributes, payloadRaw, publishTime, receivedAt, null, null, null);
    }
}
