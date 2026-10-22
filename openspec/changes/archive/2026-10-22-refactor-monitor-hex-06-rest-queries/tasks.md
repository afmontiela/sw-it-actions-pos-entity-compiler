# Tasks — Fase 6 · REST queries re-cableadas al core

Orden propuesto: construir el core primero (criteria + PageOf + puertos extendidos), después los services, después los adapters Mongo, después el REST (mappers + controllers), después los tests. Hace la refactor "bottom-up" para que al tocar el REST (lo visible) ya exista toda la plumbing.

## Grupo 1 — Core: tipos nuevos (`PageOf<T>`, 3 criteria records, excepción)

- [x] 1.1 Crear `core/port/in/PageOf.java` como `record PageOf<T>(List<T> items, long totalCount, int page, int pageSize)`. Javadoc explica relación con `rest.dto.PageResponse` (shape idéntico, direccionalidad opuesta). Normaliza `items == null → List.of()` en compact constructor, valida `totalCount >= 0`, `page >= 0`, `pageSize >= 1` (lanza `IllegalArgumentException` si no). Zero imports de framework.
- [x] 1.2 Crear `core/port/in/RunListCriteria.java` como `record RunListCriteria(PipelineRunStatus status, String entity, Instant from, Instant to, int page, int pageSize)`. Imports: `java.time.Instant`, `org.poscompiler.monitor.core.model.PipelineRunStatus`. Compact constructor normaliza `entity == null || entity.isBlank() ? null : entity`, `page = Math.max(0, page)`, `pageSize = Math.max(1, pageSize)`. Javadoc explica "campos nullable = sin filtro".
- [x] 1.3 Crear `core/port/in/ItemListCriteria.java` como `record ItemListCriteria(PipelineItemStatus status, int page, int pageSize)`. Imports: `org.poscompiler.monitor.core.model.PipelineItemStatus`. Compact constructor idéntico tratamiento de `page`/`pageSize`. Javadoc nota que el `correlationId` NO vive aquí (es argumento separado del método, identidad del run padre).
- [x] 1.4 Crear `core/port/in/EventListCriteria.java` como `record EventListCriteria(String correlationId, String listener, PipelineStage stage, Instant from, Instant to, int page, int pageSize)`. Imports: `java.time.Instant`, `org.poscompiler.monitor.core.model.PipelineStage`. Compact constructor:
  - Normaliza `correlationId` + `listener` (null si blank).
  - Normaliza `page` + `pageSize`.
  - **Valida invariante** "al menos uno": si `correlationId == null && listener == null && stage == null` → `throw new IllegalArgumentException("EventListCriteria requires at least one of: correlationId, listener, stage")`.
  - Javadoc apunta a decisión D5 del design (defense in depth).
- [x] 1.5 Crear `core/service/PipelineRunNotFoundException.java` como `public class PipelineRunNotFoundException extends RuntimeException` con constructor `public PipelineRunNotFoundException(String correlationId)` que setea mensaje `"Pipeline run not found: " + correlationId`, y getter `public String correlationId()`. Javadoc: "Lanzada por `QueryPipelineRunService.listItemsOfRun` cuando el run padre no existe. El REST adapter la mapea a 404 con shape `PipelineNotFoundException.forRun(cid)`."
- [x] 1.6 Verificar que `CoreNoFrameworkImportsTest` sigue en verde:
  - Shell desde raíz: `mvn -pl pos-entity-monitor -am test '"-Dtest=CoreNoFrameworkImportsTest"'`.
  - Confirmar `Tests run: 1, Failures: 0`.

## Grupo 2 — Core: extender los 3 use case ports

- [x] 2.1 Extender `core/port/in/QueryPipelineRunUseCase.java`:
  - Mantener `Optional<PipelineRun> findById(String correlationId)` existente.
  - Añadir `PageOf<PipelineRun> list(RunListCriteria criteria)`.
  - Añadir `PageOf<PipelineItem> listItemsOfRun(String correlationId, ItemListCriteria criteria) throws PipelineRunNotFoundException`.
  - Javadoc explícito: `listItemsOfRun` lanza la excepción cuando el run no existe (contratación del método). Imports: `PageOf`, `RunListCriteria`, `ItemListCriteria`, `PipelineItem`, `PipelineRunNotFoundException`.
