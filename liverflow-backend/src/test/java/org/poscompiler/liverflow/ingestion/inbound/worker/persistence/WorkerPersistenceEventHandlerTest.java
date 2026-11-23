package org.poscompiler.liverflow.ingestion.inbound.worker.persistence;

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
 * Unit tests for {@link WorkerPersistenceEventHandler}: translates
 * {@link PubSubIncomingMessage} -> {@link IncomingMessage} and delegates to
 * {@link IngestEventUseCase} with {@code listener="worker-persistence"} and
 * {@code stage=PipelineStage.WORKER_PERSISTENCE}.
 */
class WorkerPersistenceEventHandlerTest {

    private final IngestEventUseCase useCase = mock(IngestEventUseCase.class);
    private final WorkerPersistenceEventHandler handler = new WorkerPersistenceEventHandler(useCase);

    @Test
    void handleDelegatesToIngestUseCaseWithCorrectStageAndListener() {
        Instant publishTime = Instant.parse("2026-10-28T17:47:40Z");
        byte[] payload = "{\"correlationId\":\"230ce167-de50-4993-95c1-8cb7c0bb33ff\",\"entity\":\"prices\",\"chunkIndex\":0,\"totalChunkCount\":3,\"statePersistence\":{\"collection\":\"prices\",\"recordsEvaluated\":348,\"recordsInserted\":120,\"recordsUpdated\":80,\"recordsUnchanged\":148,\"recordsDbError\":0},\"batchPersistence\":{\"collection\":\"priceBatches\",\"recordsToEmit\":200,\"batchesSaved\":2}}"
                .getBytes(StandardCharsets.UTF_8);
        PubSubIncomingMessage msg = new PubSubIncomingMessage(
                "msg-worker-persistence-1",
                publishTime,
                payload,
                Map.of("x-correlation-id", "230ce167-de50-4993-95c1-8cb7c0bb33ff", "x-module-name", "prices"));

        handler.handle(msg);

        ArgumentCaptor<IncomingMessage> captor = ArgumentCaptor.forClass(IncomingMessage.class);
        verify(useCase).ingest(captor.capture(),
                eq("worker-persistence"), eq(PipelineStage.WORKER_PERSISTENCE));

        IncomingMessage captured = captor.getValue();
        assertThat(captured.messageId()).isEqualTo("msg-worker-persistence-1");
        assertThat(captured.publishTime()).isEqualTo(publishTime);
        assertThat(captured.payload()).isEqualTo(payload);
        assertThat(captured.attributes())
                .containsEntry("x-correlation-id", "230ce167-de50-4993-95c1-8cb7c0bb33ff")
                .containsEntry("x-module-name", "prices");
    }

    @Test
    void handlePropagatesRuntimeExceptionForNack() {
        PubSubIncomingMessage msg = new PubSubIncomingMessage(
                "msg-worker-persistence-err",
                Instant.parse("2026-10-28T17:47:40Z"),
                "{}".getBytes(StandardCharsets.UTF_8),
                Map.of());
        doThrow(new IllegalStateException("Mongo unavailable"))
                .when(useCase).ingest(any(), eq("worker-persistence"), eq(PipelineStage.WORKER_PERSISTENCE));

        assertThatThrownBy(() -> handler.handle(msg))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Mongo unavailable");
    }
}
