package org.poscompiler.liverflow.ingestion.infra;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.poscompiler.liverflow.shared.core.model.IncomingMessage;
import org.poscompiler.liverflow.ingestion.core.port.in.IngestEventUseCase;
import org.poscompiler.liverflow.shared.core.model.PipelineStage;
import org.poscompiler.liverflow.shared.persistence.model.PipelineEvent;
import org.poscompiler.liverflow.shared.persistence.model.PipelineItem;
import org.poscompiler.liverflow.shared.persistence.model.PipelineRun;
import org.poscompiler.liverflow.shared.pubsub.PubSubIncomingMessage;
import org.poscompiler.liverflow.realtime.infra.PipelineChangeBroadcasterAdapter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * End-to-end integration test over the Mongo persistence layer. Boots a real
 * {@code mongo:7} container via Testcontainers and exercises the four scenarios the
 * spec requires: full happy-path run of 5 items, reordering (response before parse),
 * dedup of a re-delivered response, and dedup of a re-delivered event.
 *
 * <p>Requires Docker locally: {@link Testcontainers#disabledWithoutDocker()} marks the
 * suite as skipped when the daemon is unreachable, so {@code mvn test} on a machine
 * without Docker gets a {@code [INFO] Skipped: N} line rather than a failure.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "GCP_PROJECT_ID=test-project",
                "GCS_UPLOAD_SUBSCRIPTION_ID=sub-test",
                "ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID=sub-orch",
                "WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID=sub-req",
                "WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID=sub-resp",
                "spring.autoconfigure.exclude="
                        + "com.google.cloud.spring.autoconfigure.pubsub.GcpPubSubAutoConfiguration,"
                        + "com.google.cloud.spring.autoconfigure.core.GcpContextAutoConfiguration"
        }
)
@Import(PipelineMongoIntegrationTest.StubPubSubConfig.class)
class PipelineMongoIntegrationTest {

    @Container
    static MongoDBContainer mongo = new MongoDBContainer("mongo:7");

    @DynamicPropertySource
    static void mongoProps(DynamicPropertyRegistry registry) {
        registry.add("spring.mongodb.uri", mongo::getReplicaSetUrl);
    }

    @org.springframework.boot.test.context.TestConfiguration
    static class StubPubSubConfig {
        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.google.cloud.spring.pubsub.core.subscriber.PubSubSubscriberTemplate stubSubscriberTemplate() {
            com.google.cloud.spring.pubsub.core.subscriber.PubSubSubscriberTemplate template =
                    org.mockito.Mockito.mock(
                            com.google.cloud.spring.pubsub.core.subscriber.PubSubSubscriberTemplate.class);
            com.google.cloud.pubsub.v1.Subscriber subscriber =
                    org.mockito.Mockito.mock(com.google.cloud.pubsub.v1.Subscriber.class);
            org.mockito.Mockito.when(template.subscribe(
                            org.mockito.ArgumentMatchers.any(String.class),
                            org.mockito.ArgumentMatchers.any()))
                    .thenReturn(subscriber);
            return template;
        }
    }

    @Autowired
    IngestEventUseCase ingestEventUseCase;

    @Autowired
    MongoTemplate mongoTemplate;

    /**
     * Spy — not a mock — so the real {@link PipelineChangeBroadcasterAdapter#runUpdated} /
     * {@code runCreated} / {@code itemUpdated} logic still runs (it's a no-op anyway when
     * there are no registered WebSocket sessions, which this test has none of). The spy
     * lets us verify the exact sequence of calls that an end-to-end run triggers.
     */
    @MockitoSpyBean
    PipelineChangeBroadcasterAdapter broadcaster;

