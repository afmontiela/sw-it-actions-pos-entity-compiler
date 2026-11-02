package org.poscompiler.liverflow.core;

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
 * Architectural guard — enforces the central invariant of the hexagonal refactor:
 * <strong>nothing under {@code src/main/java/org/poscompiler/liverflow/core/} may import
 * Spring, Mongo, GCP Pub/Sub, Jackson, Spring Web, or Jakarta Servlet packages</strong>.
 *
 * <p>Implemented with pure JDK (no ArchUnit dependency — see design D6 of
 * {@code refactor-monitor-hex-01-core-model}). Walks every {@code .java} file under the
 * {@code core/} package, scans for violating {@code import} statements with a single
 * regex, and fails the test with an aggregated enumeration of all violations found (not
 * just the first one, so one run surfaces every regression).
 *
 * <p>A sanity check guards against the "empty directory passes trivially" failure mode:
 * the test asserts that at least 15 {@code .java} files were scanned (the minimum
 * expected after Fase 1: 7 model + 4 port/out + 4 port/in = 15). If someone accidentally
 * deletes the {@code core/} tree, {@code Files.walk} would return zero files and the
 * violation scan would pass with zero matches — the sanity check catches that.
 *
 * <p>Robustness of the guard itself was validated end-to-end by temporarily introducing a
 * forbidden import (`import org.springframework.stereotype.Component;` in
 * {@code core/model/PipelineStage.java}), confirming the test fails with the expected
 * enumeration, and reverting — see task 5.4 of this change.
 */
class CoreNoFrameworkImportsTest {

    /**
     * All {@code core/} roots to scan post hex-by-feature full extraction. Each root is
     * checked independently; aggregated violations are reported together. Non-existent
     * roots are tolerated (the aggregate floor below guards against accidental deletion
     * of any single tree).
     *
     * <p>Order matters only for cosmetics (determinism of the aggregated violation list):
     * roots are visited in list order and files within each root are sorted alphabetically.
     */
    private static final List<Path> CORE_ROOTS = List.of(
            Path.of("src/main/java/org/poscompiler/liverflow/shared/core"),
            Path.of("src/main/java/org/poscompiler/liverflow/ingestion/core"),
            Path.of("src/main/java/org/poscompiler/liverflow/query/core"),
            Path.of("src/main/java/org/poscompiler/liverflow/probing/core"),
            Path.of("src/main/java/org/poscompiler/liverflow/realtime/core"));

    private static final Pattern FORBIDDEN_IMPORT = Pattern.compile(
            "^\\s*import\\s+("
                    + "org\\.springframework\\.data\\.mongodb"
                    + "|org\\.springframework\\.web"
                    + "|org\\.springframework"
                    + "|com\\.google"
                    + "|com\\.mongodb"
                    + "|org\\.bson"
                    + "|com\\.fasterxml\\.jackson"
                    + "|tools\\.jackson"
                    + "|jakarta\\.servlet"
                    + ")\\..+;\\s*$");

    @Test
    void core_java_files_must_not_import_framework_packages() throws IOException {
        List<Path> javaFiles = new ArrayList<>();
        for (Path root : CORE_ROOTS) {
            if (!Files.exists(root)) {
                continue;
            }
            try (Stream<Path> walk = Files.walk(root)) {
                walk.filter(Files::isRegularFile)
                        .filter(p -> p.toString().endsWith(".java"))
                        .sorted()
                        .forEach(javaFiles::add);
            }
        }

        // Sanity guard — see javadoc. Floor at 16 for ~30 current files across 5 roots.
        assertTrue(javaFiles.size() >= 16,
                "Expected at least 16 .java files across core/ roots, got " + javaFiles.size()
                        + ". Did one of the core/ trees get deleted? Scanned roots: " + CORE_ROOTS);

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
            fail("CoreNoFrameworkImportsTest failed. Violations:\n  "
                    + String.join("\n  ", violations));
        }
    }
}
