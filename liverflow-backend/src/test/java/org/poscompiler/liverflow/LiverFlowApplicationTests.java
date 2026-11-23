package org.poscompiler.liverflow;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import com.google.cloud.pubsub.v1.Subscriber;
import com.google.cloud.spring.pubsub.core.publisher.PubSubPublisherTemplate;
import com.google.cloud.spring.pubsub.core.subscriber.PubSubSubscriberTemplate;
import org.junit.jupiter.api.Test;
import org.poscompiler.liverflow.ingestion.inbound.orchestrator.OrchestratorControlEventHandler;
import org.poscompiler.liverflow.ingestion.inbound.orchestrator.PricesOrchestratorDlqEventHandler;
import org.poscompiler.liverflow.ingestion.inbound.worker.persistence.WorkerPersistenceEventHandler;
import org.poscompiler.liverflow.ingestion.inbound.worker.telemetry.WorkerParserTelemetryEventHandler;
import org.poscompiler.liverflow.query.rest.GlobalExceptionHandler;
import org.poscompiler.liverflow.query.rest.PipelineCorsConfig;
import org.poscompiler.liverflow.query.rest.PipelineEventsController;
import org.poscompiler.liverflow.query.rest.PipelineItemsController;
import org.poscompiler.liverflow.shared.PipelineRestProperties;
import org.poscompiler.liverflow.shared.pubsub.PubSubDlqTopicPublisherAdapter;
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
 */
@SpringBootTest(
        webEnvironment = RANDOM_PORT,
        properties = {
                "GCP_PROJECT_ID=test-project",
                "GCS_UPLOAD_SUBSCRIPTION_ID=test-subscription",
                "ORCHESTRATOR_CONTROL_SUBSCRIPTION_ID=test-orchestrator-control",
                "ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID=test-orchestrator-exrates",
                "ORCHESTRATOR_PRICES_SUBSCRIPTION_ID=test-orchestrator-prices",
                "ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID=test-orchestrator-prices-dlq",
                "ORCHESTRATOR_PRICES_TOPIC_ID=test-orchestrator-prices-topic",
                "WORKER_PARSER_TELEMETRY_SUBSCRIPTION_ID=test-worker-parser-telemetry",
                "WORKER_PERSISTENCE_SUBSCRIPTION_ID=test-worker-persistence",
                "WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID=test-worker-messaging-request",
                "WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID=test-worker-messaging-response",
                "MONGODB_URI=mongodb://localhost:27017/test",
                "monitor.persistence.initialize-indexes=false",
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
        assertNotNull(context.getBean(PipelineRestProperties.class));
        assertNotNull(context.getBean(PipelineCorsConfig.class));
        assertNotNull(context.getBean(GlobalExceptionHandler.class));
        assertNotNull(context.getBean(PipelineRunsController.class));
        assertNotNull(context.getBean(PipelineItemsController.class));
        assertNotNull(context.getBean(PipelineEventsController.class));
        assertNotNull(context.getBean(PricesOrchestratorDlqEventHandler.class));
        assertNotNull(context.getBean(OrchestratorControlEventHandler.class));
        assertNotNull(context.getBean(WorkerParserTelemetryEventHandler.class));
        assertNotNull(context.getBean(WorkerPersistenceEventHandler.class));
        assertNotNull(context.getBean(PubSubDlqTopicPublisherAdapter.class));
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

        @Bean
        @Primary
        PubSubPublisherTemplate stubPublisherTemplate() {
            return mock(PubSubPublisherTemplate.class);
        }
    }
}
