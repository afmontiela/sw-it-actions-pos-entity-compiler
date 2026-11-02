package org.poscompiler.liverflow.realtime;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Architectural guard for the <strong>realtime feature boundary</strong> — enforces that
 * nothing under {@code src/main/java/org/poscompiler/liverflow/realtime/} may import code
 * from the ingestion or query features. Realtime IS allowed to import from
 * {@code probing/*} for one specific reason: the external-health snapshot broadcast reads
 * {@code probing.application.ExternalHealthRegistry} + {@code probing.core.model.ExternalEndpointStatus}
 * so the broadcaster can send a snapshot frame to a client that just subscribed to the
 * {@code external-health} topic. This is a legitimate ONE-WAY coupling (realtime observes
 * probing's state; probing never knows realtime exists).
 *
 * <p>Realtime owns: {@code infra/} (the WebSocket broadcaster adapter + session registry
 * which implements the shared {@code DomainEventPublisherPort}) and {@code ws/} (the
 * WebSocket handler, config, interceptor, properties, and 3 wire-format records). The
 * {@code DomainEventPublisherPort} previously co-located here was moved to
 * {@code shared/core/port/out/} when it became clear that both ingestion and probing
 * publish to it (one-to-many fan-out of events).
 */
class RealtimeFeatureBoundaryTest {

    private static final Path REALTIME_ROOT = Path.of(
            "src/main/java/org/poscompiler/liverflow/realtime");

    private static final Pattern FORBIDDEN_IMPORT = Pattern.compile(
            "^\\s*import\\s+("
                    + "org\\.poscompiler\\.monitor\\.ingestion\\."
                    + "|org\\.poscompiler\\.monitor\\.query\\."
                    + ").*;\\s*$");

    @Test
    void realtime_java_files_must_not_import_from_other_features() throws IOException {
        List<Path> javaFiles;
        try (Stream<Path> walk = Files.walk(REALTIME_ROOT)) {
            javaFiles = walk
                    .filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java"))
                    .sorted()
                    .toList();
        }

        // Sanity guard — today: 2 infra + 8 ws (PipelineRestProperties moved to shared) = 10 files.
        // Floor of 8 leaves room for consolidation.
        assertTrue(javaFiles.size() >= 8,
                "Expected at least 8 .java files under realtime/, got " + javaFiles.size()
                        + ". Did the realtime/ tree get deleted?");

        List<String> violations = new ArrayList<>();
        for (Path javaFile : javaFiles) {
            String[] lines = Files.readString(javaFile).split("\\r?\\n", -1);
            for (int i = 0; i < lines.length; i++) {
                Matcher m = FORBIDDEN_IMPORT.matcher(lines[i]);
                if (m.matches()) {
                    Path relative = Path.of(".").toAbsolutePath().normalize()
                            .relativize(javaFile.toAbsolutePath().normalize());
                    violations.add(relative + ":" + (i + 1) + " -> " + lines[i].trim());
                }
            }
        }

        if (!violations.isEmpty()) {
            fail("RealtimeFeatureBoundaryTest failed. Violations:\n  "
                    + String.join("\n  ", violations)
                    + "\n\nRealtime may import shared/* and probing/* (for external-health snapshot), but not ingestion/* or query/*.");
        }
    }
}
