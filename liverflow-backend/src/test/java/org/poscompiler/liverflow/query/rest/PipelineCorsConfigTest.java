package org.poscompiler.liverflow.query.rest;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.poscompiler.liverflow.query.rest.PipelineRestTestSupport.options;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Default-off behavior: when {@code monitor.api.cors-origins} is empty, no CORS header is
 * ever added to {@code /api/pipeline/**}. The "CORS ON" counterpart lives in
 * {@link PipelineCorsEnabledConfigTest} because {@code @SpringBootTest} property overrides
 * can't be reconfigured between tests within the same class.
 *
 * <p>Design note (shared allow-list): the same {@code monitor.api.cors-origins} list ALSO
 * governs the {@code Origin} check at the WebSocket handshake (see
 * {@code PipelineWebSocketOriginInterceptor}). Keeping a single operator-managed env var
 * for both REST CORS and WS Origin validation is the design D6 decision — if the empty
 * default here changes, flip the WS Origin check to match in the same commit.
 */
@SpringBootTest(webEnvironment = RANDOM_PORT, properties = {
        "GCP_PROJECT_ID=test-project",
        "GCS_UPLOAD_SUBSCRIPTION_ID=test-sub",
        "ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID=test-orch-exrates",
        "ORCHESTRATOR_PRICES_SUBSCRIPTION_ID=test-orch-prices",
        "ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID=test-orch-prices-dlq",
        "ORCHESTRATOR_PRICES_TOPIC_ID=test-orch-prices-topic",
                "ORCHESTRATOR_CONTROL_SUBSCRIPTION_ID=test-orch-control",
                "WORKER_PARSER_TELEMETRY_SUBSCRIPTION_ID=test-worker-parser-telemetry",
                "WORKER_PERSISTENCE_SUBSCRIPTION_ID=test-worker-persistence",
        "WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID=test-wmr",
        "WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID=test-wmresp",
        "MONGODB_URI=mongodb://localhost:27017/test",
        "monitor.persistence.initialize-indexes=false",
        "spring.autoconfigure.exclude="
                + "com.google.cloud.spring.autoconfigure.pubsub.GcpPubSubAutoConfiguration,"
                + "com.google.cloud.spring.autoconfigure.core.GcpContextAutoConfiguration,"
                + "org.springframework.boot.mongodb.autoconfigure.MongoAutoConfiguration,"
                + "org.springframework.boot.data.mongodb.autoconfigure.DataMongoAutoConfiguration,"
                + "org.springframework.boot.data.mongodb.autoconfigure.DataMongoRepositoriesAutoConfiguration",
        "monitor.api.cors-origins=" // empty → CORS OFF
})
@Import(PipelineRestTestSupport.StubbedCollaboratorsConfig.class)
class PipelineCorsConfigTest {

    @Value("${local.server.port}")
    private int port;

    @Test
    void doesNotEmitCorsHeadersWhenConfigEmpty() throws Exception {
        HttpResponse<String> response = options(port, "/api/pipeline/runs", "http://localhost:3000");
        assertFalse(response.headers().firstValue("Access-Control-Allow-Origin").isPresent(),
                "Expected no CORS header when cors-origins is empty");
    }
}
