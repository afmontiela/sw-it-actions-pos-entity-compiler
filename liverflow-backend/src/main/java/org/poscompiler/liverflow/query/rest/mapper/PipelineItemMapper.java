package org.poscompiler.liverflow.query.rest.mapper;

import java.util.List;

import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.query.rest.dto.PipelineItemResponse;

/**
 * Static mapper from the core {@link PipelineItem} aggregate (record) to its REST DTO. Fase
 * 6 re-points the input type from the legacy {@code persistence.model.PipelineItem
 * @Document} to the core record; DTO shape unchanged.
 *
 * <p>Hex {@code ObjectId} conversions for {@code parsed.eventId} and {@code responses[*].eventId}
 * live in the Mongo adapter (Fase 3). Status is translated via {@code .name()}.
 */
public final class PipelineItemMapper {

    private PipelineItemMapper() {
    }

    public static PipelineItemResponse toResponse(PipelineItem item) {
        if (item == null) {
            return null;
        }
        return new PipelineItemResponse(
                item.fileName(),
                item.correlationId(),
                item.entity(),
                toParsed(item.parsed()),
                toResponses(item.responses()),
                item.responseCount() == null ? 0 : item.responseCount(),
                item.status() == null ? null : item.status().name(),
                item.updatedAt());
    }

    private static PipelineItemResponse.Parsed toParsed(PipelineItem.Parsed parsed) {
        if (parsed == null) {
            return null;
        }
        return new PipelineItemResponse.Parsed(
                parsed.messageId(),
                parsed.moduleName(),
                parsed.publishedAt(),
                parsed.data(),
                parsed.eventId());
    }

    private static List<PipelineItemResponse.Response> toResponses(List<PipelineItem.Response> responses) {
        if (responses == null) {
            return List.of();
        }
        return responses.stream()
                .map(r -> new PipelineItemResponse.Response(
                        r.messageId(),
                        r.publishedAt(),
                        r.acceptedCount(),
                        r.eventId()))
                .toList();
    }
}
