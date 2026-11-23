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
                toCoreControl(doc.getControl()),
                toCoreParserTelemetry(doc.getParserTelemetry()),
                toCoreWorkerPersistence(doc.getWorkerPersistence()),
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
        doc.setControl(toDocumentControl(core.control()));
        doc.setParserTelemetry(toDocumentParserTelemetry(core.parserTelemetry()));
        doc.setWorkerPersistence(toDocumentWorkerPersistence(core.workerPersistence()));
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
                doc.getType(),
                doc.getUri(),
                doc.getBucket(),
                doc.getObjectId(),
                doc.getGeneration(),
                doc.getGcsMessageId(),
                doc.getSize(),
                doc.getMd5Hash(),
                toCoreBigQuerySource(doc.getBigQuery()),
                doc.getUploadEventId() != null ? doc.getUploadEventId().toHexString() : null,
                doc.getOrchestratorEventId() != null ? doc.getOrchestratorEventId().toHexString() : null);
    }

    public org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Source toDocumentSource(PipelineRun.Source core) {
        if (core == null) {
            return null;
        }
        org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Source doc =
                new org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Source();
        doc.setType(core.type());
        doc.setUri(core.uri());
        doc.setBucket(core.bucket());
        doc.setObjectId(core.objectId());
        doc.setGeneration(core.generation());
        doc.setGcsMessageId(core.gcsMessageId());
        doc.setSize(core.size());
        doc.setMd5Hash(core.md5Hash());
        doc.setBigQuery(toDocumentBigQuerySource(core.bigQuery()));
        if (core.uploadEventId() != null && ObjectId.isValid(core.uploadEventId())) {
            doc.setUploadEventId(new ObjectId(core.uploadEventId()));
        }
        if (core.orchestratorEventId() != null && ObjectId.isValid(core.orchestratorEventId())) {
            doc.setOrchestratorEventId(new ObjectId(core.orchestratorEventId()));
        }
        return doc;
    }

    public PipelineRun.BigQuerySource toCoreBigQuerySource(
            org.poscompiler.liverflow.shared.persistence.model.PipelineRun.BigQuerySource doc) {
        if (doc == null) {
            return null;
        }
        return new PipelineRun.BigQuerySource(
                doc.getProjectId(),
                doc.getDataset(),
                doc.getViewName(),
                doc.getJobId(),
                doc.getQueryTimestamp(),
                doc.getFilterCriteria());
    }

    public org.poscompiler.liverflow.shared.persistence.model.PipelineRun.BigQuerySource toDocumentBigQuerySource(
            PipelineRun.BigQuerySource core) {
        if (core == null) {
            return null;
        }
        org.poscompiler.liverflow.shared.persistence.model.PipelineRun.BigQuerySource doc =
                new org.poscompiler.liverflow.shared.persistence.model.PipelineRun.BigQuerySource();
        doc.setProjectId(core.projectId());
        doc.setDataset(core.dataset());
        doc.setViewName(core.viewName());
        doc.setJobId(core.jobId());
        doc.setQueryTimestamp(core.queryTimestamp());
        doc.setFilterCriteria(core.filterCriteria());
        return doc;
    }

    public PipelineRun.Control toCoreControl(
            org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Control doc) {
        if (doc == null) {
            return null;
        }
        return new PipelineRun.Control(
                doc.getHeaderRaw(),
                doc.getExpectedRecords(),
                doc.getPhysicalRecords(),
                doc.getMatches(),
                doc.getDiscrepancy(),
                doc.getStatus(),
                doc.getTotalChunkCount(),
                doc.getEventId() != null ? doc.getEventId().toHexString() : null);
    }

    public org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Control toDocumentControl(
            PipelineRun.Control core) {
        if (core == null) {
            return null;
        }
        org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Control doc =
                new org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Control();
        doc.setHeaderRaw(core.headerRaw());
        doc.setExpectedRecords(core.expectedRecords());
        doc.setPhysicalRecords(core.physicalRecords());
        doc.setMatches(core.matches());
        doc.setDiscrepancy(core.discrepancy());
        doc.setStatus(core.status());
        doc.setTotalChunkCount(core.totalChunkCount());
        if (core.eventId() != null && ObjectId.isValid(core.eventId())) {
            doc.setEventId(new ObjectId(core.eventId()));
        }
        return doc;
    }

    public PipelineRun.ParserTelemetry toCoreParserTelemetry(
            org.poscompiler.liverflow.shared.persistence.model.PipelineRun.ParserTelemetry doc) {
        if (doc == null) {
            return null;
        }
        List<PipelineRun.ErrorSample> errors = new ArrayList<>();
        if (doc.getErrorsSample() != null) {
            for (org.poscompiler.liverflow.shared.persistence.model.PipelineRun.ErrorSample e : doc.getErrorsSample()) {
                if (e != null) {
                    errors.add(new PipelineRun.ErrorSample(
                            e.getChunkIndex(),
                            e.getLine(),
                            e.getRecordKey(),
                            e.getErrorCode(),
                            e.getMessage()));
                }
            }
        }
        List<String> eventIds = new ArrayList<>();
        if (doc.getEventIds() != null) {
            for (ObjectId id : doc.getEventIds()) {
                if (id != null) {
                    eventIds.add(id.toHexString());
                }
            }
        }
        return new PipelineRun.ParserTelemetry(
                doc.getExpectedChunkRecords(),
                doc.getRecordsRead(),
                doc.getRecordsValidFormat(),
                doc.getRecordsInvalidFormat(),
                doc.getRecordsFilteredOut(),
                doc.getCompletedChunks(),
                doc.getProcessedChunkIndices() != null ? List.copyOf(doc.getProcessedChunkIndices()) : List.of(),
                List.copyOf(errors),
                List.copyOf(eventIds));
    }

    public org.poscompiler.liverflow.shared.persistence.model.PipelineRun.ParserTelemetry toDocumentParserTelemetry(
            PipelineRun.ParserTelemetry core) {
        if (core == null) {
            return null;
        }
        org.poscompiler.liverflow.shared.persistence.model.PipelineRun.ParserTelemetry doc =
                new org.poscompiler.liverflow.shared.persistence.model.PipelineRun.ParserTelemetry();
        doc.setExpectedChunkRecords(core.expectedChunkRecords());
        doc.setRecordsRead(core.recordsRead());
        doc.setRecordsValidFormat(core.recordsValidFormat());
        doc.setRecordsInvalidFormat(core.recordsInvalidFormat());
        doc.setRecordsFilteredOut(core.recordsFilteredOut());
        doc.setCompletedChunks(core.completedChunks());
        doc.setProcessedChunkIndices(core.processedChunkIndices() != null
                ? new ArrayList<>(core.processedChunkIndices())
                : new ArrayList<>());
        List<org.poscompiler.liverflow.shared.persistence.model.PipelineRun.ErrorSample> errors = new ArrayList<>();
        if (core.errorsSample() != null) {
            for (PipelineRun.ErrorSample e : core.errorsSample()) {
                if (e != null) {
                    org.poscompiler.liverflow.shared.persistence.model.PipelineRun.ErrorSample ed =
                            new org.poscompiler.liverflow.shared.persistence.model.PipelineRun.ErrorSample();
                    ed.setChunkIndex(e.chunkIndex());
                    ed.setLine(e.line());
                    ed.setRecordKey(e.recordKey());
                    ed.setErrorCode(e.errorCode());
                    ed.setMessage(e.message());
                    errors.add(ed);
                }
            }
        }
        doc.setErrorsSample(errors);
        List<ObjectId> eventIds = new ArrayList<>();
        if (core.eventIds() != null) {
            for (String hex : core.eventIds()) {
                if (hex != null && ObjectId.isValid(hex)) {
                    eventIds.add(new ObjectId(hex));
                }
            }
        }
        doc.setEventIds(eventIds);
        return doc;
    }

    public PipelineRun.WorkerPersistence toCoreWorkerPersistence(
            org.poscompiler.liverflow.shared.persistence.model.PipelineRun.WorkerPersistence doc) {
        if (doc == null) {
            return null;
        }
        List<PipelineRun.PersistedBatch> batches = new ArrayList<>();
        if (doc.getBatches() != null) {
            for (org.poscompiler.liverflow.shared.persistence.model.PipelineRun.PersistedBatch b : doc.getBatches()) {
                if (b != null) {
                    batches.add(new PipelineRun.PersistedBatch(
                            b.getChunkIndex(),
                            b.getBatchSeq(),
                            b.getBatchKey(),
                            b.getFileName(),
                            b.getRecordCount()));
                }
            }
        }
        List<String> eventIds = new ArrayList<>();
        if (doc.getEventIds() != null) {
            for (ObjectId id : doc.getEventIds()) {
                if (id != null) {
                    eventIds.add(id.toHexString());
                }
            }
        }
        return new PipelineRun.WorkerPersistence(
                doc.getStateCollection(),
                doc.getBatchesCollection(),
                doc.getRecordsEvaluated(),
                doc.getRecordsInserted(),
                doc.getRecordsUpdated(),
                doc.getRecordsUnchanged(),
                doc.getRecordsDbError(),
                doc.getRecordsToEmit(),
                doc.getBatchesSaved(),
                doc.getCompletedChunks(),
                doc.getProcessedChunkIndices() != null ? List.copyOf(doc.getProcessedChunkIndices()) : List.of(),
                List.copyOf(batches),
                List.copyOf(eventIds));
    }

    public org.poscompiler.liverflow.shared.persistence.model.PipelineRun.WorkerPersistence toDocumentWorkerPersistence(
            PipelineRun.WorkerPersistence core) {
        if (core == null) {
            return null;
        }
        org.poscompiler.liverflow.shared.persistence.model.PipelineRun.WorkerPersistence doc =
                new org.poscompiler.liverflow.shared.persistence.model.PipelineRun.WorkerPersistence();
        doc.setStateCollection(core.stateCollection());
        doc.setBatchesCollection(core.batchesCollection());
        doc.setRecordsEvaluated(core.recordsEvaluated());
        doc.setRecordsInserted(core.recordsInserted());
        doc.setRecordsUpdated(core.recordsUpdated());
        doc.setRecordsUnchanged(core.recordsUnchanged());
        doc.setRecordsDbError(core.recordsDbError());
        doc.setRecordsToEmit(core.recordsToEmit());
        doc.setBatchesSaved(core.batchesSaved());
        doc.setCompletedChunks(core.completedChunks());
        doc.setProcessedChunkIndices(core.processedChunkIndices() != null
                ? new ArrayList<>(core.processedChunkIndices())
                : new ArrayList<>());
        List<org.poscompiler.liverflow.shared.persistence.model.PipelineRun.PersistedBatch> batches = new ArrayList<>();
        if (core.batches() != null) {
            for (PipelineRun.PersistedBatch b : core.batches()) {
                if (b != null) {
                    org.poscompiler.liverflow.shared.persistence.model.PipelineRun.PersistedBatch bd =
                            new org.poscompiler.liverflow.shared.persistence.model.PipelineRun.PersistedBatch();
                    bd.setChunkIndex(b.chunkIndex());
                    bd.setBatchSeq(b.batchSeq());
                    bd.setBatchKey(b.batchKey());
                    bd.setFileName(b.fileName());
                    bd.setRecordCount(b.recordCount());
                    batches.add(bd);
                }
            }
        }
        doc.setBatches(batches);
        List<ObjectId> eventIds = new ArrayList<>();
        if (core.eventIds() != null) {
            for (String hex : core.eventIds()) {
                if (hex != null && ObjectId.isValid(hex)) {
                    eventIds.add(new ObjectId(hex));
                }
            }
        }
        doc.setEventIds(eventIds);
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
