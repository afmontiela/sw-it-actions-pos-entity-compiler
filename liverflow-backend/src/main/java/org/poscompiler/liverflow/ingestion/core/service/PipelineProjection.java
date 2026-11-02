package org.poscompiler.liverflow.ingestion.core.service;

import java.util.Optional;

import org.poscompiler.liverflow.shared.core.model.ParsedXmlData;
import org.poscompiler.liverflow.shared.core.model.PipelineEvent;
import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PipelineItemStatus;
import org.poscompiler.liverflow.shared.core.model.PipelineRun;
import org.poscompiler.liverflow.shared.core.model.PipelineRunStatus;
import org.poscompiler.liverflow.shared.core.model.ResponseAck;
import org.poscompiler.liverflow.shared.core.model.UploadInfo;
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
        String entity = inferEntityFromObjectId(objectId);

        Optional<UploadInfo> uploadInfo = context.uploadInfo();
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

        PipelineRun.Chunk chunk = context.orchestratorChunk().orElse(null);
        int expectedItemsInc = (chunk != null
                && chunk.startLine() != null
                && chunk.endLine() != null)
                ? (chunk.endLine() - chunk.startLine() + 1)
                : 0;

        return new OrchestratorResult(
                correlationId,
                entity,
                source,
                chunk,
                uploadedAt,
                event.publishTime(),
                event.publishTime(),
                expectedItemsInc,
                PipelineRunStatus.DISPATCHED);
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

        return new ParserOutputResult(
                fileName,
                correlationId,
                parsedXml.entity(),
                parsed,
                nextStatus,
                event.publishTime());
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
     * <ul>
     *   <li>{@code counters == null || expectedItems == null || expectedItems <= 0} →
     *       empty.</li>
     *   <li>{@code responded < expectedItems} → empty (wait for more responses).</li>
     *   <li>{@code accepted >= expectedItems} → {@code COMPLETED}.</li>
     *   <li>otherwise → {@code PARTIAL} (all responses in but not all accepted).</li>
     * </ul>
     */
    public Optional<PipelineRunStatus> reconcileRunStatus(PipelineRun run) {
        if (run == null || run.counters() == null) {
            return Optional.empty();
        }
        PipelineRun.Counters c = run.counters();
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
}
