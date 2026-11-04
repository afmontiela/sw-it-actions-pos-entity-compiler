package org.poscompiler.liverflow.shared.pubsub;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import jakarta.annotation.PreDestroy;

import com.google.cloud.pubsub.v1.Subscriber;
import com.google.cloud.spring.pubsub.core.subscriber.PubSubSubscriberTemplate;
import com.google.cloud.spring.pubsub.support.BasicAcknowledgeablePubsubMessage;
import com.google.protobuf.Timestamp;
import com.google.pubsub.v1.PubsubMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.BeansException;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.BeanFactoryAware;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Wires every {@link org.poscompiler.liverflow.shared.pubsub.PubSubListenersProperties.ListenerDefinition}
 * entry declared in {@code application.yml} to its handler bean and starts a Pub/Sub
 * {@link Subscriber} per entry. Fails fast during context startup if a listener declares a
 * blank subscription id, references a non-existent handler bean, or cannot reach the
 * {@code RUNNING} state within 10 seconds (typically caused by invalid GCP credentials),
 * or if any configured {@code dlq-republish-topics} entry has a blank topic id.
 */
@Component
public class PubSubListenerRegistrar implements SmartInitializingSingleton, BeanFactoryAware {

    private static final Logger log = LoggerFactory.getLogger(PubSubListenerRegistrar.class);
    private static final long AWAIT_RUNNING_SECONDS = 10L;
    private static final long AWAIT_TERMINATED_SECONDS = 10L;

    private final PubSubListenersProperties properties;
    private final PubSubSubscriberTemplate subscriberTemplate;
    private final List<Subscriber> subscribers = new ArrayList<>();
    private BeanFactory beanFactory;

    public PubSubListenerRegistrar(PubSubListenersProperties properties,
                                   PubSubSubscriberTemplate subscriberTemplate) {
        this.properties = properties;
        this.subscriberTemplate = subscriberTemplate;
    }

    @Override
    public void setBeanFactory(BeanFactory beanFactory) throws BeansException {
        this.beanFactory = beanFactory;
    }

    @Override
    public void afterSingletonsInstantiated() {
        validateDlqRepublishTopics();
        for (Map.Entry<String, PubSubListenersProperties.ListenerDefinition> entry
                : properties.getListeners().entrySet()) {
            registerOne(entry.getKey(), entry.getValue());
        }
    }

    private void validateDlqRepublishTopics() {
        for (Map.Entry<String, String> entry : properties.getDlqRepublishTopics().entrySet()) {
            String listener = entry.getKey();
            String topicId = entry.getValue();
            if (!StringUtils.hasText(topicId)) {
                throw new IllegalStateException(
                        "DLQ republish topic for listener '" + listener
                                + "' is blank (set monitor.pubsub.dlq-republish-topics."
                                + listener + " or its env placeholder)");
            }
        }
    }

    private void registerOne(String name, PubSubListenersProperties.ListenerDefinition def) {
        if (def == null) {
            throw new IllegalStateException(
                    "Listener '" + name + "' is declared but has no configuration body");
        }
        if (!StringUtils.hasText(def.getSubscriptionId())) {
            throw new IllegalStateException(
                    "Listener '" + name + "' has blank subscription-id (set monitor.pubsub.listeners."
                            + name + ".subscription-id or its env placeholder)");
        }
        if (!StringUtils.hasText(def.getHandler())) {
            throw new IllegalStateException(
                    "Listener '" + name + "' has blank handler (set monitor.pubsub.listeners."
                            + name + ".handler to a bean name)");
        }

        PubSubMessageHandler handler;
        try {
            handler = beanFactory.getBean(def.getHandler(), PubSubMessageHandler.class);
        } catch (NoSuchBeanDefinitionException ex) {
            throw new IllegalStateException(
                    "Listener '" + name + "' references handler bean '" + def.getHandler()
                            + "' which is not registered in the Spring context", ex);
        }

        Subscriber subscriber = subscriberTemplate.subscribe(
                def.getSubscriptionId(),
                (BasicAcknowledgeablePubsubMessage msg) -> dispatch(name, def.getHandler(), handler, msg));

        try {
            subscriber.awaitRunning(AWAIT_RUNNING_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException ex) {
            throw new IllegalStateException(
                    "Listener '" + name + "' failed to reach RUNNING within " + AWAIT_RUNNING_SECONDS
                            + "s for subscription '" + def.getSubscriptionId()
                            + "' (check GCP_PROJECT_ID, GOOGLE_APPLICATION_CREDENTIALS, and that the subscription exists)",
                    ex);
        } catch (IllegalStateException ex) {
            throw new IllegalStateException(
                    "Listener '" + name + "' failed to start for subscription '" + def.getSubscriptionId()
                            + "' (check GCP credentials and subscription permissions)",
                    ex);
        }

        subscribers.add(subscriber);
        log.info("Started listener name={} subscriptionId={}", name, def.getSubscriptionId());
    }

    private void dispatch(String listenerName,
                          String handlerBeanName,
                          PubSubMessageHandler handler,
                          BasicAcknowledgeablePubsubMessage msg) {
        PubSubIncomingMessage incoming = toIncoming(msg);
        try {
            handler.handle(incoming);
            msg.ack();
        } catch (RuntimeException ex) {
            log.warn("Handler '{}' threw for listener='{}' messageId={}: {}",
                    handlerBeanName, listenerName, incoming.messageId(), ex.toString(), ex);
            msg.nack();
        }
    }

    static PubSubIncomingMessage toIncoming(BasicAcknowledgeablePubsubMessage msg) {
        PubsubMessage pm = msg.getPubsubMessage();
        return new PubSubIncomingMessage(
                pm.getMessageId(),
                toInstant(pm.getPublishTime()),
                pm.getData().toByteArray(),
                pm.getAttributesMap());
    }

    private static Instant toInstant(Timestamp timestamp) {
        if (timestamp == null) {
            return null;
        }
        return Instant.ofEpochSecond(timestamp.getSeconds(), timestamp.getNanos());
    }

    @PreDestroy
    public void shutdown() {
        for (Subscriber subscriber : subscribers) {
            try {
                subscriber.stopAsync();
                subscriber.awaitTerminated(AWAIT_TERMINATED_SECONDS, TimeUnit.SECONDS);
            } catch (TimeoutException ex) {
                log.warn("Subscriber did not terminate within {}s: {}",
                        AWAIT_TERMINATED_SECONDS, ex.toString());
            } catch (RuntimeException ex) {
                log.warn("Error stopping subscriber: {}", ex.toString(), ex);
            }
        }
        subscribers.clear();
    }

    List<Subscriber> subscribers() {
        return List.copyOf(subscribers);
    }
}
