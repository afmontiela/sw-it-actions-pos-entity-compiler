package org.poscompiler.liverflow.ingestion.inbound.worker.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.poscompiler.liverflow.shared.core.model.IncomingMessage;
import org.poscompiler.liverflow.shared.core.model.PipelineStage;
import org.poscompiler.liverflow.ingestion.core.port.in.IngestEventUseCase;
import org.poscompiler.liverflow.shared.pubsub.PubSubIncomingMessage;

/**
 * Thin-handler tests for {@link WorkerMessagingRequestEventHandler} after Fase 4: the
 * handler no longer logs, persists, or applies — it only translates
 * {@link PubSubIncomingMessage} → {@link IncomingMessage} and delegates to the inbound
 * port {@link IngestEventUseCase} with the hardcoded listener/stage constants.
 */
class WorkerMessagingRequestEventHandlerTest {

    private final IngestEventUseCase useCase = mock(IngestEventUseCase.class);
    private final WorkerMessagingRequestEventHandler handler =
            new WorkerMessagingRequestEventHandler(useCase);

    @Test
    void handleDelegatesToIngestUseCaseWithCorrectStageAndListener() {
        Instant publishTime = Instant.parse("2026-10-12T15:30:00Z");
        byte[] payload =
                "<exchangeRate><fromCurrencyId>USD</fromCurrencyId></exchangeRate>"
                        .getBytes(StandardCharsets.UTF_8);
        PubSubIncomingMessage msg = new PubSubIncomingMessage(
                "msg-request-1",
                publishTime,
                payload,
                Map.of("x-correlation-id", "corr-1",
                        "x-file-name", "exchangeRate-1.xml",
                        "x-module-name", "rate-parser-worker"));

        handler.handle(msg);

        ArgumentCaptor<IncomingMessage> captor = ArgumentCaptor.forClass(IncomingMessage.class);
        verify(useCase).ingest(captor.capture(),
                eq("worker-messaging-request"), eq(PipelineStage.WORKER_MESSAGING_REQUEST));

        IncomingMessage captured = captor.getValue();
        assertThat(captured.messageId()).isEqualTo("msg-request-1");
        assertThat(captured.publishTime()).isEqualTo(publishTime);
        assertThat(captured.payload()).isEqualTo(payload);
        assertThat(captured.attributes())
                .containsEntry("x-correlation-id", "corr-1")
                .containsEntry("x-file-name", "exchangeRate-1.xml")
                .containsEntry("x-module-name", "rate-parser-worker");
    }

    @Test
    void handleTranslatesNonUtf8PayloadByteExact() {
        byte[] binary = new byte[]{(byte) 0xC3, (byte) 0x28};
        PubSubIncomingMessage msg = new PubSubIncomingMessage(
                "msg-request-bin",
                Instant.parse("2026-10-12T15:30:00Z"),
                binary,
                Map.of());

        handler.handle(msg);

        ArgumentCaptor<IncomingMessage> captor = ArgumentCaptor.forClass(IncomingMessage.class);
        verify(useCase).ingest(captor.capture(),
                eq("worker-messaging-request"), eq(PipelineStage.WORKER_MESSAGING_REQUEST));

        assertThat(captor.getValue().payload()).isEqualTo(binary);
        assertThat(captor.getValue().payloadAsUtf8()).isEqualTo("0xc328");
    }
}
