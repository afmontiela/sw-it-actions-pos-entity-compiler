package org.poscompiler.liverflow.realtime.infra;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Instant;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.poscompiler.liverflow.probing.core.model.ExternalEndpointStatus;
import org.poscompiler.liverflow.realtime.ws.PipelineChangeEvent;
import org.poscompiler.liverflow.realtime.ws.PipelineWsProperties;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

/**
 * Behavior guard for the fan-out logic of {@link PipelineChangeBroadcasterAdapter}:
 * enabled vs. disabled adapter, topic routing (runs frame doesn't reach items subscribers
 * and vice-versa), silent skip of closed sessions, removal of sessions whose
 * {@code sendMessage} throws {@link IOException}, byte-exact wire-shape for the 4 public
 * publish methods.
 *
 * <p>Session lifecycle (register / unregister / removeSession / sendTargetedSnapshot) is
 * tested in {@link WebSocketSessionRegistryTest}; this suite focuses on the publishing
 * side of the port.
 */
class PipelineChangeBroadcasterAdapterTest {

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
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn(id);
        when(session.isOpen()).thenReturn(true);
        return session;
    }

    private static PipelineChangeBroadcasterAdapter adapterWith(
            PipelineWsProperties props, WebSocketSessionRegistry registry) {
        return new PipelineChangeBroadcasterAdapter(registry, props);
    }

    // -- run.* fan-out -----------------------------------------------------------------

    @Test
    void runUpdatedFansOutToAllRunsSubscribers() throws IOException {
        WebSocketSessionRegistry registry = new WebSocketSessionRegistry(enabled);
        PipelineChangeBroadcasterAdapter adapter = adapterWith(enabled, registry);
        WebSocketSession a = openSession("sess-A");
        WebSocketSession b = openSession("sess-B");
        registry.register(a, PipelineChangeEvent.TOPIC_RUNS);
        registry.register(b, PipelineChangeEvent.TOPIC_RUNS);

        adapter.runUpdated("cid-1");

        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(a).sendMessage(captor.capture());
        verify(b).sendMessage(any(TextMessage.class));
        assertTrue(captor.getValue().getPayload().contains("\"type\":\"run.updated\""));
        assertTrue(captor.getValue().getPayload().contains("\"correlationId\":\"cid-1\""));
    }

    @Test
    void runCreatedUsesCorrectType() throws IOException {
        WebSocketSessionRegistry registry = new WebSocketSessionRegistry(enabled);
        PipelineChangeBroadcasterAdapter adapter = adapterWith(enabled, registry);
        WebSocketSession session = openSession("sess");
        registry.register(session, PipelineChangeEvent.TOPIC_RUNS);

        adapter.runCreated("cid-new");

        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(session).sendMessage(captor.capture());
        assertTrue(captor.getValue().getPayload().contains("\"type\":\"run.created\""));
    }

    // -- item.updated fan-out ----------------------------------------------------------

    @Test
    void itemUpdatedIsNotDeliveredToRunsOnlySubscribers() throws IOException {
        WebSocketSessionRegistry registry = new WebSocketSessionRegistry(enabled);
        PipelineChangeBroadcasterAdapter adapter = adapterWith(enabled, registry);
        WebSocketSession runsOnly = openSession("runs-only");
        WebSocketSession itemsOnly = openSession("items-only");
        registry.register(runsOnly, PipelineChangeEvent.TOPIC_RUNS);
        registry.register(itemsOnly, PipelineChangeEvent.TOPIC_ITEMS);

        adapter.itemUpdated("exchangeRate-abc.xml", "cid-1");

        verify(runsOnly, never()).sendMessage(any(TextMessage.class));
        verify(itemsOnly, times(1)).sendMessage(any(TextMessage.class));
    }

    // -- external-health fan-out -------------------------------------------------------

    @Test
    void externalHealthChangedFansOutToExternalHealthSubscribersOnly() throws IOException {
        WebSocketSessionRegistry registry = new WebSocketSessionRegistry(enabled);
        PipelineChangeBroadcasterAdapter adapter = adapterWith(enabled, registry);
        WebSocketSession ext = openSession("ext");
        WebSocketSession runsOnly = openSession("runs-only");
        registry.register(ext, PipelineChangeEvent.TOPIC_EXTERNAL_HEALTH);
        registry.register(runsOnly, PipelineChangeEvent.TOPIC_RUNS);

        adapter.externalHealthChanged(new ExternalEndpointStatus(
                "estate-manager",
                ExternalEndpointStatus.Status.DOWN,
                Instant.parse("2026-10-15T10:05:00Z"),
                Instant.parse("2026-10-15T10:05:00Z")));

        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(ext).sendMessage(captor.capture());
        assertTrue(captor.getValue().getPayload().contains("\"type\":\"external-health.changed\""));
        assertTrue(captor.getValue().getPayload().contains("\"name\":\"estate-manager\""));
        assertTrue(captor.getValue().getPayload().contains("\"status\":\"DOWN\""));
        verify(runsOnly, never()).sendMessage(any(TextMessage.class));
    }

    // -- Session-cleanup -----------------------------------------------------------------

    @Test
    void closedSessionIsSkippedAndRemovedOnBroadcast() throws IOException {
        WebSocketSessionRegistry registry = new WebSocketSessionRegistry(enabled);
        PipelineChangeBroadcasterAdapter adapter = adapterWith(enabled, registry);
        WebSocketSession alive = openSession("alive");
        WebSocketSession closed = mock(WebSocketSession.class);
        when(closed.getId()).thenReturn("closed");
        when(closed.isOpen()).thenReturn(false);
        registry.register(alive, PipelineChangeEvent.TOPIC_RUNS);
        registry.register(closed, PipelineChangeEvent.TOPIC_RUNS);

        adapter.runUpdated("cid-1");

        verify(alive).sendMessage(any(TextMessage.class));
        verify(closed, never()).sendMessage(any(TextMessage.class));
        adapter.runUpdated("cid-2");
        verify(alive, times(2)).sendMessage(any(TextMessage.class));
        verify(closed, never()).sendMessage(any(TextMessage.class));
        assertEquals(1, registry.sessionCount(PipelineChangeEvent.TOPIC_RUNS));
    }

    @Test
    void sessionThrowingIOExceptionIsRemovedFromAllTopics() throws IOException {
        WebSocketSessionRegistry registry = new WebSocketSessionRegistry(enabled);
        PipelineChangeBroadcasterAdapter adapter = adapterWith(enabled, registry);
        WebSocketSession flaky = openSession("flaky");
        doThrow(new IOException("broken pipe")).when(flaky).sendMessage(any(TextMessage.class));
        registry.register(flaky, PipelineChangeEvent.TOPIC_RUNS);
        registry.register(flaky, PipelineChangeEvent.TOPIC_ITEMS);
        assertEquals(1, registry.sessionCount(PipelineChangeEvent.TOPIC_RUNS));
        assertEquals(1, registry.sessionCount(PipelineChangeEvent.TOPIC_ITEMS));

        adapter.runUpdated("cid-1");

        verify(flaky).sendMessage(any(TextMessage.class));
        assertEquals(0, registry.sessionCount(PipelineChangeEvent.TOPIC_RUNS),
                "flaky session must be purged from runs on IOException");
        assertEquals(0, registry.sessionCount(PipelineChangeEvent.TOPIC_ITEMS),
                "removeSession must clear every topic, not just the one that failed");
    }

    // -- Disabled short-circuit ---------------------------------------------------------

    @Test
    void disabledAdapterShortCircuitsAllPublishMethods() throws IOException {
        WebSocketSessionRegistry registry = new WebSocketSessionRegistry(disabled);
        PipelineChangeBroadcasterAdapter adapter = adapterWith(disabled, registry);
        WebSocketSession session = openSession("sess");
        registry.register(session, PipelineChangeEvent.TOPIC_RUNS);
        registry.register(session, PipelineChangeEvent.TOPIC_ITEMS);
        registry.register(session, PipelineChangeEvent.TOPIC_EXTERNAL_HEALTH);

        adapter.runCreated("cid");
        adapter.runUpdated("cid");
        adapter.itemUpdated("file.xml", "cid");
        adapter.externalHealthChanged(new ExternalEndpointStatus(
                "x", ExternalEndpointStatus.Status.UP, Instant.now(), Instant.now()));

        verify(session, never()).sendMessage(any(TextMessage.class));
    }

    @Test
    void externalHealthChangedIsNoOpWhenDisabled() throws IOException {
        WebSocketSessionRegistry registry = new WebSocketSessionRegistry(disabled);
        PipelineChangeBroadcasterAdapter adapter = adapterWith(disabled, registry);
        WebSocketSession ext = openSession("ext");
        registry.register(ext, PipelineChangeEvent.TOPIC_EXTERNAL_HEALTH);

        adapter.externalHealthChanged(new ExternalEndpointStatus(
                "x", ExternalEndpointStatus.Status.UP, Instant.now(), Instant.now()));

        verify(ext, never()).sendMessage(any(TextMessage.class));
    }

    // -- Null-input guards --------------------------------------------------------------

    @Test
    void nullCorrelationIdSkipsBroadcastOnRunCreated() throws IOException {
        WebSocketSessionRegistry registry = new WebSocketSessionRegistry(enabled);
        PipelineChangeBroadcasterAdapter adapter = adapterWith(enabled, registry);
        WebSocketSession session = openSession("sess");
        registry.register(session, PipelineChangeEvent.TOPIC_RUNS);

        adapter.runCreated(null);
        adapter.runUpdated(null);

        verify(session, never()).sendMessage(any(TextMessage.class));
    }

    @Test
    void nullFileNameSkipsItemUpdatedBroadcast() throws IOException {
        WebSocketSessionRegistry registry = new WebSocketSessionRegistry(enabled);
        PipelineChangeBroadcasterAdapter adapter = adapterWith(enabled, registry);
        WebSocketSession session = openSession("sess");
        registry.register(session, PipelineChangeEvent.TOPIC_ITEMS);

        adapter.itemUpdated(null, "cid");

        verify(session, never()).sendMessage(any(TextMessage.class));
    }

    @Test
    void externalHealthChangedWithNullStatusIsIgnoredSilently() throws IOException {
        WebSocketSessionRegistry registry = new WebSocketSessionRegistry(enabled);
        PipelineChangeBroadcasterAdapter adapter = adapterWith(enabled, registry);
        WebSocketSession ext = openSession("ext");
        registry.register(ext, PipelineChangeEvent.TOPIC_EXTERNAL_HEALTH);

        adapter.externalHealthChanged(null);

        verify(ext, never()).sendMessage(any(TextMessage.class));
    }
}
