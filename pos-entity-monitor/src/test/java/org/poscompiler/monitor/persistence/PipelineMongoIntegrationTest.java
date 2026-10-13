package org.poscompiler.monitor.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.poscompiler.monitor.persistence.model.PipelineEvent;
import org.poscompiler.monitor.persistence.model.PipelineItem;
import org.poscompiler.monitor.persistence.model.PipelineRun;
import org.poscompiler.monitor.persistence.model.PipelineStage;
import org.poscompiler.monitor.pubsub.PubSubIncomingMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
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
    PipelineEventWriter writer;

    @Autowired
    PipelineRunService runService;

    @Autowired
    MongoTemplate mongoTemplate;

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
        PubSubIncomingMessage msg = uploadMessage("upload-redeliver").message;
        PipelineEvent first = writer.append(msg, "gcs-upload", PipelineStage.GCS_UPLOAD);
        PipelineEvent second = writer.append(msg, "gcs-upload", PipelineStage.GCS_UPLOAD);

        assertThat(first.getId()).isEqualTo(second.getId());
        long count = mongoTemplate.count(
                org.springframework.data.mongodb.core.query.Query.query(
                        org.springframework.data.mongodb.core.query.Criteria
                                .where("listener").is("gcs-upload")
                                .and("messageId").is("upload-redeliver")),
                PipelineEvent.class);
        assertThat(count).isEqualTo(1);
    }

    // --- helpers --------------------------------------------------------------------

    private void ingest(IngestEnvelope env) {
        PipelineEvent event = writer.append(env.message, env.listener, env.stage);
        runService.apply(event);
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
