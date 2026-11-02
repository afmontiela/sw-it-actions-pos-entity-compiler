package org.poscompiler.liverflow.ingestion.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import org.bson.types.ObjectId;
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
import org.slf4j.LoggerFactory;

/**
 * Pin tests for the centralized log line emitted by {@link IngestEventService#ingest}.
 * Fase 4 D3 moved the per-handler log statements into the use case with the uniform
 * format {@code "{listener} event: messageId=... publishTime=... attributes=... payloadUtf8=..."}.
 *
 * <p>Each test attaches a {@link ListAppender} to the {@code IngestEventService} logger,
 * invokes {@code ingest} with a crafted {@link IncomingMessage}, and asserts the log
 * contains the expected fields. Mocks of the 3 outbound ports and the broadcaster are
 * no-op stubs — the log fires BEFORE the append + dispatch, so the behaviour of
 * downstream collaborators doesn't matter here (but we still stub
 * {@code eventRepositoryPort.append} to echo its input, since the real downstream chain
 * is tested separately in {@code IngestEventServiceBroadcastTest} and
 * {@code PipelineMongoIntegrationTest}).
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
        // Echo-stub with id assignment: the real Mongo adapter assigns a 24-char hex id
        // on append; the core projection validates id != null before dispatching, so we
        // mimic that by returning the input event with a freshly generated hex id.
        when(eventPort.append(any())).thenAnswer(inv -> {
            PipelineEvent in = inv.getArgument(0, PipelineEvent.class);
            return new PipelineEvent(
                    new ObjectId().toHexString(),
                    in.listener(), in.stage(), in.messageId(),
                    in.correlationId(), in.fileName(), in.moduleName(),
                    in.attributes(), in.payloadRaw(),
                    in.publishTime(), in.receivedAt());
        });
        // Shortcut the downstream work: the orchestrator branch needs an upload, we
        // return empty so the projection yields NoOp (just logs). For other branches
        // the mocked ports do nothing by default — no broadcasts matter here.
        when(eventPort.findByStageAndMessageId(any(), any())).thenReturn(Optional.empty());
        when(itemPort.findById(any())).thenReturn(Optional.empty());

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
    }

    @Test
    void workerMessagingRequestLogsInfoWithListenerPrefix() {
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
