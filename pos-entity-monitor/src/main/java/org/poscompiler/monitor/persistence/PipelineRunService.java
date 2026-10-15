package org.poscompiler.monitor.persistence;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.xml.parsers.DocumentBuilderFactory;

import org.poscompiler.monitor.persistence.model.PipelineEvent;
import org.poscompiler.monitor.persistence.model.PipelineItem;
import org.poscompiler.monitor.persistence.model.PipelineRun;
import org.poscompiler.monitor.persistence.model.PipelineStage;
import org.poscompiler.monitor.ws.PipelineChangeBroadcaster;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import com.mongodb.client.result.UpdateResult;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Routes a persisted {@link PipelineEvent} to the aggregate update that corresponds to its
 * {@link PipelineStage}, keeping {@link PipelineRun} and {@link PipelineItem} consistent
 * with the stream of events observed so far. The dispatch is a single exhaustive
 * {@code switch}: a new {@link PipelineStage} without a matching case triggers an
 * {@link IllegalStateException} at runtime, which is the signal that this class needs to
 * be updated alongside the enum.
 *
 * <p>All writes use {@code MongoTemplate.upsert(...)} / {@code findAndModify(upsert=true)}
 * so that out-of-order deliveries (response before parse, orchestrator before upload) still
 * converge to the correct final state once every event is in.
 */
@Service
public class PipelineRunService {

    private static final Logger log = LoggerFactory.getLogger(PipelineRunService.class);

    static final String ATTR_GCS_MESSAGE_ID = "x-gcs-message-id";
    static final String ATTR_SOURCE_BUCKET = "x-source-bucket";
    static final String ATTR_SOURCE_OBJECT_ID = "x-source-object-id";
    static final String ATTR_SOURCE_GENERATION = "x-source-generation";

    /** Counter paths within {@link PipelineRun#getCounters()}. Mirrors the field names
     * on {@code PipelineRun.Counters}. Used by {@link #incrementRunCounter} to seed via
     * {@code $setOnInsert} only the counters that are NOT the target of the concurrent
     * {@code $inc} (Mongo rejects naming the same path in both operators, error 40). */
    private static final List<String> COUNTER_FIELDS = List.of(
            "counters.parsed",
            "counters.responded",
            "counters.accepted");

    private final MongoTemplate mongoTemplate;
    private final PipelineEventRepository eventRepository;
    private final PipelineChangeBroadcaster broadcaster;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public PipelineRunService(MongoTemplate mongoTemplate,
                              PipelineEventRepository eventRepository,
                              PipelineChangeBroadcaster broadcaster) {
        this.mongoTemplate = mongoTemplate;
        this.eventRepository = eventRepository;
        this.broadcaster = broadcaster;
    }

    /**
     * Apply the aggregate side-effects of a single event. The event must already be
     * persisted in {@code pipelineEvents}; this method only updates
     * {@code pipelineRuns} and {@code pipelineItems}.
     *
     * @throws IllegalStateException if the event's {@link PipelineStage} is unknown
     */
    public void apply(PipelineEvent event) {
        switch (event.getStage()) {
            case GCS_UPLOAD -> applyGcsUpload(event);
            case ORCHESTRATOR -> applyOrchestrator(event);
            case WORKER_MESSAGING_REQUEST -> applyParserOutput(event);
            case WORKER_MESSAGING_RESPONSE -> applyMessagingResponse(event);
            default -> throw new IllegalStateException(
                    "Unhandled pipeline stage " + event.getStage()
                            + " for event messageId=" + event.getMessageId()
                            + ". Update PipelineRunService.apply() when adding a new stage.");
        }
    }

    // -- GCS upload ---------------------------------------------------------------------

