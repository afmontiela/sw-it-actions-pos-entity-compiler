package org.poscompiler.liverflow.ingestion.inbound.orchestrator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.poscompiler.liverflow.ingestion.core.port.in.IngestEventUseCase;
import org.poscompiler.liverflow.shared.core.model.IncomingMessage;
import org.poscompiler.liverflow.shared.core.model.PipelineStage;
import org.poscompiler.liverflow.shared.pubsub.PubSubIncomingMessage;

/**
 * Unit tests for {@link PricesOrchestratorDlqEventHandler}: translates
 * {@link PubSubIncomingMessage} -> {@link IncomingMessage} and delegates to
 * {@link IngestEventUseCase} with {@code listener="orchestrator-prices-dlq"} and
 * {@code stage=PipelineStage.DLQ}.
 */
class PricesOrchestratorDlqEventHandlerTest {

    private final IngestEventUseCase useCase = mock(IngestEventUseCase.class);
    private final PricesOrchestratorDlqEventHandler handler = new PricesOrchestratorDlqEventHandler(useCase);

    @Test
    void handleDelegatesToIngestUseCaseWithCorrectStageAndListener() {
        Instant publishTime = Instant.parse("2026-10-28T17:47:30Z");
        byte[] payload = "{\"correlationId\":\"230ce167-de50-4993-95c1-8cb7c0bb33ff\",\"entity\":\"prices\",\"filePath\":\"gs://crp-dev-sis-posbcs-bkt01/prices/precios_liverpool_normal.dat\",\"startLine\":1,\"endLine\":100,\"chunkIndex\":0,\"totalChunkCount\":1}"
                .getBytes(StandardCharsets.UTF_8);
        PubSubIncomingMessage msg = new PubSubIncomingMessage(
                "msg-orch-prices-dlq-1",
                publishTime,
                payload,
                Map.of(
                        "x-correlation-id", "230ce167-de50-4993-95c1-8cb7c0bb33ff",
                        "CloudPubSubDeadLetterSourceDeliveryCount", "5"));

        handler.handle(msg);

        ArgumentCaptor<IncomingMessage> captor = ArgumentCaptor.forClass(IncomingMessage.class);
        verify(useCase).ingest(captor.capture(),
                eq("orchestrator-prices-dlq"), eq(PipelineStage.DLQ));

        IncomingMessage captured = captor.getValue();
        assertThat(captured.messageId()).isEqualTo("msg-orch-prices-dlq-1");
        assertThat(captured.publishTime()).isEqualTo(publishTime);
        assertThat(captured.payload()).isEqualTo(payload);
        assertThat(captured.attributes())
                .containsEntry("x-correlation-id", "230ce167-de50-4993-95c1-8cb7c0bb33ff")
                .containsEntry("CloudPubSubDeadLetterSourceDeliveryCount", "5");
    }

    @Test
    void handlePropagatesRuntimeExceptionForNack() {
        PubSubIncomingMessage msg = new PubSubIncomingMessage(
                "msg-orch-prices-dlq-err",
                Instant.parse("2026-10-28T17:47:30Z"),
                "{}".getBytes(StandardCharsets.UTF_8),
                Map.of());
        doThrow(new IllegalStateException("Mongo unavailable"))
                .when(useCase).ingest(any(), eq("orchestrator-prices-dlq"), eq(PipelineStage.DLQ));

        assertThatThrownBy(() -> handler.handle(msg))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Mongo unavailable");
    }
}
