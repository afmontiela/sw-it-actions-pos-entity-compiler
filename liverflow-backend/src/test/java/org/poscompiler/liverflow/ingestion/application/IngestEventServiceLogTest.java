package org.poscompiler.liverflow.ingestion.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.bson.types.ObjectId;
import org.mockito.ArgumentCaptor;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.poscompiler.liverflow.shared.core.model.IncomingMessage;
import org.poscompiler.liverflow.shared.core.model.PipelineEvent;
import org.poscompiler.liverflow.shared.core.model.PipelineStage;
import org.poscompiler.liverflow.shared.core.port.out.DomainEventPublisherPort;
import org.poscompiler.liverflow.shared.core.port.out.PipelineEventRepositoryPort;
import org.poscompiler.liverflow.shared.core.port.out.PipelineItemRepositoryPort;
import org.poscompiler.liverflow.shared.core.port.out.PipelineRunRepositoryPort;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjection;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult;
import org.slf4j.LoggerFactory;

/**
 * Pin tests for the centralized log line emitted by {@link IngestEventService#ingest}
 * and payload persistence behavior per stage.
 */
class IngestEventServiceLogTest {

    private PipelineEventRepositoryPort eventPort;
    private PipelineRunRepositoryPort runPort;
    private PipelineItemRepositoryPort itemPort;
    private DomainEventPublisherPort eventPublisher;
    private IngestEventService service;
    private Logger serviceLogger;
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void setUp() {
        eventPort = mock(PipelineEventRepositoryPort.class);
        runPort = mock(PipelineRunRepositoryPort.class);
        itemPort = mock(PipelineItemRepositoryPort.class);
        eventPublisher = mock(DomainEventPublisherPort.class);
        when(eventPort.append(any())).thenAnswer(inv -> {
            PipelineEvent in = inv.getArgument(0, PipelineEvent.class);
            return new PipelineEvent(
                    new ObjectId().toHexString(),
                    in.listener(), in.stage(), in.messageId(),
                    in.correlationId(), in.fileName(), in.moduleName(),
                    in.attributes(), in.payloadRaw(),
                    in.publishTime(), in.receivedAt());
        });
        when(eventPort.findByStageAndMessageId(any(), any())).thenReturn(Optional.empty());
        when(runPort.findById(any())).thenReturn(Optional.empty());
        when(itemPort.findById(any())).thenReturn(Optional.empty());
        when(itemPort.findByCorrelationIdAndFileName(any(), any())).thenReturn(Optional.empty());

        PipelineProjection projection = new PipelineProjection();
        service = new IngestEventService(eventPort, runPort, itemPort, eventPublisher, projection);

        serviceLogger = (Logger) LoggerFactory.getLogger(IngestEventService.class);
        appender = new ListAppender<>();
        appender.start();
        serviceLogger.addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        serviceLogger.detachAppender(appender);
    }

    @Test
    void gcsUploadLogsInfoWithListenerPrefixedUniformFormat() {
        IncomingMessage msg = new IncomingMessage(
                "msg-gcs-1",
                Instant.parse("2026-10-16T15:30:00Z"),
                "payload-body".getBytes(StandardCharsets.UTF_8),
                Map.of("eventType", "OBJECT_FINALIZE", "bucketId", "my-bucket"));

        service.ingest(msg, "gcs-upload", PipelineStage.GCS_UPLOAD);

        ILoggingEvent event = firstInfoLog();
        assertThat(event.getLevel()).isEqualTo(Level.INFO);
        String formatted = event.getFormattedMessage();
        assertThat(formatted).startsWith("gcs-upload event:");
        assertThat(formatted).contains("messageId=msg-gcs-1");
        assertThat(formatted).contains("publishTime=2026-10-16T15:30:00Z");
        assertThat(formatted).contains("eventType=OBJECT_FINALIZE");
        assertThat(formatted).contains("bucketId=my-bucket");
        assertThat(formatted).contains("payloadUtf8=payload-body");

        ArgumentCaptor<PipelineEvent> captor = ArgumentCaptor.forClass(PipelineEvent.class);
        verify(eventPort).append(captor.capture());
        assertThat(captor.getValue().payloadRaw()).isEqualTo("payload-body");
    }

