package org.poscompiler.liverflow.ingestion.infra.mapper;

import java.util.ArrayList;
import java.util.List;

import org.bson.types.ObjectId;
import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PipelineItemStatus;
import org.springframework.stereotype.Component;

/**
 * Bidirectional mapper between the core {@link PipelineItem} aggregate (immutable records)
 * and the Mongo {@code @Document} copy under {@code persistence.model} (mutable classes
 * with getters/setters).
 *
 * <p>The only translations beyond field-by-field copy are:
 * <ul>
 *   <li>{@code Parsed.eventId} and {@code Response.eventId}: {@code ObjectId} (document)
 *       ↔ 24-char hex {@code String} (core) — design D2.</li>
 *   <li>{@code persistence.model.PipelineItem.Status} (nested) ↔
 *       {@code core.model.PipelineItemStatus} (top-level) — identical constants, translated
 *       by {@code name()}.</li>
 * </ul>
 *
 * <p>{@code responses} list is defensively copied; the document's {@code setResponses}
 * expects a mutable {@link ArrayList}, whereas the core record exposes an immutable list
 * (normalised to {@link List#of()} when the input is {@code null} or empty).
 */
@Component
public class PipelineItemDocumentMapper {

    public PipelineItem toCore(org.poscompiler.liverflow.shared.persistence.model.PipelineItem doc) {
        if (doc == null) {
            return null;
        }
        return new PipelineItem(
                doc.getFileName(),
                doc.getCorrelationId(),
                doc.getEntity(),
                toCoreParsed(doc.getParsed()),
                toCoreResponses(doc.getResponses()),
                doc.getResponseCount(),
                toCoreStatus(doc.getStatus()),
                doc.getUpdatedAt());
    }

    public org.poscompiler.liverflow.shared.persistence.model.PipelineItem toDocument(PipelineItem core) {
        if (core == null) {
            return null;
        }
        org.poscompiler.liverflow.shared.persistence.model.PipelineItem doc =
                new org.poscompiler.liverflow.shared.persistence.model.PipelineItem();
        doc.setFileName(core.fileName());
        doc.setCorrelationId(core.correlationId());
        doc.setEntity(core.entity());
        doc.setParsed(toDocumentParsed(core.parsed()));
        doc.setResponses(toDocumentResponses(core.responses()));
        doc.setResponseCount(core.responseCount());
        doc.setStatus(toDocumentStatus(core.status()));
        doc.setUpdatedAt(core.updatedAt());
        return doc;
    }

    public PipelineItemStatus toCoreStatus(org.poscompiler.liverflow.shared.persistence.model.PipelineItem.Status status) {
        return status == null ? null : PipelineItemStatus.valueOf(status.name());
    }

    public org.poscompiler.liverflow.shared.persistence.model.PipelineItem.Status toDocumentStatus(PipelineItemStatus status) {
        return status == null ? null
                : org.poscompiler.liverflow.shared.persistence.model.PipelineItem.Status.valueOf(status.name());
    }

    public PipelineItem.Parsed toCoreParsed(org.poscompiler.liverflow.shared.persistence.model.PipelineItem.Parsed doc) {
        if (doc == null) {
            return null;
        }
        return new PipelineItem.Parsed(
                doc.getMessageId(),
                doc.getModuleName(),
                doc.getPublishedAt(),
                doc.getData(),
                doc.getEventId() != null ? doc.getEventId().toHexString() : null);
    }

    public org.poscompiler.liverflow.shared.persistence.model.PipelineItem.Parsed toDocumentParsed(PipelineItem.Parsed core) {
        if (core == null) {
            return null;
        }
        org.poscompiler.liverflow.shared.persistence.model.PipelineItem.Parsed doc =
                new org.poscompiler.liverflow.shared.persistence.model.PipelineItem.Parsed();
        doc.setMessageId(core.messageId());
        doc.setModuleName(core.moduleName());
        doc.setPublishedAt(core.publishedAt());
        doc.setData(core.data());
        if (core.eventId() != null) {
            doc.setEventId(new ObjectId(core.eventId()));
        }
        return doc;
    }

    private List<PipelineItem.Response> toCoreResponses(
            List<org.poscompiler.liverflow.shared.persistence.model.PipelineItem.Response> docs) {
        if (docs == null || docs.isEmpty()) {
            return List.of();
        }
        List<PipelineItem.Response> out = new ArrayList<>(docs.size());
        for (org.poscompiler.liverflow.shared.persistence.model.PipelineItem.Response doc : docs) {
            out.add(toCoreResponse(doc));
        }
        return List.copyOf(out);
    }

    private PipelineItem.Response toCoreResponse(org.poscompiler.liverflow.shared.persistence.model.PipelineItem.Response doc) {
        if (doc == null) {
            return null;
        }
        return new PipelineItem.Response(
                doc.getMessageId(),
                doc.getPublishedAt(),
                doc.getAcceptedCount(),
                doc.getEventId() != null ? doc.getEventId().toHexString() : null);
    }

    private List<org.poscompiler.liverflow.shared.persistence.model.PipelineItem.Response> toDocumentResponses(
            List<PipelineItem.Response> core) {
        if (core == null || core.isEmpty()) {
            return new ArrayList<>();
        }
        List<org.poscompiler.liverflow.shared.persistence.model.PipelineItem.Response> out = new ArrayList<>(core.size());
        for (PipelineItem.Response r : core) {
            out.add(toDocumentResponse(r));
        }
        return out;
    }

    public org.poscompiler.liverflow.shared.persistence.model.PipelineItem.Response toDocumentResponse(
            PipelineItem.Response core) {
        if (core == null) {
            return null;
        }
        org.poscompiler.liverflow.shared.persistence.model.PipelineItem.Response doc =
                new org.poscompiler.liverflow.shared.persistence.model.PipelineItem.Response();
        doc.setMessageId(core.messageId());
        doc.setPublishedAt(core.publishedAt());
        doc.setAcceptedCount(core.acceptedCount());
        if (core.eventId() != null) {
            doc.setEventId(new ObjectId(core.eventId()));
        }
        return doc;
    }
}
