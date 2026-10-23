package org.poscompiler.monitor.ingestion.inbound.filestorage;

import org.poscompiler.monitor.shared.core.model.IncomingMessage;
import org.poscompiler.monitor.shared.core.model.PipelineStage;
import org.poscompiler.monitor.ingestion.core.port.in.IngestEventUseCase;
import org.poscompiler.monitor.shared.pubsub.PubSubIncomingMessage;
import org.poscompiler.monitor.shared.pubsub.PubSubMessageHandler;

import org.springframework.stereotype.Component;

/**
 * Listener for GCS bucket upload notifications. Thin pubsub-to-use-case adapter: translates
 * the framework {@link PubSubIncomingMessage} to the domain {@link IncomingMessage} and
 * dispatches to {@link IngestEventUseCase} with the hardcoded stage this listener belongs
 * to. All logging + persistence + broadcast live inside the use case
 * ({@code application.IngestEventService}); re-deliveries from Pub/Sub are deduplicated
 * downstream by {@code (listener, messageId)}.
 */
@Component("gcsUploadEventHandler")
public class GcsUploadEventHandler implements PubSubMessageHandler {

    private static final String LISTENER = "gcs-upload";
    private static final PipelineStage STAGE = PipelineStage.GCS_UPLOAD;

    private final IngestEventUseCase ingestEventUseCase;

    public GcsUploadEventHandler(IngestEventUseCase ingestEventUseCase) {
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
