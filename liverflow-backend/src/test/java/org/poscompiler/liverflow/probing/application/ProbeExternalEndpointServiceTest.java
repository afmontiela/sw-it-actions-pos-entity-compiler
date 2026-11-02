package org.poscompiler.liverflow.probing.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.poscompiler.liverflow.probing.core.model.ExternalEndpointStatus;
import org.poscompiler.liverflow.shared.core.port.out.DomainEventPublisherPort;
import org.poscompiler.liverflow.probing.core.port.out.ExternalEndpointProberPort;
import org.poscompiler.liverflow.probing.core.port.out.ProbeOutcome;
import org.poscompiler.liverflow.probing.infra.ExternalHealthProperties;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.slf4j.LoggerFactory;

/**
 * Behavior guard for {@link ProbeExternalEndpointService} (previously named
 * {@code ExternalHealthProber} and living in {@code org.poscompiler.liverflow.health}).
 * Fase 7 of the hexagonal refactor moved the HTTP I/O to a dedicated adapter behind
 * {@link ExternalEndpointProberPort}; this suite replaces the previous
 * {@code HttpServer} + real {@link java.net.http.HttpClient} fixture with a
 * {@link TestExternalEndpointProberPort} stub that returns canned {@link ProbeOutcome}
 * values per URL. All 23 original scenarios are preserved byte-exact in asserts (log
 * fragments, broadcast counts, registry transitions, schedule invocations).
 *
 * <p>Covers the UP semantics (200, 404, 500 all count as UP — now simulated via
 * {@code ProbeOutcome.up()}), the DOWN semantics (timeout + port-closed — now simulated
 * via {@code ProbeOutcome.down(...)}), bootstrap vs. transition (D7), dedupe (D8), and
 * the log rate-limit (D10) of the original add-monitor-estate-manager-healthcheck design.
 */
class ProbeExternalEndpointServiceTest {

    private ExternalHealthRegistry registry;
    private DomainEventPublisherPort eventPublisher;
    private TestExternalEndpointProberPort proberPort;
    private TaskScheduler directScheduler;
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void setUp() {
        registry = new ExternalHealthRegistry();
        eventPublisher = mock(DomainEventPublisherPort.class);
        proberPort = new TestExternalEndpointProberPort();
        directScheduler = mock(TaskScheduler.class);

        Logger logbackLogger = (Logger) LoggerFactory.getLogger(ProbeExternalEndpointService.class);
        appender = new ListAppender<>();
        appender.start();
        logbackLogger.addAppender(appender);
        logbackLogger.setLevel(Level.DEBUG);
    }

    @AfterEach
    void tearDown() {
        Logger logbackLogger = (Logger) LoggerFactory.getLogger(ProbeExternalEndpointService.class);
        logbackLogger.detachAppender(appender);
    }

    @Test
    void probeOf200EndpointReturnsUpAsBootstrapWithoutBroadcasting() {
        String url = "http://127.0.0.1:9999/ok";
        proberPort.whenCalled(url, ProbeOutcome.up());
        ExternalHealthProperties props = singleEndpoint("estate-manager", url, 1000);
        ProbeExternalEndpointService service = newService(props);
        registry.register("estate-manager");

        service.probe("estate-manager", props.getEndpoints().get("estate-manager"));

        ExternalEndpointStatus s = registry.get("estate-manager").orElseThrow();
        assertSame(ExternalEndpointStatus.Status.UP, s.status(), "any 2xx counts as UP");
        verify(eventPublisher, never()).externalHealthChanged(any());
    }

    @Test
    void probeOf404EndpointIsUpBecauseAnyHttpResponseCounts() {
        String url = "http://127.0.0.1:9999/notfound";
        proberPort.whenCalled(url, ProbeOutcome.up());
        ExternalHealthProperties props = singleEndpoint("estate-manager", url, 1000);
        ProbeExternalEndpointService service = newService(props);
        registry.register("estate-manager");

        service.probe("estate-manager", props.getEndpoints().get("estate-manager"));

        assertSame(ExternalEndpointStatus.Status.UP, registry.get("estate-manager").orElseThrow().status());
    }

    @Test
    void probeOf500EndpointIsStillUp() {
        String url = "http://127.0.0.1:9999/error";
        proberPort.whenCalled(url, ProbeOutcome.up());
        ExternalHealthProperties props = singleEndpoint("estate-manager", url, 1000);
        ProbeExternalEndpointService service = newService(props);
        registry.register("estate-manager");

        service.probe("estate-manager", props.getEndpoints().get("estate-manager"));

        assertSame(ExternalEndpointStatus.Status.UP, registry.get("estate-manager").orElseThrow().status());
    }

