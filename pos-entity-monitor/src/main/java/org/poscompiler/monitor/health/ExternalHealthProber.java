package org.poscompiler.monitor.health;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.annotation.PostConstruct;

import org.poscompiler.monitor.health.ExternalEndpointStatus.Status;
import org.poscompiler.monitor.ws.PipelineChangeBroadcaster;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;

/**
 * Scheduler-driven HTTP probe for the external endpoints declared in
 * {@link ExternalHealthProperties}. One recurring task per endpoint; each task calls
 * {@link #probe(String, ExternalHealthProperties.EndpointConfig)} with the configured
 * interval, updates the shared {@link ExternalHealthRegistry}, and broadcasts an
 * {@code external-health.changed} frame on real UP↔DOWN transitions.
 *
 * <p>Semantics (add-monitor-estate-manager-healthcheck design):
 * <ul>
 *   <li>D3 — Any HTTP response (status 100-599) counts as {@link Status#UP}. Only
 *       network-level exceptions (timeout, DNS, TCP, TLS) count as {@link Status#DOWN}.</li>
 *   <li>D7 — First probe is bootstrap (UNKNOWN → UP|DOWN). Not a transition for the
 *       broadcaster; the next client subscription picks the new state up via snapshot.</li>
 *   <li>D8 — Only emit {@code external-health.changed} when the registry reports an
 *       actual UP↔DOWN transition (dedupe UP→UP and DOWN→DOWN).</li>
 *   <li>D10 — WARN on the first DOWN probe and whenever the exception message changes;
 *       DEBUG on repeated identical failures to keep log volume bounded when an endpoint
 *       is DOWN for hours.</li>
 * </ul>
 *
 * <p>Coupled to the {@code monitor.ws.enabled} flag — if the WS subsystem is off, there
 * is no transport to deliver health signals to the UI, so running the probes is wasted
 * I/O. See {@link org.poscompiler.monitor.ws.PipelineChangeBroadcaster}.
 */
@Component
@ConditionalOnProperty(name = "monitor.ws.enabled", havingValue = "true", matchIfMissing = true)
public class ExternalHealthProber {

    private static final Logger log = LoggerFactory.getLogger(ExternalHealthProber.class);

    private final ExternalHealthProperties properties;
    private final ExternalHealthRegistry registry;
    private final PipelineChangeBroadcaster broadcaster;
    private final TaskScheduler scheduler;
    private final HttpClient httpClient;

    /**
     * Per-endpoint last WARN'd error message. Used to collapse log spam when an endpoint
     * sits in DOWN with the SAME error for many consecutive probes (design D10): the
     * first failure WARNs, repeated identical failures DEBUG. A change in the message
     * (e.g. different exception, different host, cert rotation) re-emits a WARN.
     */
    private final Map<String, String> lastErrorMessage = new ConcurrentHashMap<>();

