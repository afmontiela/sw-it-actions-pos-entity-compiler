package org.poscompiler.monitor.events.filestorage;

import org.poscompiler.monitor.pubsub.PubSubIncomingMessage;
import org.poscompiler.monitor.pubsub.PubSubMessageHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;

/**
 * Phase 1 listener for GCS bucket upload notifications. Logs the raw Pub/Sub message
 * (messageId, publishTime, attributes, UTF-8 payload) at INFO level. Does NOT parse the
 * GCS notification payload, correlate with POS entities, or persist anything; those
 * concerns belong to subsequent OpenSpec changes.
 */
@Component("gcsUploadEventHandler")
public class GcsUploadEventHandler implements PubSubMessageHandler {

    private static final Logger log = LoggerFactory.getLogger(GcsUploadEventHandler.class);

    @Override
    public void handle(PubSubIncomingMessage message) {
        log.info("GCS upload event: messageId={} publishTime={} attributes={} payloadUtf8={}",
                message.messageId(),
                message.publishTime(),
                message.attributes(),
                message.payloadAsUtf8());
    }
}