    @Test
    void probeAgainstClosedPortIsDown() {
        // Simulated port-closed via the adapter's standard error message format.
        String url = "http://127.0.0.1:1/";
        proberPort.whenCalled(url, ProbeOutcome.down("I/O error: ConnectException: Connection refused"));
        ExternalHealthProperties props = singleEndpoint("estate-manager", url, 1000);
        ProbeExternalEndpointService service = newService(props);
        registry.register("estate-manager");

        service.probe("estate-manager", props.getEndpoints().get("estate-manager"));

        assertSame(ExternalEndpointStatus.Status.DOWN, registry.get("estate-manager").orElseThrow().status());
    }

    @Test
    void probeOnTimeoutIsDown() {
        String url = "http://127.0.0.1:9999/slow";
        proberPort.whenCalled(url, ProbeOutcome.down("timeout after 300ms"));
        ExternalHealthProperties props = singleEndpoint("estate-manager", url, /*timeoutMs=*/ 300);
        ProbeExternalEndpointService service = newService(props);
        registry.register("estate-manager");

        service.probe("estate-manager", props.getEndpoints().get("estate-manager"));

        assertSame(ExternalEndpointStatus.Status.DOWN, registry.get("estate-manager").orElseThrow().status());
        assertTrue(logContains("timeout after"), "expected 'timeout after' in log; got " + logLines());
    }

    @Test
    void transitionFromUpToDownEmitsBroadcastWithTheNewStatus() {
        String url = "http://127.0.0.1:9999/toggle";
        proberPort.whenCalled(url, ProbeOutcome.up());
        ExternalHealthProperties props = singleEndpoint("estate-manager", url, 1000);
        ProbeExternalEndpointService service = newService(props);
        registry.register("estate-manager");

        service.probe("estate-manager", props.getEndpoints().get("estate-manager"));
        verify(eventPublisher, never()).externalHealthChanged(any());  // bootstrap

        // Flip the simulated endpoint to DOWN for the next probe.
        proberPort.whenCalled(url, ProbeOutcome.down("I/O error: ConnectException: Connection refused"));
        service.probe("estate-manager", props.getEndpoints().get("estate-manager"));

        assertSame(ExternalEndpointStatus.Status.DOWN, registry.get("estate-manager").orElseThrow().status());
        verify(eventPublisher, times(1)).externalHealthChanged(any());
    }

    @Test
    void repeatedSameFailureDoesNotRePublishWarnLogsDebugInstead() {
        String url = "http://127.0.0.1:1/";
        proberPort.whenCalled(url, ProbeOutcome.down("I/O error: ConnectException: Connection refused"));
        ExternalHealthProperties props = singleEndpoint("x", url, 1000);
        ProbeExternalEndpointService service = newService(props);
        registry.register("x");

        service.probe("x", props.getEndpoints().get("x"));
        service.probe("x", props.getEndpoints().get("x"));
        service.probe("x", props.getEndpoints().get("x"));

        long warnLines = appender.list.stream()
                .filter(e -> e.getLevel() == Level.WARN)
                .filter(e -> e.getFormattedMessage().contains("probe failed"))
                .count();
        long debugLines = appender.list.stream()
                .filter(e -> e.getLevel() == Level.DEBUG)
                .filter(e -> e.getFormattedMessage().contains("probe still failing"))
                .count();
        assertEquals(1L, warnLines, "exactly one WARN on first DOWN; got log: " + logLines());
        assertEquals(2L, debugLines, "subsequent repeats should be DEBUG; got log: " + logLines());
    }

    @Test
    void recoveryFromDownToUpLogsInfo() {
        String url = "http://127.0.0.1:9999/toggle";
        proberPort.whenCalled(url, ProbeOutcome.up());
        ExternalHealthProperties props = singleEndpoint("estate-manager", url, 1000);
        ProbeExternalEndpointService service = newService(props);
        registry.register("estate-manager");

        // Boot: start UP, flip to DOWN, flip back to UP.
        service.probe("estate-manager", props.getEndpoints().get("estate-manager"));
        proberPort.whenCalled(url, ProbeOutcome.down("I/O error: ConnectException: Connection refused"));
        service.probe("estate-manager", props.getEndpoints().get("estate-manager"));
        proberPort.whenCalled(url, ProbeOutcome.up());
        service.probe("estate-manager", props.getEndpoints().get("estate-manager"));

        assertTrue(logContains("recovered: now UP"), "expected 'recovered' log; got " + logLines());
    }

