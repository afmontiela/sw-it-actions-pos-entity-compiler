package org.poscompiler.liverflow.shared.pubsub;

import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.google.cloud.spring.pubsub.core.publisher.PubSubPublisherTemplate;
import com.google.protobuf.ByteString;
import com.google.pubsub.v1.PubsubMessage;
import org.poscompiler.liverflow.shared.core.port.out.DlqTopicPublisherPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Pub/Sub outbound adapter that implements {@link DlqTopicPublisherPort} using Spring
 * Cloud GCP's {@link PubSubPublisherTemplate}.
 *
 * <p>Resolves the destination principal topic from
 * {@code monitor.pubsub.dlq-republish-topics.<listener>} and awaits publication up to
 * {@link #PUBLISH_TIMEOUT_SECONDS} seconds so the caller receives the newly assigned
 * Pub/Sub {@code messageId} synchronously.
 */
@Component
public class PubSubDlqTopicPublisherAdapter implements DlqTopicPublisherPort {

    private static final Logger log = LoggerFactory.getLogger(PubSubDlqTopicPublisherAdapter.class);
    private static final long PUBLISH_TIMEOUT_SECONDS = 10L;

    private final PubSubPublisherTemplate publisherTemplate;
    private final PubSubListenersProperties properties;

    public PubSubDlqTopicPublisherAdapter(
            PubSubPublisherTemplate publisherTemplate,
            PubSubListenersProperties properties) {
        this.publisherTemplate = publisherTemplate;
        this.properties = properties;
    }

    @Override
    public String publish(String listener, byte[] payload, Map<String, String> attributes) {
        String topicId = properties.getDlqRepublishTopics().get(listener);
        if (!StringUtils.hasText(topicId)) {
            throw new IllegalStateException(
                    "No dlq-republish-topics entry configured for listener '" + listener + "'");
        }

        PubsubMessage.Builder builder = PubsubMessage.newBuilder()
                .setData(payload != null ? ByteString.copyFrom(payload) : ByteString.EMPTY);
        if (attributes != null && !attributes.isEmpty()) {
            builder.putAllAttributes(attributes);
        }

        try {
            String messageId = publisherTemplate.publish(topicId, builder.build())
                    .get(PUBLISH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            log.info("Republished DLQ message for listener={} to topic={} newMessageId={}",
                    listener, topicId, messageId);
            return messageId;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(
                    "Interrupted while republishing DLQ message for listener '" + listener
                            + "' to topic '" + topicId + "'", ex);
        } catch (ExecutionException | TimeoutException ex) {
            throw new IllegalStateException(
                    "Failed to republish DLQ message for listener '" + listener
                            + "' to topic '" + topicId + "'", ex);
        }
    }
}
