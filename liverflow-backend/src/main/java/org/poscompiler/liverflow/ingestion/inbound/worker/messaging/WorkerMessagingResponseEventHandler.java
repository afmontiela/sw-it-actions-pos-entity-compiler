package org.poscompiler.liverflow.ingestion.inbound.worker.messaging;

import org.poscompiler.liverflow.shared.core.model.IncomingMessage;
import org.poscompiler.liverflow.shared.core.model.PipelineStage;
import org.poscompiler.liverflow.ingestion.core.port.in.IngestEventUseCase;
import org.poscompiler.liverflow.shared.pubsub.PubSubIncomingMessage;
import org.poscompiler.liverflow.shared.pubsub.PubSubMessageHandler;

import org.springframework.stereotype.Component;

/**
 * Listener for the response/ACK published by the API that the worker-messaging calls when
 * sending outbound messages. The request side (the XML the worker-parsers publish and the
 * worker-messaging consumes) is observed by {@link WorkerMessagingRequestEventHandler};
 * this handler closes the request→response circuit from the monitor's perspective.
 *
 * <p>Thin pubsub-to-use-case adapter: translates the framework
 * {@link PubSubIncomingMessage} to the domain {@link IncomingMessage} and dispatches to
 * {@link IngestEventUseCase} with the hardcoded stage. Logging + persistence + broadcast
 * live inside the use case ({@code application.IngestEventService}).
 */
@Component("workerMessagingResponseEventHandler")
public class WorkerMessagingResponseEventHandler implements PubSubMessageHandler {

    private static final String LISTENER = "worker-messaging-response";
    private static final PipelineStage STAGE = PipelineStage.WORKER_MESSAGING_RESPONSE;

    private final IngestEventUseCase ingestEventUseCase;

    public WorkerMessagingResponseEventHandler(IngestEventUseCase ingestEventUseCase) {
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
