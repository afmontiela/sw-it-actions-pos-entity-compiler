package org.poscompiler.monitor.rest.mapper;

import org.poscompiler.monitor.persistence.model.PipelineEvent;
import org.poscompiler.monitor.rest.dto.PipelineEventResponse;

public final class PipelineEventMapper {

    private PipelineEventMapper() {
    }

    public static PipelineEventResponse toResponse(PipelineEvent event) {
        if (event == null) {
            return null;
        }
        return new PipelineEventResponse(
                event.getId() == null ? null : event.getId().toHexString(),
                event.getListener(),
                event.getStage() == null ? null : event.getStage().name(),
                event.getMessageId(),
                event.getCorrelationId(),
                event.getFileName(),
                event.getModuleName(),
                event.getAttributes(),
                event.getPayloadRaw(),
                event.getPublishTime(),
                event.getReceivedAt());
    }
}
