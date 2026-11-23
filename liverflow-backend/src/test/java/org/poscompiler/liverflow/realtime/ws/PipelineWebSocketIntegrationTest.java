package org.poscompiler.liverflow.realtime.ws;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.net.http.WebSocket.Listener;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.poscompiler.liverflow.query.rest.PipelineRestTestSupport;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * End-to-end verification of the {@code /ws/pipeline} endpoint using the JDK 21 built-in
 * {@link java.net.http.HttpClient#newWebSocketBuilder()} — no SockJS, no STOMP, no Spring
 * client-side helpers (the corporate Artifactory issues documented in AGENTS.md apply to
 * {@code TestRestTemplate} but the WebSocket client ships inside the JDK itself and
 * works regardless).
 *
 * <p>Scope: exercises the three contract guarantees that only emerge end-to-end — the
 * handshake succeeds and lands at the handler, the subscribe/unsubscribe JSON protocol
 * routes frames to the right topic, and a server-side broadcast reaches ALL subscribed
 * sessions (and NOT sessions subscribed to a sibling topic). Negative cases (bad frame
 * shape, closed sessions) are already covered by the pure-unit {@code *HandlerTest} and
 * {@code *BroadcasterTest} suites and are not duplicated here.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "GCP_PROJECT_ID=test-project",
        "GCS_UPLOAD_SUBSCRIPTION_ID=test-sub",
        "ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID=test-orch-exrates",
        "ORCHESTRATOR_PRICES_SUBSCRIPTION_ID=test-orch-prices",
        "ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID=test-orch-prices-dlq",
        "ORCHESTRATOR_PRICES_TOPIC_ID=test-orch-prices-topic",
                "ORCHESTRATOR_CONTROL_SUBSCRIPTION_ID=test-orch-control",
                "WORKER_PARSER_TELEMETRY_SUBSCRIPTION_ID=test-worker-parser-telemetry",
                "WORKER_PERSISTENCE_SUBSCRIPTION_ID=test-worker-persistence",
        "WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID=test-wmr",
        "WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID=test-wmresp",
        "MONGODB_URI=mongodb://localhost:27017/test",
        "monitor.persistence.initialize-indexes=false",
        "MONITOR_WS_ENABLED=true",
        "spring.autoconfigure.exclude="
                + "com.google.cloud.spring.autoconfigure.pubsub.GcpPubSubAutoConfiguration,"
                + "com.google.cloud.spring.autoconfigure.core.GcpContextAutoConfiguration,"
                + "org.springframework.boot.mongodb.autoconfigure.MongoAutoConfiguration,"
                + "org.springframework.boot.data.mongodb.autoconfigure.DataMongoAutoConfiguration,"
                + "org.springframework.boot.data.mongodb.autoconfigure.DataMongoRepositoriesAutoConfiguration"
})
@Import(PipelineRestTestSupport.StubbedCollaboratorsConfig.class)
class PipelineWebSocketIntegrationTest {

    private static final Duration AWAIT = Duration.ofSeconds(5);
    private static final HttpClient CLIENT = HttpClient.newHttpClient();

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private org.poscompiler.liverflow.realtime.infra.PipelineChangeBroadcasterAdapter broadcaster;

    @Test
    void handshakeSucceedsAndSubscribeRoutesBroadcastToRunsTopic() throws Exception {
        CollectingListener client = new CollectingListener();
        WebSocket ws = openAndSubscribe(client, "runs");
        try {
            // Broadcast a runUpdated — the subscribed client must receive it.
            broadcaster.runUpdated("cid-1");

            String frame = client.awaitFrame(AWAIT);
            // Wire shape (see PipelineChangeEvent): {"type":"run.updated","correlationId":"...","updatedAt":"..."}
            // No "topic" field on the wire — topic routing happens server-side; the type prefix
            // (run.* / item.*) is what the client dispatches on.
            assertTrue(frame.contains("\"type\":\"run.updated\""), "frame missing type: " + frame);
            assertTrue(frame.contains("\"correlationId\":\"cid-1\""), "frame missing cid: " + frame);
        } finally {
            closeQuietly(ws);
        }
    }

