package org.poscompiler.liverflow.query.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.poscompiler.liverflow.query.rest.PipelineRestTestSupport.get;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.poscompiler.liverflow.query.core.port.in.QueryPipelineItemUseCase;
import org.poscompiler.liverflow.query.core.port.in.QueryPipelineRunUseCase;
import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PipelineItemStatus;
import org.poscompiler.liverflow.shared.core.model.PipelineRun;
import org.poscompiler.liverflow.shared.core.model.PipelineRunStatus;
import org.poscompiler.liverflow.shared.core.model.PriceBatchDetail;
import org.poscompiler.liverflow.shared.core.model.PriceSkuDetail;
import org.poscompiler.liverflow.shared.core.model.PriceSkuDetail.PriceChannelDetail;
import org.poscompiler.liverflow.shared.core.port.in.ItemListCriteria;
import org.poscompiler.liverflow.shared.core.port.in.PageOf;
import org.poscompiler.liverflow.shared.core.port.in.RunListCriteria;
import org.poscompiler.liverflow.shared.core.service.PipelineRunNotFoundException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * End-to-end REST tests for {@link PipelineRunsController}.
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
class PipelineRunsControllerTest {

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private QueryPipelineRunUseCase useCase;

    @Autowired
    private QueryPipelineItemUseCase itemUseCase;

    @BeforeEach
    void resetMocks() {
        reset(useCase, itemUseCase);
    }

    @Test
    void listsRunsWithEnvelope() throws Exception {
        PipelineRun run = sampleRun("abc-123");
        when(useCase.list(any(RunListCriteria.class)))
                .thenReturn(new PageOf<>(List.of(run), 1L, 0, 10));

        HttpResponse<String> response = get(port, "/api/pipeline/runs?pageSize=10");

        assertEquals(200, response.statusCode());
        String body = response.body();
        assertTrue(body.contains("\"items\""), "envelope must include items key: " + body);
        assertTrue(body.contains("\"totalCount\":1"), body);
        assertTrue(body.contains("\"page\":0"), body);
        assertTrue(body.contains("\"pageSize\":10"), body);
        assertTrue(body.contains("abc-123"), body);

        ArgumentCaptor<RunListCriteria> captor = ArgumentCaptor.forClass(RunListCriteria.class);
        verify(useCase).list(captor.capture());
        assertEquals(10, captor.getValue().pageSize());
    }

