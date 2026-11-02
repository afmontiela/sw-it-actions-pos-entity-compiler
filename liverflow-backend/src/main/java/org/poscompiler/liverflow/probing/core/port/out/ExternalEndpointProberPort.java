package org.poscompiler.liverflow.probing.core.port.out;

import java.time.Duration;

/**
 * Outbound port — the core-facing side of "execute a single HTTP probe against an
 * external endpoint". Fase 7 of the hexagonal refactor plugs an {@code HttpClient}-backed
 * adapter under this port ({@code infra.http.HttpExternalEndpointProberAdapter}); the
 * core calls this method from {@code application.ProbeExternalEndpointService} without
 * knowing that a {@code java.net.http.HttpClient} exists.
 *
 * <p><strong>Pure classification of the technical primitive (design D1 + D6)</strong>:
 * this port only decides whether an HTTP response was received (any status 100-599) or
 * whether a network-level failure happened before any response was received (timeout,
 * DNS, TCP refused, TLS). It does NOT decide what counts as "the endpoint is healthy for
 * the business" — that semantic decision (UP = any response, DOWN = network failure,
 * UNKNOWN = bootstrap) lives in {@code ProbeExternalEndpointService} together with
 * bootstrap-vs-transition, dedupe, and the WARN rate-limit (D10 of the original health
 * change).
 *
 * <p><strong>Error message as a {@code String}, not a {@code Throwable}</strong>: the
 * adapter composes a human-readable message for every failure
 * ({@code "timeout after 300ms"}, {@code "I/O error: ConnectException: Connection refused"},
 * {@code "interrupted"}, {@code "invalid URL: ..."}) and transports it via
 * {@link ProbeOutcome#errorMessage()}. The service compares this message against the
 * previous one per endpoint to decide WARN vs DEBUG (D10 rate-limit). This keeps the core
 * 100% free of {@code java.net.http.*} and {@code java.io.IOException} imports.
 *
 * <p><strong>Synchronous, no retries</strong>: the adapter blocks on the HTTP call for up
 * to {@code timeout}; the scheduler ({@code TaskScheduler} managed by the autoconfig)
 * handles retry cadence by invoking this method again on the next interval. The port
 * MUST NOT throw: every failure mode is reported as a {@link ProbeOutcome.Status#DOWN}
 * outcome with an {@code errorMessage}.
 */
public interface ExternalEndpointProberPort {

    /**
     * Execute a single probe against the given URL and return the classified outcome.
     *
     * @param name    external identifier of the endpoint (same key as in
     *                {@code monitor.external-health.endpoints.*}). The port does not need
     *                it for the probe itself; it is passed through for logging purposes
     *                inside the adapter.
     * @param url     full URL to probe. Must be {@code http(s)://...}. An invalid URL
     *                (unparseable by {@code URI.create}) is reported as a
     *                {@link ProbeOutcome.Status#DOWN} outcome with
     *                {@code errorMessage = "invalid URL: ..."}.
     * @param timeout maximum time the adapter waits for a response before giving up.
     *                A {@code HttpTimeoutException} is reported as
     *                {@link ProbeOutcome.Status#DOWN} with
     *                {@code errorMessage = "timeout after Xms"}.
     * @return {@link ProbeOutcome#up()} if any HTTP response was received (100-599);
     *         {@link ProbeOutcome#down(String)} otherwise.
     */
    ProbeOutcome probe(String name, String url, Duration timeout);
}