- [x] 2.2 Confirmar que `core/port/in/QueryPipelineItemUseCase.java` NO necesita extensión en Fase 6 (solo `findById`). Añadir comentario `/* list operations live in QueryPipelineRunUseCase.listItemsOfRun — see Fase 6 design D1 */` opcional.
- [x] 2.3 Extender `core/port/in/QueryPipelineEventUseCase.java`:
  - Mantener `Optional<PipelineEvent> findById(String id)` existente.
  - Añadir `PageOf<PipelineEvent> list(EventListCriteria criteria)`.
  - Javadoc nota que el `EventListCriteria` auto-valida la invariante "al menos un filtro"; el use case NO re-valida.

## Grupo 3 — Core: extender los 3 outbound ports

- [x] 3.1 Extender `core/port/out/PipelineRunRepositoryPort.java`:
  - Añadir `PageOf<PipelineRun> findRuns(RunListCriteria criteria)`.
  - Javadoc describe la query equivalente ("sort por `lastEventAt DESC`, filtros opcionales por `status`/`entity`/`lastEventAt` within [from, to]").
- [x] 3.2 Extender `core/port/out/PipelineItemRepositoryPort.java`:
  - Añadir `PageOf<PipelineItem> findItemsByRun(String correlationId, ItemListCriteria criteria)`.
  - Javadoc describe la query ("filtro por `correlationId`, opcional por `status`, sort `fileName ASC`").
- [x] 3.3 Extender `core/port/out/PipelineEventRepositoryPort.java`:
  - Añadir `PageOf<PipelineEvent> findEvents(EventListCriteria criteria)`.
  - Javadoc describe la query ("filtros opcionales por los 5 campos, sort `publishTime ASC`").
- [x] 3.4 Compilar: `mvn -pl pos-entity-monitor -am compile`. Esperado: FAIL con "cannot find symbol" en los 3 adapters Mongo (`MongoPipelineXxxRepositoryAdapter`) porque implementan el port out pero no tienen el método nuevo. (OK — se cumple en Grupo 5.) **CONFIRMADO**: 3 errores "is not abstract and does not override abstract method findRuns/findItemsByRun/findEvents".

## Grupo 4 — Application: crear los 3 services

- [x] 4.1 Crear `application/QueryPipelineRunService.java`:
  - Anotación `@Service`.
  - Constructor-inject `PipelineRunRepositoryPort` + `PipelineItemRepositoryPort`.
  - `findById(cid) → runPort.findById(cid)`.
  - `list(criteria) → runPort.findRuns(criteria)`.
  - `listItemsOfRun(cid, criteria)`:
    1. Llama `runPort.findById(cid).orElseThrow(() -> new PipelineRunNotFoundException(cid))`.
    2. Devuelve `itemPort.findItemsByRun(cid, criteria)`.
  - Implementa `QueryPipelineRunUseCase`. Javadoc con decisión D6 del design.
- [x] 4.2 Crear `application/QueryPipelineItemService.java`:
  - Anotación `@Service`.
  - Constructor-inject `PipelineItemRepositoryPort`.
  - `findById(fileName) → itemPort.findById(fileName)`.
  - Implementa `QueryPipelineItemUseCase`.
- [x] 4.3 Crear `application/QueryPipelineEventService.java`:
  - Anotación `@Service`.
  - Constructor-inject `PipelineEventRepositoryPort`.
  - `findById(id) → eventPort.findById(id)`.
  - `list(criteria) → eventPort.findEvents(criteria)`.
  - Implementa `QueryPipelineEventUseCase`.

## Grupo 5 — Infra Mongo: implementar los 3 adapters extendidos

