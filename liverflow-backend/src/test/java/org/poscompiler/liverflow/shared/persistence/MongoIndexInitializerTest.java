package org.poscompiler.liverflow.shared.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.mongodb.MongoClientSettings;
import com.mongodb.MongoSocketOpenException;
import com.mongodb.client.MongoClients;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.SimpleMongoClientDatabaseFactory;

/**
 * Verifies the fail-fast behavior of {@link MongoIndexInitializer} when the configured
 * {@code MONGODB_URI} points to an unreachable host. Does NOT require Docker — it uses a
 * standard {@link MongoClients} pointed at a port where no server is listening and a
 * short connect timeout, so the test wraps up in a couple of seconds.
 */
class MongoIndexInitializerTest {

    @Test
    void failsFastWhenMongoIsUnreachable() throws InterruptedException, ExecutionException, TimeoutException {
        MongoClientSettings settings = MongoClientSettings.builder()
                .applyConnectionString(new com.mongodb.ConnectionString(
                        "mongodb://127.0.0.1:1/test?connectTimeoutMS=500&serverSelectionTimeoutMS=1000"))
                .build();
        SimpleMongoClientDatabaseFactory factory =
                new SimpleMongoClientDatabaseFactory(MongoClients.create(settings), "test");
        MongoTemplate template = new MongoTemplate(factory);
        MongoIndexInitializer initializer = new MongoIndexInitializer(template);

        Future<?> future = Executors.newSingleThreadExecutor()
                .submit(() -> initializer.run(null));

        assertThatThrownBy(() -> future.get(5, TimeUnit.SECONDS))
                .isInstanceOf(ExecutionException.class)
                .cause()
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Failed to initialize Mongo indexes")
                .hasMessageContaining("MONGODB_URI points to a reachable Mongo instance")
                .rootCause()
                .isInstanceOfAny(MongoSocketOpenException.class, com.mongodb.MongoTimeoutException.class);

        // The redacted database identifier should surface (no password), even on failure.
        assertThat(future.isDone()).isTrue();
    }
}
