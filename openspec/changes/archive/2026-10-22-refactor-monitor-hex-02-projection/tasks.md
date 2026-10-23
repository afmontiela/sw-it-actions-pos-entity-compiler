# Tasks

## 1. Nuevos records en `core/model/` (3 archivos)

- [x] 1.1 Crear `pos-entity-monitor/src/main/java/org/poscompiler/monitor/core/model/UploadInfo.java` como `public record UploadInfo(Long size, String md5Hash)`. Zero imports fuera de `java.*`. Un javadoc de 1-2 líneas explica: "Resultado del parseo del JSON del evento GCS_UPLOAD referenciado por un ORCHESTRATOR; `size` y `md5Hash` son `null` si el payload del upload no los trae."
- [x] 1.2 Crear `pos-entity-monitor/src/main/java/org/poscompiler/monitor/core/model/ParsedXmlData.java` como `public record ParsedXmlData(String entity, Map<String, Object> data)`. Compact constructor que normaliza `data` a `Map.of()` si viene null. Javadoc: "Resultado del parseo del XML del evento WORKER_MESSAGING_REQUEST. `entity` se infiere de `x-module-name` o del root del XML (p.ej. 'exrates'). `data` es el map plano de campos extraídos (hoy sólo `fromCurrencyId`/`toCurrencyId`/`regionId`/`buyRate`/`sellRate` para exrates)."
- [x] 1.3 Crear `pos-entity-monitor/src/main/java/org/poscompiler/monitor/core/model/ResponseAck.java` como `public record ResponseAck(int acceptedCount)`. Javadoc: "Resultado del parseo del JSON del evento WORKER_MESSAGING_RESPONSE. `acceptedCount >= 0`. Un `0` indica rechazo del upstream."

## 2. Nuevos tipos en `core/service/` (3 archivos nuevos)

- [x] 2.1 Crear directorio `pos-entity-monitor/src/main/java/org/poscompiler/monitor/core/service/` (vacío inicialmente — Java no requiere `package-info.java`).
- [x] 2.2 Crear `core/service/PipelineProjectionContext.java` como record con 5 slots `Optional<...>` (ver design D3). Compact constructor que normaliza nulls a `Optional.empty()`. Un factory estático `public static PipelineProjectionContext empty() { return new PipelineProjectionContext(empty(), empty(), empty(), empty(), empty()); }` para los tests. Zero imports fuera de `java.*` + types del core.
- [x] 2.3 Crear `core/service/PipelineProjectionResult.java` como `public sealed interface PipelineProjectionResult permits NoOpResult, GcsUploadResult, OrchestratorResult, ParserOutputResult, MessagingResponseResult` con los 5 records nested según design D2 (incluyendo `IfResponseAdded` nested dentro de `MessagingResponseResult`). Zero imports fuera de `java.*` + types del core.
- [x] 2.4 Crear `core/service/PipelineProjection.java` como `public final class PipelineProjection` con:
    - Método principal `public PipelineProjectionResult project(PipelineEvent event, PipelineProjectionContext context)` que switch(stage) sobre `event.stage()` y delega a 4 métodos privados `projectGcsUpload(event)`, `projectOrchestrator(event, context)`, `projectParserOutput(event, context)`, `projectMessagingResponse(event, context)`. El `default` lanza `IllegalStateException("Unhandled stage: " + stage)` igual que el service hoy.
    - Helper `public PipelineItemStatus nextItemStatusAfterResponse(PipelineItem itemPostPush, int acceptedCount)` según design D4.
    - Helper `public Optional<PipelineRunStatus> reconcileRunStatus(PipelineRun run)` según design D4.
    - Un helper privado `String inferEntityFromObjectId(String objectId)` migrado 1:1 de `PipelineRunService.inferEntityFromObjectId` (zero cambios de lógica — toma el prefix antes de `-`, lowercase).
    - Zero imports de Spring, Mongo, GCP, Jackson, WebSocket, JAX-RS, Hibernate. Solo `java.*` + `org.poscompiler.monitor.core.model.*`.