- [x] 5.1 Extender `infra/mongo/MongoPipelineRunRepositoryAdapter`:
  - Añadir campo `private final PipelineRestProperties` NO — el clamp vive en controller, el adapter solo usa el `pageSize` que recibe.
  - Nuevo `@Override public PageOf<PipelineRun> findRuns(RunListCriteria criteria)`:
    1. Construir `Query` dinámico con `Criteria.where(...)` para los 4 filtros opcionales (igual DSL que hoy en `PipelineRunsController.list`).
    2. Sort `Sort.by(Sort.Direction.DESC, "lastEventAt")`.
    3. Count con `mongoTemplate.count(Query.of(baseQuery).limit(-1).skip(-1), PipelineRun.class)` **ANTES** de aplicar paginación (byte-exact al patrón actual del controller).
    4. Aplicar `.skip(page * pageSize).limit(pageSize)` + ejecutar `mongoTemplate.find(...)` → `List<PipelineRun @Document>`.
    5. Traducir cada doc con el mapper `PipelineRunDocumentMapper.toCore(doc)` → `List<PipelineRun core>`.
    6. Devolver `new PageOf<>(coreList, totalCount, criteria.page(), criteria.pageSize())`.
  - Imports nuevos: `PageOf`, `RunListCriteria`.
- [x] 5.2 Extender `infra/mongo/MongoPipelineItemRepositoryAdapter`:
  - Nuevo `@Override public PageOf<PipelineItem> findItemsByRun(String correlationId, ItemListCriteria criteria)`:
    1. Query base: `Criteria.where("correlationId").is(correlationId)`.
    2. Añadir `criteria.status()` si no es null.
    3. Sort `Sort.by(Sort.Direction.ASC, "fileName")`.
    4. Count + find + paginación idéntico patrón.
    5. Mapear con `PipelineItemDocumentMapper.toCore(doc)`.
    6. Devolver `PageOf`.
- [x] 5.3 Extender `infra/mongo/MongoPipelineEventRepositoryAdapter`:
  - Nuevo `@Override public PageOf<PipelineEvent> findEvents(EventListCriteria criteria)`:
    1. Query con los 5 filtros opcionales (`correlationId`, `listener`, `stage` tipo → `.name()`, `publishTime >= from`, `publishTime <= to`).
    2. Sort `Sort.by(Sort.Direction.ASC, "publishTime")`.
    3. Count + find + paginación.
    4. Mapear con `PipelineEventDocumentMapper.toCore(doc)`.
    5. Devolver `PageOf`.
- [x] 5.4 Compilar: `mvn -pl pos-entity-monitor -am compile`. Esperado: BUILD SUCCESS. Si falla, revisar que los mappers `PipelineXxxDocumentMapper` tienen método `toCore(doc)` (de Fase 3; si no está, verificar nombre exacto como `toRun`/`toItem`/`toEvent`). **CONFIRMADO**: BUILD SUCCESS.

## Grupo 6 — REST: re-escribir los 3 mappers

- [x] 6.1 Reescribir `rest/mapper/PipelineRunMapper.java`:
  - Firma: `public PipelineRunResponse toResponse(org.poscompiler.monitor.core.model.PipelineRun run)`.
  - Zero import de `persistence.model.*`.
  - Mapeo campo a campo preservando el shape DTO byte-exact (correlationId, entity, status.name(), source, chunks, counters, timestamps).
  - `source.uploadEventId` / `.orchestratorEventId` ya son `String` hex en el core — copia directa.
  - El `status` del core (`PipelineRunStatus`) y del DTO coinciden en valores → `response.status = run.status().name()` (el DTO expone `String`).
- [x] 6.2 Reescribir `rest/mapper/PipelineItemMapper.java`:
  - Firma: `public PipelineItemResponse toResponse(org.poscompiler.monitor.core.model.PipelineItem item)`.
  - Zero import de `persistence.model.*`.
  - Mapeo campo a campo preservando el shape DTO byte-exact.
  - `responses[*].eventId` + `parsed.eventId` ya son `String` hex — copia directa.
