package org.poscompiler.liverflow.query.rest;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.google.cloud.pubsub.v1.Subscriber;
import com.google.cloud.spring.pubsub.core.publisher.PubSubPublisherTemplate;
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
import org.poscompiler.liverflow.shared.core.port.out.PriceParserReadRepositoryPort;
import org.poscompiler.liverflow.shared.persistence.PipelineEventRepository;
import org.poscompiler.liverflow.shared.persistence.PipelineItemRepository;
import org.poscompiler.liverflow.shared.persistence.PipelineRunRepository;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.mongodb.core.MongoTemplate;

/**
 * Shared helpers for the REST controller test suites.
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

    public static HttpResponse<String> post(int port, String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(30))
                .POST(HttpRequest.BodyPublishers.noBody())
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

    public static HttpResponse<String> optionsWithMethod(int port, String path, String origin, String method) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(30))
                .header("Origin", origin)
                .header("Access-Control-Request-Method", method)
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
        PubSubPublisherTemplate stubPublisherTemplate() {
            return mock(PubSubPublisherTemplate.class);
        }

        @Bean
        @Primary
        MongoTemplate stubMongoTemplate() {
            return mock(MongoTemplate.class);
        }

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
        PriceParserReadRepositoryPort stubPriceParserReadRepository() {
            return mock(PriceParserReadRepositoryPort.class);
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