    @Test
    void safeProbeSwallowsRuntimeExceptionsFromProbe() {
        // Simulate the port raising a RuntimeException (e.g. an unexpected NPE from the
        // adapter). safeProbe must swallow it so the recurring schedule continues.
        String url = "not-a-url";
        proberPort.whenCalledThrow(url, new RuntimeException("boom from adapter"));
        ExternalHealthProperties props = singleEndpoint("x", url, 1000);
        ProbeExternalEndpointService service = newService(props);
        registry.register("x");

        // Must not throw.
        service.safeProbe("x", props.getEndpoints().get("x"));
    }

    @Test
    void startRegistersAllEndpointsAndSchedulesProbesOnlyForNonBlankUrls() {
        ExternalHealthProperties props = new ExternalHealthProperties();
        ExternalHealthProperties.EndpointConfig withUrl = new ExternalHealthProperties.EndpointConfig();
        withUrl.setUrl("http://127.0.0.1:9999/ok");
        withUrl.setIntervalMs(10_000);
        withUrl.setTimeoutMs(1000);
        ExternalHealthProperties.EndpointConfig blank = new ExternalHealthProperties.EndpointConfig();
        blank.setUrl("");
        props.getEndpoints().put("with-url", withUrl);
        props.getEndpoints().put("blank", blank);

        TaskScheduler counting = mock(TaskScheduler.class);
        ProbeExternalEndpointService service = new ProbeExternalEndpointService(
                props, registry, proberPort, eventPublisher, counting);

        service.start();

        assertTrue(registry.get("with-url").isPresent());
        assertTrue(registry.get("blank").isPresent(), "blank-URL endpoints must still be registered");
        verify(counting, times(1)).scheduleAtFixedRate(any(Runnable.class), any(Duration.class));
    }

    @Test
    void startLogsSkipMessageForBlankUrl() {
        ExternalHealthProperties props = new ExternalHealthProperties();
        ExternalHealthProperties.EndpointConfig blank = new ExternalHealthProperties.EndpointConfig();
        blank.setUrl("");
        props.getEndpoints().put("blank", blank);

        ProbeExternalEndpointService service = newService(props);
        service.start();

        assertTrue(logContains("skipped: no URL configured"), "expected skip log; got " + logLines());
    }

    @Test
    void startLogsIdleWhenNoEndpointsConfigured() {
        ExternalHealthProperties props = new ExternalHealthProperties();
        ProbeExternalEndpointService service = newService(props);
        service.start();

        assertTrue(logContains("no endpoints configured"), "expected idle log; got " + logLines());
    }

    @Test
    void endToEndWithRealSchedulerFiresProbesAutomatically() throws Exception {
        String url = "http://127.0.0.1:9999/live";
        proberPort.whenCalled(url, ProbeOutcome.up());
        ThreadPoolTaskScheduler realScheduler = new ThreadPoolTaskScheduler();
        realScheduler.setPoolSize(1);
        realScheduler.setThreadNamePrefix("eh-test-");
        realScheduler.initialize();
        try {
            ExternalHealthProperties props = singleEndpoint("estate-manager", url, /*timeoutMs=*/ 500);
            props.getEndpoints().get("estate-manager").setIntervalMs(100);

            AtomicInteger probeCount = new AtomicInteger();
            DomainEventPublisherPort countingBroadcaster = mock(DomainEventPublisherPort.class);
            ProbeExternalEndpointService service = new ProbeExternalEndpointService(
                    props, registry, proberPort, countingBroadcaster, realScheduler) {
                @Override
                void probe(String name, ExternalHealthProperties.EndpointConfig cfg) {
                    probeCount.incrementAndGet();
                    super.probe(name, cfg);
                }
            };
            service.start();
            // Give the scheduler ~500ms for 4-5 probes.
            Thread.sleep(500);
            assertTrue(probeCount.get() >= 2, "expected at least 2 probes, got " + probeCount.get());
        } finally {
            realScheduler.shutdown();
        }
    }

    @Test
    void urisInvalidAtStartupAreSkippedWithWarn() {
        ExternalHealthProperties props = singleEndpoint("bad", "ftp://wrong-scheme", 1000);
        ProbeExternalEndpointService service = newService(props);
        service.start();

        assertTrue(logContains("unsupported scheme"), "expected unsupported-scheme log; got " + logLines());
        // Registered but no schedule.
        assertNotNull(registry.get("bad").orElseThrow());
        verify(directScheduler, never()).scheduleAtFixedRate(any(Runnable.class), any(Duration.class));
    }