- [x] 6.3 Reescribir `rest/mapper/PipelineEventMapper.java`:
  - Firma: `public PipelineEventResponse toResponse(org.poscompiler.monitor.core.model.PipelineEvent event)`.
  - Zero import de `persistence.model.*`.
  - Mapeo campo a campo preservando el shape DTO byte-exact.
  - `_id` ya es `String` hex en el core — copia directa.
- [x] 6.4 Audit: `rg "org\.poscompiler\.monitor\.persistence\.model" pos-entity-monitor/src/main/java/org/poscompiler/monitor/rest/` debe devolver **cero matches**. Si queda alguno, es un controller/mapper que todavía apunta al legacy. (Se completará tras Grupo 7, cuando los controllers queden limpios.)

## Grupo 7 — REST: re-escribir los 3 controllers

- [x] 7.1 Reescribir `rest/PipelineRunsController.java`:
  - Field-inject (via constructor): `QueryPipelineRunUseCase useCase`, `PipelineRunMapper runMapper`, `PipelineItemMapper itemMapper`, `PipelineRestProperties properties`.
  - **Eliminar** inject de: `MongoTemplate`, `PipelineRunRepository`, `PipelineItemRepository`.
  - Endpoint `GET /runs`:
    1. Parsear `status` (null → null; `PipelineRunStatus.valueOf(raw.toUpperCase())` + catch `IllegalArgumentException` → rethrow con mensaje "Invalid run status: '...'. Expected one of: UPLOADED, DISPATCHED, ...").
    2. Clamp `pageSize = Math.min(properties.maxPageSize(), Math.max(1, rawPageSize == null ? properties.defaultPageSize() : rawPageSize))`.
    3. Build `RunListCriteria(status, entity, from, to, page, pageSize)`.
    4. `PageOf<PipelineRun> result = useCase.list(criteria)`.
    5. Build `PageResponse<PipelineRunResponse>` mapeando `result.items().stream().map(runMapper::toResponse).toList()` + metadata.
  - Endpoint `GET /runs/{cid}`:
    1. `useCase.findById(cid).orElseThrow(() -> PipelineNotFoundException.forRun(cid))`.
    2. `runMapper.toResponse(run)`.
  - Endpoint `GET /runs/{cid}/items`:
    1. Parsear `status` (`PipelineItemStatus`).
    2. Clamp `pageSize`.
    3. Build `ItemListCriteria(status, page, pageSize)`.
    4. `PageOf<PipelineItem> result = useCase.listItemsOfRun(cid, criteria)` — captura `PipelineRunNotFoundException` → `PipelineNotFoundException.forRun(cid)`.
    5. Build `PageResponse`.
  - Helper privado `parseRunStatus(String raw) → PipelineRunStatus | null` + `parseItemStatus(String raw) → PipelineItemStatus | null`.
  - Zero import de: `MongoTemplate`, `Criteria`, `Query`, `persistence.*`.
- [x] 7.2 Reescribir `rest/PipelineItemsController.java`:
  - Field-inject: `QueryPipelineItemUseCase useCase`, `PipelineItemMapper mapper`.
  - Eliminar inject de: `PipelineItemRepository`.
  - Endpoint `GET /items/{fileName:.+}`:
    1. `useCase.findById(fileName).orElseThrow(() -> PipelineNotFoundException.forItem(fileName))`.
    2. `mapper.toResponse(item)`.
