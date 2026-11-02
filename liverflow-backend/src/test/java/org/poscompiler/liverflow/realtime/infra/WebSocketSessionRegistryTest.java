package org.poscompiler.liverflow.realtime.infra;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.poscompiler.liverflow.realtime.ws.PipelineWsProperties;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

/**
 * Unit tests for the session-management half of the former {@code PipelineChangeBroadcaster}.
 *
 * <p>Scope:
 * <ul>
 *   <li>Idempotency of {@code register} / {@code unregister}.</li>
 *   <li>{@code removeSession} clears across every topic.</li>
 *   <li>{@code sessionCount} + {@code sessionsOf} contract (immutable view).</li>
 *   <li>{@code sendTargetedSnapshot} short-circuits (flag off / closed / null) and
 *       cleanup on IOException.</li>
 * </ul>
 *
 * <p>Fan-out of domain events is tested in {@link PipelineChangeBroadcasterAdapterTest}.
 */
class WebSocketSessionRegistryTest {

    private static final String TOPIC_RUNS = "runs";
    private static final String TOPIC_ITEMS = "items";

    private PipelineWsProperties enabled;
    private PipelineWsProperties disabled;

    @BeforeEach
    void setUp() {
        enabled = new PipelineWsProperties();
        enabled.setEnabled(true);
        disabled = new PipelineWsProperties();
        disabled.setEnabled(false);
    }

    private static WebSocketSession openSession(String id) {
        WebSocketSession s = mock(WebSocketSession.class);
        when(s.getId()).thenReturn(id);
        when(s.isOpen()).thenReturn(true);
        return s;
    }

    private static WebSocketSession closedSession(String id) {
        WebSocketSession s = mock(WebSocketSession.class);
        when(s.getId()).thenReturn(id);
        when(s.isOpen()).thenReturn(false);
        return s;
    }

    // -- Register / unregister ----------------------------------------------------------

    @Test
    void registerIsIdempotentForSameSessionAndTopic() {
        WebSocketSessionRegistry registry = new WebSocketSessionRegistry(enabled);
        WebSocketSession s = openSession("s1");

        registry.register(s, TOPIC_RUNS);
        registry.register(s, TOPIC_RUNS);

        assertEquals(1, registry.sessionCount(TOPIC_RUNS));
    }

    @Test
    void unregisterIsIdempotentOnUnknownSession() {
        WebSocketSessionRegistry registry = new WebSocketSessionRegistry(enabled);
        WebSocketSession s = openSession("s1");

        // Never registered — unregister must not throw.
        registry.unregister(s, TOPIC_RUNS);
        registry.unregister(s, TOPIC_ITEMS);

        assertEquals(0, registry.sessionCount(TOPIC_RUNS));
        assertEquals(0, registry.sessionCount(TOPIC_ITEMS));
    }

    @Test
    void removeSessionClearsAllTopics() {
        WebSocketSessionRegistry registry = new WebSocketSessionRegistry(enabled);
        WebSocketSession s = openSession("s1");

        registry.register(s, TOPIC_RUNS);
        registry.register(s, TOPIC_ITEMS);
        assertEquals(1, registry.sessionCount(TOPIC_RUNS));
        assertEquals(1, registry.sessionCount(TOPIC_ITEMS));

        registry.removeSession(s);

        assertEquals(0, registry.sessionCount(TOPIC_RUNS));
        assertEquals(0, registry.sessionCount(TOPIC_ITEMS));
    }

    @Test
    void sessionCountReflectsRegistrations() {
        WebSocketSessionRegistry registry = new WebSocketSessionRegistry(enabled);
        registry.register(openSession("s1"), TOPIC_RUNS);
        registry.register(openSession("s2"), TOPIC_RUNS);
        registry.register(openSession("s3"), TOPIC_RUNS);

        assertEquals(3, registry.sessionCount(TOPIC_RUNS));
    }

    @Test
    void sessionsOfReturnsEmptySetForUnknownTopic() {
        WebSocketSessionRegistry registry = new WebSocketSessionRegistry(enabled);
        Set<WebSocketSession> view = registry.sessionsOf("nonexistent");

        assertEquals(0, view.size());
    }

    @Test
    void sessionsOfReturnsImmutableView() {
        WebSocketSessionRegistry registry = new WebSocketSessionRegistry(enabled);
        WebSocketSession s = openSession("s1");
        registry.register(s, TOPIC_RUNS);

        Set<WebSocketSession> view = registry.sessionsOf(TOPIC_RUNS);
        assertEquals(1, view.size());
        assertSame(s, view.iterator().next());

        assertThrows(UnsupportedOperationException.class, () -> view.add(openSession("rogue")));
    }

    // -- sendTargetedSnapshot -----------------------------------------------------------

    @Test
    void sendTargetedSnapshotWhenEnabledWritesSerializedPayload() throws IOException {
        WebSocketSessionRegistry registry = new WebSocketSessionRegistry(enabled);
        WebSocketSession s = openSession("s1");

        registry.sendTargetedSnapshot(s, new PayloadFixture("hello", 42), "test.snapshot");

        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(s).sendMessage(captor.capture());
        String json = captor.getValue().getPayload();
        // Order-insensitive assertions — the record serializer may vary field order.
        assertEquals(true, json.contains("\"name\":\"hello\""), "payload=" + json);
        assertEquals(true, json.contains("\"count\":42"), "payload=" + json);
    }

    @Test
    void sendTargetedSnapshotNoOpWhenDisabled() throws IOException {
        WebSocketSessionRegistry registry = new WebSocketSessionRegistry(disabled);
        WebSocketSession s = openSession("s1");

        registry.sendTargetedSnapshot(s, new PayloadFixture("x", 1), "test");

        verify(s, never()).sendMessage(any());
    }

    @Test
    void sendTargetedSnapshotNoOpWhenSessionClosed() throws IOException {
        WebSocketSessionRegistry registry = new WebSocketSessionRegistry(enabled);
        WebSocketSession s = closedSession("s1");

        registry.sendTargetedSnapshot(s, new PayloadFixture("x", 1), "test");

        verify(s, never()).sendMessage(any());
    }

    @Test
    void sendTargetedSnapshotNoOpWhenPayloadNull() throws IOException {
        WebSocketSessionRegistry registry = new WebSocketSessionRegistry(enabled);
        WebSocketSession s = openSession("s1");

        registry.sendTargetedSnapshot(s, null, "test");

        verify(s, never()).sendMessage(any());
    }

    @Test
    void sendTargetedSnapshotNoOpWhenSessionNull() {
        WebSocketSessionRegistry registry = new WebSocketSessionRegistry(enabled);
        // No session; just must not throw.
        registry.sendTargetedSnapshot(null, new PayloadFixture("x", 1), "test");
    }

    @Test
    void sendTargetedSnapshotIoErrorRemovesSessionFromAllTopics() throws IOException {
        WebSocketSessionRegistry registry = new WebSocketSessionRegistry(enabled);
        WebSocketSession s = openSession("s1");
        registry.register(s, TOPIC_RUNS);
        registry.register(s, TOPIC_ITEMS);
        doThrow(new IOException("socket reset")).when(s).sendMessage(any());

        registry.sendTargetedSnapshot(s, new PayloadFixture("x", 1), "test");

        assertEquals(0, registry.sessionCount(TOPIC_RUNS));
        assertEquals(0, registry.sessionCount(TOPIC_ITEMS));
    }

    /** Serializable payload for the targeted-snapshot tests. */
    public record PayloadFixture(String name, int count) {}
}
