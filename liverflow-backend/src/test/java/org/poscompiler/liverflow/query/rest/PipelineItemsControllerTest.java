package org.poscompiler.liverflow.query.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.poscompiler.liverflow.query.rest.PipelineRestTestSupport.get;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PipelineItemStatus;
import org.poscompiler.liverflow.query.core.port.in.QueryPipelineItemUseCase;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Verifies the {@link PipelineItemsController} path-regex workaround (see the
 * {@code {fileName:.+}} gotcha in AGENTS.md): a filename ending in {@code .xml} must
 * round-trip to the use case with the extension intact.
 *
 * <p>Fase 6 re-wiring: the controller now depends on {@link QueryPipelineItemUseCase};
 * the previous {@code PipelineItemRepository} dependency is gone. Tests stub the use case
 * directly.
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
    private QueryPipelineItemUseCase useCase;

    @BeforeEach
    void resetMocks() {
        reset(useCase);
    }

    @Test
    void preservesXmlExtensionInPathVariable() throws Exception {
        String fileName = "exchangeRate-abc.xml";
        PipelineItem item = sampleAcceptedItem(fileName, "cid", /* parsed */ null, /* responses */ List.of());
        when(useCase.findById(fileName)).thenReturn(Optional.of(item));

        HttpResponse<String> response = get(port, "/api/pipeline/items/" + fileName);

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"fileName\":\"" + fileName + "\""), response.body());
        verify(useCase).findById(fileName); // confirms the ".xml" wasn't truncated
    }

    @Test
    void returns404ForMissingItem() throws Exception {
        when(useCase.findById("gone.xml")).thenReturn(Optional.empty());

        HttpResponse<String> response = get(port, "/api/pipeline/items/gone.xml");

        assertEquals(404, response.statusCode());
        assertTrue(response.body().contains("\"error\":\"NOT_FOUND\""), response.body());
    }

    @Test
    void itemDetailExposesPointerEventIdsOnParsedAndResponses() throws Exception {
        String fileName = "exchangeRate-pointer.xml";
        String parsedHex = "6523abcde012345678901111";
        String responseHex = "6523abcde012345678902222";

        PipelineItem.Parsed parsed = new PipelineItem.Parsed(
                "parse-msg-1",
                /* moduleName */ null,
                Instant.parse("2026-10-13T10:04:00Z"),
                /* data */ java.util.Map.of(),
                parsedHex);

        PipelineItem.Response resp = new PipelineItem.Response(
                "resp-msg-1",
                Instant.parse("2026-10-13T10:05:00Z"),
                1,
                responseHex);

        PipelineItem item = sampleAcceptedItem(fileName, "cid-ptr", parsed, List.of(resp));
        when(useCase.findById(fileName)).thenReturn(Optional.of(item));

        HttpResponse<String> response = get(port, "/api/pipeline/items/" + fileName);

        assertEquals(200, response.statusCode());
        String body = response.body();
        assertTrue(body.contains("\"eventId\":\"" + parsedHex + "\""), body);
        assertTrue(body.contains("\"eventId\":\"" + responseHex + "\""), body);
    }

    @Test
    void itemDetailExposesNullPointerEventIdsForLegacyItem() throws Exception {
        String fileName = "exchangeRate-legacy.xml";

        PipelineItem.Parsed parsed = new PipelineItem.Parsed(
                "parse-msg-legacy",
                /* moduleName */ null,
                Instant.parse("2026-10-13T10:04:00Z"),
                /* data */ java.util.Map.of(),
                /* eventId */ null);

        PipelineItem.Response resp = new PipelineItem.Response(
                "resp-msg-legacy",
                Instant.parse("2026-10-13T10:05:00Z"),
                1,
                /* eventId */ null);

        PipelineItem item = sampleAcceptedItem(fileName, "cid-legacy", parsed, List.of(resp));
        when(useCase.findById(fileName)).thenReturn(Optional.of(item));

        HttpResponse<String> response = get(port, "/api/pipeline/items/" + fileName);

        assertEquals(200, response.statusCode());
        String body = response.body();
        // Both the parsed.eventId and the single response's eventId are serialized as null,
        // producing the sequence `"eventId":null` twice.
        int firstIdx = body.indexOf("\"eventId\":null");
        int secondIdx = body.indexOf("\"eventId\":null", firstIdx + 1);
        assertTrue(firstIdx >= 0 && secondIdx > firstIdx,
                "Expected two null eventId occurrences (parsed + response), got: " + body);
    }

    private static PipelineItem sampleAcceptedItem(String fileName,
                                                   String correlationId,
                                                   PipelineItem.Parsed parsed,
                                                   List<PipelineItem.Response> responses) {
        return new PipelineItem(
                fileName,
                correlationId,
                "exrates",
                parsed,
                responses,
                /* responseCount */ 1,
                PipelineItemStatus.ACCEPTED,
                Instant.parse("2026-10-13T10:05:00Z"));
    }
}
