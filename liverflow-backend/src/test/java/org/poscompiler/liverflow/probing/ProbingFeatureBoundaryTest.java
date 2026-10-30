package org.poscompiler.liverflow.probing;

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
 * Architectural guard for the <strong>probing feature boundary</strong> — enforces that
 * nothing under {@code src/main/java/org/poscompiler/liverflow/probing/} may import code
 * from other features (ingestion, query, realtime).
 *
 * <p>Probing is the most isolated feature: it has its own {@code core/model/ExternalEndpointStatus},
 * its own {@code core/port/out/{ExternalEndpointProberPort, ProbeOutcome}}, 3 application
 * beans (prober service + registry + disabled logger), and 3 infra beans (HTTP adapter +
 * properties + autoconfiguration). It does NOT depend on any shared repository ports.
 * The only legitimate cross-feature consumer of probing state is realtime (which reads
 * {@code ExternalHealthRegistry} to broadcast snapshots via WebSocket) — but that's
 * realtime importing probing, NOT probing importing realtime.
 */
class ProbingFeatureBoundaryTest {

    private static final Path PROBING_ROOT = Path.of(
            "src/main/java/org/poscompiler/liverflow/probing");

    private static final Pattern FORBIDDEN_IMPORT = Pattern.compile(
            "^\\s*import\\s+("
                    + "org\\.poscompiler\\.monitor\\.ingestion\\."
                    + "|org\\.poscompiler\\.monitor\\.query\\."
                    + "|org\\.poscompiler\\.monitor\\.realtime\\."
                    + ").*;\\s*$");

    @Test
    void probing_java_files_must_not_import_from_other_features() throws IOException {
        List<Path> javaFiles;
        try (Stream<Path> walk = Files.walk(PROBING_ROOT)) {
            javaFiles = walk
                    .filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java"))
                    .sorted()
                    .toList();
        }

        // Sanity guard — today: 1 model + 2 port/out + 3 application + 3 infra = 9 files.
        // Floor of 6 leaves room for consolidation.
        assertTrue(javaFiles.size() >= 6,
                "Expected at least 6 .java files under probing/, got " + javaFiles.size()
                        + ". Did the probing/ tree get deleted?");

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
            fail("ProbingFeatureBoundaryTest failed. Violations:\n  "
                    + String.join("\n  ", violations)
                    + "\n\nProbing is the most isolated feature; it may only import shared/* and framework.");
        }
    }
}