- [x] 7.3 Reescribir `rest/PipelineEventsController.java`:
  - Field-inject: `QueryPipelineEventUseCase useCase`, `PipelineEventMapper mapper`, `PipelineRestProperties properties`.
  - Eliminar inject de: `MongoTemplate`, `PipelineEventRepository`.
  - Endpoint `GET /events`:
    1. Validar inline "al menos un filtro" con mensaje byte-exact: `if (correlationId == null && (listener == null || listener.isBlank()) && stage == null) throw new IllegalArgumentException("At least one filter is required: correlationId, listener, or stage")`.
    2. Parsear `stage` (null → null; `PipelineStage.valueOf(raw.toUpperCase())` + catch → "Invalid stage: ...").
    3. Clamp `pageSize`.
    4. Build `EventListCriteria(correlationId, listener, stage, from, to, page, pageSize)` — el compact constructor re-valida pero no se llega si el controller ya validó.
    5. `PageOf<PipelineEvent> result = useCase.list(criteria)`.
    6. Build `PageResponse`.
  - Endpoint `GET /events/{id}`:
    1. Validar `ObjectId.isValid(hex)` + lanzar `IllegalArgumentException("Invalid eventId: ...")` si no.
    2. `useCase.findById(hex).orElseThrow(() -> PipelineNotFoundException.forEvent(hex))`.
    3. `mapper.toResponse(event)`.
- [x] 7.4 Extender `rest/GlobalExceptionHandler.java` (si todavía no cubre):
  - `@ExceptionHandler(PipelineRunNotFoundException.class)` → responde 404 con shape idéntico a `PipelineNotFoundException.forRun(cid)`.
  - (Alternativa: capturar en el controller y re-tirar `PipelineNotFoundException.forRun(cid)`. Decidir en implementación según simplicidad.) **Decidido**: alternativa (inline catch en `PipelineRunsController.itemsOfRun`). Zero cambios al `GlobalExceptionHandler`.
- [x] 7.5 Compilar: `mvn -pl pos-entity-monitor -am compile`. Esperado: BUILD SUCCESS. **CONFIRMADO**.
- [x] 7.6 Audit: `rg "import.*MongoTemplate" pos-entity-monitor/src/main/java/org/poscompiler/monitor/rest/` debe devolver cero. `rg "import.*persistence\." pos-entity-monitor/src/main/java/org/poscompiler/monitor/rest/` debe devolver cero. **CONFIRMADO**: zero matches.

## Grupo 8 — Tests: ajustar los 4 test suites del REST

- [x] 8.1 Reescribir `test/rest/PipelineRestTestSupport.java` → `StubbedCollaboratorsConfig`:
  - Reemplazar beans mock de `PipelineRunRepository` + `PipelineItemRepository` + `PipelineEventRepository` + `MongoTemplate` custom por:
    - `@Primary @Bean public QueryPipelineRunUseCase runUseCase() { return mock(QueryPipelineRunUseCase.class); }`
    - `@Primary @Bean public QueryPipelineItemUseCase itemUseCase() { return mock(QueryPipelineItemUseCase.class); }`
    - `@Primary @Bean public QueryPipelineEventUseCase eventUseCase() { return mock(QueryPipelineEventUseCase.class); }`
  - Mantener `MongoTemplate` mock `@Primary` como safety net (ver design D9).
  - Las 3 exclusiones de autoconfig de Mongo (`MongoAutoConfiguration`, `DataMongoAutoConfiguration`, `DataMongoRepositoriesAutoConfiguration`) se mantienen.
- [x] 8.2 Reescribir `test/rest/PipelineRunsControllerTest.java`:
  - Reemplazar `@Autowired PipelineRunRepository runRepository` + `PipelineItemRepository itemRepository` + `MongoTemplate mongoTemplate` por `@Autowired QueryPipelineRunUseCase useCase`.
  - Reescribir setup: `when(useCase.list(any(RunListCriteria.class))).thenReturn(new PageOf<>(List.of(sampleCoreRun(...)), 1L, 0, 10))`.
  - Reescribir `sampleRun(...)` → `sampleCoreRun(...)` que devuelve `core.model.PipelineRun` (record) en vez de `persistence.model.PipelineRun`.
  - Reescribir todos los asserts de JSON byte-exact (deberían pasar sin cambio porque el DTO shape no cambia).
  - Pin extra: `ArgumentCaptor<RunListCriteria> captor = ArgumentCaptor.forClass(RunListCriteria.class); verify(useCase).list(captor.capture()); assertEquals(10, captor.getValue().pageSize())` (demuestra que el controller construye el criteria con los valores correctos).
