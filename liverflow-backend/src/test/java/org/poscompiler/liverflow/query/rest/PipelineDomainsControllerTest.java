package org.poscompiler.liverflow.query.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.poscompiler.liverflow.query.rest.PipelineRestTestSupport.get;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import java.net.http.HttpResponse;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.poscompiler.liverflow.query.core.port.in.QueryDomainSummariesUseCase;
import org.poscompiler.liverflow.shared.core.model.DomainRunCounters;
import org.poscompiler.liverflow.shared.core.model.DomainSummary;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * End-to-end REST tests for {@link PipelineDomainsController} ({@code GET /api/pipeline/domains}).
 */
@SpringBootTest(
        webEnvironment = RANDOM_PORT,
        properties = {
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
                        + "org.springframework.boot.data.mongodb.autoconfigure.DataMongoRepositoriesAutoConfiguration"
        }
)
@Import(PipelineRestTestSupport.StubbedCollaboratorsConfig.class)
class PipelineDomainsControllerTest {

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private QueryDomainSummariesUseCase useCase;

    @BeforeEach
    void resetMocks() {
        reset(useCase);
    }

    @Test
    void listsDomainsWithCountersAndCatalogMetadata() throws Exception {
        DomainSummary retail = new DomainSummary(
                "servicios-retail",
                "Servicios Retail",
                "Microservicios de compilación e ingesta de entidades POS hacia Enactor (entity-compiler).",
                List.of("exrates", "exchangerate", "user", "store"),
                List.of("estate-manager"),
                new DomainRunCounters(2, 18, 1, 21));
        when(useCase.listDomainSummaries()).thenReturn(List.of(retail));

        HttpResponse<String> response = get(port, "/api/pipeline/domains");

        assertEquals(200, response.statusCode());
        String body = response.body();
        assertTrue(body.contains("\"id\":\"servicios-retail\""));
        assertTrue(body.contains("\"name\":\"Servicios Retail\""));
        assertTrue(body.contains("\"entities\":[\"exrates\",\"exchangerate\",\"user\",\"store\"]"));
        assertTrue(body.contains("\"endpoints\":[\"estate-manager\"]"));
        assertTrue(body.contains("\"counters\":{\"inProgress\":2,\"completed\":18,\"failed\":1,\"total\":21}"));
        verify(useCase).listDomainSummaries();
    }

    @Test
    void listsDomainsWithZeroCountersWhenNoRunsExist() throws Exception {
        DomainSummary retail = new DomainSummary(
                "servicios-retail",
                "Servicios Retail",
                "Microservicios de compilación e ingesta de entidades POS hacia Enactor (entity-compiler).",
                List.of("exrates"),
                List.of("estate-manager"),
                DomainRunCounters.ZERO);
        when(useCase.listDomainSummaries()).thenReturn(List.of(retail));

        HttpResponse<String> response = get(port, "/api/pipeline/domains");

        assertEquals(200, response.statusCode());
        String body = response.body();
        assertTrue(body.contains("\"counters\":{\"inProgress\":0,\"completed\":0,\"failed\":0,\"total\":0}"));
    }
}
