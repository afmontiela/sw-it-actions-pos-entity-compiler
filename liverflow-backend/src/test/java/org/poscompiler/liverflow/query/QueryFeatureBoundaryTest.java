package org.poscompiler.liverflow.query;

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
 * Architectural guard for the <strong>query feature boundary</strong> — enforces that
 * nothing under {@code src/main/java/org/poscompiler/liverflow/query/} may import code
 * that belongs to another feature (ingestion, probing, realtime).
 *
 * <p>Pattern analogous to {@link org.poscompiler.liverflow.ingestion.IngestionFeatureBoundaryTest}
 * but inverted: query reads from Mongo (via the shared repository ports whose adapters
 * live in ingestion); it NEVER writes nor publishes domain events. Permitted imports (by
 * omission) are: {@code shared/*}, {@code java.*}, Spring Web + REST stereotypes, Jackson
 * annotations.
 */
class QueryFeatureBoundaryTest {

    private static final Path QUERY_ROOT = Path.of(
            "src/main/java/org/poscompiler/liverflow/query");

    private static final Pattern FORBIDDEN_IMPORT = Pattern.compile(
            "^\\s*import\\s+("
                    + "org\\.poscompiler\\.monitor\\.ingestion\\."
                    + "|org\\.poscompiler\\.monitor\\.probing\\."
                    + "|org\\.poscompiler\\.monitor\\.realtime\\."
                    + ").*;\\s*$");

    @Test
    void query_java_files_must_not_import_from_other_features() throws IOException {
        List<Path> javaFiles;
        try (Stream<Path> walk = Files.walk(QUERY_ROOT)) {
            javaFiles = walk
                    .filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java"))
                    .sorted()
                    .toList();
        }

        // Sanity guard — today: 3 use cases + 3 app services + 16 rest = 22 files.
        // Floor of 14 leaves room for consolidation.
        assertTrue(javaFiles.size() >= 14,
                "Expected at least 14 .java files under query/, got " + javaFiles.size()
                        + ". Did the query/ tree get deleted?");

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
            fail("QueryFeatureBoundaryTest failed. Violations:\n  "
                    + String.join("\n  ", violations)
                    + "\n\nQuery may only import from shared/* and framework packages.");
        }
    }
}