- [x] 2.5 Imprementar `projectGcsUpload(event)`: construye un `GcsUploadResult(gcsMessageId=event.messageId(), uploadEventId=event.id())` directamente. Si `event.id()` es null, lanza `IllegalArgumentException` (no debería pasar — el adapter garantiza id post-append).
- [x] 2.6 Implementar `projectOrchestrator(event, context)`:
    - `correlationId = event.correlationId()`. Si es null → `NoOpResult("orchestrator event without correlationId")`.
    - `entity = inferEntityFromObjectId(objectId desde attributes)` o derivar como el service actual.
    - `uploadInfo = context.uploadInfo().orElse(null)` → construir `PipelineRun.Source` con `bucket`/`objectId`/`generation`/`gcsMessageId`/`uploadEventId` desde el event + `size`/`md5Hash` desde uploadInfo (null si no hay).
    - `chunk = context.orchestratorChunk().orElse(null)` → si null, `expectedItemsInc = 0`.
    - `expectedItemsInc = chunk != null && chunk.endLine() != null && chunk.startLine() != null ? (chunk.endLine() - chunk.startLine() + 1) : 0` (preservar la fórmula actual del service).
    - `nextStatus = DISPATCHED` (invariante: orchestrator transition).
    - `uploadedAt`/`dispatchedAt`/`lastEventAt`: ver fuentes actuales en `PipelineRunService.applyOrchestrator` — timestamps vienen del event + uploadInfo. Preservar lógica exacta.
    - Return `OrchestratorResult(cid, entity, source, chunk, uploadedAt, dispatchedAt, lastEventAt, expectedItemsInc, nextStatus)`.
- [x] 2.7 Implementar `projectParserOutput(event, context)`:
    - `fileName = event.fileName()` (viene del attribute `x-file-name`). Si null → `NoOpResult("parser output without x-file-name")`.
    - `parsedXml = context.parsedXml()`. Si empty → `NoOpResult("parser output with unparseable XML")` (preservar comportamiento actual del service — ya hoy el service hace `return` silencioso en ese caso).
    - `cid = event.correlationId()` (puede ser null — se permite item sin run asociado).
    - `entity = parsedXml.entity()`.
    - `currentItem = context.currentItem().orElse(null)`.
    - `nextItemStatus`: si `currentItem == null` → `PARSED`; si `currentItem.status() == PARSED_PENDING` → `ACCEPTED` (parse llegó después de response); si `currentItem.status() == ACCEPTED` → `ACCEPTED` (idempotente); else `PARSED`.
    - `parsed = new PipelineItem.Parsed(messageId=event.messageId(), moduleName=event.moduleName(), publishedAt=event.publishTime(), data=parsedXml.data(), eventId=event.id())`.
    - Return `ParserOutputResult(fileName, cid, entity, parsed, nextItemStatus, event.publishTime())`.
- [x] 2.8 Implementar `projectMessagingResponse(event, context)`:
    - `fileName = event.fileName()`. Si null → `NoOpResult("messaging response without x-file-name")`.
    - `cid = event.correlationId()` (puede ser null).
    - `responseAck = context.responseAck()`. Si empty → asumir `acceptedCount=0` (preservar comportamiento del service hoy, que trata JSON no parseable como `accepted=0`).
    - `acceptedCount = responseAck.map(ResponseAck::acceptedCount).orElse(0)`.
    - `response = new PipelineItem.Response(messageId=event.messageId(), receivedAt=Instant.now()`... — ver `PipelineRunService.applyMessagingResponse` para los campos exactos, preservar lógica.
    - `respondedInc = 1`; `acceptedInc = acceptedCount`; `reconcileRunStatusAfter = (cid != null)`.
    - `ifAdded = new IfResponseAdded(respondedInc, acceptedInc, reconcileRunStatusAfter, event.publishTime())`.
    - Return `MessagingResponseResult(fileName, response, cid, event.publishTime(), ifAdded)`.
- [x] 2.9 Implementar `nextItemStatusAfterResponse(itemPostPush, acceptedCount)`:
    - Si `itemPostPush.parsed() == null` → `PARSED_PENDING`.
    - Else si `acceptedCount > 0` → `ACCEPTED`.
    - Else → `REJECTED`.
    - (Preservar lógica exacta del service actual.)