    @Test
    void orchestratorLogsInfoWithListenerPrefix() {
        IncomingMessage msg = new IncomingMessage(
                "msg-orch-1",
                Instant.parse("2026-10-16T15:30:00Z"),
                "{\"bucket\":\"exrates-in\"}".getBytes(StandardCharsets.UTF_8),
                Map.of("entity", "exrates"));

        service.ingest(msg, "orchestrator-exrates", PipelineStage.ORCHESTRATOR);

        ILoggingEvent event = firstInfoLog();
        String formatted = event.getFormattedMessage();
        assertThat(formatted).startsWith("orchestrator-exrates event:");
        assertThat(formatted).contains("messageId=msg-orch-1");
        assertThat(formatted).contains("payloadUtf8={\"bucket\":\"exrates-in\"}");

        ArgumentCaptor<PipelineEvent> captor = ArgumentCaptor.forClass(PipelineEvent.class);
        verify(eventPort).append(captor.capture());
        assertThat(captor.getValue().payloadRaw()).isEqualTo("{\"bucket\":\"exrates-in\"}");
    }

    @Test
    void orchestratorPricesWithEmptyAttributesExtractsCorrelationIdAndFilePathFromJsonAndJoinsGcsUpload() {
        String gcsPayload = """
                {
                  "kind": "storage#object",
                  "id": "crp-dev-sis-posbcs-bkt01/prices/precios_skus_test_11campos_v2_delta.dat/1793645144157221",
                  "name": "prices/precios_skus_test_11campos_v2_delta.dat",
                  "bucket": "crp-dev-sis-posbcs-bkt01",
                  "generation": "1793645144157221",
                  "size": "288",
                  "md5Hash": "dCpn3A3FMZRtxYSY0YmlDw=="
                }
                """;
        PipelineEvent storedGcsEvent = new PipelineEvent(
                "671000000000000000000001",
                "gcs-upload",
                PipelineStage.GCS_UPLOAD,
                "22196285281084395",
                null,
                null,
                null,
                Map.of(
                        "objectId", "prices/precios_skus_test_11campos_v2_delta.dat",
                        "bucketId", "crp-dev-sis-posbcs-bkt01",
                        "objectGeneration", "1793645144157221"),
                gcsPayload,
                Instant.parse("2026-11-02T18:45:44.245Z"),
                Instant.parse("2026-11-02T18:45:44.269Z"));
        when(eventPort.findLatestGcsUploadByBucketAndObjectId(
                "crp-dev-sis-posbcs-bkt01",
                "prices/precios_skus_test_11campos_v2_delta.dat"))
                .thenReturn(Optional.of(storedGcsEvent));

        String orchPayload = "{\"filePath\":\"gs://crp-dev-sis-posbcs-bkt01/prices/precios_skus_test_11campos_v2_delta.dat\","
                + "\"startLine\":1,\"endLine\":5,\"chunkIndex\":0,\"totalChunkCount\":1,"
                + "\"correlationId\":\"bc631bfe-eaad-47da-91da-0143a1b32c5d\",\"timestamp\":\"2026-11-02T12:45:44.82396\"}";
        IncomingMessage msg = new IncomingMessage(
                "22192992583147935",
                Instant.parse("2026-11-02T18:45:45Z"),
                orchPayload.getBytes(StandardCharsets.UTF_8),
                Map.of());

        service.ingest(msg, "orchestrator-prices", PipelineStage.ORCHESTRATOR);

        ArgumentCaptor<PipelineEvent> eventCaptor = ArgumentCaptor.forClass(PipelineEvent.class);
        verify(eventPort).append(eventCaptor.capture());
        assertThat(eventCaptor.getValue().correlationId())
                .isEqualTo("bc631bfe-eaad-47da-91da-0143a1b32c5d");

        ArgumentCaptor<PipelineProjectionResult.OrchestratorResult> runCaptor =
                ArgumentCaptor.forClass(PipelineProjectionResult.OrchestratorResult.class);
        verify(runPort).upsertFromOrchestrator(runCaptor.capture());
        PipelineProjectionResult.OrchestratorResult o = runCaptor.getValue();
        assertThat(o.correlationId()).isEqualTo("bc631bfe-eaad-47da-91da-0143a1b32c5d");
        assertThat(o.entity()).isEqualTo("prices");
        assertThat(o.expectedItemsInc()).isEqualTo(5);
        assertThat(o.source().bucket()).isEqualTo("crp-dev-sis-posbcs-bkt01");
        assertThat(o.source().objectId()).isEqualTo("prices/precios_skus_test_11campos_v2_delta.dat");
        assertThat(o.source().gcsMessageId()).isEqualTo("22196285281084395");
        assertThat(o.source().generation()).isEqualTo("1793645144157221");
        assertThat(o.source().size()).isEqualTo(288L);
        assertThat(o.source().md5Hash()).isEqualTo("dCpn3A3FMZRtxYSY0YmlDw==");
        assertThat(o.source().uploadEventId()).isEqualTo("671000000000000000000001");
    }