    @Test
    void clampsPageSizeToMax() throws Exception {
        when(useCase.list(any(RunListCriteria.class)))
                .thenReturn(new PageOf<>(List.of(), 0L, 0, 200));

        HttpResponse<String> response = get(port, "/api/pipeline/runs?pageSize=9999");

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"pageSize\":200"), response.body());

        ArgumentCaptor<RunListCriteria> captor = ArgumentCaptor.forClass(RunListCriteria.class);
        verify(useCase).list(captor.capture());
        assertEquals(200, captor.getValue().pageSize(),
                "Controller must clamp pageSize BEFORE handing the criteria to the use case");
    }

    @Test
    void returnsRunDetail() throws Exception {
        when(useCase.findById("abc-123")).thenReturn(Optional.of(sampleRun("abc-123")));

        HttpResponse<String> response = get(port, "/api/pipeline/runs/abc-123");

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"correlationId\":\"abc-123\""), response.body());
        assertTrue(response.body().contains("\"status\":\"COMPLETED\""), response.body());
    }

    @Test
    void returns404ForMissingRun() throws Exception {
        when(useCase.findById("missing")).thenReturn(Optional.empty());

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
        String uploadHex = "6523abcde012345678901234";
        String orchHex = "6523fedcba9876543210abcd";
        PipelineRun run = sampleRunWithSource("abc-123",
                new PipelineRun.Source("my-bucket", "exrates/2026/10/13/file.dat",
                        null, "gcs-msg-1", null, null, uploadHex, orchHex));
        when(useCase.findById("abc-123")).thenReturn(Optional.of(run));

        HttpResponse<String> response = get(port, "/api/pipeline/runs/abc-123");

        assertEquals(200, response.statusCode());
        String body = response.body();
        assertTrue(body.contains("\"uploadEventId\":\"" + uploadHex + "\""), body);
        assertTrue(body.contains("\"orchestratorEventId\":\"" + orchHex + "\""), body);
    }

    @Test
    void runDetailExposesNullPointerEventIdsForLegacyDocuments() throws Exception {
        PipelineRun run = sampleRunWithSource("abc-legacy",
                new PipelineRun.Source("my-bucket", "exrates/legacy.dat",
                        null, null, null, null, null, null));
        when(useCase.findById("abc-legacy")).thenReturn(Optional.of(run));

        HttpResponse<String> response = get(port, "/api/pipeline/runs/abc-legacy");

        assertEquals(200, response.statusCode());
        String body = response.body();
        assertTrue(body.contains("\"uploadEventId\":null"), body);
        assertTrue(body.contains("\"orchestratorEventId\":null"), body);
    }

    @Test
    void runDetailExposesControlParserTelemetryAndWorkerPersistenceFields() throws Exception {
        String ctrlHex = "6523abcde012345678901234";
        String telHex = "6523fedcba9876543210abcd";
        String wpHex = "652311111111111111111111";
        PipelineRun run = new PipelineRun(
                "cid-ctrl-mismatch",
                "prices",
                new PipelineRun.Source(
                        "SAP_GCS_FILE",
                        "gs://bkt/prices/SAP_PRICES.dat",
                        "bkt",
                        "prices/SAP_PRICES.dat",
                        "1",
                        "gcs-1",
                        2048L,
                        "md5",
                        null,
                        null,
                        ctrlHex),
                new PipelineRun.Control("[1000]", 1000, 995, false, -5, "ABORTED_CONTROL_MISMATCH", 0, ctrlHex),
                new PipelineRun.ParserTelemetry(500, 500, 498, 2, 0, 1, List.of(0),
                        List.of(new PipelineRun.ErrorSample(0, 12, "sku=1", "INVALID_DECIMAL", "ABC")),
                        List.of(telHex)),
                new PipelineRun.WorkerPersistence("prices", "priceBatches", 498, 100, 50, 348, 0, 150, 2, 1,
                        List.of(0),
                        List.of(new PipelineRun.PersistedBatch(0, 0, "b-0", "price-batch-0-0.xml", 100)),
                        List.of(wpHex)),
                List.of(),
                new PipelineRun.Counters(995, 0, 0, 0, 0),
                PipelineRunStatus.CONTROL_MISMATCH,
                Instant.parse("2026-10-13T10:00:00Z"),
                Instant.parse("2026-10-13T10:00:01Z"),
                Instant.parse("2026-10-13T10:00:01Z"),
                Instant.parse("2026-10-13T10:00:01Z"));
        when(useCase.findById("cid-ctrl-mismatch")).thenReturn(Optional.of(run));

        HttpResponse<String> response = get(port, "/api/pipeline/runs/cid-ctrl-mismatch");

        assertEquals(200, response.statusCode());
        String body = response.body();
        assertTrue(body.contains("\"status\":\"CONTROL_MISMATCH\""), body);
        assertTrue(body.contains("\"type\":\"SAP_GCS_FILE\""), body);
        assertTrue(body.contains("\"headerRaw\":\"[1000]\""), body);
        assertTrue(body.contains("\"discrepancy\":-5"), body);
        assertTrue(body.contains("\"recordsValidFormat\":498"), body);
        assertTrue(body.contains("\"recordsUnchanged\":348"), body);
        assertTrue(body.contains("\"batchesSaved\":2"), body);
    }

    @Test
    void itemsOfRunReturns404IfRunMissing() throws Exception {
        when(useCase.listItemsOfRun(eq("missing"), any(ItemListCriteria.class)))
                .thenThrow(new PipelineRunNotFoundException("missing"));

        HttpResponse<String> response = get(port, "/api/pipeline/runs/missing/items");

        assertEquals(404, response.statusCode());
    }

    @Test
    void itemsOfRunReturnsEnvelope() throws Exception {
        when(useCase.listItemsOfRun(eq("abc-123"), any(ItemListCriteria.class)))
                .thenReturn(new PageOf<>(List.of(sampleItem("abc-123", "a.xml"),
                        sampleItem("abc-123", "b.xml")), 2L, 0, 50));

        HttpResponse<String> response = get(port, "/api/pipeline/runs/abc-123/items");

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"totalCount\":2"), response.body());
        assertTrue(response.body().contains("a.xml"), response.body());
        assertTrue(response.body().contains("b.xml"), response.body());
    }

    @Test
    void itemDetailOfRunReturnsItemAndPreservesXmlExtension() throws Exception {
        String cid = "230ce167-de50-4993-95c1-8cb7c0bb33ff";
        String fileName = "price-batch-0-0.xml";
        when(itemUseCase.findByCorrelationIdAndFileName(cid, fileName))
                .thenReturn(Optional.of(sampleItem(cid, fileName)));

        HttpResponse<String> response = get(port, "/api/pipeline/runs/" + cid + "/items/" + fileName);

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"fileName\":\"price-batch-0-0.xml\""), response.body());
        assertTrue(response.body().contains("\"correlationId\":\"" + cid + "\""), response.body());
        verify(itemUseCase).findByCorrelationIdAndFileName(cid, fileName);
    }

    @Test
    void itemDetailOfRunReturns404WhenNotFound() throws Exception {
        when(itemUseCase.findByCorrelationIdAndFileName("cid-1", "missing-batch.xml"))
                .thenReturn(Optional.empty());

        HttpResponse<String> response = get(port, "/api/pipeline/runs/cid-1/items/missing-batch.xml");

        assertEquals(404, response.statusCode());
        assertTrue(response.body().contains("\"error\":\"NOT_FOUND\""), response.body());
    }

    @Test
    void itemBatchXmlReturnsOnDemandXmlPayload() throws Exception {
        String cid = "230ce167-de50-4993-95c1-8cb7c0bb33ff";
        String fileName = "price-batch-0-0.xml";
        PriceBatchDetail batch = new PriceBatchDetail(
                cid,
                fileName,
                0,
                0,
                "gs://bkt/prices/precios.dat",
                3,
                List.of("1033795447", "1033795455", "1033795463"),
                "PUBLISHED",
                Instant.parse("2026-10-28T17:47:34.410Z"),
                "<?xml version=\"1.0\"?><Batch><retail:productPrice/></Batch>",
                "gs://bkt/prices/precios.dat#chunk0#" + cid + "#0");
        when(itemUseCase.findBatchDetail(cid, fileName)).thenReturn(Optional.of(batch));

        HttpResponse<String> response = get(port, "/api/pipeline/runs/" + cid + "/items/" + fileName + "/xml");

        assertEquals(200, response.statusCode());
        String body = response.body();
        assertTrue(body.contains("\"correlationId\":\"" + cid + "\""), body);
        assertTrue(body.contains("\"fileName\":\"price-batch-0-0.xml\""), body);
        assertTrue(body.contains("\"skuCount\":3"), body);
        assertTrue(body.contains("<Batch>"), body);
    }

    @Test
    void itemBatchXmlReturns404WhenBatchMissing() throws Exception {
        when(itemUseCase.findBatchDetail("no-existe", "price-batch-0-0.xml"))
                .thenReturn(Optional.empty());

        HttpResponse<String> response = get(port, "/api/pipeline/runs/no-existe/items/price-batch-0-0.xml/xml");

        assertEquals(404, response.statusCode());
        assertTrue(response.body().contains("\"error\":\"NOT_FOUND\""), response.body());
    }

    @Test
    void itemBatchSkusReturnsPriceDetailsForBatchSkus() throws Exception {
        String cid = "230ce167-de50-4993-95c1-8cb7c0bb33ff";
        String fileName = "price-batch-0-0.xml";
        PriceChannelDetail epl = new PriceChannelDetail(
                new BigDecimal("189900"),
                "MXN",
                Instant.parse("2026-10-28T00:00:00Z"),
                null,
                "",
                5L,
                "PUBLISHED",
                Instant.parse("2026-10-29T17:09:30.608Z"));
        PriceChannelDetail eplf = new PriceChannelDetail(
                new BigDecimal("176803"),
                "MXN",
                Instant.parse("2026-10-28T00:00:00Z"),
                null,
                "",
                5L,
                "PUBLISHED",
                Instant.parse("2026-10-29T17:09:30.715Z"));
        PriceSkuDetail skuDetail = new PriceSkuDetail(
                "1033795447",
                cid,
                true,
                Instant.parse("2026-10-28T17:47:30.531Z"),
                Instant.parse("2026-10-29T17:09:30.715Z"),
                epl,
                eplf);
        when(itemUseCase.findBatchSkus(cid, fileName)).thenReturn(List.of(skuDetail));

        HttpResponse<String> response = get(port, "/api/pipeline/runs/" + cid + "/items/" + fileName + "/skus");

        assertEquals(200, response.statusCode());
        String body = response.body();
        assertTrue(body.contains("\"sku\":\"1033795447\""), body);
        assertTrue(body.contains("189900"), body);
        assertTrue(body.contains("176803"), body);
        assertTrue(body.contains("\"currencyId\":\"MXN\""), body);
    }

    // ------------------------- helpers (produce core records) -------------------------

    private static PipelineRun sampleRun(String correlationId) {
        return new PipelineRun(
                correlationId,
                "exrates",
                /* source */ null,
                /* chunks */ List.of(),
                /* counters */ null,
                PipelineRunStatus.COMPLETED,
                Instant.parse("2026-10-13T10:00:00Z"),
                /* dispatchedAt */ null,
                Instant.parse("2026-10-13T10:05:00Z"),
                /* completedAt */ null);
    }

    private static PipelineRun sampleRunWithSource(String correlationId, PipelineRun.Source source) {
        PipelineRun base = sampleRun(correlationId);
        assertNotNull(source, "source required for this helper");
        return new PipelineRun(
                base.correlationId(),
                base.entity(),
                source,
                base.chunks(),
                base.counters(),
                base.status(),
                base.uploadedAt(),
                base.dispatchedAt(),
                base.lastEventAt(),
                base.completedAt());
    }

    private static PipelineItem sampleItem(String correlationId, String fileName) {
        return new PipelineItem(
                fileName,
                correlationId,
                "exrates",
                /* parsed */ null,
                /* responses */ List.of(),
                /* responseCount */ 1,
                PipelineItemStatus.ACCEPTED,
                Instant.parse("2026-10-13T10:05:00Z"));
    }
}