    @Test
    void fullRunOfFiveItemsReachesCompletedState() {
        String corr = "corr-happy";
        ingest(uploadMessage("upload-A"));
        ingest(orchestratorMessage("orch-A", corr, "upload-A", 1, 5));
        for (int i = 1; i <= 5; i++) {
            String fileName = "exchangeRate-" + i + ".xml";
            ingest(requestMessage("req-" + i, corr, fileName));
            ingest(responseMessage("resp-" + i, corr, fileName, 1));
        }

        PipelineRun run = mongoTemplate.findById(corr, PipelineRun.class);
        assertThat(run).isNotNull();
        assertThat(run.getStatus()).isEqualTo(PipelineRun.Status.COMPLETED);
        assertThat(run.getCounters().getExpectedItems()).isEqualTo(5);
        assertThat(run.getCounters().getParsed()).isEqualTo(5);
        assertThat(run.getCounters().getResponded()).isEqualTo(5);
        assertThat(run.getCounters().getAccepted()).isEqualTo(5);

        long items = mongoTemplate.count(
                org.springframework.data.mongodb.core.query.Query.query(
                        org.springframework.data.mongodb.core.query.Criteria
                                .where("correlationId").is(corr)),
                PipelineItem.class);
        assertThat(items).isEqualTo(5);
    }

    @Test
    void broadcasterReceivesExpectedEventSequenceOnHappyPath() {
        // Fresh correlationId per test to isolate the spy's call log.
        String corr = "corr-broadcast";
        String fileName = "exchangeRate-b1.xml";

        // Reset the spy here (and NOT in @BeforeEach) because Spring reuses the context
        // across @Test methods; previous scenarios would otherwise polute the counters.
        org.mockito.Mockito.reset(broadcaster);

        ingest(uploadMessage("upload-B"));
        // No matching run yet when upload arrives (orchestrator hasn't dispatched) ⇒ 0 broadcasts.
        org.mockito.Mockito.verifyNoInteractions(broadcaster);

        ingest(orchestratorMessage("orch-B", corr, "upload-B", 1, 1));
        // First-time INSERT of pipelineRuns ⇒ run.created.
        org.mockito.Mockito.verify(broadcaster).runCreated(corr);
        org.mockito.Mockito.verify(broadcaster, org.mockito.Mockito.never()).runUpdated(corr);

        ingest(requestMessage("req-B", corr, fileName));
        // Parser output: item.updated + run.updated (counter increment).
        org.mockito.Mockito.verify(broadcaster).itemUpdated(fileName, corr);
        org.mockito.Mockito.verify(broadcaster, org.mockito.Mockito.times(1)).runUpdated(corr);

        ingest(responseMessage("resp-B", corr, fileName, 1));
        // Response: another item.updated + another run.updated (counters.responded + reconcile).
        org.mockito.Mockito.verify(broadcaster, org.mockito.Mockito.times(2)).itemUpdated(fileName, corr);
        org.mockito.Mockito.verify(broadcaster, org.mockito.Mockito.times(2)).runUpdated(corr);
    }

    @Test
    void broadcasterSkipsDuplicateResponseReentry() {
        String corr = "corr-broadcast-dedup";
        String fileName = "exchangeRate-bd1.xml";
        org.mockito.Mockito.reset(broadcaster);

        ingest(orchestratorMessage("orch-BD", corr, "upload-BD", 1, 1));
        ingest(requestMessage("req-BD", corr, fileName));
        ingest(responseMessage("resp-BD", corr, fileName, 1));
        // After the first response: 1x itemUpdated (orchestrator) + 1x itemUpdated (request) + 1x itemUpdated (response)
        // and runCreated(1x) + runUpdated(1x after request) + runUpdated(1x after response) = 2 runUpdated calls.
        int baselineItemUpdates = org.mockito.Mockito.mockingDetails(broadcaster).getInvocations().stream()
                .filter(inv -> inv.getMethod().getName().equals("itemUpdated"))
                .mapToInt(inv -> 1).sum();
        int baselineRunUpdates = org.mockito.Mockito.mockingDetails(broadcaster).getInvocations().stream()
                .filter(inv -> inv.getMethod().getName().equals("runUpdated"))
                .mapToInt(inv -> 1).sum();

        // Re-deliver the same response messageId — Mongo-level dedup makes the push a no-op.
        ingest(responseMessage("resp-BD", corr, fileName, 1));

        int afterItemUpdates = org.mockito.Mockito.mockingDetails(broadcaster).getInvocations().stream()
                .filter(inv -> inv.getMethod().getName().equals("itemUpdated"))
                .mapToInt(inv -> 1).sum();
        int afterRunUpdates = org.mockito.Mockito.mockingDetails(broadcaster).getInvocations().stream()
                .filter(inv -> inv.getMethod().getName().equals("runUpdated"))
                .mapToInt(inv -> 1).sum();
        assertThat(afterItemUpdates)
                .as("re-delivered response must NOT emit a second item.updated")
                .isEqualTo(baselineItemUpdates);
        assertThat(afterRunUpdates)
                .as("re-delivered response must NOT emit a second run.updated")
                .isEqualTo(baselineRunUpdates);
    }

