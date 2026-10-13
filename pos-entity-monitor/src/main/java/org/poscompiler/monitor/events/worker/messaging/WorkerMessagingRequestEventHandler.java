package org.poscompiler.monitor.events.worker.messaging;

import org.poscompiler.monitor.pubsub.PubSubIncomingMessage;
import org.poscompiler.monitor.pubsub.PubSubMessageHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;

/**
 * Listener for the request side of the worker-messaging channel: the topic every
 * worker-parser publishes its generated XML to (one message per XML, carrying
 * {@code x-correlation-id}, {@code x-file-name} and {@code x-module-name}) and that the
 * messaging-worker consumes to send it outbound. The topic is shared by all entities, so
 * this handler is entity-agnostic. Its pair on the response side is
 * {@link WorkerMessagingResponseEventHandler}.
 *
 * <p>Logs the raw Pub/Sub message (messageId, publishTime, attributes, UTF-8 payload)
 * at INFO level. Does NOT parse the payload into a typed model, correlate, persist, or
 * expose anything via REST; those concerns belong to subsequent OpenSpec changes.
 */
@Component("workerMessagingRequestEventHandler")
public class WorkerMessagingRequestEventHandler implements PubSubMessageHandler {

    private static final Logger log = LoggerFactory.getLogger(WorkerMessagingRequestEventHandler.class);

    @Override
    public void handle(PubSubIncomingMessage message) {
        log.info("worker-messaging-request event: messageId={} publishTime={} attributes={} payloadUtf8={}",
                message.messageId(),
                message.publishTime(),
                message.attributes(),
                message.payloadAsUtf8());
    }
}
