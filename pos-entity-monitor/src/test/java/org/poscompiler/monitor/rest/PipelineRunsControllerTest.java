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
import java.util.Optional;

import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.poscompiler.monitor.persistence.PipelineItemRepository;
import org.poscompiler.monitor.persistence.PipelineRunRepository;
import org.poscompiler.monitor.persistence.model.PipelineItem;
import org.poscompiler.monitor.persistence.model.PipelineRun;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

/**
 * End-to-end REST tests for {@link PipelineRunsController} — pattern mirrors
 * {@code entity-compiler}'s {@code ConversionRestControllerTest}: real embedded server on
 * {@code RANDOM_PORT}, JDK {@code HttpClient} as the client (no MockMvc).
 *
 * <p>The persistence collaborators are stubbed via {@link PipelineRestTestSupport.StubbedCollaboratorsConfig}
 * — see its javadoc for why {@code @MockitoBean} on {@code MongoTemplate} doesn't work
 * here. Testcontainers coverage against a real Mongo lives in
 * {@link org.poscompiler.monitor.persistence.PipelineMongoIntegrationTest}, skipped on
 * machines without Docker.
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
class PipelineRunsControllerTest {

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private PipelineRunRepository runRepository;

    @Autowired
    private PipelineItemRepository itemRepository;

    @Autowired
    private MongoTemplate mongoTemplate;

    @BeforeEach
    void resetMocks() {
        reset(runRepository, itemRepository, mongoTemplate);
    }

    @Test
    void listsRunsWithEnvelope() throws Exception {
        PipelineRun run = sampleRun("abc-123");
        when(mongoTemplate.count(any(Query.class), eq(PipelineRun.class))).thenReturn(1L);
        when(mongoTemplate.find(any(Query.class), eq(PipelineRun.class))).thenReturn(List.of(run));

        HttpResponse<String> response = get(port, "/api/pipeline/runs?pageSize=10");

        assertEquals(200, response.statusCode());
        String body = response.body();
        assertTrue(body.contains("\"items\""), "envelope must include items key: " + body);
        assertTrue(body.contains("\"totalCount\":1"), body);
        assertTrue(body.contains("\"page\":0"), body);
        assertTrue(body.contains("\"pageSize\":10"), body);
        assertTrue(body.contains("abc-123"), body);
    }

    @Test
    void clampsPageSizeToMax() throws Exception {
        when(mongoTemplate.count(any(Query.class), eq(PipelineRun.class))).thenReturn(0L);
        when(mongoTemplate.find(any(Query.class), eq(PipelineRun.class))).thenReturn(List.of());

        HttpResponse<String> response = get(port, "/api/pipeline/runs?pageSize=9999");

        assertEquals(200, response.statusCode());
        // Default max is 200
        assertTrue(response.body().contains("\"pageSize\":200"), response.body());
    }

    @Test
    void returnsRunDetail() throws Exception {
        when(runRepository.findById("abc-123")).thenReturn(Optional.of(sampleRun("abc-123")));

        HttpResponse<String> response = get(port, "/api/pipeline/runs/abc-123");

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"correlationId\":\"abc-123\""), response.body());
        assertTrue(response.body().contains("\"status\":\"COMPLETED\""), response.body());
    }

    @Test
    void returns404ForMissingRun() throws Exception {
        when(runRepository.findById("missing")).thenReturn(Optional.empty());

        HttpResponse<String> response = get(port, "/api/pipeline/runs/missing");

        assertEquals(404, response.statusCode());
        assertTrue(response.body().contains("\"error\":\"NOT_FOUND\""), response.body());
        assertTrue(response.body().contains("\"path\":\"/api/pipeline/runs/missing\""), response.body());
    }

    @Test
    void returns400ForInvalidStatus() throws Exception {
        HttpResponse<String> response = get(port, "/api/pipeline/runs?status=NOT_A_STATUS");

        assertEquals(400, response.statusCode());
        assertTrue(response.body().contains("\"error\":\"BAD_REQUEST\""), response.body());
        assertTrue(response.body().contains("Invalid run status"), response.body());
    }

    @Test
    void runDetailExposesPointerEventIdsInSource() throws Exception {
        ObjectId uploadId = new ObjectId();
        ObjectId orchId = new ObjectId();
        PipelineRun run = sampleRun("abc-123");
        PipelineRun.Source source = new PipelineRun.Source();
        source.setBucket("my-bucket");
        source.setObjectId("exrates/2026/10/13/file.dat");
        source.setGcsMessageId("gcs-msg-1");
        source.setUploadEventId(uploadId);
        source.setOrchestratorEventId(orchId);
        run.setSource(source);
        when(runRepository.findById("abc-123")).thenReturn(Optional.of(run));

        HttpResponse<String> response = get(port, "/api/pipeline/runs/abc-123");

        assertEquals(200, response.statusCode());
        String body = response.body();
        assertTrue(body.contains("\"uploadEventId\":\"" + uploadId.toHexString() + "\""), body);
        assertTrue(body.contains("\"orchestratorEventId\":\"" + orchId.toHexString() + "\""), body);
    }

    @Test
    void runDetailExposesNullPointerEventIdsForLegacyDocuments() throws Exception {
        PipelineRun run = sampleRun("abc-legacy");
        PipelineRun.Source source = new PipelineRun.Source();
        source.setBucket("my-bucket");
        source.setObjectId("exrates/legacy.dat");
        // uploadEventId / orchestratorEventId deliberately left null
        run.setSource(source);
        when(runRepository.findById("abc-legacy")).thenReturn(Optional.of(run));

        HttpResponse<String> response = get(port, "/api/pipeline/runs/abc-legacy");

        assertEquals(200, response.statusCode());
        String body = response.body();
        assertTrue(body.contains("\"uploadEventId\":null"), body);
        assertTrue(body.contains("\"orchestratorEventId\":null"), body);
    }

    @Test
    void itemsOfRunReturns404IfRunMissing() throws Exception {
        when(runRepository.findById("missing")).thenReturn(Optional.empty());

        HttpResponse<String> response = get(port, "/api/pipeline/runs/missing/items");

        assertEquals(404, response.statusCode());
    }

    @Test
    void itemsOfRunReturnsEnvelope() throws Exception {
        when(runRepository.findById("abc-123")).thenReturn(Optional.of(sampleRun("abc-123")));
        when(mongoTemplate.count(any(Query.class), eq(PipelineItem.class))).thenReturn(2L);
        when(mongoTemplate.find(any(Query.class), eq(PipelineItem.class)))
                .thenReturn(List.of(sampleItem("abc-123", "a.xml"), sampleItem("abc-123", "b.xml")));

        HttpResponse<String> response = get(port, "/api/pipeline/runs/abc-123/items");

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"totalCount\":2"), response.body());
        assertTrue(response.body().contains("a.xml"), response.body());
        assertTrue(response.body().contains("b.xml"), response.body());
    }

    private static PipelineRun sampleRun(String correlationId) {
        PipelineRun run = new PipelineRun();
        run.setCorrelationId(correlationId);
        run.setEntity("exrates");
        run.setStatus(PipelineRun.Status.COMPLETED);
        run.setUploadedAt(Instant.parse("2026-10-13T10:00:00Z"));
        run.setLastEventAt(Instant.parse("2026-10-13T10:05:00Z"));
        return run;
    }

    private static PipelineItem sampleItem(String correlationId, String fileName) {
        PipelineItem item = new PipelineItem();
        item.setFileName(fileName);
        item.setCorrelationId(correlationId);
        item.setEntity("exrates");
        item.setStatus(PipelineItem.Status.ACCEPTED);
        item.setResponseCount(1);
        item.setUpdatedAt(Instant.parse("2026-10-13T10:05:00Z"));
        return item;
    }
}