    @Test
    void responseBeforeParseTransitionsToAcceptedWhenParseArrives() {
        String corr = "corr-reorder";
        String fileName = "exchangeRate-r1.xml";
        ingest(responseMessage("resp-r1", corr, fileName, 1));

        PipelineItem pending = mongoTemplate.findById(fileName, PipelineItem.class);
        assertThat(pending).isNotNull();
        assertThat(pending.getStatus()).isEqualTo(PipelineItem.Status.PARSED_PENDING);
        assertThat(pending.getParsed()).isNull();

        ingest(requestMessage("req-r1", corr, fileName));

        PipelineItem accepted = mongoTemplate.findById(fileName, PipelineItem.class);
        assertThat(accepted.getStatus()).isEqualTo(PipelineItem.Status.ACCEPTED);
        assertThat(accepted.getParsed()).isNotNull();
    }

    @Test
    void dedupedResponsesDoNotGrowTheArrayTwice() {
        String corr = "corr-dedup";
        String fileName = "exchangeRate-d1.xml";
        ingest(requestMessage("req-d1", corr, fileName));
        ingest(responseMessage("resp-d1", corr, fileName, 1));
        // Same messageId arrives a second time (Pub/Sub re-delivery scenario).
        ingest(responseMessage("resp-d1", corr, fileName, 1));

        PipelineItem item = mongoTemplate.findById(fileName, PipelineItem.class);
        assertThat(item.getResponses()).hasSize(1);
        assertThat(item.getResponseCount()).isEqualTo(1);
    }

    @Test
    void redeliveryOfSameEventDoesNotCreateDuplicatePipelineEvent() {
        IngestEnvelope env = uploadMessage("upload-redeliver");
        // Deliver the same (listener, messageId) twice; the adapter must dedupe.
        PipelineEvent first = ingestAndReturn(env);
        PipelineEvent second = ingestAndReturn(env);

        assertThat(first.getId()).isEqualTo(second.getId());
        long count = mongoTemplate.count(
                org.springframework.data.mongodb.core.query.Query.query(
                        org.springframework.data.mongodb.core.query.Criteria
                                .where("listener").is("gcs-upload")
                                .and("messageId").is("upload-redeliver")),
                PipelineEvent.class);
        assertThat(count).isEqualTo(1);
    }