    /**
     * The upload event does not carry a {@code correlationId}, so no {@code pipelineRun}
     * document is created here. The event stays in {@code pipelineEvents} and is joined
     * later by {@link #applyOrchestrator(PipelineEvent)} via the {@code x-gcs-message-id}
     * attribute brought by the orchestrator. The upload-side JSON ({@code size},
     * {@code md5Hash}, {@code generation}, {@code bucket}, {@code name}) is kept in
     * {@link PipelineEvent#getPayloadRaw()} and re-parsed on demand.
     */
    void applyGcsUpload(PipelineEvent event) {
        log.debug("applyGcsUpload: messageId={} (no run update, waiting for orchestrator)",
                event.getMessageId());
        // Backfill the back-reference pointer on any pre-existing run whose orchestrator
        // event already arrived and recorded this upload's messageId in
        // source.gcsMessageId. The `source.uploadEventId == null` predicate makes the
        // write idempotent: happy path (orchestrator came AFTER this upload) is a no-op
        // because the orchestrator's own lookup already set the pointer; reordering
        // (orchestrator came BEFORE this upload) is the case this backfill exists for.
        //
        // Use findAndModify instead of updateFirst so we recover the matched document's
        // _id (= correlationId) to feed the broadcaster. Returning NEW is cheaper than a
        // second findById, and `returnNew(false)` returns null when nothing matched —
        // perfect sentinel for "no broadcast needed".
        PipelineRun matched = mongoTemplate.findAndModify(
                Query.query(Criteria
                        .where("source.gcsMessageId").is(event.getMessageId())
                        .and("source.uploadEventId").is(null)),
                new Update().set("source.uploadEventId", event.getId()),
                FindAndModifyOptions.options().returnNew(true),
                PipelineRun.class);
        if (matched != null) {
            // The run existed and we backfilled a field on it ⇒ realtime observers of
            // this run should refetch to pick up source.uploadEventId.
            broadcaster.runUpdated(matched.getCorrelationId());
        }
    }

    // -- Orchestrator -------------------------------------------------------------------

    /**
     * Create or update the {@link PipelineRun} for this {@code correlationId}. The source
     * block is populated from the orchestrator's own {@code x-source-*} attributes and
     * complemented with {@code size} / {@code md5Hash} by looking up the matching
     * {@code gcsUpload} event in {@code pipelineEvents} (joined on {@code gcsMessageId}).
     */
    void applyOrchestrator(PipelineEvent event) {
        String correlationId = event.getCorrelationId();
        if (correlationId == null) {
            log.warn("orchestrator event without correlationId; skipping run update. messageId={}",
                    event.getMessageId());
            return;
        }
        Map<String, String> attrs = event.getAttributes() == null ? Map.of() : event.getAttributes();
        String gcsMessageId = attrs.get(ATTR_GCS_MESSAGE_ID);
        String bucket = attrs.get(ATTR_SOURCE_BUCKET);
        String objectId = attrs.get(ATTR_SOURCE_OBJECT_ID);
        String generation = attrs.get(ATTR_SOURCE_GENERATION);
        String entity = inferEntityFromObjectId(objectId);

        PipelineRun.Source source = new PipelineRun.Source();
        source.setBucket(bucket);
        source.setObjectId(objectId);
        source.setGeneration(generation);
        source.setGcsMessageId(gcsMessageId);
        source.setOrchestratorEventId(event.getId());

        Instant uploadedAt = event.getPublishTime();
        if (gcsMessageId != null) {
            Optional<PipelineEvent> uploadEvent = eventRepository
                    .findByStageAndMessageId(PipelineStage.GCS_UPLOAD, gcsMessageId);
            if (uploadEvent.isPresent()) {
                PipelineEvent upload = uploadEvent.get();
                uploadedAt = upload.getPublishTime();
                source.setUploadEventId(upload.getId());
                JsonNode uploadJson = tryParseJson(upload.getPayloadRaw());
                if (uploadJson != null) {
                    JsonNode sizeNode = uploadJson.get("size");
                    if (sizeNode != null && sizeNode.canConvertToLong()) {
                        source.setSize(sizeNode.asLong());
                    }
                    JsonNode md5 = uploadJson.get("md5Hash");
                    if (md5 != null && md5.isTextual()) {
                        source.setMd5Hash(md5.asText());
                    }
                }
            }
        }

        PipelineRun.Chunk chunk = chunkFromPayload(event);
        int expectedForChunk = chunk.getEndLine() != null && chunk.getStartLine() != null
                ? (chunk.getEndLine() - chunk.getStartLine() + 1)
                : 0;

        Query query = Query.query(Criteria.where("_id").is(correlationId));
        Update update = new Update()
                .setOnInsert("_id", correlationId)
                .setOnInsert("counters.parsed", 0)
                .setOnInsert("counters.responded", 0)
                .setOnInsert("counters.accepted", 0)
                .set("entity", entity)
                .set("source", source)
                .set("status", PipelineRun.Status.DISPATCHED)
                .set("uploadedAt", uploadedAt)
                .set("dispatchedAt", event.getPublishTime())
                .set("lastEventAt", event.getPublishTime())
                .addToSet("chunks", chunk)
                .inc("counters.expectedItems", expectedForChunk);

        UpdateResult result = mongoTemplate.upsert(query, update, PipelineRun.class);
        // `getUpsertedId()` is non-null iff Mongo had to INSERT a new document; otherwise
        // the write modified the existing one. The frontend uses this distinction to also
        // invalidate the runs LIST cache on `run.created` (new row appears in the dashboard
        // table) vs. only the specific run on `run.updated`.
        if (result.getUpsertedId() != null) {
            broadcaster.runCreated(correlationId);
        } else {
            broadcaster.runUpdated(correlationId);
        }
    }

