package org.poscompiler.liverflow.shared.pubsub;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Enables the generic Pub/Sub listener framework. {@link PubSubListenersProperties} is
 * registered so {@code monitor.pubsub.*} bindings are available. The actual
 * {@code com.google.cloud.spring.pubsub.core.subscriber.PubSubSubscriberTemplate} and
 * credentials ({@code CredentialsProvider} resolving Application Default Credentials
 * from {@code GOOGLE_APPLICATION_CREDENTIALS}) are provided by
 * {@code spring-cloud-gcp-starter-pubsub}; override those beans to customize transport
 * or authentication.
 */
@Configuration
@EnableConfigurationProperties(PubSubListenersProperties.class)
public class PubSubAutoConfiguration {
}
