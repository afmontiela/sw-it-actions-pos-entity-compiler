package org.poscompiler.liverflow.ingestion.inbound.worker.messaging;

import org.poscompiler.liverflow.shared.core.model.IncomingMessage;
import org.poscompiler.liverflow.shared.core.model.PipelineStage;
import org.poscompiler.liverflow.ingestion.core.port.in.IngestEventUseCase;
import org.poscompiler.liverflow.shared.pubsub.PubSubIncomingMessage;
import org.poscompiler.liverflow.shared.pubsub.PubSubMessageHandler;

import org.springframework.stereotype.Component;

/**
 * Listener for the request side of the worker-messaging channel: the topic every
 * worker-parser publishes its generated XML to (one message per XML, carrying
 * {@code x-correlation-id}, {@code x-file-name} and {@code x-module-name}) and that the
 * messaging-worker consumes to send it outbound. The topic is shared by all entities, so
 * this handler is entity-agnostic. Its pair on the response side is
 * {@link WorkerMessagingResponseEventHandler}.
 *
 * <p>Thin pubsub-to-use-case adapter: translates the framework
 * {@link PubSubIncomingMessage} to the domain {@link IncomingMessage} and dispatches to
 * {@link IngestEventUseCase} with the hardcoded stage. Logging + persistence + broadcast
 * live inside the use case ({@code application.IngestEventService}).
 */
@Component("workerMessagingRequestEventHandler")
public class WorkerMessagingRequestEventHandler implements PubSubMessageHandler {

    private static final String LISTENER = "worker-messaging-request";
    private static final PipelineStage STAGE = PipelineStage.WORKER_MESSAGING_REQUEST;

    private final IngestEventUseCase ingestEventUseCase;

    public WorkerMessagingRequestEventHandler(IngestEventUseCase ingestEventUseCase) {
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
