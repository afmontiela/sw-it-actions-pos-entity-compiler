package org.poscompiler.liverflow.ingestion.inbound.worker.persistence;

import org.poscompiler.liverflow.ingestion.core.port.in.IngestEventUseCase;
import org.poscompiler.liverflow.shared.core.model.IncomingMessage;
import org.poscompiler.liverflow.shared.core.model.PipelineStage;
import org.poscompiler.liverflow.shared.pubsub.PubSubIncomingMessage;
import org.poscompiler.liverflow.shared.pubsub.PubSubMessageHandler;
import org.springframework.stereotype.Component;

/**
 * Listener for the shared worker persistence channel
 * ({@code comerciounificado.serviciosretail.monitor.worker.persistence}).
 * Captures the per-chunk state and batch persistence summary published by every worker
 * after evaluating and saving records in its MongoDB collections.
 *
 * <p>Thin pubsub-to-use-case adapter: translates the framework
 * {@link PubSubIncomingMessage} to the domain {@link IncomingMessage} and dispatches to
 * {@link IngestEventUseCase} with {@code stage=PipelineStage.WORKER_PERSISTENCE}.
 */
@Component("workerPersistenceEventHandler")
public class WorkerPersistenceEventHandler implements PubSubMessageHandler {

    private static final String LISTENER = "worker-persistence";
    private static final PipelineStage STAGE = PipelineStage.WORKER_PERSISTENCE;

    private final IngestEventUseCase ingestEventUseCase;

    public WorkerPersistenceEventHandler(IngestEventUseCase ingestEventUseCase) {
        this.ingestEventUseCase = ingestEventUseCase;
    }

    @Override
    public void handle(PubSubIncomingMessage message) {
        ingestEventUseCase.ingest(toIncomingMessage(message), LISTENER, STAGE);
    }

    private static IncomingMessage toIncomingMessage(PubSubIncomingMessage m) {
        return new IncomingMessage(m.messageId(), m.publishTime(), m.payload(), m.attributes());
    }
}