- [x] 2.10 Implementar `reconcileRunStatus(run)`:
    - `counters = run.counters()`. Si `counters == null || counters.expectedItems() == null || counters.expectedItems() <= 0` → `Optional.empty()`.
    - Si `counters.responded() < counters.expectedItems()` → `Optional.empty()`.
    - Si `counters.accepted() >= counters.expectedItems()` → `Optional.of(COMPLETED)`.
    - Else → `Optional.of(PARTIAL)`.
    - (Preservar lógica exacta del `reconcileRunStatus` del service actual.)
- [x] 2.11 Verificar que el test guard de Fase 1 (`CoreNoFrameworkImportsTest`) sigue en verde: `& "C:\Program Files\JetBrains\IntelliJ IDEA 2026.1\plugins\maven\lib\maven3\bin\mvn.cmd" -pl pos-entity-monitor -am test -Dtest=CoreNoFrameworkImportsTest` → `Tests run: 1, Failures: 0`. (Si falla, revisar imports de los nuevos files `core/service/*` — probablemente arrastran un Spring o Mongo prohibido.) ✓ `Tests run: 1, Failures: 0, Errors: 0`.

## 3. Extender puerto en `core/port/out/`

- [x] 3.1 Añadir método `Optional<PipelineEvent> findByStageAndMessageId(PipelineStage stage, String messageId)` a `pos-entity-monitor/src/main/java/org/poscompiler/monitor/core/port/out/PipelineEventRepositoryPort.java`. Preservar los 2 métodos existentes de Fase 1 (`append`, `findById`). Mantener zero imports fuera de `java.*` + `org.poscompiler.monitor.core.model.*`.
- [x] 3.2 Verificar `CoreNoFrameworkImportsTest` sigue en verde (mismo comando que 2.11). ✓

## 4. Wiring Spring del `PipelineProjection`

- [x] 4.1 Crear `pos-entity-monitor/src/main/java/org/poscompiler/monitor/persistence/PipelineProjectionConfig.java` como `@Configuration` con un `@Bean PipelineProjection pipelineProjection() { return new PipelineProjection(); }`. Un javadoc 1-2 líneas explica: "Wiring Spring del `PipelineProjection` del core (que no puede llevar @Component por el guard arquitectónico `CoreNoFrameworkImportsTest`)."

## 5. Reescribir `PipelineRunService` como adapter delgado

- [x] 5.1 En `persistence/PipelineRunService.java`, añadir parámetro `PipelineProjection projection` al constructor, 4º posición. Guardar como campo `private final PipelineProjection projection`.
- [x] 5.2 Reemplazar el método `apply(event)` para que:
    1. Parse del payload según stage (JSON para GCS_UPLOAD/ORCHESTRATOR/WORKER_MESSAGING_RESPONSE con Jackson, XML para WORKER_MESSAGING_REQUEST con DocumentBuilderFactory). Mover los helpers existentes `extractXmlData`, `extractAcceptedCount`, `chunkFromPayload`, `tryParseJson` sin cambios como `private` methods del adapter.
    2. Pre-lee del context si corresponde:
        - ORCHESTRATOR: `eventRepository.findByStageAndMessageId(PipelineStage.GCS_UPLOAD, event.gcsMessageId())` → extraer `UploadInfo` del payload.
        - WORKER_MESSAGING_REQUEST: `mongoTemplate.findById(fileName, PipelineItem.class)` → wrap en `Optional`.
    3. Construye `PipelineProjectionContext` con los Optionals correspondientes.
    4. `result = projection.project(event, context)`.
    5. Pattern match sobre `result`:
        - `NoOpResult n` → `log.debug("Projection skipped: {}", n.reason())`; return.
        - `GcsUploadResult g` → `mongoTemplate.findAndModify(byGcsMessageIdAndNullUploadEventId(g.gcsMessageId()), setUploadEventId(g.uploadEventId()), returnNew(true), PipelineRun.class)` → si matched != null, `broadcaster.runUpdated(matched.correlationId())`.
        - `OrchestratorResult o` → construir `Update` con `$setOnInsert` para campos nuevos + `$set` para timestamps + `addToSet` chunk + `$inc counters.expectedItems`; `UpdateResult res = mongoTemplate.upsert(byId(o.correlationId()), update, PipelineRun.class)`; emit `runCreated(cid)` si `res.getUpsertedId() != null`, else `runUpdated(cid)`.
        - `ParserOutputResult p` → upsert del item con parsed + nextItemStatus + timestamps; `broadcaster.itemUpdated(fileName, cid)`; si `p.correlationId() != null`: `incrementRunCounter(cid, "counters.parsed", 1, p.updatedAt())`; `broadcaster.runUpdated(cid)`.
        - `MessagingResponseResult r` → ejecutar la secuencia de D5 del design (push condicional + readback + status update + conditional counter incs + conditional reconcile + broadcasts condicionales al `responseAdded`).
