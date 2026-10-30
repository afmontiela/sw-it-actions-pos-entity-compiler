package org.poscompiler.liverflow.probing.application;

import jakarta.annotation.PostConstruct;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Mirror of {@link ProbeExternalEndpointService} — runs ONLY when
 * {@code monitor.ws.enabled=false} so the operator ALWAYS sees exactly one definitive
 * log line at startup declaring the state of the external-health probing framework.
 * Without this bean, flipping the WS flag off would also silently disable the probes
 * (because the probing service is {@code @ConditionalOnProperty(monitor.ws.enabled=true)})
 * and the operator would have no signal that probing is intentionally off versus a
 * crashed component.
 */
@Component
@ConditionalOnProperty(name = "monitor.ws.enabled", havingValue = "false")
public class ExternalHealthProbingDisabledLogger {

    private static final Logger log = LoggerFactory.getLogger(ExternalHealthProbingDisabledLogger.class);

    @PostConstruct
    void logDisabled() {
        log.info("External health probing DISABLED (MONITOR_WS_ENABLED=false). "
                + "No HTTP probes will run and the UI chip stays in UNKNOWN.");
    }
}
