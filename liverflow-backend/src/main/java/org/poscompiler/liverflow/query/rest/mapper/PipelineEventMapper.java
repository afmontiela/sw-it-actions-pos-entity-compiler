package org.poscompiler.liverflow.query.rest.mapper;

import org.poscompiler.liverflow.shared.core.model.PipelineEvent;
import org.poscompiler.liverflow.query.rest.dto.PipelineEventResponse;

/**
 * Static mapper from the core {@link PipelineEvent} record to its REST DTO. Fase 6
 * re-points the input type from the legacy {@code persistence.model.PipelineEvent
 * @Document} to the core record. The hex {@code ObjectId} conversion on {@code id} already
 * happens in the Mongo adapter (Fase 3); the core record exposes {@code id} as a 24-char
 * hex string, so this mapper is a straight field-by-field copy.
 */
public final class PipelineEventMapper {

    private PipelineEventMapper() {
    }

    public static PipelineEventResponse toResponse(PipelineEvent event) {
        if (event == null) {
            return null;
        }
        return new PipelineEventResponse(
                event.id(),
                event.listener(),
                event.stage() == null ? null : event.stage().name(),
                event.messageId(),
                event.correlationId(),
                event.fileName(),
                event.moduleName(),
                event.attributes(),
                event.payloadRaw(),
                event.publishTime(),
                event.receivedAt(),
                event.republishedAt(),
                event.republishedMessageId(),
                event.republishCount());
    }
}
