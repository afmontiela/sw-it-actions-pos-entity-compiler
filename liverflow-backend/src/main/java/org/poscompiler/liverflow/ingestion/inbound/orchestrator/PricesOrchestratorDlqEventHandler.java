package org.poscompiler.liverflow.ingestion.inbound.orchestrator;

import org.poscompiler.liverflow.ingestion.core.port.in.IngestEventUseCase;
import org.poscompiler.liverflow.shared.core.model.IncomingMessage;
import org.poscompiler.liverflow.shared.core.model.PipelineStage;
import org.poscompiler.liverflow.shared.pubsub.PubSubIncomingMessage;
import org.poscompiler.liverflow.shared.pubsub.PubSubMessageHandler;
import org.springframework.stereotype.Component;

/**
 * Listener for the Dead-Letter Queue (DLQ) subscription of the {@code prices}
 * orchestrator command channel. Captures messages routed by GCP Pub/Sub to the DLQ
 * topic after exhausting {@code max-delivery-attempts} on the primary subscription.
 *
 * <p>Thin pubsub-to-use-case adapter: translates the framework
 * {@link PubSubIncomingMessage} to the domain {@link IncomingMessage} and dispatches to
 * {@link IngestEventUseCase} with {@code listener="orchestrator-prices-dlq"} and
 * {@code stage=PipelineStage.DLQ}.
 */
@Component("pricesOrchestratorDlqEventHandler")
public class PricesOrchestratorDlqEventHandler implements PubSubMessageHandler {

    private static final String LISTENER = "orchestrator-prices-dlq";
    private static final PipelineStage STAGE = PipelineStage.DLQ;

    private final IngestEventUseCase ingestEventUseCase;

    public PricesOrchestratorDlqEventHandler(IngestEventUseCase ingestEventUseCase) {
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
