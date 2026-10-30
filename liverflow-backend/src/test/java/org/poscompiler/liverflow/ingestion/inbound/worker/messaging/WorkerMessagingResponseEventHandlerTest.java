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
 * Thin-handler tests for {@link WorkerMessagingResponseEventHandler} after Fase 4: the
 * handler no longer logs, persists, or applies — it only translates
 * {@link PubSubIncomingMessage} → {@link IncomingMessage} and delegates to the inbound
 * port {@link IngestEventUseCase} with the hardcoded listener/stage constants.
 */
class WorkerMessagingResponseEventHandlerTest {

    private final IngestEventUseCase useCase = mock(IngestEventUseCase.class);
    private final WorkerMessagingResponseEventHandler handler =
            new WorkerMessagingResponseEventHandler(useCase);

    @Test
    void handleDelegatesToIngestUseCaseWithCorrectStageAndListener() {
        Instant publishTime = Instant.parse("2026-10-12T15:30:00Z");
        byte[] payload = "{\"status\":\"OK\",\"correlationId\":\"abc-123\"}"
                .getBytes(StandardCharsets.UTF_8);
        PubSubIncomingMessage msg = new PubSubIncomingMessage(
                "msg-messaging-response-1",
                publishTime,
                payload,
                Map.of("status", "OK", "source", "messaging-api"));

        handler.handle(msg);

        ArgumentCaptor<IncomingMessage> captor = ArgumentCaptor.forClass(IncomingMessage.class);
        verify(useCase).ingest(captor.capture(),
                eq("worker-messaging-response"), eq(PipelineStage.WORKER_MESSAGING_RESPONSE));

        IncomingMessage captured = captor.getValue();
        assertThat(captured.messageId()).isEqualTo("msg-messaging-response-1");
        assertThat(captured.publishTime()).isEqualTo(publishTime);
        assertThat(captured.payload()).isEqualTo(payload);
        assertThat(captured.attributes())
                .containsEntry("status", "OK")
                .containsEntry("source", "messaging-api");
    }

    @Test
    void handleTranslatesNonUtf8PayloadByteExact() {
        byte[] binary = new byte[]{(byte) 0xC3, (byte) 0x28};
        PubSubIncomingMessage msg = new PubSubIncomingMessage(
                "msg-messaging-response-bin",
                Instant.parse("2026-10-12T15:30:00Z"),
                binary,
                Map.of());

        handler.handle(msg);

        ArgumentCaptor<IncomingMessage> captor = ArgumentCaptor.forClass(IncomingMessage.class);
        verify(useCase).ingest(captor.capture(),
                eq("worker-messaging-response"), eq(PipelineStage.WORKER_MESSAGING_RESPONSE));

        assertThat(captor.getValue().payload()).isEqualTo(binary);
        assertThat(captor.getValue().payloadAsUtf8()).isEqualTo("0xc328");
    }
}
