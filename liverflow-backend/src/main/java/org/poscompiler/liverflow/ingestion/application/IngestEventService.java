package org.poscompiler.liverflow.ingestion.application;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import javax.xml.parsers.DocumentBuilderFactory;

import org.poscompiler.liverflow.shared.core.model.IncomingMessage;
import org.poscompiler.liverflow.shared.core.model.ParsedXmlData;
import org.poscompiler.liverflow.shared.core.model.PipelineEvent;
import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PipelineItemStatus;
import org.poscompiler.liverflow.shared.core.model.PipelineRun;
import org.poscompiler.liverflow.shared.core.model.PipelineRunCounter;
import org.poscompiler.liverflow.shared.core.model.PipelineStage;
import org.poscompiler.liverflow.shared.core.model.ResponseAck;
import org.poscompiler.liverflow.shared.core.model.UploadInfo;
import org.poscompiler.liverflow.ingestion.core.port.in.IngestEventUseCase;
import org.poscompiler.liverflow.shared.core.port.out.DomainEventPublisherPort;
import org.poscompiler.liverflow.shared.core.port.out.PipelineEventRepositoryPort;
import org.poscompiler.liverflow.shared.core.port.out.PipelineItemRepositoryPort;
import org.poscompiler.liverflow.shared.core.port.out.PipelineRunRepositoryPort;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjection;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionContext;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.GcsUploadResult;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.MessagingResponseResult;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.MessagingResponseResult.IfResponseAdded;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.NoOpResult;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.OrchestratorResult;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.ParserOutputResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Application-layer entry point of the ingestion pipeline. Implements the inbound port
 * {@link IngestEventUseCase} and encapsulates the full "log + append + apply + broadcast"
 * sequence that every one of the four event handlers used to inline (one copy per
 * handler, slightly different log formats, duplicated boilerplate).
 *
 * <p><strong>Fase 4 of the hexagonal refactor</strong> collapsed two transitional classes
 * into this service:
 * <ul>
 *   <li>{@code persistence.PipelineEventWriter} (the deprecated facade building the core
 *       event from a {@code PubSubIncomingMessage} + attrs) — its logic lives here in
 *       {@link #ingest(IncomingMessage, String, PipelineStage)} where the service builds
 *       the {@code core.model.PipelineEvent} directly from the already-translated
 *       {@link IncomingMessage}.</li>
 *   <li>{@code persistence.PipelineRunService} (the per-stage router consuming the 3
 *       outbound ports and the event publisher) — its 4 branch methods ({@code applyGcsUpload},
 *       {@code applyOrchestrator}, {@code applyParserOutput}, {@code applyMessagingResponse})
 *       live here package-private so {@code IngestEventServiceBroadcastTest} can keep
 *       exercising each branch in isolation (design D4).</li>
 * </ul>
 *
 * <p><strong>Logging</strong> is centralized here (design D3). A single
 * {@code log.info(...)} call at the top of {@link #ingest} emits
 * {@code "{listener} event: messageId=... publishTime=... attributes=... payloadUtf8=..."}
 * for all four stages (previously each handler had its own near-duplicate log line).
 *
 * <p><strong>Write-then-notify</strong> ordering (design D5 of Fase 2) is preserved:
 * broadcasts fire only after the port call confirms the Mongo write.
 *
 * <p><strong>Parsing</strong> of the JSON (upload/orchestrator/response) and XML (parser
 * output) payloads stays inline in this service as private helpers (design D7). Extraction
 * to dedicated {@code infra/parsing/*} beans is documented as a follow-up change
 * (<em>refactor-monitor-hex-04b-extract-parsers</em>) and remains optional.
 */
@Service
public class IngestEventService implements IngestEventUseCase {

    private static final Logger log = LoggerFactory.getLogger(IngestEventService.class);

    // -- Attribute keys read from the incoming Pub/Sub message --------------------------

    static final String ATTR_CORRELATION_ID = "x-correlation-id";
    static final String ATTR_FILE_NAME = "x-file-name";
    static final String ATTR_MODULE_NAME = "x-module-name";

    static final String ATTR_GCS_MESSAGE_ID = "x-gcs-message-id";
    static final String ATTR_SOURCE_BUCKET = "x-source-bucket";
    static final String ATTR_SOURCE_OBJECT_ID = "x-source-object-id";
    static final String ATTR_SOURCE_GENERATION = "x-source-generation";

    private final PipelineEventRepositoryPort eventRepositoryPort;
    private final PipelineRunRepositoryPort runRepositoryPort;
    private final PipelineItemRepositoryPort itemRepositoryPort;
    private final DomainEventPublisherPort eventPublisher;
    private final PipelineProjection projection;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public IngestEventService(PipelineEventRepositoryPort eventRepositoryPort,
                              PipelineRunRepositoryPort runRepositoryPort,
                              PipelineItemRepositoryPort itemRepositoryPort,
                              DomainEventPublisherPort eventPublisher,
                              PipelineProjection projection) {
        this.eventRepositoryPort = eventRepositoryPort;
        this.runRepositoryPort = runRepositoryPort;
        this.itemRepositoryPort = itemRepositoryPort;
        this.eventPublisher = eventPublisher;
        this.projection = projection;
    }

    @Override
    public void ingest(IncomingMessage message, String listener, PipelineStage stage) {
        log.info("{} event: messageId={} publishTime={} attributes={} payloadUtf8={}",
                listener,
                message.messageId(),
                message.publishTime(),
                message.attributes(),
                message.payloadAsUtf8());

        PipelineEvent coreEvent = buildCoreEvent(message, listener, stage);
        PipelineEvent persisted = eventRepositoryPort.append(coreEvent);

        switch (persisted.stage()) {
            case GCS_UPLOAD -> applyGcsUpload(persisted);
            case ORCHESTRATOR -> applyOrchestrator(persisted);
            case WORKER_MESSAGING_REQUEST -> applyParserOutput(persisted);
            case WORKER_MESSAGING_RESPONSE -> applyMessagingResponse(persisted);
            default -> throw new IllegalStateException(
                    "Unhandled pipeline stage " + persisted.stage()
                            + " for event messageId=" + persisted.messageId()
                            + ". Update IngestEventService.ingest() when adding a new stage.");
        }
    }

    /**
     * Translate an {@link IncomingMessage} + listener/stage into a fresh core
     * {@link PipelineEvent} ready to be appended through the outbound port. The hex
     * {@code id} is left {@code null}: the adapter assigns it (and returns it populated).
     * Preserves byte-exact the pre-Fase-4 contract of {@code PipelineEventWriter.append}.
     */
    private PipelineEvent buildCoreEvent(IncomingMessage message, String listener, PipelineStage stage) {
        Map<String, String> attributes = message.attributes() == null
                ? Map.of()
                : new HashMap<>(message.attributes());
        return new PipelineEvent(
                null,
                listener,
                stage,
                message.messageId(),
                attributes.get(ATTR_CORRELATION_ID),
                attributes.get(ATTR_FILE_NAME),
                attributes.get(ATTR_MODULE_NAME),
                attributes,
                message.payloadAsUtf8(),
                message.publishTime(),
                Instant.now());
    }

    // -- GCS upload ---------------------------------------------------------------------

    /**
     * The upload event does not carry a {@code correlationId}, so no run document is
     * created here. The projection returns a {@code GcsUploadResult} with the
     * (gcsMessageId, uploadEventId) pair; the adapter port runs the atomic backfill with
     * the {@code source.uploadEventId==null} guard. A hit emits {@code runUpdated}; a
     * miss (happy path, upload came first) is silent.
     */
    void applyGcsUpload(PipelineEvent event) {
        log.debug("applyGcsUpload: messageId={} (projection → backfill intent)", event.messageId());
        PipelineProjectionResult result = projection.project(event, PipelineProjectionContext.empty());
        if (result instanceof GcsUploadResult g) {
            runRepositoryPort.backfillUploadEventId(g.gcsMessageId(), g.uploadEventId())
                    .ifPresent(eventPublisher::runUpdated);
        } else if (result instanceof NoOpResult n) {
            log.debug("GCS upload projection NoOp: {}", n.reason());
        } else {
            throw new IllegalStateException(
                    "Unexpected projection result for GCS_UPLOAD: " + result);
        }
    }

    // -- Orchestrator -------------------------------------------------------------------

    /**
     * The orchestrator carries the {@code correlationId} and the {@code x-source-*}
     * attributes; the service joins the matching {@code GCS_UPLOAD} event (via
     * {@link PipelineEventRepositoryPort#findByStageAndMessageId}) and parses its JSON to
     * extract {@code size} / {@code md5Hash}. The projection returns an
     * {@code OrchestratorResult} with the fully-populated {@code Source} + {@code Chunk}
     * + {@code expectedItemsInc}; the port returns {@code true} when the upsert actually
     * inserted (service emits {@code runCreated}) vs. {@code false} on update
     * ({@code runUpdated}).
     */
    void applyOrchestrator(PipelineEvent event) {
        PipelineProjectionContext context = buildOrchestratorContext(event);
        PipelineProjectionResult result = projection.project(event, context);
        switch (result) {
            case NoOpResult n -> log.warn(
                    "orchestrator event skipped: {}. messageId={}",
                    n.reason(), event.messageId());
            case OrchestratorResult o -> {
                boolean wasInserted = runRepositoryPort.upsertFromOrchestrator(o);
                if (wasInserted) {
                    eventPublisher.runCreated(o.correlationId());
                } else {
                    eventPublisher.runUpdated(o.correlationId());
                }
            }
            default -> throw new IllegalStateException(
                    "Unexpected projection result for ORCHESTRATOR: " + result);
        }
    }

    private PipelineProjectionContext buildOrchestratorContext(PipelineEvent event) {
        Map<String, String> attrs = event.attributes() == null ? Map.of() : event.attributes();
        String gcsMessageId = attrs.get(ATTR_GCS_MESSAGE_ID);
        Optional<UploadInfo> uploadInfo = Optional.empty();
        if (gcsMessageId != null) {
            Optional<PipelineEvent> upload = eventRepositoryPort
                    .findByStageAndMessageId(PipelineStage.GCS_UPLOAD, gcsMessageId);
            if (upload.isPresent()) {
                var u = upload.get();
                Long size = null;
                String md5Hash = null;
                JsonNode uploadJson = tryParseJson(u.payloadRaw());
                if (uploadJson != null) {
                    JsonNode sizeNode = uploadJson.get("size");
                    if (sizeNode != null && sizeNode.canConvertToLong()) {
                        size = sizeNode.asLong();
                    }
                    JsonNode md5 = uploadJson.get("md5Hash");
                    if (md5 != null && md5.isTextual()) {
                        md5Hash = md5.asText();
                    }
                }
                uploadInfo = Optional.of(new UploadInfo(
                        u.id(),
                        u.publishTime(),
                        size,
                        md5Hash));
            }
        }
        Optional<PipelineRun.Chunk> chunk = Optional.of(coreChunkFromPayload(event));
        return new PipelineProjectionContext(
                Optional.empty(),
                uploadInfo,
                Optional.empty(),
                Optional.empty(),
                chunk);
    }

    private PipelineRun.Chunk coreChunkFromPayload(PipelineEvent event) {
        JsonNode payload = tryParseJson(event.payloadRaw());
        Integer chunkIndex = null;
        Integer totalChunkCount = null;
        Integer startLine = null;
        Integer endLine = null;
        String filePath = null;
        if (payload != null) {
            chunkIndex = intOrNull(payload.get("chunkIndex"));
            totalChunkCount = intOrNull(payload.get("totalChunkCount"));
            startLine = intOrNull(payload.get("startLine"));
            endLine = intOrNull(payload.get("endLine"));
            JsonNode fp = payload.get("filePath");
            if (fp != null && fp.isTextual()) {
                filePath = fp.asText();
            }
        }
        return new PipelineRun.Chunk(
                chunkIndex,
                totalChunkCount,
                startLine,
                endLine,
                filePath,
                event.messageId());
    }

    // -- Parser output (worker-messaging-request) ---------------------------------------

    /**
     * One XML produced by the parser. The service pre-parses the XML + pre-reads the
     * current item (if any) for the {@code PARSED_PENDING} transition via the
     * {@link PipelineItemRepositoryPort}. The projection returns a
     * {@code ParserOutputResult} with the pre-built {@code Parsed} + resolved
     * {@code nextItemStatus}; the port upserts the item, the service broadcasts, and
     * then increments {@code counters.parsed} on the owning run (if a {@code correlationId}
     * is present).
     */
    void applyParserOutput(PipelineEvent event) {
        PipelineProjectionContext context = buildParserOutputContext(event);
        PipelineProjectionResult result = projection.project(event, context);
        switch (result) {
            case NoOpResult n -> log.warn(
                    "parser output event skipped: {}. messageId={}",
                    n.reason(), event.messageId());
            case ParserOutputResult p -> {
                itemRepositoryPort.upsertFromParserOutput(p);
                // Write-then-notify: broadcast ONLY after port confirms.
                eventPublisher.itemUpdated(p.fileName(), p.correlationId());
                if (p.correlationId() != null) {
                    runRepositoryPort.incrementCounter(
                            p.correlationId(), PipelineRunCounter.PARSED, 1, p.updatedAt());
                    eventPublisher.runUpdated(p.correlationId());
                }
            }
            default -> throw new IllegalStateException(
                    "Unexpected projection result for WORKER_MESSAGING_REQUEST: " + result);
        }
    }

    private PipelineProjectionContext buildParserOutputContext(PipelineEvent event) {
        String fileName = event.fileName();
        Optional<PipelineItem> currentItem = fileName != null
                ? itemRepositoryPort.findById(fileName)
                : Optional.empty();
        ParsedXmlData parsedXml = extractXmlData(event.payloadRaw());
        return new PipelineProjectionContext(
                currentItem,
                Optional.empty(),
                Optional.ofNullable(parsedXml),
                Optional.empty(),
                Optional.empty());
    }

    // -- Messaging response -------------------------------------------------------------

    /**
     * One acknowledgement from the downstream API. Dedup by {@code messageId} happens
     * inside the port ({@link PipelineItemRepositoryPort#appendResponseIfAbsent} returns
     * {@code false} on reentry). The service conditions all broadcasts + counter increments
     * + run reconciliation on the push having actually mutated state (write-then-notify
     * guard, prevents double-broadcast on Pub/Sub re-delivery).
     */
    void applyMessagingResponse(PipelineEvent event) {
        PipelineProjectionContext context = buildMessagingResponseContext(event);
        PipelineProjectionResult result = projection.project(event, context);
        switch (result) {
            case NoOpResult n -> log.warn(
                    "messaging response event skipped: {}. messageId={}",
                    n.reason(), event.messageId());
            case MessagingResponseResult r -> executeMessagingResponse(r);
            default -> throw new IllegalStateException(
                    "Unexpected projection result for WORKER_MESSAGING_RESPONSE: " + result);
        }
    }

    private void executeMessagingResponse(MessagingResponseResult r) {
        boolean wasAdded = itemRepositoryPort.appendResponseIfAbsent(r);

        // Readback for status decision (projection owns the decision, service orchestrates).
        PipelineItem itemPostPush = itemRepositoryPort.findById(r.fileName()).orElse(null);
        if (itemPostPush != null) {
            PipelineItemStatus nextStatus = projection.nextItemStatusAfterResponse(
                    itemPostPush, r.response().acceptedCount());
            itemRepositoryPort.updateStatus(r.fileName(), nextStatus);
        }

        // Guard: only broadcast + apply conditional effects when the push actually
        // mutated state. Prevents double-broadcast on Pub/Sub re-delivery.
        if (!wasAdded) {
            return;
        }
        eventPublisher.itemUpdated(r.fileName(), r.correlationId());

        IfResponseAdded ifAdded = r.ifResponseAdded();
        if (r.correlationId() != null) {
            runRepositoryPort.incrementCounter(r.correlationId(), PipelineRunCounter.RESPONDED,
                    ifAdded.respondedInc(), ifAdded.counterLastEventAt());
            if (ifAdded.acceptedInc() > 0) {
                runRepositoryPort.incrementCounter(r.correlationId(), PipelineRunCounter.ACCEPTED,
                        ifAdded.acceptedInc(), null);
            }
            if (ifAdded.reconcileRunStatusAfter()) {
                PipelineRun runPostIncs = runRepositoryPort.findById(r.correlationId()).orElse(null);
                if (runPostIncs != null) {
                    projection.reconcileRunStatus(runPostIncs)
                            .ifPresent(status -> runRepositoryPort.updateStatus(
                                    r.correlationId(), status, r.updatedAt()));
                }
            }
            eventPublisher.runUpdated(r.correlationId());
        }
    }

    private PipelineProjectionContext buildMessagingResponseContext(PipelineEvent event) {
        int acceptedCount = extractAcceptedCount(event.payloadRaw());
        return new PipelineProjectionContext(
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(new ResponseAck(acceptedCount)),
                Optional.empty());
    }

    // -- XML / JSON parsing (infra; design D7) ------------------------------------------

    /**
     * Extract the small set of domain-relevant fields from the parser's XML payload.
     * Returns a {@link ParsedXmlData} tuple with the stripped root element name as the
     * entity and a flat map of its immediate children's text content. If the payload is
     * empty, hex-fallback (prefix {@code "0x"}) or malformed, returns a tuple with
     * {@code entity=null} and {@code data=empty} so the upsert still succeeds.
     */
    private ParsedXmlData extractXmlData(String xml) {
        Map<String, Object> data = new LinkedHashMap<>();
        if (xml == null || xml.isBlank() || xml.startsWith("0x")) {
            return new ParsedXmlData(null, data);
        }
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(false);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            Document doc = factory.newDocumentBuilder()
                    .parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
            Element root = doc.getDocumentElement();
            if (root == null) {
                return new ParsedXmlData(null, data);
            }
            String rootName = stripNamespace(root.getNodeName());
            NodeList children = root.getChildNodes();
            for (int i = 0; i < children.getLength(); i++) {
                Node child = children.item(i);
                if (child.getNodeType() != Node.ELEMENT_NODE) {
                    continue;
                }
                String key = stripNamespace(child.getNodeName());
                data.put(key, child.getTextContent());
            }
            return new ParsedXmlData(rootName, data);
        } catch (Exception e) {
            log.debug("Failed to parse XML payload; keeping parsed.data minimal. error={}", e.toString());
            return new ParsedXmlData(null, data);
        }
    }

    private String stripNamespace(String qualifiedName) {
        int colon = qualifiedName.indexOf(':');
        return colon >= 0 ? qualifiedName.substring(colon + 1) : qualifiedName;
    }

    private int extractAcceptedCount(String payloadRaw) {
        JsonNode payload = tryParseJson(payloadRaw);
        if (payload == null || !payload.isArray() || payload.isEmpty()) {
            return 0;
        }
        int total = 0;
        for (JsonNode node : payload) {
            JsonNode accepted = node.get("acceptedCount");
            if (accepted != null && accepted.canConvertToInt()) {
                total += accepted.asInt();
            }
        }
        return total;
    }

    private JsonNode tryParseJson(String raw) {
        if (raw == null || raw.isBlank() || raw.startsWith("0x")) {
            return null;
        }
        try {
            return objectMapper.readTree(raw);
        } catch (Exception e) {
            return null;
        }
    }

    private Integer intOrNull(JsonNode node) {
        return node != null && node.canConvertToInt() ? node.asInt() : null;
    }
}
