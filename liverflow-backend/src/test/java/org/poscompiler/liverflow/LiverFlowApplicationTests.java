package org.poscompiler.liverflow;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import com.google.cloud.pubsub.v1.Subscriber;
import com.google.cloud.spring.pubsub.core.subscriber.PubSubSubscriberTemplate;
import org.junit.jupiter.api.Test;
import org.poscompiler.liverflow.query.rest.GlobalExceptionHandler;
import org.poscompiler.liverflow.query.rest.PipelineCorsConfig;
import org.poscompiler.liverflow.query.rest.PipelineEventsController;
import org.poscompiler.liverflow.query.rest.PipelineItemsController;
import org.poscompiler.liverflow.shared.PipelineRestProperties;
import org.poscompiler.liverflow.query.rest.PipelineRunsController;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Smoke test: the Spring context boots with the Pub/Sub listener framework wired in,
 * without opening real GCP or Mongo connections.
 *
 * <p>The real {@code PubSubSubscriberTemplate} autoconfigured by
 * {@code spring-cloud-gcp-starter-pubsub} is replaced with a Mockito stub (see
 * {@link TestConfig}) so the registrar's {@code subscribe(...)} call never crosses the
 * network. {@code GcpPubSubAutoConfiguration} and {@code GcpContextAutoConfiguration}
 * are excluded so no {@code CredentialsProvider} is built and no project-id client is
 * initialized. The Mongo autoconfigs stay enabled so Spring can wire the aggregate
 * beans ({@code application.IngestEventService} and the 3 query services, the 5 Pub/Sub
 * handlers, the Mongo repository adapters under {@code infra}, the WebSocket
 * broadcaster adapter under {@code realtime}, and the HTTP probing adapter under
 * {@code probing}) that the context wires up; {@code MongoTemplate} is created lazily
 * and does not open a socket at startup.
 * {@link org.poscompiler.liverflow.shared.persistence.MongoIndexInitializer} is the only piece
 * that would eagerly connect, and it is disabled here via
 * {@code monitor.persistence.initialize-indexes=false}. The seven placeholders in
 * {@code application.yml} ({@code GCP_PROJECT_ID},
 * {@code GCS_UPLOAD_SUBSCRIPTION_ID}, {@code ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID},
 * {@code ORCHESTRATOR_PRICES_SUBSCRIPTION_ID},
 * {@code WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID},
 * {@code WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID}, {@code MONGODB_URI};
 * {@code GOOGLE_APPLICATION_CREDENTIALS} is only read by the GCP autoconfig which is
 * excluded here) are satisfied via {@code properties = ...} so Spring's placeholder
 * resolver stays happy. The context boots with the 5 registered listeners (gcs-upload,
 * orchestrator-exrates, orchestrator-prices, worker-messaging-request, worker-messaging-response).
 */
@SpringBootTest(
        webEnvironment = RANDOM_PORT,
        properties = {
                "GCP_PROJECT_ID=test-project",
                "GCS_UPLOAD_SUBSCRIPTION_ID=test-subscription",
                "ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID=test-orchestrator-exrates",
                "ORCHESTRATOR_PRICES_SUBSCRIPTION_ID=test-orchestrator-prices",
                "WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID=test-worker-messaging-request",
                "WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID=test-worker-messaging-response",
                "MONGODB_URI=mongodb://localhost:27017/test",
                "monitor.persistence.initialize-indexes=false",
                // Belt-and-suspenders: application.yml already defaults MONITOR_WS_ENABLED to
                // true via ${MONITOR_WS_ENABLED:true}, so the context would resolve without
                // this line. Keeping it explicit guards against regression if someone ever
                // removes the YAML default — the test will then still boot and we see failures
                // from behavior, not from placeholder resolution.
                "MONITOR_WS_ENABLED=true",
                "spring.autoconfigure.exclude="
                        + "com.google.cloud.spring.autoconfigure.pubsub.GcpPubSubAutoConfiguration,"
                        + "com.google.cloud.spring.autoconfigure.core.GcpContextAutoConfiguration"
        }
)
@Import(LiverFlowApplicationTests.TestConfig.class)
class LiverFlowApplicationTests {

    @Autowired
    private ApplicationContext context;

    @Test
    void contextLoads() {
    }

    @Test
    void restApiBeansAreRegistered() {
        // Added when the REST API change was applied — guards against accidental removal
        // of @Component/@RestController annotations or renames that would silently drop
        // the API endpoints at runtime.
        assertNotNull(context.getBean(PipelineRestProperties.class));
        assertNotNull(context.getBean(PipelineCorsConfig.class));
        assertNotNull(context.getBean(GlobalExceptionHandler.class));
        assertNotNull(context.getBean(PipelineRunsController.class));
        assertNotNull(context.getBean(PipelineItemsController.class));
        assertNotNull(context.getBean(PipelineEventsController.class));
    }

    @TestConfiguration
    static class TestConfig {

        @Bean
        @Primary
        PubSubSubscriberTemplate stubSubscriberTemplate() {
            PubSubSubscriberTemplate template = mock(PubSubSubscriberTemplate.class);
            Subscriber subscriber = mock(Subscriber.class);
            when(template.subscribe(any(String.class), any())).thenReturn(subscriber);
            return template;
        }
    }
}
