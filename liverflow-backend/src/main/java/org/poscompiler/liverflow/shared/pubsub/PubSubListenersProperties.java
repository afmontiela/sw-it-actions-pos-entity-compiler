package org.poscompiler.liverflow.shared.pubsub;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Declarative registry of Pub/Sub listeners and DLQ republish target topics bound from
 * {@code monitor.pubsub.*} in {@code application.yml}. Each entry under
 * {@code listeners.<name>} declares the {@code subscription-id} to subscribe to and the
 * bean {@code handler} name that processes incoming messages. Each entry under
 * {@code dlq-republish-topics.<listener>} declares the principal Pub/Sub topic to which
 * DLQ messages for that listener are republished on operator request.
 */
@ConfigurationProperties(prefix = "monitor.pubsub")
public class PubSubListenersProperties {

    private Map<String, ListenerDefinition> listeners = new LinkedHashMap<>();
    private Map<String, String> dlqRepublishTopics = new LinkedHashMap<>();

    public Map<String, ListenerDefinition> getListeners() {
        return listeners;
    }

    public void setListeners(Map<String, ListenerDefinition> listeners) {
        this.listeners = listeners != null ? listeners : new LinkedHashMap<>();
    }

    public Map<String, String> getDlqRepublishTopics() {
        return dlqRepublishTopics;
    }

    public void setDlqRepublishTopics(Map<String, String> dlqRepublishTopics) {
        this.dlqRepublishTopics = dlqRepublishTopics != null ? dlqRepublishTopics : new LinkedHashMap<>();
    }

    public static class ListenerDefinition {

        private String subscriptionId;
        private String handler;

        public String getSubscriptionId() {
            return subscriptionId;
        }

        public void setSubscriptionId(String subscriptionId) {
            this.subscriptionId = subscriptionId;
        }

        public String getHandler() {
            return handler;
        }

        public void setHandler(String handler) {
            this.handler = handler;
        }
    }
}