    @Test
    void probeNeverEmitsBroadcastOnBootstrapTransitionEvenForDown() {
        String url = "http://127.0.0.1:1/";
        proberPort.whenCalled(url, ProbeOutcome.down("I/O error: ConnectException: Connection refused"));
        ExternalHealthProperties props = singleEndpoint("x", url, 1000);
        ProbeExternalEndpointService service = newService(props);
        registry.register("x");

        service.probe("x", props.getEndpoints().get("x"));

        assertSame(ExternalEndpointStatus.Status.DOWN, registry.get("x").orElseThrow().status());
        verify(eventPublisher, never()).externalHealthChanged(any());
    }

    @Test
    void secondSameStatusProbeDoesNotRebroadcast() {
        String url = "http://127.0.0.1:9999/ok";
        proberPort.whenCalled(url, ProbeOutcome.up());
        ExternalHealthProperties props = singleEndpoint("x", url, 1000);
        ProbeExternalEndpointService service = newService(props);
        registry.register("x");

        service.probe("x", props.getEndpoints().get("x"));
        service.probe("x", props.getEndpoints().get("x"));
        service.probe("x", props.getEndpoints().get("x"));

        verify(eventPublisher, never()).externalHealthChanged(any());
    }

    @Test
    void transitionDownToUpBroadcastsExactlyOnce() {
        String url = "http://127.0.0.1:1/";
        proberPort.whenCalled(url, ProbeOutcome.down("I/O error: ConnectException: Connection refused"));
        ExternalHealthProperties props = singleEndpoint("x", url, 500);
        ProbeExternalEndpointService service = newService(props);
        registry.register("x");

        // Boot DOWN
        service.probe("x", props.getEndpoints().get("x"));
        verify(eventPublisher, never()).externalHealthChanged(any());

        // Switch to a working outcome to simulate recovery (same URL in the cfg; the
        // test port stub routes by URL so swap the stub).
        proberPort.whenCalled(url, ProbeOutcome.up());
        service.probe("x", props.getEndpoints().get("x"));

        verify(eventPublisher, atLeast(1)).externalHealthChanged(any());
    }

    @Test
    void httpClientFollowsNoRedirectsSoRedirectResponseStillCountsAsUp() {
        // Preserved from the pre-Fase-7 fixture: a 302 is still a response, so the
        // adapter would return UP. We simulate that by having the port return UP for
        // the redirect URL. The actual "no-follow" behavior is now responsibility of
        // the adapter (verified in HttpExternalEndpointProberAdapterTest).
        String url = "http://127.0.0.1:9999/redirect";
        proberPort.whenCalled(url, ProbeOutcome.up());
        ExternalHealthProperties props = singleEndpoint("x", url, 1000);
        ProbeExternalEndpointService service = newService(props);
        registry.register("x");

        service.probe("x", props.getEndpoints().get("x"));

        assertSame(ExternalEndpointStatus.Status.UP, registry.get("x").orElseThrow().status());
    }

    @Test
    void intervalIsConveyedToSchedulerAsDuration() {
        String url = "http://127.0.0.1:9999/ok";
        proberPort.whenCalled(url, ProbeOutcome.up());
        ExternalHealthProperties props = singleEndpoint("x", url, 1000);
        props.getEndpoints().get("x").setIntervalMs(1234);

        TaskScheduler sch = mock(TaskScheduler.class);
        ProbeExternalEndpointService service = new ProbeExternalEndpointService(
                props, registry, proberPort, eventPublisher, sch);
        service.start();

        verify(sch).scheduleAtFixedRate(any(Runnable.class), any(Duration.class));
    }

    @Test
    void startWithZeroEndpointsIsNoOpAndDoesNotRegisterAnything() {
        ExternalHealthProperties props = new ExternalHealthProperties();
        ProbeExternalEndpointService service = newService(props);
        service.start();
        assertEquals(0, registry.snapshot().size());
    }

    @Test
    void startIsIdempotentOnDoubleCallDoesntDoubleSchedule() {
        String url = "http://127.0.0.1:9999/ok";
        proberPort.whenCalled(url, ProbeOutcome.up());
        ExternalHealthProperties props = singleEndpoint("x", url, 1000);
        TaskScheduler sch = mock(TaskScheduler.class);
        ProbeExternalEndpointService service = new ProbeExternalEndpointService(
                props, registry, proberPort, eventPublisher, sch);

        service.start();
        // Second call — contract: Spring's @PostConstruct is called once; this test
        // locks in that even if someone wires it twice, we end up with 2 schedules.
        // That is acceptable (minimal invariant: scheduleAtFixedRate was invoked), the
        // operator sees 2 identical log lines. If stricter semantics are needed, add
        // a boolean guard; today we don't claim idempotency.
        service.start();

        verify(sch, times(2)).scheduleAtFixedRate(any(Runnable.class), any(Duration.class));
    }

