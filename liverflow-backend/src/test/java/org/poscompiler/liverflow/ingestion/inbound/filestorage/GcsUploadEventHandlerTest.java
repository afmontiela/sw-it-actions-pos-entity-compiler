package org.poscompiler.liverflow.ingestion.inbound.filestorage;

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
 * Thin-handler tests for {@link GcsUploadEventHandler} after Fase 4: the handler no
 * longer logs, persists, or applies — it only translates
 * {@link PubSubIncomingMessage} → {@link IncomingMessage} and delegates to the inbound
 * port {@link IngestEventUseCase} with the hardcoded listener/stage constants.
 *
 * <p>Log centralization (uniform {@code "{listener} event: ..."} line) is verified in
 * {@code IngestEventServiceLogTest}; persistence + broadcast ordering is pinned by
 * {@code IngestEventServiceBroadcastTest}; end-to-end wiring is covered by
 * {@code PipelineMongoIntegrationTest}.
 */
class GcsUploadEventHandlerTest {

    private final IngestEventUseCase useCase = mock(IngestEventUseCase.class);
    private final GcsUploadEventHandler handler = new GcsUploadEventHandler(useCase);

    @Test
    void handleDelegatesToIngestUseCaseWithCorrectStageAndListener() {
        Instant publishTime = Instant.parse("2026-10-06T15:30:00Z");
        PubSubIncomingMessage msg = new PubSubIncomingMessage(
                "msg-123",
                publishTime,
                "payload-body".getBytes(StandardCharsets.UTF_8),
                Map.of("eventType", "OBJECT_FINALIZE", "bucketId", "my-bucket"));

        handler.handle(msg);

        ArgumentCaptor<IncomingMessage> captor = ArgumentCaptor.forClass(IncomingMessage.class);
        verify(useCase).ingest(captor.capture(), eq("gcs-upload"), eq(PipelineStage.GCS_UPLOAD));

        IncomingMessage captured = captor.getValue();
        assertThat(captured.messageId()).isEqualTo("msg-123");
        assertThat(captured.publishTime()).isEqualTo(publishTime);
        assertThat(captured.payload()).isEqualTo("payload-body".getBytes(StandardCharsets.UTF_8));
        assertThat(captured.attributes())
                .containsEntry("eventType", "OBJECT_FINALIZE")
                .containsEntry("bucketId", "my-bucket");
    }

    @Test
    void handleTranslatesNonUtf8PayloadByteExact() {
        byte[] binary = new byte[]{(byte) 0xC3, (byte) 0x28};
        PubSubIncomingMessage msg = new PubSubIncomingMessage(
                "msg-bin",
                Instant.parse("2026-10-06T15:30:00Z"),
                binary,
                Map.of());

        handler.handle(msg);

        ArgumentCaptor<IncomingMessage> captor = ArgumentCaptor.forClass(IncomingMessage.class);
        verify(useCase).ingest(captor.capture(), eq("gcs-upload"), eq(PipelineStage.GCS_UPLOAD));

        assertThat(captor.getValue().payload()).isEqualTo(binary);
        // Hex-fallback semantics live in IncomingMessage.payloadAsUtf8() and are tested
        // via IngestEventServiceLogTest; here we just pin the byte-exact translation.
        assertThat(captor.getValue().payloadAsUtf8()).isEqualTo("0xc328");
    }
}