    @Test
    void eventIdPointersAreSeededOnTheHappyPath() {
        String corr = "corr-pointers";
        String fileName = "exchangeRate-ptr.xml";

        PipelineEvent uploadEvent = ingestAndReturn(uploadMessage("upload-ptr-A"));
        PipelineEvent orchestratorEvent = ingestAndReturn(
                orchestratorMessage("orch-ptr-A", corr, "upload-ptr-A", 1, 1));
        PipelineEvent requestEvent = ingestAndReturn(requestMessage("req-ptr-A", corr, fileName));
        PipelineEvent responseEvent = ingestAndReturn(responseMessage("resp-ptr-A", corr, fileName, 1));

        PipelineRun run = mongoTemplate.findById(corr, PipelineRun.class);
        assertThat(run).isNotNull();
        assertThat(run.getSource()).isNotNull();
        assertThat(run.getSource().getUploadEventId())
                .as("source.uploadEventId must match the gcs-upload event's _id")
                .isEqualTo(uploadEvent.getId());
        assertThat(run.getSource().getOrchestratorEventId())
                .as("source.orchestratorEventId must match the orchestrator event's _id")
                .isEqualTo(orchestratorEvent.getId());

        PipelineItem item = mongoTemplate.findById(fileName, PipelineItem.class);
        assertThat(item).isNotNull();
        assertThat(item.getParsed()).isNotNull();
        assertThat(item.getParsed().getEventId())
                .as("parsed.eventId must match the worker-messaging-request event's _id")
                .isEqualTo(requestEvent.getId());
        assertThat(item.getResponses()).hasSize(1);
        assertThat(item.getResponses().get(0).getEventId())
                .as("responses[0].eventId must match the worker-messaging-response event's _id")
                .isEqualTo(responseEvent.getId());
    }

    @Test
    void lateUploadBackfillsUploadEventIdOnExistingRun() {
        String corr = "corr-late-upload";

        // Orchestrator arrives FIRST (reordering scenario). The orchestrator's own lookup
        // via findByStageAndMessageId returns empty, so source.uploadEventId stays null.
        PipelineEvent orchestratorEvent = ingestAndReturn(
                orchestratorMessage("orch-late-A", corr, "upload-late-A", 1, 1));

        PipelineRun afterOrchestrator = mongoTemplate.findById(corr, PipelineRun.class);
        assertThat(afterOrchestrator).isNotNull();
        assertThat(afterOrchestrator.getSource().getOrchestratorEventId())
                .isEqualTo(orchestratorEvent.getId());
        assertThat(afterOrchestrator.getSource().getUploadEventId())
                .as("source.uploadEventId must be null until the upload event arrives")
                .isNull();

        // Upload arrives AFTER the orchestrator. applyGcsUpload now backfills the pointer
        // via updateFirst matching on source.gcsMessageId + source.uploadEventId == null.
        PipelineEvent uploadEvent = ingestAndReturn(uploadMessage("upload-late-A"));

        PipelineRun afterUpload = mongoTemplate.findById(corr, PipelineRun.class);
        assertThat(afterUpload.getSource().getUploadEventId())
                .as("late upload must backfill source.uploadEventId on the pre-existing run")
                .isEqualTo(uploadEvent.getId());
        assertThat(afterUpload.getSource().getOrchestratorEventId())
                .as("orchestrator pointer must remain unchanged")
                .isEqualTo(orchestratorEvent.getId());
    }

    // --- helpers --------------------------------------------------------------------

    private void ingest(IngestEnvelope env) {
        ingestAndReturn(env);
    }

    /**
     * Dispatches the envelope through the inbound use case and then reads the persisted
     * {@code pipelineEvents} document back by {@code (listener, messageId)} so tests can
     * assert on the Mongo {@code ObjectId} assigned by the adapter. The use case is void
     * (Fase 4), so this readback is the only way to get the generated id — the
     * adapter-level dedup makes it idempotent across re-deliveries.
     */
    private PipelineEvent ingestAndReturn(IngestEnvelope env) {
        ingestEventUseCase.ingest(toIncomingMessage(env.message), env.listener, env.stage);
        PipelineEvent persisted = mongoTemplate.findOne(
                org.springframework.data.mongodb.core.query.Query.query(
                        org.springframework.data.mongodb.core.query.Criteria
                                .where("listener").is(env.listener)
                                .and("messageId").is(env.message.messageId())),
                PipelineEvent.class);
        if (persisted == null) {
            throw new AssertionError("pipelineEvents document not found for listener="
                    + env.listener + ", messageId=" + env.message.messageId());
        }
        return persisted;
    }

    private static IncomingMessage toIncomingMessage(PubSubIncomingMessage m) {
        return new IncomingMessage(m.messageId(), m.publishTime(), m.payload(), m.attributes());
    }

