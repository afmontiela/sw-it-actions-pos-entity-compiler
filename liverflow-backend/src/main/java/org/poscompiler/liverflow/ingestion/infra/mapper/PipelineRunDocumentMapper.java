package org.poscompiler.liverflow.ingestion.infra.mapper;

import java.util.ArrayList;
import java.util.List;

import org.bson.types.ObjectId;
import org.poscompiler.liverflow.shared.core.model.PipelineRun;
import org.poscompiler.liverflow.shared.core.model.PipelineRunStatus;
import org.springframework.stereotype.Component;

/**
 * Bidirectional mapper between the core {@link PipelineRun} aggregate (immutable records)
 * and the Mongo {@code @Document} copy under {@code persistence.model} (mutable classes
 * with getters/setters).
 *
 * <p>The only translations beyond field-by-field copy are:
 * <ul>
 *   <li>{@code Source.uploadEventId} and {@code Source.orchestratorEventId}: {@code ObjectId}
 *       (document) ↔ 24-char hex {@code String} (core) — design D2.</li>
 *   <li>{@code persistence.model.PipelineRun.Status} (nested) ↔ {@code core.model.PipelineRunStatus}
 *       (top-level) — identical constants, translated by {@code name()}.</li>
 * </ul>
 *
 * <p>Lists are copied defensively: on the way out of the {@code @Document}, {@code null}
 * is normalised to {@link List#of()} (the core record's compact constructor does the same);
 * on the way back in, the document's {@code setChunks} expects a mutable {@link ArrayList}.
 */
@Component
public class PipelineRunDocumentMapper {

    public PipelineRun toCore(org.poscompiler.liverflow.shared.persistence.model.PipelineRun doc) {
        if (doc == null) {
            return null;
        }
        return new PipelineRun(
                doc.getCorrelationId(),
                doc.getEntity(),
                toCoreSource(doc.getSource()),
                toCoreChunks(doc.getChunks()),
                toCoreCounters(doc.getCounters()),
                toCoreStatus(doc.getStatus()),
                doc.getUploadedAt(),
                doc.getDispatchedAt(),
                doc.getLastEventAt(),
                doc.getCompletedAt());
    }

    public org.poscompiler.liverflow.shared.persistence.model.PipelineRun toDocument(PipelineRun core) {
        if (core == null) {
            return null;
        }
        org.poscompiler.liverflow.shared.persistence.model.PipelineRun doc =
                new org.poscompiler.liverflow.shared.persistence.model.PipelineRun();
        doc.setCorrelationId(core.correlationId());
        doc.setEntity(core.entity());
        doc.setSource(toDocumentSource(core.source()));
        doc.setChunks(toDocumentChunks(core.chunks()));
        doc.setCounters(toDocumentCounters(core.counters()));
        doc.setStatus(toDocumentStatus(core.status()));
        doc.setUploadedAt(core.uploadedAt());
        doc.setDispatchedAt(core.dispatchedAt());
        doc.setLastEventAt(core.lastEventAt());
        doc.setCompletedAt(core.completedAt());
        return doc;
    }

    public PipelineRunStatus toCoreStatus(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Status status) {
        return status == null ? null : PipelineRunStatus.valueOf(status.name());
    }

    public org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Status toDocumentStatus(PipelineRunStatus status) {
        return status == null ? null : org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Status.valueOf(status.name());
    }

    public PipelineRun.Source toCoreSource(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Source doc) {
        if (doc == null) {
            return null;
        }
        return new PipelineRun.Source(
                doc.getBucket(),
                doc.getObjectId(),
                doc.getGeneration(),
                doc.getGcsMessageId(),
                doc.getSize(),
                doc.getMd5Hash(),
                doc.getUploadEventId() != null ? doc.getUploadEventId().toHexString() : null,
                doc.getOrchestratorEventId() != null ? doc.getOrchestratorEventId().toHexString() : null);
    }

    public org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Source toDocumentSource(PipelineRun.Source core) {
        if (core == null) {
            return null;
        }
        org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Source doc =
                new org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Source();
        doc.setBucket(core.bucket());
        doc.setObjectId(core.objectId());
        doc.setGeneration(core.generation());
        doc.setGcsMessageId(core.gcsMessageId());
        doc.setSize(core.size());
        doc.setMd5Hash(core.md5Hash());
        if (core.uploadEventId() != null) {
            doc.setUploadEventId(new ObjectId(core.uploadEventId()));
        }
        if (core.orchestratorEventId() != null) {
            doc.setOrchestratorEventId(new ObjectId(core.orchestratorEventId()));
        }
        return doc;
    }

    private List<PipelineRun.Chunk> toCoreChunks(
            List<org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Chunk> docs) {
        if (docs == null || docs.isEmpty()) {
            return List.of();
        }
        List<PipelineRun.Chunk> out = new ArrayList<>(docs.size());
        for (org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Chunk doc : docs) {
            out.add(toCoreChunk(doc));
        }
        return List.copyOf(out);
    }

    public PipelineRun.Chunk toCoreChunk(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Chunk doc) {
        if (doc == null) {
            return null;
        }
        return new PipelineRun.Chunk(
                doc.getChunkIndex(),
                doc.getTotalChunkCount(),
                doc.getStartLine(),
                doc.getEndLine(),
                doc.getFilePath(),
                doc.getMessageId());
    }

    private List<org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Chunk> toDocumentChunks(
            List<PipelineRun.Chunk> core) {
        if (core == null || core.isEmpty()) {
            return new ArrayList<>();
        }
        List<org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Chunk> out = new ArrayList<>(core.size());
        for (PipelineRun.Chunk c : core) {
            out.add(toDocumentChunk(c));
        }
        return out;
    }

    public org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Chunk toDocumentChunk(PipelineRun.Chunk core) {
        if (core == null) {
            return null;
        }
        org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Chunk doc =
                new org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Chunk();
        doc.setChunkIndex(core.chunkIndex());
        doc.setTotalChunkCount(core.totalChunkCount());
        doc.setStartLine(core.startLine());
        doc.setEndLine(core.endLine());
        doc.setFilePath(core.filePath());
        doc.setMessageId(core.messageId());
        return doc;
    }

    private PipelineRun.Counters toCoreCounters(
            org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Counters doc) {
        if (doc == null) {
            return null;
        }
        return new PipelineRun.Counters(
                doc.getExpectedItems(),
                doc.getParsed(),
                doc.getResponded(),
                doc.getAccepted(),
                doc.getDlq() != null ? doc.getDlq() : 0);
    }

    private org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Counters toDocumentCounters(
            PipelineRun.Counters core) {
        if (core == null) {
            return null;
        }
        org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Counters doc =
                new org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Counters();
        doc.setExpectedItems(core.expectedItems());
        doc.setParsed(core.parsed());
        doc.setResponded(core.responded());
        doc.setAccepted(core.accepted());
        doc.setDlq(core.dlq() != null ? core.dlq() : 0);
        return doc;
    }
}