    @Test
    void broadcastReachesOnlySubscribersOfTheMatchingTopic() throws Exception {
        CollectingListener runsClient = new CollectingListener();
        CollectingListener itemsClient = new CollectingListener();
        WebSocket runsWs = openAndSubscribe(runsClient, "runs");
        WebSocket itemsWs = openAndSubscribe(itemsClient, "items");
        try {
            broadcaster.itemUpdated("exchangeRate-abc.xml", "cid-9");

            String itemsFrame = itemsClient.awaitFrame(AWAIT);
            assertTrue(itemsFrame.contains("\"type\":\"item.updated\""), "items frame missing type: " + itemsFrame);
            assertTrue(itemsFrame.contains("\"fileName\":\"exchangeRate-abc.xml\""),
                    "items frame missing fileName: " + itemsFrame);

            // runsClient must NOT receive the item event — topics are strict.
            assertFalse(runsClient.hasAnyFrameWithin(Duration.ofMillis(500)),
                    "runs subscriber should not have received an items event");
        } finally {
            closeQuietly(runsWs);
            closeQuietly(itemsWs);
        }
    }

    @Test
    void unsubscribeStopsFurtherDelivery() throws Exception {
        CollectingListener client = new CollectingListener();
        WebSocket ws = openAndSubscribe(client, "runs");
        try {
            // Prove delivery is wired before we unsubscribe.
            broadcaster.runUpdated("cid-pre");
            client.awaitFrame(AWAIT);
            client.reset();

            // Unsubscribe and give the server a brief moment to apply it.
            ws.sendText("{\"type\":\"unsubscribe\",\"topic\":\"runs\"}", true).get(5, TimeUnit.SECONDS);
            Thread.sleep(200);

            broadcaster.runUpdated("cid-post");
            assertFalse(client.hasAnyFrameWithin(Duration.ofMillis(500)),
                    "client should not receive events after unsubscribe");
        } finally {
            closeQuietly(ws);
        }
    }

    @Test
    void multipleSubscribersAllReceiveTheBroadcast() throws Exception {
        CollectingListener a = new CollectingListener();
        CollectingListener b = new CollectingListener();
        CollectingListener c = new CollectingListener();
        WebSocket wa = openAndSubscribe(a, "runs");
        WebSocket wb = openAndSubscribe(b, "runs");
        WebSocket wc = openAndSubscribe(c, "runs");
        try {
            broadcaster.runCreated("cid-fanout");
            assertTrue(a.awaitFrame(AWAIT).contains("cid-fanout"));
            assertTrue(b.awaitFrame(AWAIT).contains("cid-fanout"));
            assertTrue(c.awaitFrame(AWAIT).contains("cid-fanout"));
        } finally {
            closeQuietly(wa);
            closeQuietly(wb);
            closeQuietly(wc);
        }
    }

    // --- external-health topic ---------------------------------------------------

    @Autowired
    private org.poscompiler.liverflow.probing.application.ExternalHealthRegistry registry;

    @Test
    void subscribeToExternalHealthReceivesSnapshotImmediately() throws Exception {
        // The YAML registers `estate-manager` with blank URL by default; the prober
        // registers it as UNKNOWN. If some other test polluted the registry, be defensive.
        registry.register("estate-manager");

        CollectingListener client = new CollectingListener();
        WebSocket ws = openAndSubscribe(client, "external-health");
        try {
            String frame = client.awaitFrame(AWAIT);
            assertTrue(frame.contains("\"type\":\"external-health.snapshot\""),
                    "snapshot frame expected: " + frame);
            assertTrue(frame.contains("\"endpoints\":["), "endpoints array expected: " + frame);
            assertTrue(frame.contains("\"name\":\"estate-manager\""),
                    "estate-manager entry expected: " + frame);
        } finally {
            closeQuietly(ws);
        }
    }

