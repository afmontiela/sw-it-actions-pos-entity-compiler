package org.poscompiler.liverflow.probing.infra;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration for the external-health probing framework.
 *
 * <p>The {@link #endpoints} map is the public contract: each key is the external
 * identifier of an endpoint (surfaced in logs, broadcasts, and the UI) and each value is
 * the configuration for a single HTTP probe. Entries with a blank {@link EndpointConfig#url}
 * are deliberately registered (so the UI can still show a {@code UNKNOWN} chip) but no
 * probe is scheduled — the operator sees {@code "External health endpoint 'X' skipped:
 * no URL configured"} at startup. This is the preferred way to disable a single endpoint
 * without touching the YAML (just leave the env var empty).
 *
 * <p>{@link #schedulerPoolSize} controls the thread pool shared by all probes. A probe
 * blocks on {@code HttpClient.send(...)} with the configured timeout; the default pool
 * size of 2 is enough for ≤10 endpoints with short probes. Raise it if adding many
 * endpoints with long timeouts.
 */
@ConfigurationProperties(prefix = "monitor.external-health")
public class ExternalHealthProperties {

    public static final int DEFAULT_SCHEDULER_POOL_SIZE = 2;
    public static final long DEFAULT_INTERVAL_MS = 30_000L;
    public static final long DEFAULT_TIMEOUT_MS = 5_000L;

    /** External endpoints to probe. Keyed by external identifier (used in logs + UI). */
    private Map<String, EndpointConfig> endpoints = new LinkedHashMap<>();

    /** Core pool size for the shared probing scheduler. Default {@value #DEFAULT_SCHEDULER_POOL_SIZE}. */
    private int schedulerPoolSize = DEFAULT_SCHEDULER_POOL_SIZE;

    public Map<String, EndpointConfig> getEndpoints() {
        return endpoints;
    }

    public void setEndpoints(Map<String, EndpointConfig> endpoints) {
        this.endpoints = endpoints == null ? new LinkedHashMap<>() : endpoints;
    }

    public int getSchedulerPoolSize() {
        return schedulerPoolSize;
    }

    public void setSchedulerPoolSize(int schedulerPoolSize) {
        this.schedulerPoolSize = schedulerPoolSize;
    }

    /**
     * Per-endpoint settings. All three fields are mutable to let Spring Boot's relaxed
     * binding ({@code monitor.external-health.endpoints.<name>.url},
     * {@code .interval-ms}, {@code .timeout-ms}) populate them.
     *
     * <p>A blank {@code url} is a valid state meaning "don't probe but still register the
     * endpoint in the UNKNOWN state". This lets the YAML carry the full catalog of
     * endpoints while leaving environment-specific URLs blank.
     */
    public static class EndpointConfig {

        /** Full URL to probe. Blank ⇒ probe is skipped but endpoint stays registered as UNKNOWN. */
        private String url = "";

        /** Milliseconds between probes of the same endpoint. Default {@value #DEFAULT_INTERVAL_MS}. */
        private long intervalMs = DEFAULT_INTERVAL_MS;

        /** HTTP request timeout. Default {@value #DEFAULT_TIMEOUT_MS}. */
        private long timeoutMs = DEFAULT_TIMEOUT_MS;

        public String getUrl() {
            return url;
        }

        public void setUrl(String url) {
            this.url = url == null ? "" : url;
        }

        public long getIntervalMs() {
            return intervalMs;
        }

        public void setIntervalMs(long intervalMs) {
            this.intervalMs = intervalMs;
        }

        public long getTimeoutMs() {
            return timeoutMs;
        }

        public void setTimeoutMs(long timeoutMs) {
            this.timeoutMs = timeoutMs;
        }
    }
}
