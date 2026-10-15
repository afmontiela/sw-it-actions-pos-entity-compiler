package org.poscompiler.monitor.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.poscompiler.monitor.rest.PipelineRestTestSupport.get;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.poscompiler.monitor.persistence.PipelineEventRepository;
import org.poscompiler.monitor.persistence.model.PipelineEvent;
import org.poscompiler.monitor.persistence.model.PipelineStage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

/**
 * Covers the mandatory-filter contract of {@link PipelineEventsController}: at least one
 * of {@code correlationId}, {@code listener}, {@code stage} must be present, otherwise
 * {@code 400}. Also sanity-checks the happy path (filter by {@code correlationId}).
 */
@SpringBootTest(
        webEnvironment = RANDOM_PORT,
        properties = {
                "GCP_PROJECT_ID=test-project",
                "GCS_UPLOAD_SUBSCRIPTION_ID=test-sub",
                "ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID=test-orch-exrates",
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
    private MongoTemplate mongoTemplate;

    @Autowired
    private PipelineEventRepository eventRepository;

    @BeforeEach
    void resetMocks() {
        reset(mongoTemplate, eventRepository);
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
        PipelineEvent event = sampleEvent("cid-1");
        when(mongoTemplate.count(any(Query.class), eq(PipelineEvent.class))).thenReturn(1L);
        when(mongoTemplate.find(any(Query.class), eq(PipelineEvent.class))).thenReturn(List.of(event));

        HttpResponse<String> response = get(port, "/api/pipeline/events?correlationId=cid-1");

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"totalCount\":1"), response.body());
        assertTrue(response.body().contains("\"correlationId\":\"cid-1\""), response.body());
        assertTrue(response.body().contains("\"stage\":\"ORCHESTRATOR\""), response.body());
        // ObjectId → 24-char hex
        assertTrue(response.body().contains(event.getId().toHexString()), response.body());
    }

    @Test
    void returns400ForInvalidStage() throws Exception {
        HttpResponse<String> response = get(port, "/api/pipeline/events?stage=NOT_A_STAGE");

        assertEquals(400, response.statusCode());
        assertTrue(response.body().contains("Invalid stage"), response.body());
    }

    @Test
    void detailReturnsEventByObjectIdHex() throws Exception {
        PipelineEvent event = sampleEvent("cid-7");
        when(eventRepository.findById(event.getId())).thenReturn(Optional.of(event));

        HttpResponse<String> response = get(port, "/api/pipeline/events/" + event.getId().toHexString());

        assertEquals(200, response.statusCode());
        // The event's own id field is serialized as "id" (24-char hex) by PipelineEventResponse,
        // consistent with the already-shipped list endpoint. "eventId" is reserved for
        // pointer fields on OTHER documents (pipelineRuns.source.*, pipelineItems.parsed/responses[*]).
        assertTrue(response.body().contains("\"id\":\"" + event.getId().toHexString() + "\""),
                response.body());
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
        ObjectId missing = new ObjectId();
        when(eventRepository.findById(missing)).thenReturn(Optional.empty());

        HttpResponse<String> response = get(port, "/api/pipeline/events/" + missing.toHexString());

        assertEquals(404, response.statusCode());
        assertTrue(response.body().contains("\"error\":\"NOT_FOUND\""), response.body());
        assertTrue(response.body().contains("eventId=" + missing.toHexString()), response.body());
    }

    private static PipelineEvent sampleEvent(String correlationId) {
        PipelineEvent event = new PipelineEvent();
        event.setId(new ObjectId());
        event.setListener("orchestrator-exrates");
        event.setStage(PipelineStage.ORCHESTRATOR);
        event.setMessageId("msg-1");
        event.setCorrelationId(correlationId);
        event.setFileName("exchangeRate-1.xml");
        event.setModuleName("exrates");
        event.setAttributes(Map.of("x-correlation-id", correlationId));
        event.setPayloadRaw("{\"ok\":true}");
        event.setPublishTime(Instant.parse("2026-10-13T10:00:00Z"));
        event.setReceivedAt(Instant.parse("2026-10-13T10:00:01Z"));
        return event;
    }
}
