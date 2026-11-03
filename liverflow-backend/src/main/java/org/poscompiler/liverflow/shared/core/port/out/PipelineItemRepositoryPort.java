package org.poscompiler.liverflow.shared.core.port.out;

import java.util.Optional;

import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PipelineItemStatus;
import org.poscompiler.liverflow.shared.core.port.in.ItemListCriteria;
import org.poscompiler.liverflow.shared.core.port.in.PageOf;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult;

/**
 * Outbound port — persistence of {@link PipelineItem} aggregates.
 */
public interface PipelineItemRepositoryPort {

    /**
     * Look up an item by its {@code fileName} (matches either legacy {@code _id == fileName}
     * or {@code fileName == fileName} ordered by most recent {@code updatedAt} DESC).
     */
    Optional<PipelineItem> findById(String fileName);

    /**
     * Look up an item scoped to a specific run by its composite identity
     * {@code "{correlationId}:{fileName}"}, falling back to legacy documents where
     * {@code _id == fileName} and {@code correlationId == correlationId}.
     */
    default Optional<PipelineItem> findByCorrelationIdAndFileName(String correlationId, String fileName) {
        return findById(fileName);
    }

    /**
     * Upsert an item from a parser-output projection result using composite key
     * {@code _id = "{correlationId}:{fileName}"} and persisting {@code fileName} as an
     * explicit field.
     */
    void upsertFromParserOutput(PipelineProjectionResult.ParserOutputResult result);

    /**
     * Atomic push of a new response, deduplicating by {@code response.messageId} under
     * composite key {@code _id = "{correlationId}:{fileName}"}.
     */
    boolean appendResponseIfAbsent(PipelineProjectionResult.MessagingResponseResult result);

    /**
     * Set {@code status} atomically by {@code fileName}.
     */
    void updateStatus(String fileName, PipelineItemStatus status);

    /**
     * Set {@code status} atomically scoped to {@code correlationId} and {@code fileName}.
     */
    default void updateStatus(String correlationId, String fileName, PipelineItemStatus status) {
        updateStatus(fileName, status);
    }

    /**
     * Paginated listing of items belonging to a specific run.
     */
    PageOf<PipelineItem> findItemsByRun(String correlationId, ItemListCriteria criteria);

    /**
     * Ensure a {@link PipelineItem} exists for a batch discovered in {@code priceBatches}
     * during reconciliation when its {@code worker-messaging-request} was not yet observed.
     *
     * @param batch summary read from {@code priceBatches}
     * @return {@code true} if the item did not yet have a {@code parsed} subdocument and was populated
     */
    default boolean ensureFromPriceBatchSummary(PriceParserReadRepositoryPort.PriceBatchSummary batch) {
        return false;
    }
}
