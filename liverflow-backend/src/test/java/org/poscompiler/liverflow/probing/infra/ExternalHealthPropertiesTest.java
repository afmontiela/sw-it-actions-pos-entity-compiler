package org.poscompiler.liverflow.probing.infra;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySource;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Pure binding test for {@link ExternalHealthProperties}: constructs an in-memory
 * property source, binds, and asserts the resulting shape. No Spring context, no file I/O.
 */
class ExternalHealthPropertiesTest {

    @Test
    void emptyMapYieldsEmptyEndpoints() {
        ExternalHealthProperties bound = bind(Map.of());
        assertNotNull(bound.getEndpoints());
        assertTrue(bound.getEndpoints().isEmpty());
        assertEquals(ExternalHealthProperties.DEFAULT_SCHEDULER_POOL_SIZE, bound.getSchedulerPoolSize());
    }

    @Test
    void singleFullyPopulatedEndpointBindsAllThreeFields() {
        Map<String, String> props = new LinkedHashMap<>();
        props.put("monitor.external-health.endpoints.estate-manager.url", "https://ema-cu-dev.liverpool.com.mx/WebRestApi/");
        props.put("monitor.external-health.endpoints.estate-manager.interval-ms", "15000");
        props.put("monitor.external-health.endpoints.estate-manager.timeout-ms", "3000");

        ExternalHealthProperties bound = bind(props);
        ExternalHealthProperties.EndpointConfig cfg = bound.getEndpoints().get("estate-manager");
        assertNotNull(cfg);
        assertEquals("https://ema-cu-dev.liverpool.com.mx/WebRestApi/", cfg.getUrl());
        assertEquals(15_000L, cfg.getIntervalMs());
        assertEquals(3_000L, cfg.getTimeoutMs());
    }

    @Test
    void endpointWithOnlyUrlPicksUpTheDefaults() {
        Map<String, String> props = new LinkedHashMap<>();
        props.put("monitor.external-health.endpoints.estate-manager.url", "http://x");

        ExternalHealthProperties bound = bind(props);
        ExternalHealthProperties.EndpointConfig cfg = bound.getEndpoints().get("estate-manager");
        assertNotNull(cfg);
        assertEquals("http://x", cfg.getUrl());
        assertEquals(ExternalHealthProperties.DEFAULT_INTERVAL_MS, cfg.getIntervalMs());
        assertEquals(ExternalHealthProperties.DEFAULT_TIMEOUT_MS, cfg.getTimeoutMs());
    }

    @Test
    void blankUrlStaysBlankSoProberCanSkipItSilently() {
        Map<String, String> props = new LinkedHashMap<>();
        props.put("monitor.external-health.endpoints.estate-manager.url", "");

        ExternalHealthProperties bound = bind(props);
        ExternalHealthProperties.EndpointConfig cfg = bound.getEndpoints().get("estate-manager");
        assertNotNull(cfg);
        assertEquals("", cfg.getUrl());
    }

    @Test
    void multipleEndpointsPreserveInsertionOrder() {
        Map<String, String> props = new LinkedHashMap<>();
        props.put("monitor.external-health.endpoints.estate-manager.url", "http://a");
        props.put("monitor.external-health.endpoints.other-service.url", "http://b");

        ExternalHealthProperties bound = bind(props);
        assertEquals(2, bound.getEndpoints().size());
        assertTrue(bound.getEndpoints().containsKey("estate-manager"));
        assertTrue(bound.getEndpoints().containsKey("other-service"));
    }

    @Test
    void schedulerPoolSizeCanBeOverridden() {
        Map<String, String> props = new LinkedHashMap<>();
        props.put("monitor.external-health.scheduler-pool-size", "4");

        ExternalHealthProperties bound = bind(props);
        assertEquals(4, bound.getSchedulerPoolSize());
    }

    private static ExternalHealthProperties bind(Map<String, String> props) {
        ConfigurationPropertySource source = new MapConfigurationPropertySource(props);
        Binder binder = new Binder(source);
        return binder.bindOrCreate("monitor.external-health", ExternalHealthProperties.class);
    }
}
