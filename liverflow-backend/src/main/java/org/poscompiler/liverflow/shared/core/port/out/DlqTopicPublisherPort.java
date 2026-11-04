package org.poscompiler.liverflow.shared.core.port.out;

import java.util.Map;

/**
 * Outbound port for republishing a Dead-Letter Queue (DLQ) message back to its
 * corresponding principal topic.
 *
 * <p>Lives in {@code shared.core.port.out} with zero framework dependencies so both query
 * and command services can depend on it without coupling to GCP Pub/Sub SDK types.
 */
public interface DlqTopicPublisherPort {

    /**
     * Publishes the given payload and attributes to the principal topic configured for the
     * specified DLQ {@code listener} (e.g. {@code "orchestrator-prices-dlq"}).
     *
     * @param listener   the DLQ listener name that originally ingested the message
     * @param payload    raw payload bytes to publish
     * @param attributes filtered and augmented message attributes
     * @return the newly assigned Pub/Sub {@code messageId}
     */
    String publish(String listener, byte[] payload, Map<String, String> attributes);
}
