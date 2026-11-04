package org.poscompiler.liverflow.ingestion.core.service;

import java.util.List;
import java.util.Optional;

import org.poscompiler.liverflow.shared.core.model.ParsedXmlData;
import org.poscompiler.liverflow.shared.core.model.PipelineEvent;
import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PipelineItemStatus;
import org.poscompiler.liverflow.shared.core.model.PipelineRun;
import org.poscompiler.liverflow.shared.core.model.PipelineRunStatus;
import org.poscompiler.liverflow.shared.core.model.ResponseAck;
import org.poscompiler.liverflow.shared.core.model.UploadInfo;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.DlqResult;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.GcsUploadResult;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.MessagingResponseResult;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.MessagingResponseResult.IfResponseAdded;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.NoOpResult;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.OrchestratorResult;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.ParserOutputResult;

/**
 * Pure domain projection: given a {@link PipelineEvent} and the {@link
 * PipelineProjectionContext} pre-loaded by the adapter, decides what the aggregate update
 * should be. Zero side effects, zero I/O, zero framework dependencies — the Fase 1 test
 * guard {@code CoreNoFrameworkImportsTest} enforces this architecturally.
 *
 * <p>Entry points:
 * <ul>
 *   <li>{@link #project(PipelineEvent, PipelineProjectionContext)} — main dispatch over
 *       {@link org.poscompiler.liverflow.shared.core.model.PipelineStage}, returning one of the
 *       sealed {@link PipelineProjectionResult} variants.</li>
 *   <li>{@link #nextItemStatusAfterResponse(PipelineItem, int)} — helper for the response
 *       branch, called by the adapter AFTER the push + readback so the status depends on
 *       the post-push state of the item.</li>
 *   <li>{@link #reconcileRunStatus(PipelineRun)} — helper called by the adapter AFTER the
 *       counter increments; the adapter applies the returned status only if present.</li>
 * </ul>
 *
 * <p>Stateless and thread-safe: all methods are deterministic functions of their inputs.
 * The Spring bean is wired in {@code persistence.PipelineProjectionConfig} (design D6)
 * because the class itself cannot carry {@code @Component} / {@code @Service} under the
 * core guard.
 */
public final class PipelineProjection {

    /** Shared attribute keys for GCS / orchestrator source metadata. */
    private static final String ATTR_GCS_MESSAGE_ID = "x-gcs-message-id";
    private static final String ATTR_SOURCE_BUCKET = "x-source-bucket";
    private static final String ATTR_SOURCE_OBJECT_ID = "x-source-object-id";
    private static final String ATTR_SOURCE_GENERATION = "x-source-generation";

    public PipelineProjection() {
        // No-op; stateless class.
    }

    /**
     * Dispatch on {@link PipelineEvent#stage()} and return the aggregate-level intent for
     * the adapter to execute. Pre-loaded Mongo readbacks and parsed payloads arrive via
     * {@code context}; the projection itself never contacts Mongo nor parses raw bytes.
     *
     * @throws IllegalStateException when the enum gains a new constant that is not
     *                               covered here — same contract as the adapter's own
     *                               switch pre-refactor.
     */
    public PipelineProjectionResult project(PipelineEvent event, PipelineProjectionContext context) {
        return switch (event.stage()) {
            case GCS_UPLOAD -> projectGcsUpload(event);
            case ORCHESTRATOR -> projectOrchestrator(event, context);
            case WORKER_MESSAGING_REQUEST -> projectParserOutput(event, context);
            case WORKER_MESSAGING_RESPONSE -> projectMessagingResponse(event, context);
            case DLQ -> projectDlq(event);
        };
    }

    // -- GCS upload ---------------------------------------------------------------------

    private PipelineProjectionResult projectGcsUpload(PipelineEvent event) {
        if (event.id() == null) {
            throw new IllegalArgumentException(
                    "GCS_UPLOAD event must have a non-null id (adapter must persist before projection). messageId="
                            + event.messageId());
        }
        return new GcsUploadResult(event.messageId(), event.id());
    }

    // -- Orchestrator -------------------------------------------------------------------

