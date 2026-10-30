package org.poscompiler.liverflow.probing.application;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.annotation.PostConstruct;

import org.poscompiler.liverflow.probing.core.model.ExternalEndpointStatus.Status;
import org.poscompiler.liverflow.shared.core.port.out.DomainEventPublisherPort;
import org.poscompiler.liverflow.probing.core.port.out.ExternalEndpointProberPort;
import org.poscompiler.liverflow.probing.core.port.out.ProbeOutcome;
import org.poscompiler.liverflow.probing.infra.ExternalHealthAutoConfiguration;
import org.poscompiler.liverflow.probing.infra.ExternalHealthProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Service;

/**
 * Orchestrator for the external-health probing loop. Fase 7 of the hexagonal refactor
 * extracts this class from the previous {@code org.poscompiler.liverflow.health.ExternalHealthProber}
 * monolith; the HTTP I/O now lives in
 * {@code infra.http.HttpExternalEndpointProberAdapter} behind
 * {@link ExternalEndpointProberPort}. This service owns the DECISIONS of the probing
 * domain (bootstrap, transition, dedupe, WARN rate-limit, publishing) without knowing
 * {@code java.net.http.HttpClient} exists.
 *
 * <p>Semantics (add-monitor-estate-manager-healthcheck design — preserved byte-exact):
 * <ul>
 *   <li>D3 — Any HTTP response (status 100-599) counts as {@link Status#UP}. Only
 *       network-level failures (timeout, DNS, TCP, TLS) count as {@link Status#DOWN}.
 *       Determined by the adapter via {@link ProbeOutcome}.</li>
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
 * I/O. The adapter + autoconfig + this service all carry the same guard.
 */
@Service
@ConditionalOnProperty(name = "monitor.ws.enabled", havingValue = "true", matchIfMissing = true)
public class ProbeExternalEndpointService {

    private static final Logger log = LoggerFactory.getLogger(ProbeExternalEndpointService.class);

    private final ExternalHealthProperties properties;
    private final ExternalHealthRegistry registry;
    private final ExternalEndpointProberPort proberPort;
    private final DomainEventPublisherPort eventPublisher;
    private final TaskScheduler scheduler;

    /**
     * Per-endpoint last WARN'd error message. Used to collapse log spam when an endpoint
     * sits in DOWN with the SAME error for many consecutive probes (design D10): the
     * first failure WARNs, repeated identical failures DEBUG. A change in the message
     * (e.g. different exception, different host, cert rotation) re-emits a WARN.
     */
    private final Map<String, String> lastErrorMessage = new ConcurrentHashMap<>();

    public ProbeExternalEndpointService(
            ExternalHealthProperties properties,
            ExternalHealthRegistry registry,
            ExternalEndpointProberPort proberPort,
            DomainEventPublisherPort eventPublisher,
            @Qualifier(ExternalHealthAutoConfiguration.SCHEDULER_BEAN_NAME) TaskScheduler scheduler
    ) {
        this.properties = properties;
        this.registry = registry;
        this.proberPort = proberPort;
        this.eventPublisher = eventPublisher;
        this.scheduler = scheduler;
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
     * Execute a single probe by delegating to the {@link ExternalEndpointProberPort} and
     * translating the {@link ProbeOutcome} to a registry update + possible broadcast.
     * Visible to tests + the safe wrapper above.
     */
    void probe(String name, ExternalHealthProperties.EndpointConfig cfg) {
        ProbeOutcome outcome = proberPort.probe(name, cfg.getUrl(), Duration.ofMillis(cfg.getTimeoutMs()));

        Status probed;
        String errorMessageForLog;
        if (outcome.status() == ProbeOutcome.Status.UP) {
            probed = Status.UP;
            errorMessageForLog = null;
        } else {
            probed = Status.DOWN;
            errorMessageForLog = outcome.errorMessage();
        }

        Instant now = Instant.now();
        boolean transitioned = registry.update(name, probed, now);

        logProbeResult(name, probed, errorMessageForLog, transitioned);

        if (transitioned) {
            registry.get(name).ifPresent(eventPublisher::externalHealthChanged);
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
