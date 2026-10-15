package org.poscompiler.monitor.ws;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

/**
 * Behavior guard for the fan-out logic of {@link PipelineChangeBroadcaster}: enabled vs.
 * disabled broadcaster, topic routing (runs frame doesn't reach items subscribers and
 * vice-versa), silent skip of closed sessions, removal of sessions whose
 * {@code sendMessage} throws {@link IOException}.
 */
class PipelineChangeBroadcasterTest {

    private PipelineWsProperties enabled;
    private PipelineWsProperties disabled;

    @BeforeEach
    void setUp() {
        enabled = new PipelineWsProperties();
        enabled.setEnabled(true);
        disabled = new PipelineWsProperties();
        disabled.setEnabled(false);
    }

    @Test
    void runUpdatedFansOutToAllRunsSubscribers() throws IOException {
        PipelineChangeBroadcaster broadcaster = new PipelineChangeBroadcaster(enabled);
        WebSocketSession a = openSession("sess-A");
        WebSocketSession b = openSession("sess-B");
        broadcaster.register(a, PipelineChangeEvent.TOPIC_RUNS);
        broadcaster.register(b, PipelineChangeEvent.TOPIC_RUNS);

        broadcaster.runUpdated("cid-1");

        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(a).sendMessage(captor.capture());
        verify(b).sendMessage(any(TextMessage.class));
        assertTrue(captor.getValue().getPayload().contains("\"type\":\"run.updated\""));
        assertTrue(captor.getValue().getPayload().contains("\"correlationId\":\"cid-1\""));
    }

    @Test
    void itemUpdatedIsNotDeliveredToRunsOnlySubscribers() throws IOException {
        PipelineChangeBroadcaster broadcaster = new PipelineChangeBroadcaster(enabled);
        WebSocketSession runsOnly = openSession("runs-only");
        WebSocketSession itemsOnly = openSession("items-only");
        broadcaster.register(runsOnly, PipelineChangeEvent.TOPIC_RUNS);
        broadcaster.register(itemsOnly, PipelineChangeEvent.TOPIC_ITEMS);

        broadcaster.itemUpdated("exchangeRate-abc.xml", "cid-1");

        verify(runsOnly, never()).sendMessage(any(TextMessage.class));
        verify(itemsOnly, times(1)).sendMessage(any(TextMessage.class));
    }

    @Test
    void runCreatedUsesCorrectType() throws IOException {
        PipelineChangeBroadcaster broadcaster = new PipelineChangeBroadcaster(enabled);
        WebSocketSession session = openSession("sess");
        broadcaster.register(session, PipelineChangeEvent.TOPIC_RUNS);

        broadcaster.runCreated("cid-new");

        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(session).sendMessage(captor.capture());
        assertTrue(captor.getValue().getPayload().contains("\"type\":\"run.created\""));
    }

    @Test
    void closedSessionIsSkippedAndRemoved() throws IOException {
        PipelineChangeBroadcaster broadcaster = new PipelineChangeBroadcaster(enabled);
        WebSocketSession alive = openSession("alive");
        WebSocketSession closed = mock(WebSocketSession.class);
        when(closed.getId()).thenReturn("closed");
        when(closed.isOpen()).thenReturn(false);
        broadcaster.register(alive, PipelineChangeEvent.TOPIC_RUNS);
        broadcaster.register(closed, PipelineChangeEvent.TOPIC_RUNS);

        broadcaster.runUpdated("cid-1");

        verify(alive).sendMessage(any(TextMessage.class));
        verify(closed, never()).sendMessage(any(TextMessage.class));
        // Removed from registry — a 2nd broadcast touches only `alive`.
        broadcaster.runUpdated("cid-2");
        verify(alive, times(2)).sendMessage(any(TextMessage.class));
        verify(closed, never()).sendMessage(any(TextMessage.class));
        assertEquals(1, broadcaster.sessionCount(PipelineChangeEvent.TOPIC_RUNS));
    }

    @Test
    void sessionThrowingIOExceptionIsRemoved() throws IOException {
        PipelineChangeBroadcaster broadcaster = new PipelineChangeBroadcaster(enabled);
        WebSocketSession flaky = openSession("flaky");
        doThrow(new IOException("broken pipe")).when(flaky).sendMessage(any(TextMessage.class));
        broadcaster.register(flaky, PipelineChangeEvent.TOPIC_RUNS);
        assertEquals(1, broadcaster.sessionCount(PipelineChangeEvent.TOPIC_RUNS));

        broadcaster.runUpdated("cid-1");

        verify(flaky).sendMessage(any(TextMessage.class));
        assertEquals(0, broadcaster.sessionCount(PipelineChangeEvent.TOPIC_RUNS),
                "flaky session must be purged on IOException");
    }