- [x] 8.3 Reescribir `test/rest/PipelineItemsControllerTest.java`:
  - Reemplazar inject de repo por `@Autowired QueryPipelineItemUseCase useCase`.
  - `when(useCase.findById("file.xml")).thenReturn(Optional.of(sampleCoreItem(...)))`.
  - Asserts byte-exact.
- [x] 8.4 Reescribir `test/rest/PipelineEventsControllerTest.java`:
  - Reemplazar inject por `@Autowired QueryPipelineEventUseCase useCase`.
  - `when(useCase.list(any(EventListCriteria.class))).thenReturn(...)`.
  - Asserts byte-exact incluyendo el 400 "At least one filter is required: ...".
- [x] 8.5 Reescribir `test/rest/PipelineMappersTest.java`:
  - Reemplazar las muestras de `persistence.model.PipelineRun/Item/Event` por constructores de record del core.
  - Asserts byte-exact sobre los `PipelineRunResponse` / `PipelineItemResponse` / `PipelineEventResponse` resultantes.

## Grupo 9 — Tests opcionales del core (buena cobertura)

- [x] 9.1 Crear `test/core/port/in/PageOfTest.java` (~5 tests):
  - `rejectsNegativeTotalCount` — compact constructor valida.
  - `rejectsNegativePage` — ídem.
  - `rejectsZeroPageSize` + `rejectsNegativePageSize` — ídem.
  - `normalizesNullItemsToEmptyList` — ídem.
  - `preservesItemsOrdering` — contrato básico.
- [x] 9.2 Crear `test/core/port/in/EventListCriteriaTest.java` (~8 tests):
  - `acceptsCorrelationIdOnly` — invariante OK con solo cid.
  - `acceptsListenerOnly` — OK con solo listener.
  - `acceptsStageOnly` — OK con solo stage.
  - `acceptsAllFilters` — OK con los 3.
  - `rejectsEmptyFilters` — lanza con mensaje byte-exact.
  - `rejectsBlankListenerAndNullOthers` — "" o "   " cuenta como null.
  - `normalizesPageToZero` — `-1 → 0`.
  - `normalizesPageSizeToOne` — `0 → 1`.
- [x] 9.3 Crear `test/application/QueryPipelineRunServiceTest.java` (~10 tests, puro Mockito sin contexto Spring):
  - `findByIdDelegatesToPort`.
  - `findByIdReturnsEmptyWhenPortReturnsEmpty`.
  - `listDelegatesToPort`.
  - `listPassesCriteriaUnchanged` — `ArgumentCaptor<RunListCriteria>`.
  - `listItemsOfRunDelegatesWhenRunExists`.
  - `listItemsOfRunThrowsWhenRunMissing` — verifica mensaje de la excepción.
  - `listItemsOfRunDoesNotCallItemPortWhenRunMissing` — `verify(itemPort, never()).findItemsByRun(any(), any())`.

## Grupo 10 — Verificación integral

