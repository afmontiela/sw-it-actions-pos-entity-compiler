package org.poscompiler.liverflow.probing.infra;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * Container {@code @Configuration} for the external-health probing layer. Enables
 * {@link ExternalHealthProperties} and declares two infrastructure beans the application
 * layer requires:
 *
 * <ul>
 *   <li>{@value #SCHEDULER_BEAN_NAME} ({@link TaskScheduler}) — dedicated scheduler that
 *       {@code application.ProbeExternalEndpointService} uses to execute probes at the
 *       configured interval. The dedicated name avoids clashing with Spring Boot's
 *       default {@code TaskScheduler} (used by {@code @Scheduled} methods, Spring Session
 *       timeouts, etc.). Pool size is read from
 *       {@link ExternalHealthProperties#getSchedulerPoolSize()}.</li>
 *   <li>{@value #HTTP_CLIENT_BEAN_NAME} ({@link HttpClient}) — shared HTTP client that
 *       {@code infra.http.HttpExternalEndpointProberAdapter} uses to execute the probe
 *       requests. The dedicated name avoids colliding with any other {@code HttpClient}
 *       bean a future autoconfig might declare.</li>
 * </ul>
 *
 * <p>Both the properties and the two beans are guarded by the SAME
 * {@code monitor.ws.enabled} flag that gates the WebSocket subsystem — the probing
 * framework exists only to feed the {@code external-health} WS topic, so running it
 * without WS enabled would be wasted I/O (design D7 of the original health change).
 *
 * <p><strong>Fase 7</strong>: moved from {@code org.poscompiler.liverflow.health} to
 * {@code org.poscompiler.liverflow.infra.http} as part of the hexagonal refactor. The
 * {@code @Bean HttpClient} was added in the same change so the adapter receives an
 * inspectable, qualified instance instead of constructing its own internally.
 */
@Configuration
@ConditionalOnProperty(name = "monitor.ws.enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(ExternalHealthProperties.class)
public class ExternalHealthAutoConfiguration {

    public static final String SCHEDULER_BEAN_NAME = "externalHealthScheduler";
    public static final String HTTP_CLIENT_BEAN_NAME = "externalHealthHttpClient";

    @Bean(name = SCHEDULER_BEAN_NAME, destroyMethod = "shutdown")
    public TaskScheduler externalHealthScheduler(ExternalHealthProperties properties) {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(properties.getSchedulerPoolSize());
        scheduler.setThreadNamePrefix("external-health-");
        scheduler.setWaitForTasksToCompleteOnShutdown(false);
        scheduler.setAwaitTerminationSeconds(10);
        scheduler.setDaemon(true);
        scheduler.initialize();
        return scheduler;
    }

    /**
     * Shared {@link HttpClient} the probe adapter uses. {@code connectTimeout} 5s
     * preserves the behavior of the previous {@code ExternalHealthProber} that constructed
     * its own client internally. Not {@code @Primary} — qualified by name so other
     * potential {@code HttpClient} beans in the application context do not collide.
     */
    @Bean(name = HTTP_CLIENT_BEAN_NAME)
    public HttpClient externalHealthHttpClient() {
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    /**
     * Marker annotation / qualifier left here so the prober can request the dedicated
     * scheduler without accidentally autowiring Spring Boot's default. In practice we
     * use {@link Qualifier} by name instead; this constant exists for discoverability.
     */
    @SuppressWarnings("unused")
    private static final String QUALIFIER = SCHEDULER_BEAN_NAME;
}
