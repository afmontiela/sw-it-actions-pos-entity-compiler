package org.poscompiler.liverflow.query.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.poscompiler.liverflow.query.rest.PipelineRestTestSupport.options;
import static org.poscompiler.liverflow.query.rest.PipelineRestTestSupport.optionsWithMethod;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * CORS-enabled counterpart to {@link PipelineCorsConfigTest}. Boots the context with
 * {@code monitor.api.cors-origins=http://localhost:3000} and asserts:
 * <ul>
 *   <li>the whitelisted origin receives {@code Access-Control-Allow-Origin}</li>
 *   <li>any other origin does NOT receive the header</li>
 *   <li>{@code /actuator/health} never receives CORS headers — the mapping is tight to
 *       {@code /api/pipeline/**} by design</li>
 * </ul>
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
        "monitor.api.cors-origins=http://localhost:3000"
})
@Import(PipelineRestTestSupport.StubbedCollaboratorsConfig.class)
class PipelineCorsEnabledConfigTest {

    @Value("${local.server.port}")
    private int port;

    @Test
    void emitsCorsHeaderForAllowedOrigin() throws Exception {
        HttpResponse<String> response = options(port, "/api/pipeline/runs", "http://localhost:3000");
        String allowOrigin = response.headers().firstValue("Access-Control-Allow-Origin").orElse(null);
        assertEquals("http://localhost:3000", allowOrigin,
                "Expected Access-Control-Allow-Origin=http://localhost:3000");
    }

    @Test
    void allowsPostPreflightForAllowedOrigin() throws Exception {
        HttpResponse<String> response = optionsWithMethod(
                port, "/api/pipeline/events/661a00000000000000000001/republish", "http://localhost:3000", "POST");
        String allowOrigin = response.headers().firstValue("Access-Control-Allow-Origin").orElse(null);
        String allowMethods = response.headers().firstValue("Access-Control-Allow-Methods").orElse("");
        assertEquals("http://localhost:3000", allowOrigin);
        assertTrue(allowMethods.contains("POST"), "Expected POST in Access-Control-Allow-Methods, got: " + allowMethods);
    }

    @Test
    void doesNotEmitCorsHeaderForDisallowedOrigin() throws Exception {
        HttpResponse<String> response = options(port, "/api/pipeline/runs", "http://evil.example.com");
        assertFalse(response.headers().firstValue("Access-Control-Allow-Origin").isPresent(),
                "Expected no CORS header for disallowed origin");
    }

    @Test
    void doesNotEmitCorsHeadersForActuator() throws Exception {
        HttpResponse<String> response = options(port, "/actuator/health", "http://localhost:3000");
        assertFalse(response.headers().firstValue("Access-Control-Allow-Origin").isPresent(),
                "Actuator must stay CORS-free even when the REST API has CORS enabled");
    }
}