    @Test
    void disabledBroadcasterSkipsAllBroadcasts() throws IOException {
        PipelineChangeBroadcaster broadcaster = new PipelineChangeBroadcaster(disabled);
        WebSocketSession session = openSession("sess");
        broadcaster.register(session, PipelineChangeEvent.TOPIC_RUNS);
        broadcaster.register(session, PipelineChangeEvent.TOPIC_ITEMS);
        // Even with 10 sessions registered, broadcast methods are no-ops when disabled.
        for (int i = 0; i < 10; i++) {
            broadcaster.register(openSession("extra-" + i), PipelineChangeEvent.TOPIC_RUNS);
        }

        broadcaster.runCreated("cid");
        broadcaster.runUpdated("cid");
        broadcaster.itemUpdated("file.xml", "cid");

        verify(session, never()).sendMessage(any(TextMessage.class));
        // Session registry is still live (so a hypothetical re-enable without restart
        // would be well-defined), but no I/O happened.
        assertEquals(11, broadcaster.sessionCount(PipelineChangeEvent.TOPIC_RUNS));
    }

    @Test
    void nullCorrelationIdIsIgnoredSilently() throws IOException {
        PipelineChangeBroadcaster broadcaster = new PipelineChangeBroadcaster(enabled);
        WebSocketSession session = openSession("sess");
        broadcaster.register(session, PipelineChangeEvent.TOPIC_RUNS);

        broadcaster.runUpdated(null);
        broadcaster.runCreated(null);

        verify(session, never()).sendMessage(any(TextMessage.class));
    }

    @Test
    void removeSessionClearsEveryTopic() {
        PipelineChangeBroadcaster broadcaster = new PipelineChangeBroadcaster(enabled);
        WebSocketSession session = openSession("sess");
        broadcaster.register(session, PipelineChangeEvent.TOPIC_RUNS);
        broadcaster.register(session, PipelineChangeEvent.TOPIC_ITEMS);
        assertEquals(1, broadcaster.sessionCount(PipelineChangeEvent.TOPIC_RUNS));
        assertEquals(1, broadcaster.sessionCount(PipelineChangeEvent.TOPIC_ITEMS));

        broadcaster.removeSession(session);

        assertEquals(0, broadcaster.sessionCount(PipelineChangeEvent.TOPIC_RUNS));
        assertEquals(0, broadcaster.sessionCount(PipelineChangeEvent.TOPIC_ITEMS));
    }

    @Test
    void unregisterIsIdempotent() {
        PipelineChangeBroadcaster broadcaster = new PipelineChangeBroadcaster(enabled);
        WebSocketSession session = openSession("sess");
        broadcaster.register(session, PipelineChangeEvent.TOPIC_RUNS);

        broadcaster.unregister(session, PipelineChangeEvent.TOPIC_RUNS);
        // Second call is a no-op (set is now empty) — must not throw.
        broadcaster.unregister(session, PipelineChangeEvent.TOPIC_RUNS);
        // Unregister from a topic the session was never on: also no-op.
        broadcaster.unregister(session, PipelineChangeEvent.TOPIC_ITEMS);

        assertEquals(0, broadcaster.sessionCount(PipelineChangeEvent.TOPIC_RUNS));
        assertNotNull(broadcaster); // sanity
    }

    @Test
    void disabledBroadcasterStillTracksSessionCountForOperatorVisibility() {
        // sessionCount is a diagnostic helper used by future health/metrics; it must
        // return the live count even when enabled=false.
        PipelineChangeBroadcaster broadcaster = new PipelineChangeBroadcaster(disabled);
        WebSocketSession session = openSession("sess");
        broadcaster.register(session, PipelineChangeEvent.TOPIC_RUNS);
        assertEquals(1, broadcaster.sessionCount(PipelineChangeEvent.TOPIC_RUNS));
        assertFalse(broadcaster.sessionCount(PipelineChangeEvent.TOPIC_ITEMS) > 0);
    }

    // --- external-health topic ------------------------------------------------------

