package org.poscompiler.monitor.rest.mapper;

import java.util.List;

import org.poscompiler.monitor.persistence.model.PipelineItem;
import org.poscompiler.monitor.rest.dto.PipelineItemResponse;

public final class PipelineItemMapper {

    private PipelineItemMapper() {
    }

    public static PipelineItemResponse toResponse(PipelineItem item) {
        if (item == null) {
            return null;
        }
        return new PipelineItemResponse(
                item.getFileName(),
                item.getCorrelationId(),
                item.getEntity(),
                toParsed(item.getParsed()),
                toResponses(item.getResponses()),
                item.getResponseCount(),
                item.getStatus() == null ? null : item.getStatus().name(),
                item.getUpdatedAt());
    }

    private static PipelineItemResponse.Parsed toParsed(PipelineItem.Parsed parsed) {
        if (parsed == null) {
            return null;
        }
        return new PipelineItemResponse.Parsed(
                parsed.getMessageId(),
                parsed.getModuleName(),
                parsed.getPublishedAt(),
                parsed.getData(),
                parsed.getEventId() == null ? null : parsed.getEventId().toHexString());
    }

    private static List<PipelineItemResponse.Response> toResponses(List<PipelineItem.Response> responses) {
        if (responses == null) {
            return List.of();
        }
        return responses.stream()
                .map(r -> new PipelineItemResponse.Response(
                        r.getMessageId(),
                        r.getPublishedAt(),
                        r.getAcceptedCount(),
                        r.getEventId() == null ? null : r.getEventId().toHexString()))
                .toList();
    }
}