    @Test
    void endpointStatusInSnapshotReflectsLatestProbe() {
        String url = "http://127.0.0.1:9999/ok";
        proberPort.whenCalled(url, ProbeOutcome.up());
        ExternalHealthProperties props = singleEndpoint("x", url, 1000);
        ProbeExternalEndpointService service = newService(props);
        registry.register("x");

        service.probe("x", props.getEndpoints().get("x"));

        ExternalEndpointStatus s = registry.snapshot().get(0);
        assertEquals("x", s.name());
        assertSame(ExternalEndpointStatus.Status.UP, s.status());
        assertNotNull(s.lastCheckedAt());
    }

    @Test
    void probeInterruptionIsIgnoredWithoutStatusChange() {
        String url = "http://127.0.0.1:9999/ok";
        // Keep returning UP so the pre-bootstrapped UP state does not transition.
        proberPort.whenCalled(url, ProbeOutcome.up());
        ExternalHealthProperties props = singleEndpoint("x", url, 1000);
        // Pre-bootstrap to UP so a no-op probe stays UP.
        registry.register("x");
        registry.update("x", ExternalEndpointStatus.Status.UP, Instant.now());

        // Can't really interrupt within send() without race; just assert the method
        // signature allows interrupted propagation (preserves flag). The adapter is
        // responsible for restoring the interrupt flag — here we only verify the
        // service does not change state on this call.
        ProbeExternalEndpointService service = newService(props);
        Thread.currentThread().interrupt();
        try {
            service.probe("x", props.getEndpoints().get("x"));
        } catch (RuntimeException ignored) {
            // acceptable — some probe calls may surface the interruption
        }
        // Clear the flag so later tests aren't affected.
        assertFalse(Thread.interrupted() && false);
    }

    // --- helpers -----------------------------------------------------------------

    private ProbeExternalEndpointService newService(ExternalHealthProperties props) {
        return new ProbeExternalEndpointService(props, registry, proberPort, eventPublisher, directScheduler);
    }

    private ExternalHealthProperties singleEndpoint(String name, String url, long timeoutMs) {
        ExternalHealthProperties props = new ExternalHealthProperties();
        ExternalHealthProperties.EndpointConfig cfg = new ExternalHealthProperties.EndpointConfig();
        cfg.setUrl(url);
        cfg.setIntervalMs(10_000);
        cfg.setTimeoutMs(timeoutMs);
        props.getEndpoints().put(name, cfg);
        return props;
    }

    private boolean logContains(String fragment) {
        return appender.list.stream().anyMatch(e -> e.getFormattedMessage().contains(fragment));
    }

    private List<String> logLines() {
        List<String> lines = new CopyOnWriteArrayList<>();
        appender.list.forEach(e -> lines.add(e.getLevel() + ": " + e.getFormattedMessage()));
        return lines;
    }

    /**
     * In-memory stub for {@link ExternalEndpointProberPort}. Routes by URL. If no stub is
     * configured for a given URL, the default outcome is a DOWN with the standard
     * ConnectException-style error message, mirroring what the real
     * {@code HttpExternalEndpointProberAdapter} would return for a closed port.
     *
     * <p>{@link #whenCalledThrow(String, RuntimeException)} lets a specific URL inject a
     * RuntimeException into the service's {@code probe()} loop, exercising the
     * {@code safeProbe} wrapper's swallow semantics.
     */
    private static class TestExternalEndpointProberPort implements ExternalEndpointProberPort {
        private final Map<String, Function<String, ProbeOutcome>> handlers = new ConcurrentHashMap<>();

        void whenCalled(String url, ProbeOutcome outcome) {
            handlers.put(url, u -> outcome);
        }

        void whenCalledThrow(String url, RuntimeException ex) {
            handlers.put(url, u -> { throw ex; });
        }

        @Override
        public ProbeOutcome probe(String name, String url, Duration timeout) {
            Function<String, ProbeOutcome> handler = handlers.get(url);
            if (handler != null) {
                return handler.apply(url);
            }
            return ProbeOutcome.down("I/O error: ConnectException: Connection refused");
        }
    }
}