    @Autowired
    public ExternalHealthProber(
            ExternalHealthProperties properties,
            ExternalHealthRegistry registry,
            PipelineChangeBroadcaster broadcaster,
            @Qualifier(ExternalHealthAutoConfiguration.SCHEDULER_BEAN_NAME) TaskScheduler scheduler
    ) {
        this(properties, registry, broadcaster, scheduler,
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(5))
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .build());
    }

    /** Visible-for-test constructor allowing injection of a stub {@link HttpClient}. */
    ExternalHealthProber(
            ExternalHealthProperties properties,
            ExternalHealthRegistry registry,
            PipelineChangeBroadcaster broadcaster,
            TaskScheduler scheduler,
            HttpClient httpClient
    ) {
        this.properties = properties;
        this.registry = registry;
        this.broadcaster = broadcaster;
        this.scheduler = scheduler;
        this.httpClient = httpClient;
    }

    @PostConstruct
    void start() {
        if (properties.getEndpoints().isEmpty()) {
            log.info("External health: no endpoints configured; probing idle.");
            return;
        }
        for (Map.Entry<String, ExternalHealthProperties.EndpointConfig> entry : properties.getEndpoints().entrySet()) {
            String name = entry.getKey();
            ExternalHealthProperties.EndpointConfig cfg = entry.getValue();
            registry.register(name);
            if (cfg.getUrl() == null || cfg.getUrl().isBlank()) {
                log.info("External health endpoint '{}' skipped: no URL configured", name);
                continue;
            }
            // Validate URL early so a bad config fails fast with a clear message rather
            // than exploding inside the scheduled task at an arbitrary time.
            URI uri;
            try {
                uri = URI.create(cfg.getUrl());
                if (uri.getScheme() == null || !(uri.getScheme().equals("http") || uri.getScheme().equals("https"))) {
                    log.warn("External health endpoint '{}' skipped: unsupported scheme in URL={}", name, cfg.getUrl());
                    continue;
                }
            } catch (IllegalArgumentException e) {
                log.warn("External health endpoint '{}' skipped: invalid URL '{}' ({})", name, cfg.getUrl(), e.getMessage());
                continue;
            }
            Duration interval = Duration.ofMillis(cfg.getIntervalMs());
            scheduler.scheduleAtFixedRate(() -> safeProbe(name, cfg), interval);
            log.info("External health endpoint '{}' probing {} every {}ms (timeout {}ms)",
                    name, uri, cfg.getIntervalMs(), cfg.getTimeoutMs());
        }
    }

    /** Wraps {@link #probe} so a buggy probe never kills the recurring schedule. */
    void safeProbe(String name, ExternalHealthProperties.EndpointConfig cfg) {
        try {
            probe(name, cfg);
        } catch (RuntimeException e) {
            log.error("External health endpoint '{}' probe raised an unexpected error (schedule continues): {}",
                    name, e.toString());
        }
    }

    /**
     * Execute a single probe. Visible to tests + the safe wrapper above. Catches ONLY
     * expected I/O failure modes; anything else bubbles up to {@link #safeProbe} where
     * it is logged and swallowed so the schedule continues.
     */
    void probe(String name, ExternalHealthProperties.EndpointConfig cfg) {
        Status probed;
        String errorMessageForLog = null;
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(cfg.getUrl()))
                    .timeout(Duration.ofMillis(cfg.getTimeoutMs()))
                    .GET()
                    .build();
            // We discard the body — only the fact that we got any response matters.
            httpClient.send(req, BodyHandlers.discarding());
            probed = Status.UP;
        } catch (HttpTimeoutException e) {
            probed = Status.DOWN;
            errorMessageForLog = "timeout after " + cfg.getTimeoutMs() + "ms";
        } catch (IOException e) {
            probed = Status.DOWN;
            errorMessageForLog = e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            // Interruption is not a probe outcome — don't change registry state.
            log.debug("External health endpoint '{}' probe interrupted", name);
            return;
        }

        Instant now = Instant.now();
        boolean transitioned = registry.update(name, probed, now);

        logProbeResult(name, probed, errorMessageForLog, transitioned);

        if (transitioned) {
            registry.get(name).ifPresent(broadcaster::externalHealthChanged);
        }
    }

    private void logProbeResult(String name, Status probed, String errorMessage, boolean transitioned) {
        if (probed == Status.UP) {
            if (lastErrorMessage.remove(name) != null) {
                // We WERE in a DOWN state (according to our error cache). Recovered.
                log.info("External health endpoint '{}' recovered: now UP{}",
                        name, transitioned ? " (transition)" : "");
            } else {
                log.debug("External health endpoint '{}' probe OK (UP)", name);
            }
            return;
        }
        // DOWN. Rate-limit WARN based on last error message.
        String previous = lastErrorMessage.put(name, errorMessage == null ? "" : errorMessage);
        boolean firstTimeOrChanged = previous == null || !previous.equals(errorMessage);
        if (firstTimeOrChanged) {
            log.warn("External health endpoint '{}' probe failed: {}", name, errorMessage);
        } else {
            log.debug("External health endpoint '{}' probe still failing: {}", name, errorMessage);
        }
    }
}
