package org.poscompiler.liverflow.shared.pubsub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import com.google.cloud.spring.pubsub.core.publisher.PubSubPublisherTemplate;
import com.google.pubsub.v1.PubsubMessage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class PubSubDlqTopicPublisherAdapterTest {

    private final PubSubPublisherTemplate publisherTemplate = mock(PubSubPublisherTemplate.class);

    @Test
    void publishesPayloadAndAttributesToConfiguredTopicAndReturnsMessageId() {
        PubSubListenersProperties props = new PubSubListenersProperties();
        props.setDlqRepublishTopics(Map.of("orchestrator-prices-dlq", "topic-prices-main"));

        when(publisherTemplate.publish(eq("topic-prices-main"), any(PubsubMessage.class)))
                .thenReturn(CompletableFuture.completedFuture("new-msg-999"));

        PubSubDlqTopicPublisherAdapter adapter = new PubSubDlqTopicPublisherAdapter(publisherTemplate, props);

        byte[] payload = "{\"correlationId\":\"cid-1\"}".getBytes(StandardCharsets.UTF_8);
        Map<String, String> attrs = Map.of(
                "x-correlation-id", "cid-1",
                "x-dlq-republished-from-event-id", "evt-1"
        );

        String messageId = adapter.publish("orchestrator-prices-dlq", payload, attrs);

        assertThat(messageId).isEqualTo("new-msg-999");

        ArgumentCaptor<PubsubMessage> captor = ArgumentCaptor.forClass(PubsubMessage.class);
        verify(publisherTemplate).publish(eq("topic-prices-main"), captor.capture());

        PubsubMessage sent = captor.getValue();
        assertThat(sent.getData().toStringUtf8()).isEqualTo("{\"correlationId\":\"cid-1\"}");
        assertThat(sent.getAttributesMap())
                .containsEntry("x-correlation-id", "cid-1")
                .containsEntry("x-dlq-republished-from-event-id", "evt-1");
    }

    @Test
    void unconfiguredListenerThrowsIllegalStateException() {
        PubSubListenersProperties props = new PubSubListenersProperties();
        PubSubDlqTopicPublisherAdapter adapter = new PubSubDlqTopicPublisherAdapter(publisherTemplate, props);

        assertThatThrownBy(() -> adapter.publish("unknown-dlq", new byte[0], Map.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("unknown-dlq")
                .hasMessageContaining("dlq-republish-topics");
    }
}