    private PipelineRun.Chunk chunkFromPayload(PipelineEvent event) {
        PipelineRun.Chunk chunk = new PipelineRun.Chunk();
        chunk.setMessageId(event.getMessageId());
        JsonNode payload = tryParseJson(event.getPayloadRaw());
        if (payload == null) {
            return chunk;
        }
        chunk.setChunkIndex(intOrNull(payload.get("chunkIndex")));
        chunk.setTotalChunkCount(intOrNull(payload.get("totalChunkCount")));
        chunk.setStartLine(intOrNull(payload.get("startLine")));
        chunk.setEndLine(intOrNull(payload.get("endLine")));
        JsonNode filePath = payload.get("filePath");
        if (filePath != null && filePath.isTextual()) {
            chunk.setFilePath(filePath.asText());
        }
        return chunk;
    }

    private String inferEntityFromObjectId(String objectId) {
        if (objectId == null) {
            return null;
        }
        int slash = objectId.indexOf('/');
        return slash > 0 ? objectId.substring(0, slash) : objectId;
    }

    // -- Parser output (worker-messaging-request) ---------------------------------------

    /**
     * One XML produced by the parser. Upsert the {@link PipelineItem} by {@code fileName}
     * and increment the {@code parsed} counter on the owning {@link PipelineRun}. If the
     * item already existed in state {@code PARSED_PENDING} (response arrived first),
     * transition it to {@code ACCEPTED}; otherwise set state {@code PARSED}.
     */
    void applyParserOutput(PipelineEvent event) {
        String fileName = event.getFileName();
        if (fileName == null) {
            log.warn("worker-messaging-request event without fileName; skipping item update. messageId={}",
                    event.getMessageId());
            return;
        }
        String correlationId = event.getCorrelationId();
        ParsedXml parsedXml = extractXmlData(event.getPayloadRaw());
        PipelineItem.Parsed parsed = new PipelineItem.Parsed();
        parsed.setMessageId(event.getMessageId());
        parsed.setModuleName(event.getModuleName());
        parsed.setPublishedAt(event.getPublishTime());
        parsed.setData(parsedXml.data);
        parsed.setEventId(event.getId());

        // Look up current status to decide the transition.
        PipelineItem existing = mongoTemplate.findById(fileName, PipelineItem.class);
        PipelineItem.Status nextStatus =
                existing != null && existing.getStatus() == PipelineItem.Status.PARSED_PENDING
                        ? PipelineItem.Status.ACCEPTED
                        : PipelineItem.Status.PARSED;

        Query itemQuery = Query.query(Criteria.where("_id").is(fileName));
        Update itemUpdate = new Update()
                .setOnInsert("_id", fileName)
                .setOnInsert("responses", new ArrayList<>())
                .setOnInsert("responseCount", 0)
                .set("correlationId", correlationId)
                .set("entity", parsedXml.entity)
                .set("parsed", parsed)
                .set("status", nextStatus)
                .set("updatedAt", event.getPublishTime());
        mongoTemplate.upsert(itemQuery, itemUpdate, PipelineItem.class);
        // Mongo write succeeded ⇒ safe to notify observers. Note the broadcast is AFTER
        // the write (D3 of design): if the write had thrown, we'd never reach this line,
        // the handler NACKs, Pub/Sub re-delivers, and the dedup in PipelineEventWriter
        // prevents a double broadcast.
        broadcaster.itemUpdated(fileName, correlationId);

        if (correlationId != null) {
            incrementRunCounter(correlationId, "counters.parsed", 1, event.getPublishTime());
            // The counter increment touched the run document; emit run.updated so
            // dashboards/subscribers refetch the counters block.
            broadcaster.runUpdated(correlationId);
        }
    }

