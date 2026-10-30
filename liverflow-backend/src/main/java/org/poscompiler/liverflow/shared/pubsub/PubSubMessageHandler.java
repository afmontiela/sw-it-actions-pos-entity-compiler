package org.poscompiler.liverflow.shared.pubsub;

/**
 * Contract for a bean that processes a single Pub/Sub message delivered by the generic
 * listener framework.
 *
 * <p>Implementations are registered as Spring beans and referenced by name from
 * {@code application.yml} under {@code monitor.pubsub.listeners.<name>.handler}.
 * The framework ACKs the message when {@link #handle(PubSubIncomingMessage)} returns
 * normally and NACKs it when the handler throws any {@link RuntimeException}.
 */
@FunctionalInterface
public interface PubSubMessageHandler {

    void handle(PubSubIncomingMessage message);
}
