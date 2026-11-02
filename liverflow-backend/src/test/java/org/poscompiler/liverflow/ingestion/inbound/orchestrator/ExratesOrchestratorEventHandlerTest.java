package org.poscompiler.liverflow.ingestion.inbound.orchestrator;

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
 * Thin-handler tests for {@link ExratesOrchestratorEventHandler} after Fase 4: the handler
 * no longer logs, persists, or applies — it only translates
 * {@link PubSubIncomingMessage} → {@link IncomingMessage} and delegates to the inbound
 * port {@link IngestEventUseCase} with the hardcoded listener/stage constants.
 */
class ExratesOrchestratorEventHandlerTest {

    private final IngestEventUseCase useCase = mock(IngestEventUseCase.class);
    private final ExratesOrchestratorEventHandler handler = new ExratesOrchestratorEventHandler(useCase);

    @Test
    void handleDelegatesToIngestUseCaseWithCorrectStageAndListener() {
        Instant publishTime = Instant.parse("2026-10-12T15:30:00Z");
        byte[] payload = "{\"bucket\":\"exrates-in\",\"object\":\"rates-20261012.dat\"}"
                .getBytes(StandardCharsets.UTF_8);
        PubSubIncomingMessage msg = new PubSubIncomingMessage(
                "msg-orch-exrates-1",
                publishTime,
                payload,
                Map.of("entity", "exrates", "trigger", "gcs-upload"));

        handler.handle(msg);

        ArgumentCaptor<IncomingMessage> captor = ArgumentCaptor.forClass(IncomingMessage.class);
        verify(useCase).ingest(captor.capture(),
                eq("orchestrator-exrates"), eq(PipelineStage.ORCHESTRATOR));

        IncomingMessage captured = captor.getValue();
        assertThat(captured.messageId()).isEqualTo("msg-orch-exrates-1");
        assertThat(captured.publishTime()).isEqualTo(publishTime);
        assertThat(captured.payload()).isEqualTo(payload);
        assertThat(captured.attributes())
                .containsEntry("entity", "exrates")
                .containsEntry("trigger", "gcs-upload");
    }

    @Test
    void handleTranslatesNonUtf8PayloadByteExact() {
        byte[] binary = new byte[]{(byte) 0xC3, (byte) 0x28};
        PubSubIncomingMessage msg = new PubSubIncomingMessage(
                "msg-orch-exrates-bin",
                Instant.parse("2026-10-12T15:30:00Z"),
                binary,
                Map.of());

        handler.handle(msg);

        ArgumentCaptor<IncomingMessage> captor = ArgumentCaptor.forClass(IncomingMessage.class);
        verify(useCase).ingest(captor.capture(),
                eq("orchestrator-exrates"), eq(PipelineStage.ORCHESTRATOR));

        assertThat(captor.getValue().payload()).isEqualTo(binary);
        assertThat(captor.getValue().payloadAsUtf8()).isEqualTo("0xc328");
    }
}
