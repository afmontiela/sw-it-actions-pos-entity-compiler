package org.poscompiler.monitor.events.filestorage;

import org.poscompiler.monitor.persistence.PipelineEventWriter;
import org.poscompiler.monitor.persistence.PipelineRunService;
import org.poscompiler.monitor.persistence.model.PipelineEvent;
import org.poscompiler.monitor.persistence.model.PipelineStage;
import org.poscompiler.monitor.pubsub.PubSubIncomingMessage;
import org.poscompiler.monitor.pubsub.PubSubMessageHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;

/**
 * Listener for GCS bucket upload notifications. Logs the raw Pub/Sub message (messageId,
 * publishTime, attributes, UTF-8 payload) at INFO level and then persists it to
 * {@code pipelineEvents} via {@link PipelineEventWriter} and routes it through
 * {@link PipelineRunService} so the aggregate collections stay in sync. If either Mongo
 * write throws, the exception propagates and the message is NACK-ed by the framework
 * wrapping, which triggers a Pub/Sub re-delivery; the writer is idempotent by
 * {@code (listener, messageId)} so re-delivered messages won't duplicate.
 */
@Component("gcsUploadEventHandler")
public class GcsUploadEventHandler implements PubSubMessageHandler {

    private static final Logger log = LoggerFactory.getLogger(GcsUploadEventHandler.class);
    private static final String LISTENER = "gcs-upload";

    private final PipelineEventWriter eventWriter;
    private final PipelineRunService runService;

    public GcsUploadEventHandler(PipelineEventWriter eventWriter, PipelineRunService runService) {
        this.eventWriter = eventWriter;
        this.runService = runService;
    }

    @Override
    public void handle(PubSubIncomingMessage message) {
        log.info("GCS upload event: messageId={} publishTime={} attributes={} payloadUtf8={}",
                message.messageId(),
                message.publishTime(),
                message.attributes(),
                message.payloadAsUtf8());

        PipelineEvent event = eventWriter.append(message, LISTENER, PipelineStage.GCS_UPLOAD);
        runService.apply(event);
    }
}