    @Test
    void externalHealthChangedBroadcastReachesSubscribers() throws Exception {
        registry.register("estate-manager");

        CollectingListener client = new CollectingListener();
        WebSocket ws = openAndSubscribe(client, "external-health");
        try {
            // Drain the snapshot that fires on subscribe.
            client.awaitFrame(AWAIT);
            client.reset();

            // Fake a transition and emit via the broadcaster directly (bypass the real
            // prober so the test doesn't depend on an actual HTTP server).
            broadcaster.externalHealthChanged(new org.poscompiler.liverflow.probing.core.model.ExternalEndpointStatus(
                    "estate-manager",
                    org.poscompiler.liverflow.probing.core.model.ExternalEndpointStatus.Status.DOWN,
                    java.time.Instant.parse("2026-10-15T10:05:00Z"),
                    java.time.Instant.parse("2026-10-15T10:05:00Z")
            ));

            String frame = client.awaitFrame(AWAIT);
            assertTrue(frame.contains("\"type\":\"external-health.changed\""),
                    "changed frame expected: " + frame);
            assertTrue(frame.contains("\"status\":\"DOWN\""), "DOWN status expected: " + frame);
        } finally {
            closeQuietly(ws);
        }
    }

    // ---- helpers ----

    private WebSocket openAndSubscribe(CollectingListener listener, String topic) throws Exception {
        URI uri = URI.create("ws://localhost:" + port + "/ws/pipeline");
        WebSocket ws = CLIENT.newWebSocketBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .buildAsync(uri, listener)
                .get(5, TimeUnit.SECONDS);
        ws.sendText("{\"type\":\"subscribe\",\"topic\":\"" + topic + "\"}", true)
                .get(5, TimeUnit.SECONDS);
        // Give the handler a tick to register the session on the broadcaster side.
        Thread.sleep(100);
        return ws;
    }

    private static void closeQuietly(WebSocket ws) {
        try {
            ws.sendClose(WebSocket.NORMAL_CLOSURE, "bye").get(2, TimeUnit.SECONDS);
        } catch (Exception ignored) {
            // best effort
        }
    }

    /**
     * Captures text frames into a thread-safe queue + exposes a bounded await. The JDK
     * {@code WebSocket.Listener} delivers text in chunks via {@code onText(..., last)};
     * for small JSON frames the server sends them in a single chunk, but we concatenate
     * defensively in case Tomcat ever splits a frame.
     */
    private static final class CollectingListener implements Listener {
        private final ConcurrentLinkedQueue<String> frames = new ConcurrentLinkedQueue<>();
        private final AtomicReference<StringBuilder> partial = new AtomicReference<>(new StringBuilder());
        private volatile CountDownLatch latch = new CountDownLatch(1);

        @Override
        public void onOpen(WebSocket webSocket) {
            webSocket.request(Long.MAX_VALUE);
            Listener.super.onOpen(webSocket);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            StringBuilder buf = partial.get();
            buf.append(data);
            if (last) {
                frames.add(buf.toString());
                partial.set(new StringBuilder());
                CountDownLatch current = latch;
                latch = new CountDownLatch(1);
                current.countDown();
            }
            webSocket.request(1);
            return CompletableFuture.completedFuture(null);
        }

        String awaitFrame(Duration timeout) throws InterruptedException {
            Instant deadline = Instant.now().plus(timeout);
            while (frames.isEmpty()) {
                long remaining = Duration.between(Instant.now(), deadline).toMillis();
                if (remaining <= 0 || !latch.await(remaining, TimeUnit.MILLISECONDS)) {
                    if (frames.isEmpty()) {
                        fail("No frame received within " + timeout);
                    }
                }
            }
            return frames.poll();
        }

        boolean hasAnyFrameWithin(Duration window) throws InterruptedException {
            Instant deadline = Instant.now().plus(window);
            while (frames.isEmpty()) {
                long remaining = Duration.between(Instant.now(), deadline).toMillis();
                if (remaining <= 0) {
                    return false;
                }
                if (!latch.await(remaining, TimeUnit.MILLISECONDS)) {
                    return !frames.isEmpty();
                }
            }
            return true;
        }

        void reset() {
            frames.clear();
            latch = new CountDownLatch(1);
        }

        List<String> snapshot() {
            return List.copyOf(frames);
        }
    }
}
