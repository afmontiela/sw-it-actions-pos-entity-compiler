package org.poscompiler.monitor.events.worker.messaging;

import org.poscompiler.monitor.pubsub.PubSubIncomingMessage;
import org.poscompiler.monitor.pubsub.PubSubMessageHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;

/**
 * Phase 2+ listener for the response/ACK published by the API that the worker-messaging
 * calls when sending outbound messages. The request side (the XML the worker-parsers
 * publish and the worker-messaging consumes) is observed by
 * {@link WorkerMessagingRequestEventHandler}; this handler closes the request→response
 * circuit from the monitor's perspective. Logs the raw Pub/Sub message (messageId, publishTime,
 * attributes, UTF-8 payload) at INFO level. Does NOT parse the payload, correlate the
 * response with the original request, or dispatch downstream logic; those concerns belong
 * to subsequent OpenSpec changes. See design D1 of the
 * add-monitor-messaging-response-listener change.
 */
@Component("workerMessagingResponseEventHandler")
public class WorkerMessagingResponseEventHandler implements PubSubMessageHandler {

    private static final Logger log = LoggerFactory.getLogger(WorkerMessagingResponseEventHandler.class);

    @Override
    public void handle(PubSubIncomingMessage message) {
        log.info("worker-messaging-response event: messageId={} publishTime={} attributes={} payloadUtf8={}",
                message.messageId(),
                message.publishTime(),
                message.attributes(),
                message.payloadAsUtf8());
    }
}
