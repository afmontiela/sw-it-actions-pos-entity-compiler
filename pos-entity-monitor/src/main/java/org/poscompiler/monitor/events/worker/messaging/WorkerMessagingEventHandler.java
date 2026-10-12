package org.poscompiler.monitor.events.worker.messaging;

import org.poscompiler.monitor.pubsub.PubSubIncomingMessage;
import org.poscompiler.monitor.pubsub.PubSubMessageHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;

/**
 * Phase 2 listener for the worker that sends outbound messages. The upstream worker
 * publishes a single notification per event (sent/failed/retried) into one topic; this
 * handler is agnostic to the specific event type and simply logs the raw Pub/Sub message
 * (messageId, publishTime, attributes, UTF-8 payload) at INFO level. Does NOT interpret
 * the payload nor dispatch downstream logic; those concerns belong to subsequent
 * OpenSpec changes. See design D3 of the add-monitor-worker-listeners change.
 */
@Component("workerMessagingEventHandler")
public class WorkerMessagingEventHandler implements PubSubMessageHandler {

    private static final Logger log = LoggerFactory.getLogger(WorkerMessagingEventHandler.class);

    @Override
    public void handle(PubSubIncomingMessage message) {
        log.info("worker-messaging event: messageId={} publishTime={} attributes={} payloadUtf8={}",
                message.messageId(),
                message.publishTime(),
                message.attributes(),
                message.payloadAsUtf8());
    }
}