    private PipelineProjectionResult projectOrchestrator(PipelineEvent event,
                                                         PipelineProjectionContext context) {
        String correlationId = event.correlationId();
        if (correlationId == null) {
            return new NoOpResult("orchestrator event without correlationId");
        }
        var attrs = event.attributes() == null ? java.util.Map.<String, String>of() : event.attributes();
        String gcsMessageId = attrs.get(ATTR_GCS_MESSAGE_ID);
        String bucket = attrs.get(ATTR_SOURCE_BUCKET);
        String objectId = attrs.get(ATTR_SOURCE_OBJECT_ID);
        String generation = attrs.get(ATTR_SOURCE_GENERATION);

        PipelineRun.Chunk chunk = context.orchestratorChunk().orElse(null);
        if ((bucket == null || objectId == null) && chunk != null && chunk.filePath() != null) {
            String[] parsedGs = parseGsFilePath(chunk.filePath());
            if (parsedGs != null) {
                if (bucket == null) {
                    bucket = parsedGs[0];
                }
                if (objectId == null) {
                    objectId = parsedGs[1];
                }
            }
        }

        Optional<UploadInfo> uploadInfo = context.uploadInfo();
        if (gcsMessageId == null) {
            gcsMessageId = uploadInfo.map(UploadInfo::gcsMessageId).orElse(null);
        }
        if (generation == null) {
            generation = uploadInfo.map(UploadInfo::generation).orElse(null);
        }

        String entity = inferEntityFromObjectId(objectId);
        if (entity == null) {
            entity = inferEntityFromListener(event.listener());
        }

        Long size = uploadInfo.map(UploadInfo::size).orElse(null);
        String md5Hash = uploadInfo.map(UploadInfo::md5Hash).orElse(null);
        String uploadEventId = uploadInfo.map(UploadInfo::eventId).orElse(null);
        java.time.Instant uploadedAt = uploadInfo.map(UploadInfo::publishTime)
                .orElse(event.publishTime());

        PipelineRun.Source source = new PipelineRun.Source(
                bucket,
                objectId,
                generation,
                gcsMessageId,
                size,
                md5Hash,
                uploadEventId,
                event.id());

        PipelineRun currentRun = context.currentRun().orElse(null);
        boolean duplicateChunk = isDuplicateChunk(currentRun, chunk);
        int expectedItemsInc = (!duplicateChunk
                && chunk != null
                && chunk.startLine() != null
                && chunk.endLine() != null
                && chunk.endLine() >= chunk.startLine())
                ? (chunk.endLine() - chunk.startLine() + 1)
                : 0;

        if (entity == null && currentRun != null) {
            entity = currentRun.entity();
        }
        PipelineRunStatus nextStatus = (currentRun != null
                && currentRun.status() != null
                && currentRun.status() != PipelineRunStatus.DISPATCHED)
                ? currentRun.status()
                : PipelineRunStatus.DISPATCHED;

        return new OrchestratorResult(
                correlationId,
                entity,
                source,
                chunk,
                uploadedAt,
                event.publishTime(),
                event.publishTime(),
                expectedItemsInc,
                nextStatus);
    }

    /**
     * Parses a {@code gs://<bucket>/<objectId>} URI into a two-element array
     * {@code [bucket, objectId]}, or returns {@code null} if the path does not match.
     */
    private String[] parseGsFilePath(String filePath) {
        if (filePath == null || !filePath.startsWith("gs://")) {
            return null;
        }
        String withoutScheme = filePath.substring("gs://".length());
        int slash = withoutScheme.indexOf('/');
        if (slash <= 0 || slash >= withoutScheme.length() - 1) {
            return null;
        }
        String bucket = withoutScheme.substring(0, slash);
        String objectId = withoutScheme.substring(slash + 1);
        return new String[]{bucket, objectId};
    }

    private boolean isDuplicateChunk(PipelineRun currentRun, PipelineRun.Chunk incoming) {
        if (currentRun == null || incoming == null || currentRun.chunks() == null) {
            return false;
        }
        for (PipelineRun.Chunk existing : currentRun.chunks()) {
            if (existing == null) {
                continue;
            }
            if (incoming.messageId() != null
                    && incoming.messageId().equals(existing.messageId())) {
                return true;
            }
            if (incoming.chunkIndex() != null
                    && incoming.chunkIndex().equals(existing.chunkIndex())) {
                return true;
            }
        }
        return false;
    }

    // -- Parser output (worker-messaging-request) ---------------------------------------