- [x] 10.1 Build completo: desde la raíz `& "C:\Program Files\JetBrains\IntelliJ IDEA 2026.1\plugins\maven\lib\maven3\bin\mvn.cmd" -pl pos-entity-monitor -am clean package`. Esperado: BUILD SUCCESS, ~297-305 tests + 8 skipped (Testcontainers sin Docker). **CONFIRMADO**: BUILD SUCCESS · 315 tests · 0 failures · 8 skipped (pre-Fase-6 era 294, +21 nuevos del Grupo 9).
- [x] 10.2 Guard arquitectónico: `mvn -pl pos-entity-monitor -am test '"-Dtest=CoreNoFrameworkImportsTest"'`. Esperado: 1 test, verde. **CONFIRMADO**: 1/1.
- [x] 10.3 Suites del REST: `mvn -pl pos-entity-monitor -am test '"-Dtest=PipelineRunsControllerTest,PipelineItemsControllerTest,PipelineEventsControllerTest,PipelineMappersTest"'`. Esperado: 24+ tests, todos verdes, asserts byte-exact de JSON preservados. **CONFIRMADO**: 24/24 (9+4+6+5).
- [x] 10.4 Suites del application nuevo: `mvn -pl pos-entity-monitor -am test '"-Dtest=QueryPipelineRunServiceTest,PageOfTest,EventListCriteriaTest"'`. Esperado: ~23 tests, verdes. **CONFIRMADO**: 21/21 (7+6+8).
- [x] 10.5 Suites del ingest no deben haber regresado: `mvn -pl pos-entity-monitor -am test '"-Dtest=IngestEventServiceBroadcastTest,IngestEventServiceLogTest"'`. Esperado: ~15 tests, verdes (zero toque en Fase 6). **CONFIRMADO**: 15/15 (10+5).
- [x] 10.6 Suite integración WebSocket: `mvn -pl pos-entity-monitor -am test '"-Dtest=PipelineWebSocketIntegrationTest"'`. Esperado: 6 tests, verdes. **CONFIRMADO**: 6/6.
- [x] 10.7 Grep de limpieza final en el REST:
  - `rg "MongoTemplate" pos-entity-monitor/src/main/java/org/poscompiler/monitor/rest/` → **cero matches** en controllers. **CONFIRMADO** (único match es un comentario javadoc en `PipelineRunsController` que dice "zero MongoTemplate" — no un import).
  - `rg "import.*persistence\." pos-entity-monitor/src/main/java/org/poscompiler/monitor/rest/` → cero matches. **CONFIRMADO**.
  - `rg "Criteria\.where" pos-entity-monitor/src/main/java/org/poscompiler/monitor/rest/` → cero matches. **CONFIRMADO**.
  - `rg "import.*Criteria" pos-entity-monitor/src/main/java/org/poscompiler/monitor/rest/` → cero matches de `org.springframework.data.mongodb.core.query.Criteria` (los únicos matches son del core: `RunListCriteria`, `ItemListCriteria`, `EventListCriteria` — correctos). **CONFIRMADO**.
- [x] 10.8 Grep de distribución correcta de criteria:
  - `rg "import.*RunListCriteria" pos-entity-monitor/src/main/java/` → debe matchear: `rest/PipelineRunsController`, `application/QueryPipelineRunService`, `infra/mongo/MongoPipelineRunRepositoryAdapter`, `core/port/in/QueryPipelineRunUseCase`, `core/port/out/PipelineRunRepositoryPort` (≥5 matches). **CONFIRMADO**: 4 imports explícitos + 1 uso same-package (`QueryPipelineRunUseCase`) = 5 archivos consumidores correctos.
- [x] 10.9 OpenSpec validation: desde raíz `npx openspec validate refactor-monitor-hex-06-rest-queries --strict`. Esperado: `✓ Complete`. **CONFIRMADO**: "Change 'refactor-monitor-hex-06-rest-queries' is valid".
- [x] 10.10 OpenSpec listing: `npx openspec list` debe mostrar el change con estado completo.

## Grupo 11 — Documentación de la fase

- [x] 11.1 Añadir sección "Verificación" al final de `proposal.md` con:
  - Resultado numérico del build (`BUILD SUCCESS`, N tests + 8 skipped).
  - Confirmación de los 4 greps del grupo 10.7 (zero matches).
  - Diff resumido de LOC: pre vs. post por archivo.
  - Confirmación de pins byte-exact: `PipelineChangeEventTest 7/7`, `ExternalHealthEventTest 6/6`, `PipelineWebSocketIntegrationTest 6/6`, `IngestEventServiceBroadcastTest 10/10`, `PipelineRunsControllerTest 9/9`, `PipelineEventsControllerTest 6/6`, `PipelineItemsControllerTest 4/4`, `PipelineMappersTest 5/5`.
  - Confirmación de `✓ Complete` en `openspec validate --strict`.
- [x] 11.2 Marcar todas las tareas de `tasks.md` como completas.
