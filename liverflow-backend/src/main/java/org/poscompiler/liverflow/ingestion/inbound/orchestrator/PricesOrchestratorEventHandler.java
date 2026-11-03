package org.poscompiler.liverflow.ingestion.inbound.orchestrator;

import org.poscompiler.liverflow.ingestion.core.port.in.IngestEventUseCase;
import org.poscompiler.liverflow.shared.core.model.IncomingMessage;
import org.poscompiler.liverflow.shared.core.model.PipelineStage;
import org.poscompiler.liverflow.shared.pubsub.PubSubIncomingMessage;
import org.poscompiler.liverflow.shared.pubsub.PubSubMessageHandler;
import org.springframework.stereotype.Component;

/**
 * Listener for the orchestrator command channel of the {@code prices} entity.
 * Captures the command the orchestrator publishes on its per-entity topic to trigger
 * the worker-parser for {@code prices}.
 *
 * <p>Thin pubsub-to-use-case adapter: translates the framework
 * {@link PubSubIncomingMessage} to the domain {@link IncomingMessage} and dispatches to
 * {@link IngestEventUseCase} with the hardcoded stage. Logging + persistence + broadcast
 * live inside the use case ({@code application.IngestEventService}).
 */
@Component("pricesOrchestratorEventHandler")
public class PricesOrchestratorEventHandler implements PubSubMessageHandler {

    private static final String LISTENER = "orchestrator-prices";
    private static final PipelineStage STAGE = PipelineStage.ORCHESTRATOR;

    private final IngestEventUseCase ingestEventUseCase;

    public PricesOrchestratorEventHandler(IngestEventUseCase ingestEventUseCase) {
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
