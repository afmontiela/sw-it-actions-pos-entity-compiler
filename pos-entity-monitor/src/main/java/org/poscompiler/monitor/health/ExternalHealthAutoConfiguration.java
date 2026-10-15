package org.poscompiler.monitor.health;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * Container {@code @Configuration} for the external-health probing layer. Enables
 * {@link ExternalHealthProperties} and declares the dedicated {@link TaskScheduler} the
 * {@link ExternalHealthProber} uses to execute probes. The probing beans themselves
 * ({@code ExternalHealthProber}, {@code ExternalHealthRegistry}) are declared as
 * {@code @Component}s so they are picked up by component scan.
 *
 * <p>The scheduler bean uses the dedicated name {@value #SCHEDULER_BEAN_NAME} so it does
 * not clash with Spring Boot's default {@code TaskScheduler} (used by {@code @Scheduled}
 * methods, Spring Session timeouts, etc.). Pool size is read from
 * {@link ExternalHealthProperties#getSchedulerPoolSize()}.
 *
 * <p>Both the properties and the scheduler bean are guarded by the SAME
 * {@code monitor.ws.enabled} flag that gates the WebSocket subsystem — the probing
 * framework exists only to feed the {@code external-health} WS topic, so running it
 * without WS enabled would be wasted I/O (design D7).
 */
@Configuration
@ConditionalOnProperty(name = "monitor.ws.enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(ExternalHealthProperties.class)
public class ExternalHealthAutoConfiguration {

    public static final String SCHEDULER_BEAN_NAME = "externalHealthScheduler";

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
     * Marker annotation / qualifier left here so the prober can request the dedicated
     * scheduler without accidentally autowiring Spring Boot's default. In practice we
     * use {@link Qualifier} by name instead; this constant exists for discoverability.
     */
    @SuppressWarnings("unused")
    private static final String QUALIFIER = SCHEDULER_BEAN_NAME;
}