    private PipelineProjectionResult projectParserOutput(PipelineEvent event,
                                                         PipelineProjectionContext context) {
        String fileName = event.fileName();
        if (fileName == null) {
            return new NoOpResult("worker-messaging-request event without fileName");
        }
        String correlationId = event.correlationId();
        ParsedXmlData parsedXml = context.parsedXml().orElse(new ParsedXmlData(null, java.util.Map.of()));
        PipelineItem.Parsed parsed = new PipelineItem.Parsed(
                event.messageId(),
                event.moduleName(),
                event.publishTime(),
                parsedXml.data(),
                event.id());

        PipelineItem current = context.currentItem().orElse(null);
        PipelineItemStatus nextStatus;
        if (current != null && current.status() == PipelineItemStatus.PARSED_PENDING) {
            nextStatus = PipelineItemStatus.ACCEPTED;
        } else if (current != null && current.status() == PipelineItemStatus.ACCEPTED) {
            nextStatus = PipelineItemStatus.ACCEPTED;
        } else {
            nextStatus = PipelineItemStatus.PARSED;
        }

        String resolvedEntity = resolveParsedEntity(parsedXml);

        return new ParserOutputResult(
                fileName,
                correlationId,
                resolvedEntity,
                parsed,
                nextStatus,
                event.publishTime());
    }

    private String resolveParsedEntity(ParsedXmlData parsedXml) {
        if (parsedXml == null) {
            return null;
        }
        String entity = parsedXml.entity();
        if ("Batch".equalsIgnoreCase(entity) && parsedXml.data() != null) {
            Object itemEl = parsedXml.data().get("itemElement");
            if (itemEl instanceof String itemElement && !itemElement.isBlank()) {
                return "productPrice".equalsIgnoreCase(itemElement) ? "prices" : itemElement;
            }
        }
        return entity;
    }

    // -- Messaging response -------------------------------------------------------------

    private PipelineProjectionResult projectMessagingResponse(PipelineEvent event,
                                                              PipelineProjectionContext context) {
        String fileName = event.fileName();
        if (fileName == null) {
            return new NoOpResult("worker-messaging-response event without fileName");
        }
        String correlationId = event.correlationId();
        int acceptedCount = context.responseAck()
                .map(ResponseAck::acceptedCount)
                .orElse(0);

        PipelineItem.Response response = new PipelineItem.Response(
                event.messageId(),
                event.publishTime(),
                acceptedCount,
                event.id());

        IfResponseAdded ifAdded = new IfResponseAdded(
                1,
                acceptedCount,
                correlationId != null,
                event.publishTime());

        return new MessagingResponseResult(
                fileName,
                response,
                correlationId,
                event.publishTime(),
                ifAdded);
    }

    // -- Dead-Letter Queue (DLQ) --------------------------------------------------------

    private PipelineProjectionResult projectDlq(PipelineEvent event) {
        String correlationId = event.correlationId();
        if (correlationId == null || correlationId.isBlank()) {
            return new NoOpResult("dlq event without correlationId");
        }
        String entity = event.moduleName();
        if (entity == null || entity.isBlank()) {
            entity = inferEntityFromListener(event.listener());
        }
        return new DlqResult(
                correlationId,
                entity,
                event.publishTime());
    }

    // -- Helpers (public: adapter calls them for post-write status decisions) -----------

    /**
     * Decide the next status of a {@link PipelineItem} after a response push + readback.
     * Pure function of the post-push state and the response's {@code acceptedCount}.
     *
     * <ul>
     *   <li>{@code parsed == null} → {@link PipelineItemStatus#PARSED_PENDING} (response
     *       arrived before parse).</li>
     *   <li>{@code acceptedCount > 0} → {@link PipelineItemStatus#ACCEPTED}.</li>
     *   <li>{@code acceptedCount == 0} → {@link PipelineItemStatus#REJECTED}.</li>
     * </ul>
     *
     * @throws NullPointerException if {@code itemPostPush} is null.
     */
    public PipelineItemStatus nextItemStatusAfterResponse(PipelineItem itemPostPush, int acceptedCount) {
        if (itemPostPush.parsed() == null) {
            return PipelineItemStatus.PARSED_PENDING;
        }
        return acceptedCount > 0 ? PipelineItemStatus.ACCEPTED : PipelineItemStatus.REJECTED;
    }

