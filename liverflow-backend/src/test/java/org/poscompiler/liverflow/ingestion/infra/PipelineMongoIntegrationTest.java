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
 * End-to-end integration test over the Mongo persistence layer.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "GCP_PROJECT_ID=test-project",
                "GCS_UPLOAD_SUBSCRIPTION_ID=sub-test",
                "ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID=sub-orch",
                "ORCHESTRATOR_PRICES_SUBSCRIPTION_ID=sub-orch-prices",
                "ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID=sub-orch-prices-dlq",
                "ORCHESTRATOR_PRICES_TOPIC_ID=topic-orch-prices",
                "ORCHESTRATOR_CONTROL_SUBSCRIPTION_ID=test-orch-control",
                "WORKER_PARSER_TELEMETRY_SUBSCRIPTION_ID=test-worker-parser-telemetry",
                "WORKER_PERSISTENCE_SUBSCRIPTION_ID=test-worker-persistence",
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

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.google.cloud.spring.pubsub.core.publisher.PubSubPublisherTemplate stubPublisherTemplate() {
            return org.mockito.Mockito.mock(
                    com.google.cloud.spring.pubsub.core.publisher.PubSubPublisherTemplate.class);
        }
    }

    @Autowired
    IngestEventUseCase ingestEventUseCase;

    @Autowired
    MongoTemplate mongoTemplate;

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
        String corr = "corr-broadcast";
        String fileName = "exchangeRate-b1.xml";

        org.mockito.Mockito.reset(broadcaster);

        ingest(uploadMessage("upload-B"));
        org.mockito.Mockito.verifyNoInteractions(broadcaster);

        ingest(orchestratorMessage("orch-B", corr, "upload-B", 1, 1));
        org.mockito.Mockito.verify(broadcaster).runCreated(corr);
        org.mockito.Mockito.verify(broadcaster, org.mockito.Mockito.never()).runUpdated(corr);

        ingest(requestMessage("req-B", corr, fileName));
        org.mockito.Mockito.verify(broadcaster).itemUpdated(fileName, corr);
        org.mockito.Mockito.verify(broadcaster, org.mockito.Mockito.times(1)).runUpdated(corr);

        ingest(responseMessage("resp-B", corr, fileName, 1));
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

        int baselineItemUpdates = org.mockito.Mockito.mockingDetails(broadcaster).getInvocations().stream()
                .filter(inv -> inv.getMethod().getName().equals("itemUpdated"))
                .mapToInt(inv -> 1).sum();
        int baselineRunUpdates = org.mockito.Mockito.mockingDetails(broadcaster).getInvocations().stream()
                .filter(inv -> inv.getMethod().getName().equals("runUpdated"))
                .mapToInt(inv -> 1).sum();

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

        PipelineItem pending = mongoTemplate.findById(PipelineItem.composeId(corr, fileName), PipelineItem.class);
        assertThat(pending).isNotNull();
        assertThat(pending.getFileName()).isEqualTo(fileName);
        assertThat(pending.getStatus()).isEqualTo(PipelineItem.Status.PARSED_PENDING);
        assertThat(pending.getParsed()).isNull();

        ingest(requestMessage("req-r1", corr, fileName));

        PipelineItem accepted = mongoTemplate.findById(PipelineItem.composeId(corr, fileName), PipelineItem.class);
        assertThat(accepted.getStatus()).isEqualTo(PipelineItem.Status.ACCEPTED);
        assertThat(accepted.getParsed()).isNotNull();
    }

    @Test
    void dedupedResponsesDoNotGrowTheArrayTwice() {
        String corr = "corr-dedup";
        String fileName = "exchangeRate-d1.xml";
        ingest(requestMessage("req-d1", corr, fileName));
        ingest(responseMessage("resp-d1", corr, fileName, 1));
        ingest(responseMessage("resp-d1", corr, fileName, 1));

        PipelineItem item = mongoTemplate.findById(PipelineItem.composeId(corr, fileName), PipelineItem.class);
        assertThat(item.getResponses()).hasSize(1);
        assertThat(item.getResponseCount()).isEqualTo(1);
    }

    @Test
    void sameFileNameAcrossTwoRunsDoesNotCollideInPipelineItems() {
        String fileName = "price-batch-0-0.xml";
        String corr1 = "corr-prices-1";
        String corr2 = "corr-prices-2";

        ingest(requestMessage("req-p1", corr1, fileName));
        ingest(responseMessage("resp-p1", corr1, fileName, 3));

        ingest(requestMessage("req-p2", corr2, fileName));
        ingest(responseMessage("resp-p2", corr2, fileName, 0));

        PipelineItem item1 = mongoTemplate.findById(PipelineItem.composeId(corr1, fileName), PipelineItem.class);
        PipelineItem item2 = mongoTemplate.findById(PipelineItem.composeId(corr2, fileName), PipelineItem.class);

        assertThat(item1).isNotNull();
        assertThat(item1.getFileName()).isEqualTo(fileName);
        assertThat(item1.getCorrelationId()).isEqualTo(corr1);
        assertThat(item1.getStatus()).isEqualTo(PipelineItem.Status.ACCEPTED);

        assertThat(item2).isNotNull();
        assertThat(item2.getFileName()).isEqualTo(fileName);
        assertThat(item2.getCorrelationId()).isEqualTo(corr2);
        assertThat(item2.getStatus()).isEqualTo(PipelineItem.Status.REJECTED);
    }

    @Test
    void redeliveryOfSameEventDoesNotCreateDuplicatePipelineEvent() {
        IngestEnvelope env = uploadMessage("upload-redeliver");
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

        assertThat(requestEvent.getPayloadRaw()).isNull();

        PipelineRun run = mongoTemplate.findById(corr, PipelineRun.class);
        assertThat(run).isNotNull();
        assertThat(run.getSource()).isNotNull();
        assertThat(run.getSource().getUploadEventId())
                .as("source.uploadEventId must match the gcs-upload event's _id")
                .isEqualTo(uploadEvent.getId());
        assertThat(run.getSource().getOrchestratorEventId())
                .as("source.orchestratorEventId must match the orchestrator event's _id")
                .isEqualTo(orchestratorEvent.getId());

        PipelineItem item = mongoTemplate.findById(PipelineItem.composeId(corr, fileName), PipelineItem.class);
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

        PipelineEvent orchestratorEvent = ingestAndReturn(
                orchestratorMessage("orch-late-A", corr, "upload-late-A", 1, 1));

        PipelineRun afterOrchestrator = mongoTemplate.findById(corr, PipelineRun.class);
        assertThat(afterOrchestrator).isNotNull();
        assertThat(afterOrchestrator.getSource().getOrchestratorEventId())
                .isEqualTo(orchestratorEvent.getId());
        assertThat(afterOrchestrator.getSource().getUploadEventId())
                .as("source.uploadEventId must be null until the upload event arrives")
                .isNull();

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

    private List<PipelineItem> allItems() {
        return mongoTemplate.findAll(PipelineItem.class);
    }
}
