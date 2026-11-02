package org.poscompiler.liverflow.query.rest;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.google.cloud.pubsub.v1.Subscriber;
import com.google.cloud.spring.pubsub.core.subscriber.PubSubSubscriberTemplate;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.poscompiler.liverflow.query.core.port.in.QueryDomainSummariesUseCase;
import org.poscompiler.liverflow.query.core.port.in.QueryPipelineEventUseCase;
import org.poscompiler.liverflow.query.core.port.in.QueryPipelineItemUseCase;
import org.poscompiler.liverflow.query.core.port.in.QueryPipelineRunUseCase;
import org.poscompiler.liverflow.shared.persistence.PipelineEventRepository;
import org.poscompiler.liverflow.shared.persistence.PipelineItemRepository;
import org.poscompiler.liverflow.shared.persistence.PipelineRunRepository;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.mongodb.core.MongoTemplate;

/**
 * Shared helpers for the REST controller test suites. Centralizes three concerns that
 * would otherwise be copy-pasted into every suite:
 *
 * <ul>
 *   <li>{@link StubbedCollaboratorsConfig} — stubs the autoconfigured
 *       {@code PubSubSubscriberTemplate} (so the registrar's startup call never crosses
 *       the network) AND the inbound query ports (Fase 6: the controllers now
 *       depend on {@link QueryPipelineRunUseCase}, {@link QueryPipelineItemUseCase},
 *       {@link QueryPipelineEventUseCase}, {@link QueryDomainSummariesUseCase} rather than
 *       the Mongo repositories + {@code MongoTemplate} directly). The {@code MongoTemplate}
 *       mock is kept as a {@code @Primary @Bean} safety net — some Spring Data autoconfigs
 *       still touch it when the test context boots, even though the controllers themselves
 *       no longer inject it (Fase 6 design D9).</li>
 *   <li>{@link #get(int, String)} / {@link #options(int, String, String)} — tiny JDK
 *       {@code HttpClient} helpers that avoid dragging in {@code TestRestTemplate} or
 *       {@code MockMvc}, which the corporate Artifactory serves truncated (see the
 *       Testing section of AGENTS.md).</li>
 * </ul>
 */
public final class PipelineRestTestSupport {

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private PipelineRestTestSupport() {
    }

    public static HttpResponse<String> get(int port, String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(30))
                .GET()
                .build();
        return CLIENT.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    public static HttpResponse<String> options(int port, String path, String origin) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(30))
                .header("Origin", origin)
                .header("Access-Control-Request-Method", "GET")
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .build();
        return CLIENT.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    @TestConfiguration
    public static class StubbedCollaboratorsConfig {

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
        MongoTemplate stubMongoTemplate() {
            // Safety net: controllers no longer inject MongoTemplate, but Spring Data's
            // autoconfig graph still hands it to downstream beans (GridFs etc.). The mock
            // keeps the context bootable without exercising the real Mongo stack.
            return mock(MongoTemplate.class);
        }

        // The three Spring Data repositories are kept as safety-net mocks because the
        // Fase 3 Mongo adapters still inject them in their constructors (for the typed
        // findById + findByStageAndMessageId operations). Controllers no longer touch
        // them directly — Fase 6 wires everything through the use-case ports above — but
        // the adapter beans in the context still require these repos to boot.

        @Bean
        @Primary
        PipelineRunRepository stubRunRepository() {
            return mock(PipelineRunRepository.class);
        }

        @Bean
        @Primary
        PipelineItemRepository stubItemRepository() {
            return mock(PipelineItemRepository.class);
        }

        @Bean
        @Primary
        PipelineEventRepository stubEventRepository() {
            return mock(PipelineEventRepository.class);
        }

        @Bean
        @Primary
        QueryPipelineRunUseCase stubRunUseCase() {
            return mock(QueryPipelineRunUseCase.class);
        }

        @Bean
        @Primary
        QueryPipelineItemUseCase stubItemUseCase() {
            return mock(QueryPipelineItemUseCase.class);
        }

        @Bean
        @Primary
        QueryPipelineEventUseCase stubEventUseCase() {
            return mock(QueryPipelineEventUseCase.class);
        }

        @Bean
        @Primary
        QueryDomainSummariesUseCase stubDomainSummariesUseCase() {
            return mock(QueryDomainSummariesUseCase.class);
        }
    }
}
