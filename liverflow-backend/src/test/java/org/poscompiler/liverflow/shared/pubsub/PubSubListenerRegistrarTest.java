package org.poscompiler.liverflow.shared.pubsub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

import com.google.cloud.pubsub.v1.Subscriber;
import com.google.cloud.spring.pubsub.core.subscriber.PubSubSubscriberTemplate;
import com.google.cloud.spring.pubsub.support.BasicAcknowledgeablePubsubMessage;
import com.google.protobuf.ByteString;
import com.google.pubsub.v1.PubsubMessage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;

class PubSubListenerRegistrarTest {

    private final PubSubSubscriberTemplate subscriberTemplate = mock(PubSubSubscriberTemplate.class);
    private final BeanFactory beanFactory = mock(BeanFactory.class);

    @Test
    void twoEntries_subscribeOncePerListener() {
        PubSubListenersProperties props = propsWith(Map.of(
                "a", listener("sub-a", "handlerA"),
                "b", listener("sub-b", "handlerB")
        ));
        PubSubMessageHandler handlerA = mock(PubSubMessageHandler.class);
        PubSubMessageHandler handlerB = mock(PubSubMessageHandler.class);
        when(beanFactory.getBean("handlerA", PubSubMessageHandler.class)).thenReturn(handlerA);
        when(beanFactory.getBean("handlerB", PubSubMessageHandler.class)).thenReturn(handlerB);
        when(subscriberTemplate.subscribe(any(String.class), any())).thenReturn(mock(Subscriber.class));

        PubSubListenerRegistrar registrar = newRegistrar(props);
        registrar.afterSingletonsInstantiated();

        verify(subscriberTemplate, times(1)).subscribe(eq("sub-a"), any());
        verify(subscriberTemplate, times(1)).subscribe(eq("sub-b"), any());
        assertThat(registrar.subscribers()).hasSize(2);
    }

    @Test
    void handlerBeanMissing_failsFast() {
        PubSubListenersProperties props = propsWith(Map.of(
                "gcs-upload", listener("sub-1", "ghostHandler")
        ));
        when(beanFactory.getBean("ghostHandler", PubSubMessageHandler.class))
                .thenThrow(new NoSuchBeanDefinitionException("ghostHandler"));

        PubSubListenerRegistrar registrar = newRegistrar(props);

        assertThatThrownBy(registrar::afterSingletonsInstantiated)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ghostHandler")
                .hasMessageContaining("gcs-upload");
    }

    @Test
    void subscriptionIdBlank_failsFast() {
        PubSubListenersProperties props = propsWith(Map.of(
                "bad", listener("   ", "someHandler")
        ));

        PubSubListenerRegistrar registrar = newRegistrar(props);

        assertThatThrownBy(registrar::afterSingletonsInstantiated)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("bad")
                .hasMessageContaining("subscription-id");
    }

    @Test
    void handlerBlank_failsFast() {
        PubSubListenersProperties props = propsWith(Map.of(
                "x", listener("sub-x", "")
        ));

        PubSubListenerRegistrar registrar = newRegistrar(props);

        assertThatThrownBy(registrar::afterSingletonsInstantiated)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("x")
                .hasMessageContaining("handler");
    }

    @Test
    void dlqRepublishTopicBlank_failsFast() {
        PubSubListenersProperties props = propsWith(Map.of());
        props.setDlqRepublishTopics(Map.of("orchestrator-prices-dlq", "   "));

        PubSubListenerRegistrar registrar = newRegistrar(props);

        assertThatThrownBy(registrar::afterSingletonsInstantiated)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("orchestrator-prices-dlq")
                .hasMessageContaining("dlq-republish-topics");
    }

    @Test
    void handlerSucceeds_acksMessage() {
        PubSubMessageHandler handler = mock(PubSubMessageHandler.class);
        BasicAcknowledgeablePubsubMessage msg = ackableMessageWithPayload("hello");

        Consumer<BasicAcknowledgeablePubsubMessage> dispatcher = dispatchCaptor(handler, "listener1", "myHandler");
        dispatcher.accept(msg);

        verify(handler, times(1)).handle(any(PubSubIncomingMessage.class));
        verify(msg, times(1)).ack();
        verify(msg, never()).nack();
    }

    @Test
    void handlerThrows_nacksMessage() {
        PubSubMessageHandler handler = mock(PubSubMessageHandler.class);
        BasicAcknowledgeablePubsubMessage msg = ackableMessageWithPayload("boom");
        org.mockito.Mockito.doThrow(new RuntimeException("boom!"))
                .when(handler).handle(any(PubSubIncomingMessage.class));

        Consumer<BasicAcknowledgeablePubsubMessage> dispatcher = dispatchCaptor(handler, "listener1", "myHandler");
        dispatcher.accept(msg);

        verify(msg, times(1)).nack();
        verify(msg, never()).ack();
    }

    private Consumer<BasicAcknowledgeablePubsubMessage> dispatchCaptor(
            PubSubMessageHandler handler, String listenerName, String handlerBean) {
        PubSubListenersProperties props = propsWith(Map.of(
                listenerName, listener("sub-" + listenerName, handlerBean)
        ));
        when(beanFactory.getBean(handlerBean, PubSubMessageHandler.class)).thenReturn(handler);
        when(subscriberTemplate.subscribe(any(String.class), any())).thenReturn(mock(Subscriber.class));

        PubSubListenerRegistrar registrar = newRegistrar(props);
        registrar.afterSingletonsInstantiated();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Consumer<BasicAcknowledgeablePubsubMessage>> captor =
                ArgumentCaptor.forClass(Consumer.class);
        verify(subscriberTemplate).subscribe(eq("sub-" + listenerName), captor.capture());
        return captor.getValue();
    }

    private PubSubListenerRegistrar newRegistrar(PubSubListenersProperties props) {
        PubSubListenerRegistrar registrar = new PubSubListenerRegistrar(props, subscriberTemplate);
        registrar.setBeanFactory(beanFactory);
        return registrar;
    }

    private PubSubListenersProperties propsWith(Map<String, PubSubListenersProperties.ListenerDefinition> entries) {
        PubSubListenersProperties props = new PubSubListenersProperties();
        props.setListeners(new LinkedHashMap<>(entries));
        return props;
    }

    private PubSubListenersProperties.ListenerDefinition listener(String subscriptionId, String handler) {
        PubSubListenersProperties.ListenerDefinition def = new PubSubListenersProperties.ListenerDefinition();
        def.setSubscriptionId(subscriptionId);
        def.setHandler(handler);
        return def;
    }

    private BasicAcknowledgeablePubsubMessage ackableMessageWithPayload(String utf8) {
        BasicAcknowledgeablePubsubMessage msg = mock(BasicAcknowledgeablePubsubMessage.class);
        PubsubMessage pm = PubsubMessage.newBuilder()
                .setMessageId("mid-" + utf8)
                .setData(ByteString.copyFromUtf8(utf8))
                .putAttributes("eventType", "OBJECT_FINALIZE")
                .build();
        when(msg.getPubsubMessage()).thenReturn(pm);
        return msg;
    }
}