    @Test
    void externalHealthChangedFansOutToExternalHealthSubscribersOnly() throws IOException {
        PipelineChangeBroadcaster broadcaster = new PipelineChangeBroadcaster(enabled);
        WebSocketSession ext = openSession("ext");
        WebSocketSession runsOnly = openSession("runs-only");
        broadcaster.register(ext, PipelineChangeEvent.TOPIC_EXTERNAL_HEALTH);
        broadcaster.register(runsOnly, PipelineChangeEvent.TOPIC_RUNS);

        broadcaster.externalHealthChanged(new org.poscompiler.monitor.health.ExternalEndpointStatus(
                "estate-manager",
                org.poscompiler.monitor.health.ExternalEndpointStatus.Status.DOWN,
                java.time.Instant.parse("2026-10-15T10:05:00Z"),
                java.time.Instant.parse("2026-10-15T10:05:00Z")
        ));

        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(ext).sendMessage(captor.capture());
        assertTrue(captor.getValue().getPayload().contains("\"type\":\"external-health.changed\""));
        assertTrue(captor.getValue().getPayload().contains("\"name\":\"estate-manager\""));
        assertTrue(captor.getValue().getPayload().contains("\"status\":\"DOWN\""));
        verify(runsOnly, never()).sendMessage(any(TextMessage.class));
    }

    @Test
    void externalHealthChangedIsNoOpWhenDisabled() throws IOException {
        PipelineChangeBroadcaster broadcaster = new PipelineChangeBroadcaster(disabled);
        WebSocketSession ext = openSession("ext");
        broadcaster.register(ext, PipelineChangeEvent.TOPIC_EXTERNAL_HEALTH);

        broadcaster.externalHealthChanged(new org.poscompiler.monitor.health.ExternalEndpointStatus(
                "x",
                org.poscompiler.monitor.health.ExternalEndpointStatus.Status.UP,
                java.time.Instant.now(),
                java.time.Instant.now()
        ));

        verify(ext, never()).sendMessage(any(TextMessage.class));
    }

    @Test
    void externalHealthChangedWithNullStatusIsIgnoredSilently() throws IOException {
        PipelineChangeBroadcaster broadcaster = new PipelineChangeBroadcaster(enabled);
        WebSocketSession ext = openSession("ext");
        broadcaster.register(ext, PipelineChangeEvent.TOPIC_EXTERNAL_HEALTH);

        broadcaster.externalHealthChanged(null);

        verify(ext, never()).sendMessage(any(TextMessage.class));
    }

    @Test
    void sendExternalHealthSnapshotTargetsOnlyTheRequestedSession() throws IOException {
        PipelineChangeBroadcaster broadcaster = new PipelineChangeBroadcaster(enabled);
        WebSocketSession target = openSession("target");
        WebSocketSession other = openSession("other");
        broadcaster.register(target, PipelineChangeEvent.TOPIC_EXTERNAL_HEALTH);
        broadcaster.register(other, PipelineChangeEvent.TOPIC_EXTERNAL_HEALTH);

        broadcaster.sendExternalHealthSnapshot(target, java.util.List.of(
                new org.poscompiler.monitor.health.ExternalEndpointStatus(
                        "estate-manager",
                        org.poscompiler.monitor.health.ExternalEndpointStatus.Status.UP,
                        java.time.Instant.parse("2026-10-15T10:00:00Z"),
                        java.time.Instant.parse("2026-10-15T09:30:00Z")
                )
        ));

        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(target).sendMessage(captor.capture());
        assertTrue(captor.getValue().getPayload().contains("\"type\":\"external-health.snapshot\""));
        assertTrue(captor.getValue().getPayload().contains("\"endpoints\":[{"));
        verify(other, never()).sendMessage(any(TextMessage.class));
    }

    @Test
    void sendExternalHealthSnapshotWithEmptyListEmitsEmptyArray() throws IOException {
        PipelineChangeBroadcaster broadcaster = new PipelineChangeBroadcaster(enabled);
        WebSocketSession session = openSession("sess");

        broadcaster.sendExternalHealthSnapshot(session, java.util.List.of());

        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(session).sendMessage(captor.capture());
        assertEquals("{\"type\":\"external-health.snapshot\",\"endpoints\":[]}", captor.getValue().getPayload());
    }

    @Test
    void sendExternalHealthSnapshotIsNoOpWhenDisabled() throws IOException {
        PipelineChangeBroadcaster broadcaster = new PipelineChangeBroadcaster(disabled);
        WebSocketSession session = openSession("sess");

        broadcaster.sendExternalHealthSnapshot(session, java.util.List.of());

        verify(session, never()).sendMessage(any(TextMessage.class));
    }

    @Test
    void sendExternalHealthSnapshotIsNoOpWhenSessionClosed() throws IOException {
        PipelineChangeBroadcaster broadcaster = new PipelineChangeBroadcaster(enabled);
        WebSocketSession closed = mock(WebSocketSession.class);
        when(closed.getId()).thenReturn("closed");
        when(closed.isOpen()).thenReturn(false);

        broadcaster.sendExternalHealthSnapshot(closed, java.util.List.of());

        verify(closed, never()).sendMessage(any(TextMessage.class));
    }

    private static WebSocketSession openSession(String id) {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn(id);
        when(session.isOpen()).thenReturn(true);
        return session;
    }
}