    @Test
    void workerMessagingRequestLogsInfoAndOmitsPayloadRawInPipelineEventWhileExtractingXml() {
        IncomingMessage msg = new IncomingMessage(
                "msg-req-1",
                Instant.parse("2026-10-16T15:30:00Z"),
                "<exchangeRate><fromCurrencyId>USD</fromCurrencyId></exchangeRate>"
                        .getBytes(StandardCharsets.UTF_8),
                Map.of("x-correlation-id", "corr-1", "x-file-name", "rate-1.xml"));

        service.ingest(msg, "worker-messaging-request", PipelineStage.WORKER_MESSAGING_REQUEST);

        ILoggingEvent event = firstInfoLog();
        String formatted = event.getFormattedMessage();
        assertThat(formatted).startsWith("worker-messaging-request event:");
        assertThat(formatted).contains("messageId=msg-req-1");
        assertThat(formatted).contains("x-correlation-id=corr-1");
        assertThat(formatted).contains("x-file-name=rate-1.xml");
        assertThat(formatted)
                .contains("payloadUtf8=<exchangeRate><fromCurrencyId>USD</fromCurrencyId></exchangeRate>");

        ArgumentCaptor<PipelineEvent> eventCaptor = ArgumentCaptor.forClass(PipelineEvent.class);
        verify(eventPort).append(eventCaptor.capture());
        assertThat(eventCaptor.getValue().payloadRaw())
                .as("WORKER_MESSAGING_REQUEST must not duplicate raw XML in pipelineEvents")
                .isNull();

        ArgumentCaptor<PipelineProjectionResult.ParserOutputResult> itemCaptor =
                ArgumentCaptor.forClass(PipelineProjectionResult.ParserOutputResult.class);
        verify(itemPort).upsertFromParserOutput(itemCaptor.capture());
        assertThat(itemCaptor.getValue().entity()).isEqualTo("exchangeRate");
        assertThat(itemCaptor.getValue().parsed().data()).containsEntry("fromCurrencyId", "USD");
    }

