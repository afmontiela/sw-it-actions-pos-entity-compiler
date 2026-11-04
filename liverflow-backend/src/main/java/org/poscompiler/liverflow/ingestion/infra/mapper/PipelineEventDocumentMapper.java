package org.poscompiler.liverflow.ingestion.infra.mapper;

import org.bson.types.ObjectId;
import org.poscompiler.liverflow.shared.core.model.PipelineEvent;
import org.poscompiler.liverflow.shared.core.model.PipelineStage;
import org.springframework.stereotype.Component;

/**
 * Bidirectional mapper between the core {@link PipelineEvent} record and the Mongo
 * {@code @Document} copy under {@code persistence.model}. Fase 3 extracts this logic
 * (previously inline in {@code PipelineRunService}) so the adapter — and only the adapter
 * — speaks Mongo, while the core aggregate stays framework-free.
 *
 * <p>The only translations beyond field-by-field copy are:
 * <ul>
 *   <li>{@code ObjectId id} ↔ 24-char hex {@code String id} (design D2)</li>
 *   <li>{@code persistence.model.PipelineStage} ↔ {@code core.model.PipelineStage} (both
 *       enums have identical constants in identical order; translated by {@code name()})</li>
 * </ul>
 *
 * <p>Null-safe on both directions ({@code null} → {@code null}). The adapter is
 * responsible for passing a brand-new {@code @Document} (not {@code null}) when it needs
 * to populate for insert.
 */
@Component
public class PipelineEventDocumentMapper {

    public PipelineEvent toCore(org.poscompiler.liverflow.shared.persistence.model.PipelineEvent doc) {
        if (doc == null) {
            return null;
        }
        return new PipelineEvent(
                doc.getId() != null ? doc.getId().toHexString() : null,
                doc.getListener(),
                toCoreStage(doc.getStage()),
                doc.getMessageId(),
                doc.getCorrelationId(),
                doc.getFileName(),
                doc.getModuleName(),
                doc.getAttributes(),
                doc.getPayloadRaw(),
                doc.getPublishTime(),
                doc.getReceivedAt(),
                doc.getRepublishedAt(),
                doc.getRepublishedMessageId(),
                doc.getRepublishCount() != null ? doc.getRepublishCount() : 0);
    }

    public org.poscompiler.liverflow.shared.persistence.model.PipelineEvent toDocument(PipelineEvent core) {
        if (core == null) {
            return null;
        }
        org.poscompiler.liverflow.shared.persistence.model.PipelineEvent doc =
                new org.poscompiler.liverflow.shared.persistence.model.PipelineEvent();
        if (core.id() != null) {
            doc.setId(new ObjectId(core.id()));
        }
        doc.setListener(core.listener());
        doc.setStage(toDocumentStage(core.stage()));
        doc.setMessageId(core.messageId());
        doc.setCorrelationId(core.correlationId());
        doc.setFileName(core.fileName());
        doc.setModuleName(core.moduleName());
        doc.setAttributes(core.attributes());
        doc.setPayloadRaw(core.payloadRaw());
        doc.setPublishTime(core.publishTime());
        doc.setReceivedAt(core.receivedAt());
        doc.setRepublishedAt(core.republishedAt());
        doc.setRepublishedMessageId(core.republishedMessageId());
        doc.setRepublishCount(core.republishCount());
        return doc;
    }

    public PipelineStage toCoreStage(org.poscompiler.liverflow.shared.persistence.model.PipelineStage stage) {
        return stage == null ? null : PipelineStage.valueOf(stage.name());
    }

    public org.poscompiler.liverflow.shared.persistence.model.PipelineStage toDocumentStage(PipelineStage stage) {
        return stage == null ? null : org.poscompiler.liverflow.shared.persistence.model.PipelineStage.valueOf(stage.name());
    }
}
