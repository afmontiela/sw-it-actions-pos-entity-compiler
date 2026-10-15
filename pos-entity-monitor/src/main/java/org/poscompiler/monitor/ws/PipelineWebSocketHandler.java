package org.poscompiler.monitor.ws;

import java.io.IOException;

import org.poscompiler.monitor.health.ExternalHealthRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * WebSocket endpoint handler for {@code /ws/pipeline}. Implements the read-only
 * subscribe/unsubscribe protocol documented in the spec:
 *
 * <ul>
 *   <li>Client sends {@code {"type":"subscribe","topic":"runs"|"items"}} ⇒ handler
 *       registers the session on the broadcaster's topic set.</li>
 *   <li>Client sends {@code {"type":"unsubscribe","topic":"..."}} ⇒ handler removes the
 *       session from that topic.</li>
 *   <li>Any other payload shape ⇒ WARN + ignore (connection stays open; the operator
 *       sees the problematic frame in the log).</li>
 *   <li>Unknown topic in a {@code subscribe} ⇒ handler replies with
 *       {@code {"type":"error","message":"unknown topic: <name>"}} and does not register.</li>
 * </ul>
 *
 * <p>On connection close (normal, by error, by timeout) the handler is responsible for
 * removing the session from EVERY topic the broadcaster might have it in. This is the
 * only place in the module that calls {@link PipelineChangeBroadcaster#removeSession}.
 */
@Component
public class PipelineWebSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(PipelineWebSocketHandler.class);

    private final PipelineChangeBroadcaster broadcaster;
    /**
     * Registry of external-health endpoints. Optional (via {@link ObjectProvider}) because
     * the entire {@code org.poscompiler.monitor.health} package is {@code @ConditionalOnProperty}
     * on {@code monitor.ws.enabled=true} — which, as of today, matches the condition the
     * handler itself is also under (both are inside the WS-only runtime). The provider
     * indirection just keeps the handler non-strict for future refactors where the
     * registry might live elsewhere.
     */
    private final ObjectProvider<ExternalHealthRegistry> externalHealthRegistryProvider;
    private final JsonMapper mapper = JsonMapper.builder().build();

    public PipelineWebSocketHandler(PipelineChangeBroadcaster broadcaster,
                                    ObjectProvider<ExternalHealthRegistry> externalHealthRegistryProvider) {
        this.broadcaster = broadcaster;
        this.externalHealthRegistryProvider = externalHealthRegistryProvider;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        log.debug("WS session established: id={} uri={}", session.getId(), session.getUri());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        String payload = message.getPayload();
        JsonNode node;
        try {
            node = mapper.readTree(payload);
        } catch (JacksonException e) {
            log.warn("WS session {} sent malformed JSON (ignored): {}", session.getId(), e.toString());
            return;
        }
        if (node == null || !node.isObject()) {
            log.warn("WS session {} sent non-object JSON (ignored): {}", session.getId(), payload);
            return;
        }
        String type = textOrNull(node.get("type"));
        String topic = textOrNull(node.get("topic"));
        if (type == null || topic == null) {
            log.warn("WS session {} sent frame missing type/topic (ignored): {}",
                    session.getId(), payload);
            return;
        }
        switch (type) {
            case "subscribe" -> handleSubscribe(session, topic);
            case "unsubscribe" -> handleUnsubscribe(session, topic);
            default -> log.warn("WS session {} sent unknown type={} (ignored)",
                    session.getId(), type);
        }
    }

    private void handleSubscribe(WebSocketSession session, String topic) {
        if (!isKnownTopic(topic)) {
            sendError(session, "unknown topic: " + topic);
            return;
        }
        broadcaster.register(session, topic);
        log.debug("WS session {} subscribed to topic={}", session.getId(), topic);
        if (PipelineChangeEvent.TOPIC_EXTERNAL_HEALTH.equals(topic)) {
            // Snapshot-on-subscribe: send the current state of every registered external
            // endpoint right away so the client can paint the UI without a parallel REST
            // round-trip. See add-monitor-estate-manager-healthcheck design D2.
            ExternalHealthRegistry registry = externalHealthRegistryProvider.getIfAvailable();
            if (registry != null) {
                broadcaster.sendExternalHealthSnapshot(session, registry.snapshot());
            } else {
                // Registry not available (e.g. test that excluded the health package).
                // Still emit an empty snapshot so the client gets a deterministic frame.
                broadcaster.sendExternalHealthSnapshot(session, java.util.List.of());
            }
        }
    }

    private void handleUnsubscribe(WebSocketSession session, String topic) {
        if (!isKnownTopic(topic)) {
            // Unknown topics on unsubscribe are also a no-op (no error — the client is
            // just saying "I don't want this topic", which is trivially satisfied if it
            // was never a valid topic to begin with).
            log.debug("WS session {} unsubscribed from unknown topic={} (no-op)",
                    session.getId(), topic);
            return;
        }
        broadcaster.unregister(session, topic);
        log.debug("WS session {} unsubscribed from topic={}", session.getId(), topic);
    }

    private boolean isKnownTopic(String topic) {
        return PipelineChangeEvent.TOPIC_RUNS.equals(topic)
                || PipelineChangeEvent.TOPIC_ITEMS.equals(topic)
                || PipelineChangeEvent.TOPIC_EXTERNAL_HEALTH.equals(topic);
    }

    private void sendError(WebSocketSession session, String message) {
        try {
            String json = "{\"type\":\"error\",\"message\":\"" + escape(message) + "\"}";
            session.sendMessage(new TextMessage(json));
        } catch (IOException | IllegalStateException e) {
            log.warn("WS session {} error sending error frame: {}", session.getId(), e.toString());
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        broadcaster.removeSession(session);
        if (status.getCode() == CloseStatus.NORMAL.getCode()
                || status.getCode() == CloseStatus.GOING_AWAY.getCode()) {
            log.debug("WS session closed cleanly: id={} status={}", session.getId(), status);
        } else {
            log.info("WS session closed: id={} status={}", session.getId(), status);
        }
    }

    private static String textOrNull(JsonNode node) {
        if (node == null || !node.isTextual()) {
            return null;
        }
        return node.asString();
    }

    private static String escape(String s) {
        // Minimal escape for JSON string content — enough for operator-facing messages,
        // and avoids pulling in a full writer path for a 2-field frame.
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
