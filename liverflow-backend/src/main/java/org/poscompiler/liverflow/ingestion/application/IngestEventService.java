package org.poscompiler.liverflow.ingestion.application;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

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
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.DlqResult;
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
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Application-layer entry point of the ingestion pipeline. Implements the inbound port
 * {@link IngestEventUseCase} and encapsulates the full "log + append + apply + broadcast"
 * sequence that every one of the four event handlers used to inline (one copy per
 * handler, slightly different log formats, duplicated boilerplate).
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
            case WORKER_MESSAGING_REQUEST -> applyParserOutput(persisted, message.payloadAsUtf8());
            case WORKER_MESSAGING_RESPONSE -> applyMessagingResponse(persisted);
            case DLQ -> applyDlq(persisted);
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
     * For {@link PipelineStage#WORKER_MESSAGING_REQUEST}, {@code payloadRaw} is omitted
     * ({@code null}) to avoid duplicating XML payloads in {@code pipelineEvents}.
     */
    private PipelineEvent buildCoreEvent(IncomingMessage message, String listener, PipelineStage stage) {
        Map<String, String> attributes = message.attributes() == null
                ? Map.of()
                : new HashMap<>(message.attributes());
        String rawUtf8 = message.payloadAsUtf8();
        String correlationId = firstNonBlankMapValue(attributes, ATTR_CORRELATION_ID, "correlationId");
        String fileName = firstNonBlankMapValue(attributes, ATTR_FILE_NAME, "fileName");
        String moduleName = firstNonBlankMapValue(attributes, ATTR_MODULE_NAME, "moduleName");

        if (correlationId == null && (stage == PipelineStage.ORCHESTRATOR
                || stage == PipelineStage.WORKER_MESSAGING_RESPONSE
                || stage == PipelineStage.DLQ)) {
            correlationId = extractJsonTextField(rawUtf8, "correlationId");
        }
        if (fileName == null && stage == PipelineStage.WORKER_MESSAGING_RESPONSE) {
            fileName = extractJsonTextField(rawUtf8, "fileName");
        }
        if (moduleName == null && stage == PipelineStage.DLQ) {
            moduleName = extractJsonTextField(rawUtf8, "entity");
        }

        String payloadRaw = stage == PipelineStage.WORKER_MESSAGING_REQUEST
                ? null
                : rawUtf8;
        return new PipelineEvent(
                null,
                listener,
                stage,
                message.messageId(),
                correlationId,
                fileName,
                moduleName,
                attributes,
                payloadRaw,
                message.publishTime(),
                Instant.now());
    }

    private String firstNonBlankMapValue(Map<String, String> map, String... keys) {
        if (map == null || map.isEmpty()) {
            return null;
        }
        for (String key : keys) {
            String direct = map.get(key);
            if (direct != null && !direct.isBlank()) {
                return direct;
            }
        }
        for (String key : keys) {
            for (Map.Entry<String, String> entry : map.entrySet()) {
                if (entry.getKey() != null
                        && entry.getKey().equalsIgnoreCase(key)
                        && entry.getValue() != null
                        && !entry.getValue().isBlank()) {
                    return entry.getValue();
                }
            }
        }
        return null;
    }

    private String extractJsonTextField(String rawJson, String fieldName) {
        JsonNode json = tryParseJson(rawJson);
        if (json == null || !json.isObject()) {
            return null;
        }
        JsonNode node = json.get(fieldName);
        if (node != null && node.isTextual()) {
            String text = node.asText();
            if (text != null && !text.isBlank()) {
                return text;
            }
        }
        return null;
    }

    // -- GCS upload ---------------------------------------------------------------------

    void applyGcsUpload(PipelineEvent event) {
        log.debug("applyGcsUpload: messageId={} (projection → backfill intent)", event.messageId());
        PipelineProjectionResult result = projection.project(event, PipelineProjectionContext.empty());
        if (result instanceof GcsUploadResult g) {
            Optional<String> matchedRun = runRepositoryPort
                    .backfillUploadEventId(g.gcsMessageId(), g.uploadEventId());
            if ((matchedRun == null || matchedRun.isEmpty()) && event.attributes() != null) {
                String bucketId = event.attributes().get("bucketId");
                String objectId = event.attributes().get("objectId");
                if (bucketId != null && !bucketId.isBlank()
                        && objectId != null && !objectId.isBlank()) {
                    matchedRun = runRepositoryPort.backfillUploadByBucketAndObjectId(
                            bucketId, objectId, g.gcsMessageId(), g.uploadEventId());
                }
            }
            if (matchedRun != null) {
                matchedRun.ifPresent(eventPublisher::runUpdated);
            }
        } else if (result instanceof NoOpResult n) {
            log.debug("GCS upload projection NoOp: {}", n.reason());
        } else {
            throw new IllegalStateException(
                    "Unexpected projection result for GCS_UPLOAD: " + result);
        }
    }

    // -- Orchestrator -------------------------------------------------------------------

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
        PipelineRun.Chunk chunk = coreChunkFromPayload(event);

        String gcsMessageId = attrs.get(ATTR_GCS_MESSAGE_ID);
        Optional<PipelineEvent> upload = Optional.empty();
        if (gcsMessageId != null && !gcsMessageId.isBlank()) {
            Optional<PipelineEvent> byMsgId = eventRepositoryPort
                    .findByStageAndMessageId(PipelineStage.GCS_UPLOAD, gcsMessageId);
            if (byMsgId != null) {
                upload = byMsgId;
            }
        }
        if (upload.isEmpty()) {
            String bucket = attrs.get(ATTR_SOURCE_BUCKET);
            String objectId = attrs.get(ATTR_SOURCE_OBJECT_ID);
            if ((bucket == null || objectId == null) && chunk.filePath() != null) {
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
            if (bucket != null && !bucket.isBlank() && objectId != null && !objectId.isBlank()) {
                Optional<PipelineEvent> byBucketAndObject = eventRepositoryPort
                        .findLatestGcsUploadByBucketAndObjectId(bucket, objectId);
                if (byBucketAndObject != null) {
                    upload = byBucketAndObject;
                }
            }
        }

        Optional<UploadInfo> uploadInfo = Optional.empty();
        if (upload.isPresent()) {
            var u = upload.get();
            Long size = null;
            String md5Hash = null;
            JsonNode uploadJson = tryParseJson(u.payloadRaw());
            if (uploadJson != null) {
                JsonNode sizeNode = uploadJson.get("size");
                if (sizeNode != null) {
                    if (sizeNode.canConvertToLong()) {
                        size = sizeNode.asLong();
                    } else if (sizeNode.isTextual()) {
                        try {
                            size = Long.parseLong(sizeNode.asText().trim());
                        } catch (NumberFormatException ignored) {
                            // keep null
                        }
                    }
                }
                JsonNode md5 = uploadJson.get("md5Hash");
                if (md5 != null && md5.isTextual()) {
                    md5Hash = md5.asText();
                }
            }
            String generation = u.attributes() != null ? u.attributes().get("objectGeneration") : null;
            uploadInfo = Optional.of(new UploadInfo(
                    u.id(),
                    u.publishTime(),
                    size,
                    md5Hash,
                    u.messageId(),
                    generation));
        }

        String correlationId = event.correlationId();
        Optional<PipelineRun> currentRun = (correlationId != null && !correlationId.isBlank())
                ? runRepositoryPort.findById(correlationId)
                : Optional.empty();
        return new PipelineProjectionContext(
                Optional.empty(),
                uploadInfo,
                Optional.empty(),
                Optional.empty(),
                Optional.of(chunk),
                currentRun);
    }

    private String[] parseGsFilePath(String filePath) {
        if (filePath == null || !filePath.startsWith("gs://")) {
            return null;
        }
        String withoutScheme = filePath.substring("gs://".length());
        int slash = withoutScheme.indexOf('/');
        if (slash <= 0 || slash >= withoutScheme.length() - 1) {
            return null;
        }
        return new String[]{
                withoutScheme.substring(0, slash),
                withoutScheme.substring(slash + 1)
        };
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

    void applyParserOutput(PipelineEvent event) {
        applyParserOutput(event, event.payloadRaw());
    }

    void applyParserOutput(PipelineEvent event, String xmlPayload) {
        PipelineProjectionContext context = buildParserOutputContext(event, xmlPayload);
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
                    PipelineRun runPostInc = runRepositoryPort.findById(p.correlationId()).orElse(null);
                    if (runPostInc != null) {
                        projection.reconcileRunStatus(runPostInc)
                                .ifPresent(status -> runRepositoryPort.updateStatus(
                                        p.correlationId(),
                                        status,
                                        status == org.poscompiler.liverflow.shared.core.model.PipelineRunStatus.IN_PROGRESS
                                                ? null
                                                : p.updatedAt()));
                    }
                    eventPublisher.runUpdated(p.correlationId());
                }
            }
            default -> throw new IllegalStateException(
                    "Unexpected projection result for WORKER_MESSAGING_REQUEST: " + result);
        }
    }

    private PipelineProjectionContext buildParserOutputContext(PipelineEvent event, String xmlPayload) {
        String fileName = event.fileName();
        Optional<PipelineItem> currentItem = findItemForEvent(event.correlationId(), fileName);
        ParsedXmlData parsedXml = extractXmlData(xmlPayload != null ? xmlPayload : event.payloadRaw());
        return new PipelineProjectionContext(
                currentItem,
                Optional.empty(),
                Optional.ofNullable(parsedXml),
                Optional.empty(),
                Optional.empty());
    }

    private Optional<PipelineItem> findItemForEvent(String correlationId, String fileName) {
        if (fileName == null) {
            return Optional.empty();
        }
        if (correlationId != null && !correlationId.isBlank()) {
            Optional<PipelineItem> byCorrelation = itemRepositoryPort
                    .findByCorrelationIdAndFileName(correlationId, fileName);
            if (byCorrelation != null && byCorrelation.isPresent()) {
                return byCorrelation;
            }
        }
        Optional<PipelineItem> byId = itemRepositoryPort.findById(fileName);
        return byId != null ? byId : Optional.empty();
    }

    // -- Messaging response -------------------------------------------------------------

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
        PipelineItem itemPostPush = findItemForEvent(r.correlationId(), r.fileName()).orElse(null);
        if (itemPostPush != null) {
            PipelineItemStatus nextStatus = projection.nextItemStatusAfterResponse(
                    itemPostPush, r.response().acceptedCount());
            itemRepositoryPort.updateStatus(r.correlationId(), r.fileName(), nextStatus);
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

    // -- Dead-Letter Queue (DLQ) --------------------------------------------------------

    void applyDlq(PipelineEvent event) {
        PipelineProjectionResult result = projection.project(event, PipelineProjectionContext.empty());
        switch (result) {
            case NoOpResult n -> log.warn(
                    "dlq event skipped: {}. messageId={}",
                    n.reason(), event.messageId());
            case DlqResult dlq -> {
                runRepositoryPort.incrementCounter(
                        dlq.correlationId(),
                        PipelineRunCounter.DLQ,
                        1,
                        dlq.lastEventAt(),
                        dlq.entity());
                eventPublisher.runUpdated(dlq.correlationId());
            }
            default -> throw new IllegalStateException(
                    "Unexpected projection result for DLQ: " + result);
        }
    }

    // -- XML / JSON parsing (infra; design D7) ------------------------------------------

    ParsedXmlData extractXmlData(String xml) {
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
            if ("Batch".equalsIgnoreCase(rootName)) {
                return extractBatchXmlData(children, data);
            }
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

    private ParsedXmlData extractBatchXmlData(NodeList children, Map<String, Object> data) {
        String itemElement = null;
        int childElementCount = 0;
        Set<String> uniqueSkus = new LinkedHashSet<>();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() != Node.ELEMENT_NODE) {
                continue;
            }
            childElementCount++;
            Element childEl = (Element) child;
            if (itemElement == null) {
                itemElement = stripNamespace(childEl.getNodeName());
            }
            String sku = extractBatchItemSku(childEl);
            if (sku != null && !sku.isBlank()) {
                uniqueSkus.add(sku.trim());
            }
        }
        data.put("rootElement", "Batch");
        data.put("isBatch", true);
        if (itemElement != null) {
            data.put("itemElement", itemElement);
        }
        data.put("skuCount", childElementCount);
        data.put("skus", List.copyOf(uniqueSkus));
        return new ParsedXmlData("Batch", data);
    }

    private String extractBatchItemSku(Element itemEl) {
        String attrSku = firstNonBlankAttr(itemEl, "sku", "productId", "itemId", "id");
        if (attrSku != null) {
            return attrSku;
        }
        NodeList descendants = itemEl.getElementsByTagName("*");
        for (int i = 0; i < descendants.getLength(); i++) {
            Node node = descendants.item(i);
            if (node.getNodeType() != Node.ELEMENT_NODE) {
                continue;
            }
            Element el = (Element) node;
            String localName = stripNamespace(el.getNodeName());
            if ("sku".equalsIgnoreCase(localName)
                    || "productId".equalsIgnoreCase(localName)
                    || "itemId".equalsIgnoreCase(localName)) {
                String fromAttr = firstNonBlankAttr(el, "sku", "productId", "itemId", "id");
                if (fromAttr != null) {
                    return fromAttr;
                }
                String text = el.getTextContent();
                if (text != null && !text.isBlank()) {
                    return text.trim();
                }
            }
        }
        return null;
    }

    private String firstNonBlankAttr(Element el, String... attrNames) {
        NamedNodeMap attrs = el.getAttributes();
        if (attrs == null) {
            return null;
        }
        for (String name : attrNames) {
            for (int i = 0; i < attrs.getLength(); i++) {
                Node attr = attrs.item(i);
                String localAttr = stripNamespace(attr.getNodeName());
                if (name.equalsIgnoreCase(localAttr)) {
                    String val = attr.getNodeValue();
                    if (val != null && !val.isBlank()) {
                        return val.trim();
                    }
                }
            }
        }
        return null;
    }

    private String stripNamespace(String qualifiedName) {
        int colon = qualifiedName.indexOf(':');
        return colon >= 0 ? qualifiedName.substring(colon + 1) : qualifiedName;
    }

    int extractAcceptedCount(String payloadRaw) {
        return extractAcceptedCountFromNode(tryParseJson(payloadRaw));
    }

    private int extractAcceptedCountFromNode(JsonNode node) {
        if (node == null) {
            return 0;
        }
        if (node.isArray()) {
            int total = 0;
            for (JsonNode child : node) {
                JsonNode accepted = child.get("acceptedCount");
                if (accepted != null && accepted.canConvertToInt()) {
                    total += accepted.asInt();
                }
            }
            return total;
        }
        if (node.isObject()) {
            JsonNode directAccepted = node.get("acceptedCount");
            if (directAccepted != null && directAccepted.canConvertToInt()) {
                return directAccepted.asInt();
            }
            JsonNode responseBody = node.get("responseBody");
            if (responseBody != null) {
                if (responseBody.isTextual()) {
                    return extractAcceptedCountFromNode(tryParseJson(responseBody.asText()));
                }
                if (responseBody.isArray() || responseBody.isObject()) {
                    return extractAcceptedCountFromNode(responseBody);
                }
            }
        }
        return 0;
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