    /**
     * Lightweight tuple holding the entity name (root element) and a flat map of its
     * immediate children extracted from the parser's XML payload. {@link #entity} is
     * promoted to {@link PipelineItem#getEntity()} so it is queryable without having to
     * reach into {@code parsed.data}.
     */
    record ParsedXml(String entity, Map<String, Object> data) {
    }

    /**
     * Extract the small set of domain-relevant fields from the parser's XML payload.
     * Returns a {@link ParsedXml} tuple with the stripped root element name as the entity
     * and a flat map of its immediate children's text content. If the payload is empty,
     * hex-fallback (prefix {@code "0x"}) or malformed, returns an empty tuple so the
     * upsert still succeeds with {@code entity=null} and {@code data=empty}.
     */
    private ParsedXml extractXmlData(String xml) {
        Map<String, Object> data = new LinkedHashMap<>();
        if (xml == null || xml.isBlank() || xml.startsWith("0x")) {
            return new ParsedXml(null, data);
        }
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(false);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            Document doc = factory.newDocumentBuilder()
                    .parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
            Element root = doc.getDocumentElement();
            if (root == null) {
                return new ParsedXml(null, data);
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
            return new ParsedXml(rootName, data);
        } catch (Exception e) {
            log.debug("Failed to parse XML payload; keeping parsed.data minimal. error={}", e.toString());
            return new ParsedXml(null, data);
        }
    }

    private String stripNamespace(String qualifiedName) {
        int colon = qualifiedName.indexOf(':');
        return colon >= 0 ? qualifiedName.substring(colon + 1) : qualifiedName;
    }

    // -- Messaging response -------------------------------------------------------------