    @Test
    void workerMessagingRequestExtractsBatchMetadataForPricesXml() {
        String batchXml = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Batch>
                  <retail:productPrice xmlns:retail="http://www.enactor.com/retail">
                    <retail:productId>1033795447</retail:productId>
                    <retail:price>1899.00</retail:price>
                  </retail:productPrice>
                  <retail:productPrice xmlns:retail="http://www.enactor.com/retail">
                    <retail:sku>1033795455</retail:sku>
                    <retail:price>1500.00</retail:price>
                  </retail:productPrice>
                  <retail:productPrice xmlns:retail="http://www.enactor.com/retail" productId="1033795463">
                    <retail:price>999.00</retail:price>
                  </retail:productPrice>
                </Batch>
                """;
        IncomingMessage msg = new IncomingMessage(
                "msg-req-batch-1",
                Instant.parse("2026-10-28T17:47:34Z"),
                batchXml.getBytes(StandardCharsets.UTF_8),
                Map.of(
                        "x-correlation-id", "230ce167-de50-4993-95c1-8cb7c0bb33ff",
                        "x-file-name", "price-batch-0-0.xml",
                        "x-module-name", "comerciounificado-pos-worker-prices"));

        service.ingest(msg, "worker-messaging-request", PipelineStage.WORKER_MESSAGING_REQUEST);

        ArgumentCaptor<PipelineEvent> eventCaptor = ArgumentCaptor.forClass(PipelineEvent.class);
        verify(eventPort).append(eventCaptor.capture());
        assertThat(eventCaptor.getValue().payloadRaw()).isNull();

        ArgumentCaptor<PipelineProjectionResult.ParserOutputResult> itemCaptor =
                ArgumentCaptor.forClass(PipelineProjectionResult.ParserOutputResult.class);
        verify(itemPort).upsertFromParserOutput(itemCaptor.capture());
        PipelineProjectionResult.ParserOutputResult out = itemCaptor.getValue();
        assertThat(out.entity()).isEqualTo("prices");
        assertThat(out.fileName()).isEqualTo("price-batch-0-0.xml");
        assertThat(out.parsed().data())
                .containsEntry("rootElement", "Batch")
                .containsEntry("isBatch", true)
                .containsEntry("itemElement", "productPrice")
                .containsEntry("skuCount", 3)
                .containsEntry("skus", List.of("1033795447", "1033795455", "1033795463"));
    }

    @Test
    void workerMessagingResponseLogsInfoWithListenerPrefix() {
        IncomingMessage msg = new IncomingMessage(
                "msg-resp-1",
                Instant.parse("2026-10-16T15:30:00Z"),
                "[{\"acceptedCount\":1}]".getBytes(StandardCharsets.UTF_8),
                Map.of("status", "OK"));

        service.ingest(msg, "worker-messaging-response", PipelineStage.WORKER_MESSAGING_RESPONSE);

        ILoggingEvent event = firstInfoLog();
        String formatted = event.getFormattedMessage();
        assertThat(formatted).startsWith("worker-messaging-response event:");
        assertThat(formatted).contains("messageId=msg-resp-1");
        assertThat(formatted).contains("status=OK");
        assertThat(formatted).contains("payloadUtf8=[{\"acceptedCount\":1}]");

        ArgumentCaptor<PipelineEvent> captor = ArgumentCaptor.forClass(PipelineEvent.class);
        verify(eventPort).append(captor.capture());
        assertThat(captor.getValue().payloadRaw()).isEqualTo("[{\"acceptedCount\":1}]");
    }

    @Test
    void workerMessagingResponseExtractsAcceptedCountFromEnvelopeResponseBody() {
        String envelopeJson = """
                {
                  "correlationId": "27232dab-b438-4481-b7ba-6e57d0c0a310",
                  "fileName": "price-batch-0-0.xml",
                  "status": "OK",
                  "statusCode": 200,
                  "responseBody": "[{\\"entityName\\":\\"productPrice\\",\\"acceptedCount\\":10}]",
                  "timestamp": "2026-11-03T02:45:27.485047900Z",
                  "schemaVersion": 1
                }
                """;
        IncomingMessage msg = new IncomingMessage(
                "22205220531284580",
                Instant.parse("2026-11-03T02:45:27.485Z"),
                envelopeJson.getBytes(StandardCharsets.UTF_8),
                Map.of());

        service.ingest(msg, "worker-messaging-response", PipelineStage.WORKER_MESSAGING_RESPONSE);

        ArgumentCaptor<PipelineEvent> eventCaptor = ArgumentCaptor.forClass(PipelineEvent.class);
        verify(eventPort).append(eventCaptor.capture());
        assertThat(eventCaptor.getValue().correlationId())
                .isEqualTo("27232dab-b438-4481-b7ba-6e57d0c0a310");
        assertThat(eventCaptor.getValue().fileName())
                .isEqualTo("price-batch-0-0.xml");

        ArgumentCaptor<PipelineProjectionResult.MessagingResponseResult> respCaptor =
                ArgumentCaptor.forClass(PipelineProjectionResult.MessagingResponseResult.class);
        verify(itemPort).appendResponseIfAbsent(respCaptor.capture());
        PipelineProjectionResult.MessagingResponseResult res = respCaptor.getValue();
        assertThat(res.correlationId()).isEqualTo("27232dab-b438-4481-b7ba-6e57d0c0a310");
        assertThat(res.fileName()).isEqualTo("price-batch-0-0.xml");
        assertThat(res.response().acceptedCount()).isEqualTo(10);
        assertThat(res.ifResponseAdded().acceptedInc()).isEqualTo(10);
        assertThat(res.callAccepted()).isTrue();
    }

    @Test
    void workerMessagingResponseTreatsHttpOkWithoutCountAsAccepted() {
        String envelopeJson = """
                {
                  "correlationId": "cid-ok",
                  "fileName": "price-batch-9-0.xml",
                  "status": "OK",
                  "statusCode": 200,
                  "responseBody": "imported"
                }
                """;
        IncomingMessage msg = new IncomingMessage(
                "msg-ok-9",
                Instant.parse("2026-11-11T14:16:04Z"),
                envelopeJson.getBytes(StandardCharsets.UTF_8),
                Map.of("x-file-name", "price-batch-0-0.xml"));

        service.ingest(msg, "worker-messaging-response", PipelineStage.WORKER_MESSAGING_RESPONSE);

        ArgumentCaptor<PipelineProjectionResult.MessagingResponseResult> respCaptor =
                ArgumentCaptor.forClass(PipelineProjectionResult.MessagingResponseResult.class);
        verify(itemPort).appendResponseIfAbsent(respCaptor.capture());
        PipelineProjectionResult.MessagingResponseResult res = respCaptor.getValue();
        assertThat(res.fileName()).isEqualTo("price-batch-9-0.xml");
        assertThat(res.callAccepted()).isTrue();
        assertThat(res.response().acceptedCount()).isZero();
        assertThat(res.ifResponseAdded().acceptedInc()).isEqualTo(1);
    }

    @Test
    void workerMessagingResponseTreatsHttp500AsRejected() {
        String envelopeJson = """
                {
                  "correlationId": "cid-err",
                  "fileName": "price-batch-8-0.xml",
                  "status": "ERROR",
                  "statusCode": 500,
                  "responseBody": "An error occured when trying to import the file."
                }
                """;
        IncomingMessage msg = new IncomingMessage(
                "msg-err-8",
                Instant.parse("2026-11-11T14:16:04Z"),
                envelopeJson.getBytes(StandardCharsets.UTF_8),
                Map.of());

        service.ingest(msg, "worker-messaging-response", PipelineStage.WORKER_MESSAGING_RESPONSE);

        ArgumentCaptor<PipelineProjectionResult.MessagingResponseResult> respCaptor =
                ArgumentCaptor.forClass(PipelineProjectionResult.MessagingResponseResult.class);
        verify(itemPort).appendResponseIfAbsent(respCaptor.capture());
        PipelineProjectionResult.MessagingResponseResult res = respCaptor.getValue();
        assertThat(res.fileName()).isEqualTo("price-batch-8-0.xml");
        assertThat(res.callAccepted()).isFalse();
        assertThat(res.ifResponseAdded().acceptedInc()).isZero();
    }

    @Test
    void logsHexFallbackForNonUtf8Payload() {
        IncomingMessage msg = new IncomingMessage(
                "msg-bin",
                Instant.parse("2026-10-16T15:30:00Z"),
                new byte[]{(byte) 0xC3, (byte) 0x28},
                Map.of());

        service.ingest(msg, "gcs-upload", PipelineStage.GCS_UPLOAD);

        ILoggingEvent event = firstInfoLog();
        String formatted = event.getFormattedMessage();
        assertThat(formatted).startsWith("gcs-upload event:");
        assertThat(formatted).contains("payloadUtf8=0xc328");
    }

    private ILoggingEvent firstInfoLog() {
        return appender.list.stream()
                .filter(e -> e.getLevel() == Level.INFO)
                .findFirst()
                .orElseThrow(() -> new AssertionError(
                        "No INFO log captured. Captured: " + appender.list));
    }
}