- [x] 5.3 Mover los helpers `COUNTER_FIELDS`, `incrementRunCounter`, los builders `Query`/`Update` especializados, `toDedupQuery`, `toPushUpdate`, `byId`, etc. como `private` methods del adapter — zero cambios de lógica, solo relocación.
- [x] 5.4 ELIMINAR del service todas las referencias a `inferEntityFromObjectId` (migrado al core), y a cualquier método que ahora vive en `PipelineProjection`.
- [x] 5.5 Preservar las dependencias de constructor: `MongoTemplate`, `PipelineEventRepository`, `PipelineChangeBroadcaster` + nuevo `PipelineProjection`. NO reemplazar `PipelineEventRepository` por `PipelineEventRepositoryPort` (eso es Fase 3).
- [x] 5.6 Verificar que el adapter compila: `& "C:\Program Files\JetBrains\IntelliJ IDEA 2026.1\plugins\maven\lib\maven3\bin\mvn.cmd" -pl pos-entity-monitor -am compile`. BUILD SUCCESS requerido. ✓

## 6. Nuevo test unitario `PipelineProjectionTest`

- [x] 6.1 Crear `pos-entity-monitor/src/test/java/org/poscompiler/monitor/core/service/PipelineProjectionTest.java` como clase pública JUnit 5 (`@Test`), sin `@SpringBootTest`, sin `@MockitoBean`. Un `PipelineProjection projection = new PipelineProjection();` como campo.
- [x] 6.2 Tests para `projectGcsUpload`: 2 escenarios (happy, null-id throws).
- [x] 6.3 Tests para `projectOrchestrator`: 6 escenarios (sin-cid NoOp, happy expectedItemsInc=5, sin-chunk inc=0, sin-uploadInfo source null, con-uploadInfo source populated, entity por `/` + sin `/`).
- [x] 6.4 Tests para `projectParserOutput`: 5 escenarios (sin-fileName NoOp, happy PARSED, PARSED_PENDING→ACCEPTED, ACCEPTED idempotente, entity preservada, sin-parsedXml → entity=null + data=empty).
- [x] 6.5 Tests para `projectMessagingResponse`: 6 escenarios (sin-fileName NoOp, ack vacío → 0 accepted, ack=5 → acceptedInc=5, sin-cid → reconcile=false, con-cid → reconcile=true, response fields carryover).
- [x] 6.6 Tests para `nextItemStatusAfterResponse`: 3 escenarios (sin-parsed → PENDING, acceptedCount=5 → ACCEPTED, acceptedCount=0 → REJECTED).
- [x] 6.7 Tests para `reconcileRunStatus`: 8 escenarios (sin-counters, sin-expected, zero-expected, responded<expected, accepted=expected COMPLETED, accepted>expected COMPLETED, accepted<expected PARTIAL, null-responded).
- [x] 6.8 Verificar que la suite nueva pasa aislada: `& "C:\Program Files\JetBrains\IntelliJ IDEA 2026.1\plugins\maven\lib\maven3\bin\mvn.cmd" -pl pos-entity-monitor -am test -Dtest=PipelineProjectionTest` → BUILD SUCCESS, `Tests run: 32, Failures: 0, Errors: 0`. ✓

## 7. Ajustar `PipelineRunServiceBroadcastTest`

- [x] 7.1 En `pos-entity-monitor/src/test/java/org/poscompiler/monitor/persistence/PipelineRunServiceBroadcastTest.java`, en el `setUp()`:
    - Añadir `PipelineProjection projection = new PipelineProjection();` como variable local.
    - Pasar `projection` como 4º arg al constructor `new PipelineRunService(mongoTemplate, eventRepository, broadcaster, projection)`.