    /**
     * One acknowledgement from the downstream API. Dedup responses by {@code messageId}
     * (so Pub/Sub re-deliveries don't grow the array a second time), update
     * {@code responseCount}, transition status according to {@code acceptedCount}, and
     * increment the counters on the owning {@link PipelineRun}. If the item does not exist
     * yet (response arrived before parse), create it in {@code PARSED_PENDING}.
     */
    void applyMessagingResponse(PipelineEvent event) {
        String fileName = event.getFileName();
        if (fileName == null) {
            log.warn("worker-messaging-response event without fileName; skipping item update. messageId={}",
                    event.getMessageId());
            return;
        }
        String correlationId = event.getCorrelationId();
        int acceptedCount = extractAcceptedCount(event.getPayloadRaw());

        PipelineItem.Response response = new PipelineItem.Response();
        response.setMessageId(event.getMessageId());
        response.setPublishedAt(event.getPublishTime());
        response.setAcceptedCount(acceptedCount);
        response.setEventId(event.getId());

        // Dedup: only add if no entry with this messageId exists yet.
        // Note: $setOnInsert must NOT name the same path as $inc or $push (Mongo error 40).
        // $inc("responseCount", 1) on upsert creates the field with value 1 on insert; and
        // $push on a missing path auto-creates the array. So we only seed `_id` here.
        Query dedupQuery = Query.query(Criteria.where("_id").is(fileName)
                .and("responses.messageId").ne(event.getMessageId()));
        Update addResponse = new Update()
                .setOnInsert("_id", fileName)
                .push("responses", response)
                .inc("responseCount", 1)
                .set("correlationId", correlationId)
                .set("updatedAt", event.getPublishTime());
        UpdateResult pushResult = mongoTemplate.upsert(dedupQuery, addResponse, PipelineItem.class);

        // Status transition based on current state (post-insert).
        PipelineItem item = mongoTemplate.findById(fileName, PipelineItem.class);
        if (item != null) {
            PipelineItem.Status nextStatus;
            if (item.getParsed() == null) {
                nextStatus = PipelineItem.Status.PARSED_PENDING;
            } else if (acceptedCount > 0) {
                nextStatus = PipelineItem.Status.ACCEPTED;
            } else {
                nextStatus = PipelineItem.Status.REJECTED;
            }
            mongoTemplate.updateFirst(
                    Query.query(Criteria.where("_id").is(fileName)),
                    new Update().set("status", nextStatus),
                    PipelineItem.class);
        }

        // Only broadcast when the response was NOT a dedup — i.e. the item document was
        // either inserted or had its responses[] actually mutated. A Pub/Sub re-delivery
        // of the same messageId makes `dedupQuery` miss the existing doc, so
        // getModifiedCount()==0 and getUpsertedId()==null; skipping the broadcast there
        // keeps the UI from refetching after a reentry that produced zero state change.
        boolean responseActuallyAdded =
                pushResult.getUpsertedId() != null || pushResult.getModifiedCount() > 0;
        if (responseActuallyAdded) {
            broadcaster.itemUpdated(fileName, correlationId);
        }

        if (correlationId != null && responseActuallyAdded) {
            incrementRunCounter(correlationId, "counters.responded", 1, event.getPublishTime());
            if (acceptedCount > 0) {
                incrementRunCounter(correlationId, "counters.accepted", acceptedCount, null);
            }
            reconcileRunStatus(correlationId, event.getPublishTime());
            // One run.updated for the whole response — the counters + status reconcile
            // writes above all touched the same aggregate. Observers do a single refetch
            // of /runs/{cid} and see the final state.
            broadcaster.runUpdated(correlationId);
        }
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

    // -- Shared helpers -----------------------------------------------------------------

    private void incrementRunCounter(String correlationId, String field, int delta, Instant lastEventAt) {
        Query query = Query.query(Criteria.where("_id").is(correlationId));
        Update update = new Update()
                .setOnInsert("_id", correlationId)
                .inc(field, delta);
        // $setOnInsert cannot name the same path as $inc or Mongo rejects with error 40
        // ("would create a conflict"). The $inc itself initialises its own path to `delta`
        // when the document is inserted, so we only seed the OTHER counters here.
        for (String counter : COUNTER_FIELDS) {
            if (!counter.equals(field)) {
                update.setOnInsert(counter, 0);
            }
        }
        if (lastEventAt != null) {
            update.set("lastEventAt", lastEventAt);
        }
        mongoTemplate.upsert(query, update, PipelineRun.class);
        // Promote DISPATCHED → IN_PROGRESS the first time a parsed/responded counter moves.
        if (field.equals("counters.parsed") || field.equals("counters.responded")) {
            mongoTemplate.updateFirst(
                    Query.query(Criteria.where("_id").is(correlationId)
                            .and("status").is(PipelineRun.Status.DISPATCHED)),
                    new Update().set("status", PipelineRun.Status.IN_PROGRESS),
                    PipelineRun.class);
        }
    }

    private void reconcileRunStatus(String correlationId, Instant eventAt) {
        PipelineRun run = mongoTemplate.findById(correlationId, PipelineRun.class);
        if (run == null || run.getCounters() == null) {
            return;
        }
        PipelineRun.Counters c = run.getCounters();
        Integer expected = c.getExpectedItems();
        if (expected == null || expected <= 0) {
            return;
        }
        int responded = c.getResponded() == null ? 0 : c.getResponded();
        int accepted = c.getAccepted() == null ? 0 : c.getAccepted();
        if (responded < expected) {
            return;
        }
        PipelineRun.Status finalStatus = accepted >= expected
                ? PipelineRun.Status.COMPLETED
                : PipelineRun.Status.PARTIAL;
        Update statusUpdate = new Update()
                .set("status", finalStatus)
                .set("completedAt", eventAt);
        mongoTemplate.updateFirst(
                Query.query(Criteria.where("_id").is(correlationId)),
                statusUpdate,
                PipelineRun.class);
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
