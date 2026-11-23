package org.poscompiler.liverflow.ingestion.inbound.worker.telemetry;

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
 * Unit tests for {@link WorkerParserTelemetryEventHandler}: translates
 * {@link PubSubIncomingMessage} -> {@link IncomingMessage} and delegates to
 * {@link IngestEventUseCase} with {@code listener="worker-parser-telemetry"} and
 * {@code stage=PipelineStage.PARSER_TELEMETRY}.
 */
class WorkerParserTelemetryEventHandlerTest {

    private final IngestEventUseCase useCase = mock(IngestEventUseCase.class);
    private final WorkerParserTelemetryEventHandler handler = new WorkerParserTelemetryEventHandler(useCase);

    @Test
    void handleDelegatesToIngestUseCaseWithCorrectStageAndListener() {
        Instant publishTime = Instant.parse("2026-10-28T17:47:35Z");
        byte[] payload = "{\"correlationId\":\"230ce167-de50-4993-95c1-8cb7c0bb33ff\",\"entity\":\"prices\",\"chunkIndex\":0,\"totalChunkCount\":3,\"telemetry\":{\"expectedChunkRecords\":350,\"recordsRead\":350,\"recordsValidFormat\":348,\"recordsInvalidFormat\":2,\"recordsFilteredOut\":0}}"
                .getBytes(StandardCharsets.UTF_8);
        PubSubIncomingMessage msg = new PubSubIncomingMessage(
                "msg-parser-telemetry-1",
                publishTime,
                payload,
                Map.of("x-correlation-id", "230ce167-de50-4993-95c1-8cb7c0bb33ff", "x-module-name", "prices"));

        handler.handle(msg);

        ArgumentCaptor<IncomingMessage> captor = ArgumentCaptor.forClass(IncomingMessage.class);
        verify(useCase).ingest(captor.capture(),
                eq("worker-parser-telemetry"), eq(PipelineStage.PARSER_TELEMETRY));

        IncomingMessage captured = captor.getValue();
        assertThat(captured.messageId()).isEqualTo("msg-parser-telemetry-1");
        assertThat(captured.publishTime()).isEqualTo(publishTime);
        assertThat(captured.payload()).isEqualTo(payload);
        assertThat(captured.attributes())
                .containsEntry("x-correlation-id", "230ce167-de50-4993-95c1-8cb7c0bb33ff")
                .containsEntry("x-module-name", "prices");
    }

    @Test
    void handlePropagatesRuntimeExceptionForNack() {
        PubSubIncomingMessage msg = new PubSubIncomingMessage(
                "msg-parser-telemetry-err",
                Instant.parse("2026-10-28T17:47:35Z"),
                "{}".getBytes(StandardCharsets.UTF_8),
                Map.of());
        doThrow(new IllegalStateException("Mongo unavailable"))
                .when(useCase).ingest(any(), eq("worker-parser-telemetry"), eq(PipelineStage.PARSER_TELEMETRY));

        assertThatThrownBy(() -> handler.handle(msg))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Mongo unavailable");
    }
}
