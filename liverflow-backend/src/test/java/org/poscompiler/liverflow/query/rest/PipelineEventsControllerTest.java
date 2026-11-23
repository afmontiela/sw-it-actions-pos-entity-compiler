package org.poscompiler.liverflow.query.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.poscompiler.liverflow.query.rest.PipelineRestTestSupport.get;
import static org.poscompiler.liverflow.query.rest.PipelineRestTestSupport.post;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.poscompiler.liverflow.shared.core.model.PipelineEvent;
import org.poscompiler.liverflow.shared.core.model.PipelineStage;
import org.poscompiler.liverflow.shared.core.port.in.EventListCriteria;
import org.poscompiler.liverflow.shared.core.port.in.PageOf;
import org.poscompiler.liverflow.query.core.port.in.QueryPipelineEventUseCase;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Covers the mandatory-filter contract of {@link PipelineEventsController}: at least one
 * of {@code correlationId}, {@code listener}, {@code stage} must be present, otherwise
 * {@code 400}. Also sanity-checks the happy paths (filtered listing + detail by hex id).
 *
 * <p>Fase 6 re-wiring: the controller depends on {@link QueryPipelineEventUseCase}; the
 * previous {@code MongoTemplate} + {@code PipelineEventRepository} wiring is gone. Tests
 * stub the use case directly.
 */
@SpringBootTest(
        webEnvironment = RANDOM_PORT,
        properties = {
                "GCP_PROJECT_ID=test-project",
                "GCS_UPLOAD_SUBSCRIPTION_ID=test-sub",
                "ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID=test-orch-exrates",
                "ORCHESTRATOR_PRICES_SUBSCRIPTION_ID=test-orch-prices",
                "ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID=test-orch-prices-dlq",
                "ORCHESTRATOR_PRICES_TOPIC_ID=test-orch-prices-topic",
                "ORCHESTRATOR_CONTROL_SUBSCRIPTION_ID=test-orch-control",
                "WORKER_PARSER_TELEMETRY_SUBSCRIPTION_ID=test-worker-parser-telemetry",
                "WORKER_PERSISTENCE_SUBSCRIPTION_ID=test-worker-persistence",
                "WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID=test-wmr",
                "WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID=test-wmresp",
                "MONGODB_URI=mongodb://localhost:27017/test",
                "monitor.persistence.initialize-indexes=false",
                "spring.autoconfigure.exclude="
                        + "com.google.cloud.spring.autoconfigure.pubsub.GcpPubSubAutoConfiguration,"
                        + "com.google.cloud.spring.autoconfigure.core.GcpContextAutoConfiguration,"
                        + "org.springframework.boot.mongodb.autoconfigure.MongoAutoConfiguration,"
                        + "org.springframework.boot.data.mongodb.autoconfigure.DataMongoAutoConfiguration,"
                        + "org.springframework.boot.data.mongodb.autoconfigure.DataMongoRepositoriesAutoConfiguration"
        }
)
@Import(PipelineRestTestSupport.StubbedCollaboratorsConfig.class)
class PipelineEventsControllerTest {

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private QueryPipelineEventUseCase useCase;

    @BeforeEach
    void resetMocks() {
        reset(useCase);
    }

    @Test
    void returns400WhenNoFilterIsProvided() throws Exception {
        HttpResponse<String> response = get(port, "/api/pipeline/events");

        assertEquals(400, response.statusCode());
        assertTrue(response.body().contains("\"error\":\"BAD_REQUEST\""), response.body());
        assertTrue(response.body().contains("At least one filter is required"), response.body());
    }