    /**
     * Compute the terminal status of a {@link PipelineRun} after a counter increment.
     * Returns {@link Optional#empty()} when reconciliation is premature (counters not
     * fully populated or {@code responded < expectedItems}); otherwise returns the
     * {@code COMPLETED} / {@code PARTIAL} status that the adapter should {@code $set}.
     *
     * <p>For batch-based entities ({@code prices} / {@code productPrice}), {@code expectedItems}
     * reflects lines in the {@code .dat} file while {@code parsed} and {@code responded} count
     * XML batches. Batch runs reconcile once all declared chunks have arrived and
     * {@code parsed > 0 && responded >= parsed}, transitioning to {@code COMPLETED} when
     * {@code accepted >= parsed} or {@code PARTIAL} when any batch failed ({@code accepted < parsed}).
     */
    public Optional<PipelineRunStatus> reconcileRunStatus(PipelineRun run) {
        if (run == null || run.counters() == null) {
            return Optional.empty();
        }
        PipelineRun.Counters c = run.counters();
        if (isBatchEntity(run.entity())) {
            int parsed = c.parsed() == null ? 0 : c.parsed();
            int responded = c.responded() == null ? 0 : c.responded();
            int accepted = c.accepted() == null ? 0 : c.accepted();
            if ((run.status() == PipelineRunStatus.COMPLETED || run.status() == PipelineRunStatus.PARTIAL)
                    && parsed > responded) {
                return Optional.of(PipelineRunStatus.IN_PROGRESS);
            }
            if (!allExpectedChunksReceived(run)) {
                return Optional.empty();
            }
            if (parsed <= 0 || responded < parsed) {
                return Optional.empty();
            }
            return Optional.of(accepted >= parsed
                    ? PipelineRunStatus.COMPLETED
                    : PipelineRunStatus.PARTIAL);
        }
        Integer expected = c.expectedItems();
        if (expected == null || expected <= 0) {
            return Optional.empty();
        }
        int responded = c.responded() == null ? 0 : c.responded();
        int accepted = c.accepted() == null ? 0 : c.accepted();
        if (responded < expected) {
            return Optional.empty();
        }
        return Optional.of(accepted >= expected
                ? PipelineRunStatus.COMPLETED
                : PipelineRunStatus.PARTIAL);
    }

    private boolean isBatchEntity(String entity) {
        return "prices".equalsIgnoreCase(entity) || "productPrice".equalsIgnoreCase(entity);
    }

    private boolean allExpectedChunksReceived(PipelineRun run) {
        List<PipelineRun.Chunk> chunks = run.chunks();
        if (chunks == null || chunks.isEmpty()) {
            return true;
        }
        int maxTotalChunks = 0;
        for (PipelineRun.Chunk chunk : chunks) {
            if (chunk != null && chunk.totalChunkCount() != null && chunk.totalChunkCount() > maxTotalChunks) {
                maxTotalChunks = chunk.totalChunkCount();
            }
        }
        if (maxTotalChunks <= 1) {
            return true;
        }
        return chunks.size() >= maxTotalChunks;
    }

    // -- Pure helpers -------------------------------------------------------------------

    /**
     * Infer the entity name from a GCS {@code objectId}. Mirrors the pre-refactor
     * behaviour of {@code PipelineRunService.inferEntityFromObjectId}: takes the prefix
     * before the first {@code '/'} (e.g. {@code "exrates/abc.dat" → "exrates"}); returns
     * the input unchanged when there is no slash; returns {@code null} on null input.
     */
    private String inferEntityFromObjectId(String objectId) {
        if (objectId == null) {
            return null;
        }
        int slash = objectId.indexOf('/');
        return slash > 0 ? objectId.substring(0, slash) : objectId;
    }

    private String inferEntityFromListener(String listener) {
        if (listener == null) {
            return null;
        }
        String prefix = "orchestrator-";
        if (listener.startsWith(prefix) && listener.length() > prefix.length()) {
            String suffix = listener.substring(prefix.length());
            if (suffix.endsWith("-dlq") && suffix.length() > "-dlq".length()) {
                suffix = suffix.substring(0, suffix.length() - "-dlq".length());
            }
            return suffix;
        }
        return null;
    }
}