    private IngestEnvelope uploadMessage(String messageId) {
        String json = "{\"bucket\":\"posbucket\",\"name\":\"exrates/tdc.dat.txt\","
                + "\"generation\":\"1760000000000000\",\"md5Hash\":\"deadbeef\",\"size\":2048}";
        PubSubIncomingMessage msg = new PubSubIncomingMessage(
                messageId,
                Instant.parse("2026-10-13T17:19:08.000Z"),
                json.getBytes(StandardCharsets.UTF_8),
                Map.of("eventType", "OBJECT_FINALIZE"));
        return new IngestEnvelope(msg, "gcs-upload", PipelineStage.GCS_UPLOAD);
    }

    private IngestEnvelope orchestratorMessage(String messageId, String correlationId,
            String gcsMessageId, int startLine, int endLine) {
        String json = "{\"filePath\":\"gs://posbucket/exrates/tdc.dat.txt\","
                + "\"chunkIndex\":0,\"totalChunkCount\":1,"
                + "\"startLine\":" + startLine + ",\"endLine\":" + endLine + "}";
        Map<String, String> attrs = new LinkedHashMap<>();
        attrs.put("x-correlation-id", correlationId);
        attrs.put("x-gcs-message-id", gcsMessageId);
        attrs.put("x-source-bucket", "posbucket");
        attrs.put("x-source-object-id", "exrates/tdc.dat.txt");
        attrs.put("x-source-generation", "1760000000000000");
        PubSubIncomingMessage msg = new PubSubIncomingMessage(
                messageId,
                Instant.parse("2026-10-13T17:19:09.957Z"),
                json.getBytes(StandardCharsets.UTF_8),
                attrs);
        return new IngestEnvelope(msg, "orchestrator-exrates", PipelineStage.ORCHESTRATOR);
    }

    private IngestEnvelope requestMessage(String messageId, String correlationId, String fileName) {
        String xml = "<exchangeRate><fromCurrencyId>USD</fromCurrencyId>"
                + "<toCurrencyId>MXN</toCurrencyId><regionId>MX</regionId>"
                + "<buyRate>18.50</buyRate><sellRate>19.25</sellRate></exchangeRate>";
        Map<String, String> attrs = new LinkedHashMap<>();
        attrs.put("x-correlation-id", correlationId);
        attrs.put("x-file-name", fileName);
        attrs.put("x-module-name", "rate-parser-worker");
        PubSubIncomingMessage msg = new PubSubIncomingMessage(
                messageId,
                Instant.parse("2026-10-13T17:19:10.944Z"),
                xml.getBytes(StandardCharsets.UTF_8),
                attrs);
        return new IngestEnvelope(msg, "worker-messaging-request", PipelineStage.WORKER_MESSAGING_REQUEST);
    }

    private IngestEnvelope responseMessage(String messageId, String correlationId, String fileName,
            int acceptedCount) {
        String json = "[{\"entityName\":\"exchangeRate\",\"acceptedCount\":" + acceptedCount + "}]";
        Map<String, String> attrs = new LinkedHashMap<>();
        attrs.put("x-correlation-id", correlationId);
        attrs.put("x-file-name", fileName);
        attrs.put("x-module-name", "messaging-worker");
        PubSubIncomingMessage msg = new PubSubIncomingMessage(
                messageId,
                Instant.parse("2026-10-13T17:19:12.000Z"),
                json.getBytes(StandardCharsets.UTF_8),
                attrs);
        return new IngestEnvelope(msg, "worker-messaging-response", PipelineStage.WORKER_MESSAGING_RESPONSE);
    }

    private record IngestEnvelope(PubSubIncomingMessage message, String listener, PipelineStage stage) {
    }

    // Convenience: fetch all items for assertions (currently unused in asserts above but kept
    // for easy evolution).
    private List<PipelineItem> allItems() {
        return mongoTemplate.findAll(PipelineItem.class);
    }
}
