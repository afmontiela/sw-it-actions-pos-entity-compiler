package org.poscompiler.monitor.rest;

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

import org.poscompiler.monitor.persistence.PipelineEventRepository;
import org.poscompiler.monitor.persistence.PipelineItemRepository;
import org.poscompiler.monitor.persistence.PipelineRunRepository;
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
 *       the network) AND the persistence collaborators ({@code MongoTemplate} + the three
 *       repositories). Using {@code @MockitoBean} on {@code MongoTemplate} directly fails
 *       at startup because Spring Data creates the auto-configured repository beans
 *       against it before test code can stub {@code getConverter()}; providing the mock
 *       as a {@code @Primary @Bean} in a {@code @TestConfiguration} short-circuits the
 *       entire auto-wiring chain cleanly.</li>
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
    }
}
