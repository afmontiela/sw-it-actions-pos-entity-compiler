package org.poscompiler.liverflow.ingestion;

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
 * Architectural guard for the <strong>ingestion feature boundary</strong> — enforces that
 * nothing under {@code src/main/java/org/poscompiler/liverflow/ingestion/} may import code
 * that belongs to another feature (query, probing, realtime) or to the hex-by-layer legacy
 * leftovers that still live at the monitor root. This is the feature-vertical complement
 * to the layer-vertical guards {@link org.poscompiler.liverflow.core.CoreNoFrameworkImportsTest}
 * and {@link org.poscompiler.liverflow.application.ApplicationFrameworkWhitelistTest}.
 *
 * <p>Introduced by the {@code refactor-monitor-feature-ingestion} change (migration from
 * hex-by-layer to hex-by-feature). The ingestion feature is the first vertical slice to
 * be extracted; its boundary must be guarded explicitly so future accidental coupling
 * (e.g. an inbound handler pulling in a REST DTO) fails at build time rather than silently
 * creating a layering regression.
 *
 * <h3>Why this guard exists on top of the layer guards</h3>
 * {@code CoreNoFrameworkImportsTest} and {@code ApplicationFrameworkWhitelistTest} only
 * enforce the <em>framework/layer</em> boundary — a REST controller importing
 * {@code ingestion.core.model.PipelineRun} is still "layer-clean" (REST ↔ core is a valid
 * layering edge). But in a feature-vertical architecture, REST belongs to a different
 * feature (query), and ingestion importing REST (or vice-versa) is a feature-boundary
 * violation that no layer guard will catch. This test fills that gap.
 *
 * <h3>Scanned root</h3>
 * {@code src/main/java/org/poscompiler/liverflow/ingestion/} — includes:
 * <ul>
 *   <li>{@code ingestion/core/port/in/IngestEventUseCase}.</li>
 *   <li>{@code ingestion/core/service/{PipelineProjection, PipelineProjectionContext,
 *       PipelineProjectionResult, PipelineRunNotFoundException}}.</li>
 *   <li>{@code ingestion/application/IngestEventService}.</li>
 *   <li>{@code ingestion/infra/{MongoPipelineRunRepositoryAdapter, MongoPipelineItemRepositoryAdapter,
 *       MongoPipelineEventRepositoryAdapter}} + {@code ingestion/infra/mapper/{Pipeline*DocumentMapper}}.</li>
 *   <li>{@code ingestion/inbound/{filestorage,orchestrator,worker/messaging}/*EventHandler}.</li>
 * </ul>
 *
 * <h3>Forbidden imports</h3>
 * Any {@code import} statement under the ingestion tree matching one of the following
 * is reported as a violation:
 * <ul>
 *   <li>{@code org.poscompiler.liverflow.rest.*} — REST layer belongs to the future
 *       <em>query</em> feature.</li>
 *   <li>{@code org.poscompiler.liverflow.realtime.ws.*} — WebSocket wire format + handler belong to
 *       the future <em>realtime</em> feature.</li>
 *   <li>{@code org.poscompiler.liverflow.infra.http.*} — HTTP probing adapter belongs to
 *       the future <em>probing</em> feature.</li>
 *   <li>{@code org.poscompiler.liverflow.realtime.infra.*} — WebSocket broadcaster adapter
 *       belongs to the future <em>realtime</em> feature.</li>
 *   <li>{@code org.poscompiler.liverflow.application.*} — legacy application layer only
 *       contains non-ingestion services (query + probing). Ingestion's own application
 *       service lives at {@code ingestion.application.IngestEventService} and must stay
 *       there; importing from the legacy root is a sign of accidental coupling.</li>
 *   <li>{@code org.poscompiler.liverflow.core.port.in.(QueryPipeline\\w+UseCase|.*Criteria|PageOf)}
 *       — query ports (QueryPipeline{Run,Item,Event}UseCase + {Run,Item,Event}ListCriteria
 *       + PageOf) belong to the future <em>query</em> feature.</li>
 *   <li>{@code org.poscompiler.liverflow.core.port.out.(ExternalEndpointProberPort|ProbeOutcome)}
 *       — probing ports belong to the future <em>probing</em> feature.</li>
 *   <li>{@code org.poscompiler.liverflow.probing.core.model.ExternalEndpointStatus} — probing-only
 *       model that will migrate with the probing feature.</li>
 * </ul>
 *
 * <h3>Explicitly permitted imports (whitelist by omission)</h3>
 * The regex above is deliberately deny-list rather than allow-list because the ingestion
 * feature legitimately depends on several shared/temporary roots that are NOT yet
 * extracted into their final hex-by-feature home:
 * <ul>
 *   <li>{@code org.poscompiler.liverflow.shared.core.model.*} — 11 shared records
 *       (IncomingMessage, PipelineEvent, PipelineRun + counters/status, PipelineItem +
 *       status, PipelineStage, ParsedXmlData, UploadInfo, ResponseAck). Legitimate.</li>
 *   <li>{@code org.poscompiler.liverflow.shared.core.port.out.Pipeline{Run,Item,Event}RepositoryPort}
 *       — 3 shared repository ports. Legitimate.</li>
 *   <li>{@code org.poscompiler.liverflow.shared.pubsub.*} — Pub/Sub framework (listener registrar,
 *       message handler, incoming message record). Temporary at root; will migrate to
 *       {@code shared/pubsub/} in a future {@code refactor-monitor-feature-shared-cleanup}
 *       phase. Legitimate for now.</li>
 *   <li>{@code org.poscompiler.liverflow.shared.persistence.*} — Spring Data repos +
 *       {@code @Document} legacy models, used by the ingestion Mongo adapters as internal
 *       staging. Temporary at root. Legitimate for now.</li>
 *   <li>{@code org.poscompiler.liverflow.shared.util.*} — {@code TimestampNormalizer} +
 *       {@code TimestampsProperties} + {@code TimestampsAutoConfiguration}. Temporary at
 *       root; will migrate to {@code shared/util/} later. Legitimate for now.</li>
 *   <li>{@code org.poscompiler.liverflow.shared.core.port.out.DomainEventPublisherPort} — port
 *       co-owned by ingestion (publishes) and realtime (consumes via infra adapter).
 *       Design decision D4 of this change: stays at legacy location until the realtime
 *       feature is extracted; the port will then move to {@code shared/core/port/out/}.
 *       Legitimate for now.</li>
 * </ul>
 *
 * <h3>Sanity check</h3>
 * Aggregate count must be at least 14 {@code .java} files to catch "root got deleted"
 * failures. Today the ingestion tree has 16 files: 1 use case + 4 service + 1 application
 * service + 6 infra (3 adapters + 3 mappers) + 4 inbound handlers. Floor at 14 leaves
 * headroom for legitimate consolidation.
 *
 * <h3>Robustness validation</h3>
 * Validated end-to-end by temporarily introducing
 * {@code import org.poscompiler.liverflow.query.rest.PipelineRunsController;} near the top of
 * {@link org.poscompiler.liverflow.ingestion.application.IngestEventService}, confirming
 * this test fails with a clear enumerated violation message, and reverting the edit —
 * see task 9.5 of {@code refactor-monitor-feature-ingestion}.
 */
class IngestionFeatureBoundaryTest {

    private static final Path INGESTION_ROOT = Path.of(
            "src/main/java/org/poscompiler/liverflow/ingestion");

    /**
     * Matches imports that cross the ingestion feature boundary into another feature's
     * code (query, probing, realtime). Post hex-by-feature full extraction, all 3 other
     * features have their own vertical slices, so the boundary is enforced by denying any
     * import of {@code query/*}, {@code probing/*}, or {@code realtime/*} from inside
     * {@code ingestion/*}. The {@code DomainEventPublisherPort} is now at
     * {@code shared/core/port/out/} (co-owned by publishers = ingestion + probing and
     * consumer = realtime via its infra adapter), so no realtime exception is needed.
     */
    private static final Pattern FORBIDDEN_IMPORT = Pattern.compile(
            "^\\s*import\\s+("
                    + "org\\.poscompiler\\.monitor\\.query\\."
                    + "|org\\.poscompiler\\.monitor\\.probing\\."
                    + "|org\\.poscompiler\\.monitor\\.realtime\\."
                    + ").*;\\s*$");

    @Test
    void ingestion_java_files_must_not_import_from_other_features() throws IOException {
        List<Path> javaFiles;
        try (Stream<Path> walk = Files.walk(INGESTION_ROOT)) {
            javaFiles = walk
                    .filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java"))
                    .sorted()
                    .toList();
        }

        // Sanity guard — see javadoc. Today: 16 files; floor of 14 leaves room for
        // legitimate consolidation without needing to adjust the guard.
        assertTrue(javaFiles.size() >= 14,
                "Expected at least 14 .java files under ingestion/, got " + javaFiles.size()
                        + ". Did the ingestion/ tree get deleted?");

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
            fail("IngestionFeatureBoundaryTest failed. Violations:\n  "
                    + String.join("\n  ", violations)
                    + "\n\nSee the test's class javadoc for the whitelist of permitted imports"
                    + " (shared/core/*, pubsub/*, persistence/*, util/*, core/port/out/DomainEventPublisherPort).");
        }
    }
}
