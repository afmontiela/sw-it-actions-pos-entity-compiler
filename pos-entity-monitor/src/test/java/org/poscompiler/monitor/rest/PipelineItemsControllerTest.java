package org.poscompiler.monitor.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.poscompiler.monitor.rest.PipelineRestTestSupport.get;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.poscompiler.monitor.persistence.PipelineItemRepository;
import org.poscompiler.monitor.persistence.model.PipelineItem;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Verifies the {@link PipelineItemsController} path-regex workaround (see the
 * {@code {fileName:.+}} gotcha in AGENTS.md): a filename ending in {@code .xml} must
 * round-trip to the repository with the extension intact.
 */
@SpringBootTest(
        webEnvironment = RANDOM_PORT,
        properties = {
                "GCP_PROJECT_ID=test-project",
                "GCS_UPLOAD_SUBSCRIPTION_ID=test-sub",
                "ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID=test-orch-exrates",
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
class PipelineItemsControllerTest {

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private PipelineItemRepository itemRepository;

    @BeforeEach
    void resetMocks() {
        reset(itemRepository);
    }

    @Test
    void preservesXmlExtensionInPathVariable() throws Exception {
        String fileName = "exchangeRate-abc.xml";
        PipelineItem item = new PipelineItem();
        item.setFileName(fileName);
        item.setCorrelationId("cid");
        item.setEntity("exrates");
        item.setStatus(PipelineItem.Status.ACCEPTED);
        item.setResponseCount(1);
        item.setUpdatedAt(Instant.parse("2026-10-13T10:05:00Z"));
        when(itemRepository.findById(fileName)).thenReturn(Optional.of(item));

        HttpResponse<String> response = get(port, "/api/pipeline/items/" + fileName);

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"fileName\":\"" + fileName + "\""), response.body());
        verify(itemRepository).findById(fileName); // confirms the ".xml" wasn't truncated
    }

    @Test
    void returns404ForMissingItem() throws Exception {
        when(itemRepository.findById("gone.xml")).thenReturn(Optional.empty());

        HttpResponse<String> response = get(port, "/api/pipeline/items/gone.xml");

        assertEquals(404, response.statusCode());
        assertTrue(response.body().contains("\"error\":\"NOT_FOUND\""), response.body());
    }
}
