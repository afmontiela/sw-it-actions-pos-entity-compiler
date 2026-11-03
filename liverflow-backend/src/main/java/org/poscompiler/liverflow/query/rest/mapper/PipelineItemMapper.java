package org.poscompiler.liverflow.query.rest.mapper;

import java.util.List;

import org.poscompiler.liverflow.query.rest.dto.PipelineItemResponse;
import org.poscompiler.liverflow.query.rest.dto.PriceBatchXmlResponse;
import org.poscompiler.liverflow.query.rest.dto.PriceSkuDetailResponse;
import org.poscompiler.liverflow.query.rest.dto.PriceSkuDetailResponse.PriceChannelDetailResponse;
import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PriceBatchDetail;
import org.poscompiler.liverflow.shared.core.model.PriceSkuDetail;
import org.poscompiler.liverflow.shared.core.model.PriceSkuDetail.PriceChannelDetail;

/**
 * Static mapper from the core {@link PipelineItem}, {@link PriceBatchDetail} and
 * {@link PriceSkuDetail} records to their REST DTOs.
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

    public static PriceBatchXmlResponse toBatchXmlResponse(PriceBatchDetail batch) {
        if (batch == null) {
            return null;
        }
        return new PriceBatchXmlResponse(
                batch.correlationId(),
                batch.enactorFileName(),
                batch.enactorFileName(),
                batch.batchKey(),
                batch.batchSeq(),
                batch.chunkIndex(),
                batch.filePath(),
                batch.skuCount(),
                batch.skus() == null ? List.of() : batch.skus(),
                batch.publishStatus(),
                batch.publishedAt(),
                batch.xmlContent());
    }

    public static PriceSkuDetailResponse toSkuDetailResponse(PriceSkuDetail sku) {
        if (sku == null) {
            return null;
        }
        return new PriceSkuDetailResponse(
                sku.sku(),
                sku.correlationId(),
                sku.active(),
                sku.createdAt(),
                sku.updatedAt(),
                toChannelResponse(sku.epl()),
                toChannelResponse(sku.eplf()));
    }

    private static PriceChannelDetailResponse toChannelResponse(PriceChannelDetail channel) {
        if (channel == null) {
            return null;
        }
        return new PriceChannelDetailResponse(
                channel.priceCents(),
                channel.currencyId(),
                channel.startDate(),
                channel.endDate(),
                channel.priceContext(),
                channel.revision(),
                channel.publicationState(),
                channel.publishedAt());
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