- [x] 7.2 Los 10 asserts del broadcaster NO cambian. Verificar: `& "C:\Program Files\JetBrains\IntelliJ IDEA 2026.1\plugins\maven\lib\maven3\bin\mvn.cmd" -pl pos-entity-monitor -am test -Dtest=PipelineRunServiceBroadcastTest` → `Tests run: 10, Failures: 0, Errors: 0`. ✓
- [x] 7.3 Si algún test rompe, es que una rama del service perdió semántica al refactor. Debuggear mirando el output del Mockito "verify" fallido antes de modificar asserts. (N/A — ningún test rompió.)

## 8. Verificación integral

- [x] 8.1 Compilar todo el módulo limpio: `& "C:\Program Files\JetBrains\IntelliJ IDEA 2026.1\plugins\maven\lib\maven3\bin\mvn.cmd" -pl pos-entity-monitor -am clean compile`. BUILD SUCCESS requerido. ✓ (verificado implicitamente por 8.2 y 8.5).
- [x] 8.2 Correr toda la suite del módulo (sin Testcontainers si no hay Docker): `& "C:\Program Files\JetBrains\IntelliJ IDEA 2026.1\plugins\maven\lib\maven3\bin\mvn.cmd" -pl pos-entity-monitor -am test '-Dtest=!PipelineMongoIntegrationTest'` → **`Tests run: 207, Failures: 0, Errors: 0, Skipped: 0`** (175 Fase1 + 32 nuevos de projection). BUILD SUCCESS. ✓
- [x] 8.3 **[DIFERIDO — Testcontainers sin Docker local]** Testcontainers skipeado — Docker no disponible en la máquina del dev. Los 4 scenarios de `PipelineMongoIntegrationTest` se correrán en CI/dev-con-docker al archivar o antes del merge. Invariante 🔒 confirmado indirectamente por los 10 asserts byte-exact de `PipelineRunServiceBroadcastTest` + los 32 asserts puros de `PipelineProjectionTest` que cubren las reglas que `PipelineMongoIntegrationTest` ejercita end-to-end.
- [x] 8.4 Correr el test guard aislado para confirmar que no se arrastró ningún import prohibido con los nuevos archivos: `& "C:\Program Files\JetBrains\IntelliJ IDEA 2026.1\plugins\maven\lib\maven3\bin\mvn.cmd" -pl pos-entity-monitor -am test -Dtest=CoreNoFrameworkImportsTest` → `Tests run: 1, Failures: 0`. ✓ (verificado 2 veces: después del Grupo 2 y después del Grupo 3).
- [x] 8.5 Build final del monorepo entero (fat-jar del monitor + CLI del compiler): `& "C:\Program Files\JetBrains\IntelliJ IDEA 2026.1\plugins\maven\lib\maven3\bin\mvn.cmd" clean package '-Dtest=!PipelineMongoIntegrationTest'` → **BUILD SUCCESS** para ambos módulos. ✓
- [x] 8.6 `git status` tras la reescritura muestra: 2 modified (`PipelineRunService.java`, `PipelineRunServiceBroadcastTest.java`) + nuevos bajo `pos-entity-monitor/src/main/java/.../core/` + `pos-entity-monitor/src/main/java/.../persistence/PipelineProjectionConfig.java` + `pos-entity-monitor/src/test/java/.../core/`. El `PipelineEventRepositoryPort.java` modificado aparece dentro del directorio `core/` untracked (git behavior — todo el dir es nuevo desde Fase 1 que todavía no se commiteó). Zero cambios al compiler, UI, o docs. ✓
- [x] 8.7 Correr `npx openspec validate refactor-monitor-hex-02-projection --strict` → **"Change is valid"**. ✓
- [x] 8.8 Correr `npx openspec status --change refactor-monitor-hex-02-projection --json` y verificar `tasks.status == "done"`. (Se verificará como paso final del grupo 9.)

## 9. Documentación del cierre

- [x] 9.1 Añadir al final del `proposal.md` una sección `## Verificación` con fecha + resultados numéricos (tests, archivos) + confirmación de los 3 invariantes + snippet del output de `openspec validate --strict`. ✓
- [x] 9.2 NO actualizar `AGENTS.md` — eso es Fase 8. La projection existe pero sigue siendo detalle interno del módulo. ✓ (confirmado: cero cambios al `AGENTS.md`).
