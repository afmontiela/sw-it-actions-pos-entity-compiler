package org.poscompiler.monitor.application;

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
 * Architectural guard for the application layer — enforces the hex boundary one layer
 * above {@link org.poscompiler.monitor.core core}: <strong>nothing under
 * {@code src/main/java/org/poscompiler/monitor/application/} may import HTTP I/O, Mongo,
 * GCP Pub/Sub, Jackson's web serialization stack, Servlet, Spring Web, or infra packages
 * other than the two explicitly whitelisted</strong>.
 *
 * <p>Companion to {@link org.poscompiler.monitor.core.CoreNoFrameworkImportsTest} — same
 * JDK-only strategy (no ArchUnit dependency), separate class so a failure in one layer is
 * reported with a clear scoping message (see D1 of {@code refactor-monitor-hex-08-cleanup-verify}
 * design).
 *
 * <h3>Permitted imports (whitelist)</h3>
 * The following imports are legitimate orchestration/lifecycle plumbing and are
 * explicitly whitelisted (not matched by the forbidden regex below):
 * <ul>
 *   <li>Spring stereotypes & DI: {@code org.springframework.stereotype.{Service,Component}},
 *       {@code org.springframework.beans.factory.annotation.{Qualifier,Autowired}},
 *       {@code org.springframework.context.annotation.Primary}.</li>
 *   <li>Conditional registration: {@code org.springframework.boot.autoconfigure.condition.ConditionalOnProperty}.</li>
 *   <li>Scheduling: {@code org.springframework.scheduling.TaskScheduler} and sub-packages
 *       (note: {@code org.springframework.scheduling.annotation.Scheduled} is NOT used in
 *       the application layer — all scheduling is explicit via {@code TaskScheduler}).</li>
 *   <li>Lifecycle: {@code jakarta.annotation.{PostConstruct,PreDestroy}}.</li>
 *   <li>Logging: {@code org.slf4j.*}.</li>
 *   <li><strong>Infra, explicitly</strong>:
 *       {@code org.poscompiler.monitor.infra.http.ExternalHealthProperties} and
 *       {@code .ExternalHealthAutoConfiguration} — needed by
 *       {@link ProbeExternalEndpointService} to read the probing configuration and to
 *       reference the {@code TaskScheduler} bean name via its {@code SCHEDULER_BEAN_NAME}
 *       constant (see R5 of {@code refactor-monitor-hex-07-health-port} design). The
 *       {@code org\\.poscompiler\\.monitor\\.infra\\.} regex uses a negative lookahead to
 *       match any infra import that isn't one of these two.</li>
 *   <li><strong>Jackson 2.x databind, explicitly</strong>:
 *       {@code com.fasterxml.jackson.databind.{JsonNode,ObjectMapper}} — used by
 *       {@link IngestEventService} to parse the raw JSON payloads of GCS notifications,
 *       orchestrator commands, and worker-messaging responses before passing extracted
 *       fields (e.g. {@code size}, {@code md5Hash}, {@code acceptedCount}) into the pure
 *       {@code core.service.PipelineProjection}. This is read-only parsing (never
 *       serialization). A follow-up may extract this into a dedicated
 *       {@code core.port.out.PayloadParserPort} + infra adapter; today it stays here (see
 *       D2 of this change's design). Jackson remains forbidden in {@code core/}.</li>
 * </ul>
 *
 * <h3>Forbidden imports</h3>
 * Any {@code import} line matching the regex below is reported as a violation (one
 * entry per occurrence, with file path and line number). The regex covers:
 * <ul>
 *   <li>{@code java.net.http.*} — HTTP I/O belongs to {@code infra/http}.</li>
 *   <li>{@code com.google.*} — GCP SDK and Spring Cloud GCP starter belong to the
 *       Pub/Sub infra path.</li>
 *   <li>{@code com.mongodb.*}, {@code org.bson.*},
 *       {@code org.springframework.data.mongodb.*} — Mongo driver + Spring Data belong
 *       to {@code infra/mongo}.</li>
 *   <li>{@code tools.jackson.*} — Spring Boot 4.1 HTTP serialization stack belongs to
 *       {@code ws/} (wire formats) and {@code rest/} (DTOs). Jackson 2.x
 *       {@code com.fasterxml.jackson.databind} is explicitly whitelisted above for
 *       payload parsing.</li>
 *   <li>{@code jakarta.servlet.*} — belongs to {@code rest/}.</li>
 *   <li>{@code org.springframework.web.*} — Web MVC + WebSocket belong to
 *       {@code rest/}, {@code ws/}.</li>
 *   <li>{@code org.poscompiler.monitor.infra.*} except the two whitelisted classes.</li>
 * </ul>
 *
 * <h3>Sanity check</h3>
 * A sanity check guards against the "empty directory passes trivially" failure mode:
 * the test asserts at least 4 {@code .java} files were scanned. As of Fase 8 there are
 * 7 files (5 services + {@code ExternalHealthRegistry} + {@code ExternalHealthProbingDisabledLogger}).
 * A floor of 4 leaves headroom for legitimate future consolidation (e.g. merging two
 * query services) without the guard needing to be adjusted.
 *
 * <h3>Robustness validation</h3>
 * Validated end-to-end during Fase 8 by temporarily introducing
 * {@code import java.net.http.HttpClient;} in {@link IngestEventService}, confirming
 * this test fails with a clear enumerated violation message, and reverting the edit —
 * see task 2.6 of {@code refactor-monitor-hex-08-cleanup-verify}.
 */
class ApplicationFrameworkWhitelistTest {

    private static final Path APPLICATION_ROOT = Path.of(
            "src/main/java/org/poscompiler/monitor/application");

    /**
     * Matches forbidden framework imports. The {@code com.fasterxml.jackson.} branch is
     * absent on purpose — Jackson 2.x databind is whitelisted (see javadoc). The
     * {@code org.poscompiler.monitor.infra.} branch uses a negative lookahead to allow
     * the two whitelisted infra classes.
     */
    private static final Pattern FORBIDDEN_IMPORT = Pattern.compile(
            "^\\s*import\\s+("
                    + "java\\.net\\.http"
                    + "|com\\.google"
                    + "|com\\.mongodb"
                    + "|org\\.bson"
                    + "|org\\.springframework\\.data\\.mongodb"
                    + "|tools\\.jackson"
                    + "|jakarta\\.servlet"
                    + "|org\\.springframework\\.web"
                    + "|org\\.poscompiler\\.monitor\\.infra\\.(?!http\\.ExternalHealth(Properties|AutoConfiguration))"
                    + ")\\..+;\\s*$");

    @Test
    void application_java_files_must_only_import_whitelisted_framework_packages() throws IOException {
        List<Path> javaFiles;
        try (Stream<Path> walk = Files.walk(APPLICATION_ROOT)) {
            javaFiles = walk
                    .filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java"))
                    .sorted()
                    .toList();
        }

        // Sanity guard — see javadoc. As of Fase 8: 7 files (5 services + registry +
        // disabled logger). Floor of 4 leaves room for future consolidation.
        assertTrue(javaFiles.size() >= 4,
                "Expected at least 4 .java files under application/, got " + javaFiles.size()
                        + ". Did the application/ tree get deleted or substantially emptied?");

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
            fail("ApplicationFrameworkWhitelistTest failed. Violations:\n  "
                    + String.join("\n  ", violations)
                    + "\n\nSee the test's class javadoc for the whitelist of permitted imports.");
        }
    }
}