    @Test
    void returnsEventsFilteredByCorrelationId() throws Exception {
        String hex = new ObjectId().toHexString();
        PipelineEvent event = sampleEvent(hex, "cid-1");
        when(useCase.list(any(EventListCriteria.class)))
                .thenReturn(new PageOf<>(List.of(event), 1L, 0, 50));

        HttpResponse<String> response = get(port, "/api/pipeline/events?correlationId=cid-1");

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"totalCount\":1"), response.body());
        assertTrue(response.body().contains("\"correlationId\":\"cid-1\""), response.body());
        assertTrue(response.body().contains("\"stage\":\"ORCHESTRATOR\""), response.body());
        // ObjectId → 24-char hex preserved
        assertTrue(response.body().contains(hex), response.body());
    }

    @Test
    void returnsEventsFilteredByDlqStage() throws Exception {
        String hex = new ObjectId().toHexString();
        PipelineEvent event = new PipelineEvent(
                hex,
                "orchestrator-prices-dlq",
                PipelineStage.DLQ,
                "dlq-msg-1",
                "cid-dlq",
                null,
                null,
                Map.of("CloudPubSubDeadLetterSourceDeliveryCount", "5"),
                "{\"correlationId\":\"cid-dlq\"}",
                Instant.parse("2026-10-13T10:00:00Z"),
                Instant.parse("2026-10-13T10:00:01Z"));
        when(useCase.list(any(EventListCriteria.class)))
                .thenReturn(new PageOf<>(List.of(event), 1L, 0, 50));

        HttpResponse<String> response = get(port, "/api/pipeline/events?stage=DLQ");

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"stage\":\"DLQ\""), response.body());
        assertTrue(response.body().contains("\"listener\":\"orchestrator-prices-dlq\""), response.body());
    }

    @Test
    void returns400ForInvalidStage() throws Exception {
        HttpResponse<String> response = get(port, "/api/pipeline/events?stage=NOT_A_STAGE");

        assertEquals(400, response.statusCode());
        assertTrue(response.body().contains("Invalid stage"), response.body());
    }

    @Test
    void detailReturnsEventByObjectIdHex() throws Exception {
        String hex = new ObjectId().toHexString();
        PipelineEvent event = sampleEvent(hex, "cid-7");
        when(useCase.findById(hex)).thenReturn(Optional.of(event));

        HttpResponse<String> response = get(port, "/api/pipeline/events/" + hex);

        assertEquals(200, response.statusCode());
        // The event's own id field is serialized as "id" (24-char hex) by PipelineEventResponse,
        // consistent with the already-shipped list endpoint. "eventId" is reserved for
        // pointer fields on OTHER documents (pipelineRuns.source.*, pipelineItems.parsed/responses[*]).
        assertTrue(response.body().contains("\"id\":\"" + hex + "\""), response.body());
        assertTrue(response.body().contains("\"correlationId\":\"cid-7\""), response.body());
        assertTrue(response.body().contains("\"stage\":\"ORCHESTRATOR\""), response.body());
        assertTrue(response.body().contains("\"payloadRaw\":\"{\\\"ok\\\":true}\""), response.body());
    }

    @Test
    void detailReturns400ForMalformedEventId() throws Exception {
        HttpResponse<String> response = get(port, "/api/pipeline/events/not-a-hex-id");

        assertEquals(400, response.statusCode());
        assertTrue(response.body().contains("\"error\":\"BAD_REQUEST\""), response.body());
        assertTrue(response.body().contains("Invalid eventId"), response.body());
    }

    @Test
    void detailReturns404ForMissingEventId() throws Exception {
        String hex = new ObjectId().toHexString();
        when(useCase.findById(hex)).thenReturn(Optional.empty());

        HttpResponse<String> response = get(port, "/api/pipeline/events/" + hex);

        assertEquals(404, response.statusCode());
        assertTrue(response.body().contains("\"error\":\"NOT_FOUND\""), response.body());
        assertTrue(response.body().contains("eventId=" + hex), response.body());
    }

    @Test
    void republishReturns200WithUpdatedAuditFields() throws Exception {
        String hex = new ObjectId().toHexString();
        PipelineEvent republished = new PipelineEvent(
                hex,
                "orchestrator-prices-dlq",
                PipelineStage.DLQ,
                "dlq-msg-1",
                "cid-dlq",
                null,
                null,
                Map.of("CloudPubSubDeadLetterSourceDeliveryCount", "5"),
                "{\"correlationId\":\"cid-dlq\"}",
                Instant.parse("2026-10-13T10:00:00Z"),
                Instant.parse("2026-10-13T10:00:01Z"),
                Instant.parse("2026-10-13T10:05:00Z"),
                "repub-msg-42",
                1);
        when(useCase.republishDlqEvent(hex)).thenReturn(Optional.of(republished));

        HttpResponse<String> response = post(port, "/api/pipeline/events/" + hex + "/republish");

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"id\":\"" + hex + "\""), response.body());
        assertTrue(response.body().contains("\"stage\":\"DLQ\""), response.body());
        assertTrue(response.body().contains("\"republishedMessageId\":\"repub-msg-42\""), response.body());
        assertTrue(response.body().contains("\"republishCount\":1"), response.body());
    }

    @Test
    void republishReturns404ForMissingEventId() throws Exception {
        String hex = new ObjectId().toHexString();
        when(useCase.republishDlqEvent(hex)).thenReturn(Optional.empty());

        HttpResponse<String> response = post(port, "/api/pipeline/events/" + hex + "/republish");

        assertEquals(404, response.statusCode());
        assertTrue(response.body().contains("\"error\":\"NOT_FOUND\""), response.body());
        assertTrue(response.body().contains("eventId=" + hex), response.body());
    }

    @Test
    void republishReturns400ForNonDlqEvent() throws Exception {
        String hex = new ObjectId().toHexString();
        when(useCase.republishDlqEvent(hex))
                .thenThrow(new IllegalArgumentException("Only DLQ events can be republished"));

        HttpResponse<String> response = post(port, "/api/pipeline/events/" + hex + "/republish");

        assertEquals(400, response.statusCode());
        assertTrue(response.body().contains("\"error\":\"BAD_REQUEST\""), response.body());
        assertTrue(response.body().contains("Only DLQ events can be republished"), response.body());
    }

    @Test
    void republishReturns400ForMalformedEventId() throws Exception {
        HttpResponse<String> response = post(port, "/api/pipeline/events/not-a-hex-id/republish");

        assertEquals(400, response.statusCode());
        assertTrue(response.body().contains("\"error\":\"BAD_REQUEST\""), response.body());
        assertTrue(response.body().contains("Invalid eventId"), response.body());
    }

    private static PipelineEvent sampleEvent(String hex, String correlationId) {
        return new PipelineEvent(
                hex,
                "orchestrator-exrates",
                PipelineStage.ORCHESTRATOR,
                "msg-1",
                correlationId,
                "exchangeRate-1.xml",
                "exrates",
                Map.of("x-correlation-id", correlationId),
                "{\"ok\":true}",
                Instant.parse("2026-10-13T10:00:00Z"),
                Instant.parse("2026-10-13T10:00:01Z"));
    }
}
