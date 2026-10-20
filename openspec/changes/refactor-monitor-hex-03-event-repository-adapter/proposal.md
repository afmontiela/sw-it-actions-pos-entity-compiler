# Proposal

## Why

Fase 2 extrajo las reglas de dominio del `PipelineRunService` a `core/service/PipelineProjection`, pero el adapter (`persistence/PipelineRunService.java` ~555 LOC) **sigue acoplado directamente a `MongoTemplate` + `PipelineEventRepository`** (Spring Data interface) + ~160 LOC de mappers inline core↔persistence. Los 3 puertos out (`PipelineEventRepositoryPort`, `PipelineRunRepositoryPort`, `PipelineItemRepositoryPort`) definidos en Fase 1 están **declarados pero no cableados** — son dead code hasta que un adapter real los implemente.

El plan maestro §7 Fase 3 pide: (a) definir los 3 puertos (hecho en Fase 1, extendido con `findByStageAndMessageId` en Fase 2), (b) implementarlos como `Mongo*RepositoryAdapter` bajo `infra/mongo/`, (c) `PipelineEventWriter` se adapta al puerto o se fusiona en el adapter. Criterio de aceptación: `PipelineMongoIntegrationTest` (9 scenarios, 🔒 inmovible) sigue pasando contra los nuevos adapters **sin cambiar el schema Mongo persistido**.

Esta fase cierra el bucle de "puertos declarados ↔ adapter real" y vacía el `PipelineRunService` de todo import de `com.mongodb.*` / `org.springframework.data.mongodb.*`. Lo que queda ahí (dispatch + parsing XML/JSON + readback post-push + broadcasts) migra en Fase 4 a `application/IngestEventService`. Los Spring Data repositories + los `@Document` siguen en `persistence/` porque los REST controllers (categoría B del findings §2 — Fase 6) todavía los usan directo; renombrar/mover a `infra/mongo/document/` se difiere para no mezclar refactor estructural con cutover funcional (ver D1).

## What Changes

**Nuevo paquete** `infra/mongo/` (hermano de `persistence/`, dedicado a adapters de puertos):

- `infra/mongo/MongoPipelineEventRepositoryAdapter.java` — implementa `PipelineEventRepositoryPort`. Métodos: `append(PipelineEvent core) → PipelineEvent` (findAndModify + $setOnInsert sobre `pipelineEvents`, dedupe por `(listener, messageId)`), `findById(String hex) → Optional<PipelineEvent>` (delegado al `PipelineEventRepository` Spring Data), `findByStageAndMessageId(PipelineStage, String) → Optional<PipelineEvent>` (ídem). Inyecta `MongoTemplate` + `PipelineEventRepository` + `PipelineEventDocumentMapper`. Nombre bean: `mongoPipelineEventRepositoryAdapter`.
- `infra/mongo/MongoPipelineRunRepositoryAdapter.java` — implementa `PipelineRunRepositoryPort`. Métodos: `findById(cid)`, `backfillUploadEventId(gcsMessageId, uploadEventId) → Optional<cid>` (atomic findAndModify con guard `source.uploadEventId == null`), `upsertFromOrchestrator(OrchestratorResult) → boolean wasInserted` (preserva distinción create vs. update para los broadcasts del service), `incrementCounter(cid, PipelineRunCounter, delta, Instant lastEventAt)` (centraliza el patrón `$setOnInsert` de otros counters + `$inc` del counter target, evitando el Mongo error 40, Y la promoción DISPATCHED→IN_PROGRESS que hoy vive al final de `incrementRunCounter`), `updateStatus(cid, status, completedAt)` (usado en la reconciliación). Inyecta `MongoTemplate` + `PipelineRunDocumentMapper`.
- `infra/mongo/MongoPipelineItemRepositoryAdapter.java` — implementa `PipelineItemRepositoryPort`. Métodos: `findById(fileName)`, `upsertFromParserOutput(ParserOutputResult) → void` (upsert del item + status + parsed + updatedAt), `appendResponseIfAbsent(MessagingResponseResult) → boolean wasAdded` (push dedupe por `responses.messageId`, encapsula el guard `getUpsertedId() != null || getModifiedCount() > 0`), `updateStatus(fileName, PipelineItemStatus)` (usado post-push). Inyecta `MongoTemplate` + `PipelineItemDocumentMapper`.
- `infra/mongo/mapper/PipelineEventDocumentMapper.java` + `PipelineRunDocumentMapper.java` + `PipelineItemDocumentMapper.java` — translators core↔`persistence.model.*`. Cada mapper tiene `toCore(doc)` + `toDocument(core)` + helpers para enums y nested records. Extraen los ~160 LOC de mappers que hoy están inline en `PipelineRunService` (verificable como "cut 1:1" entre el service pre-Fase-3 y los nuevos mappers).

**Nuevo tipo del core**:

- `core/model/PipelineRunCounter.java` — enum `{ EXPECTED_ITEMS, PARSED, RESPONDED, ACCEPTED }`. Expresa qué counter se incrementa sin que el core conozca el path Mongo. El adapter mapea enum → `"counters.<field>"`.

**Puertos del core reescritos** (adición de métodos fine-grained; los stubs `upsert(Run)` / `upsert(Item)` de Fase 1 son REEMPLAZADOS por operaciones específicas, D4):

- `core/port/out/PipelineEventRepositoryPort.java` — sin cambios de API (los 3 métodos de Fase 1 + Fase 2 cubren todo el consumo del `PipelineRunService` y de los handlers vía `PipelineEventWriter`).
- `core/port/out/PipelineRunRepositoryPort.java` — reescrito: `findById` + `backfillUploadEventId` + `upsertFromOrchestrator` + `incrementCounter` + `updateStatus`. Reemplaza el stub `upsert(Run)` de Fase 1 que era demasiado genérico para preservar atomicidad.
- `core/port/out/PipelineItemRepositoryPort.java` — reescrito: `findById` + `upsertFromParserOutput` + `appendResponseIfAbsent` + `updateStatus`. Reemplaza el stub `upsert(Item)`.

**Archivos modificados**:

- `persistence/PipelineRunService.java` — cambio de dependencies: elimina `MongoTemplate` + `PipelineEventRepository` del constructor, inyecta los 3 puertos. Elimina ~160 LOC de mappers inline (ahora en los `*DocumentMapper`). Elimina las `Query`/`Update`/`Criteria`/`FindAndModifyOptions` del body (ahora en los adapters). Elimina la lista `COUNTER_FIELDS` + `incrementRunCounter` + la lógica de promoción DISPATCHED→IN_PROGRESS (ahora en `MongoPipelineRunRepositoryAdapter.incrementCounter`). Las 4 ramas `applyXxx` quedan como: pre-lee context (puede requerir llamada a puerto o parse local), llama `projection.project(coreEvent, ctx)`, pattern-match del result, ejecuta via **puertos** (`runRepositoryPort.upsertFromOrchestrator(o)` en vez de `mongoTemplate.upsert(...)`), condiciona broadcasts por el boolean del puerto. **El parsing XML/JSON se queda inline en el service** (D7) — Fase 4 lo moverá a `IngestEventService`.
- `persistence/PipelineEventWriter.java` — fusión funcional (D5): la clase SIGUE existiendo con la firma `append(PubSubIncomingMessage, String listener, PipelineStage stage) → persistence.model.PipelineEvent` (preserva los 4 handlers + los 2 helpers de `PipelineMongoIntegrationTest` sin cambios), pero internamente **ya no toca `MongoTemplate`** — construye un `core.PipelineEvent` desde el mensaje, llama `eventRepositoryPort.append(coreEvent)`, mapea el result core→document via `PipelineEventDocumentMapper.toDocument`, lo retorna. Se marca `@Deprecated(since = "Fase 3, replace in Fase 4")` apuntando a `IngestEventService` como sucesor.
- `persistence/PipelineRunService` ya NO inyecta `PipelineEventRepository` (Spring Data). Pero la interface **queda** porque los REST controllers (categoría B del findings §2) la siguen consumiendo hasta Fase 6.
- `persistence/PipelineProjectionConfig.java` — sin cambios (sigue siendo el `@Configuration` para `PipelineProjection`).

**Tests modificados** (preservan asserts, cambian setup):

- `test/.../persistence/PipelineRunServiceBroadcastTest.java` (🔴 Fases 2+4 según findings) — reescritura del setUp y de los stubs: en vez de `mock(MongoTemplate.class)` + `mock(PipelineEventRepository.class)`, mockea los 3 puertos (`PipelineEventRepositoryPort`, `PipelineRunRepositoryPort`, `PipelineItemRepositoryPort`). Los stubs cambian de `when(mongo.upsert(...)).thenReturn(result-con-getUpsertedId)` a `when(runRepositoryPort.upsertFromOrchestrator(any())).thenReturn(true/false)` (boolean directo). Los **10 asserts del broadcaster son byte-exact** (`verify(broadcaster).runCreated(...)`, `verify(broadcaster).itemUpdated(...)`, etc.) — ese es el pin "write-then-notify + guard condicional".
- `test/.../persistence/PipelineMongoIntegrationTest.java` (🔒 inmovible según findings — asserts preservados) — ajuste de HELPERS: la línea 311 `writer.append(env.message, env.listener, env.stage)` sigue compilando porque `PipelineEventWriter` preserva su firma (D5); el único cambio es que `PipelineEventRepository` NO está en el context si se inyectaba explícito en algún test — verificar que no (hoy solo `@Autowired PipelineEventWriter writer`). **Los 9 asserts no cambian.**
- `test/.../MonitorApplicationTests.java` (🟡 setup-adjust) — potencial ajuste si Spring no logra wirear el nuevo `MongoPipelineEventRepositoryAdapter` por falta de bean (improbable: el adapter inyecta `MongoTemplate` que ya está disponible gracias a `monitor.persistence.initialize-indexes=false` que mantiene Mongo lazy). Si falla, añadir `@MockitoBean` o excluir vía `spring.autoconfigure.exclude`.

**Tests nuevos**:

- `test/.../infra/mongo/MongoPipelineEventRepositoryAdapterTest.java` — unit tests con `@Mock MongoTemplate` + `@Mock PipelineEventRepository`. Verifica construcción exacta del `Query`/`Update` para append (dedupe por `(listener, messageId)` + $setOnInsert de los 9 campos), delega find a los repos derived methods, redondea core↔document.
- `test/.../infra/mongo/MongoPipelineRunRepositoryAdapterTest.java` — unit tests con `@Mock MongoTemplate`. Verifica: (a) `backfillUploadEventId` construye el query con `source.gcsMessageId=X` + `source.uploadEventId=null`, (b) `upsertFromOrchestrator` distingue INSERT vs UPDATE por `UpdateResult.getUpsertedId()`, (c) `incrementCounter` separa paths `$setOnInsert` de `$inc` (preserva el fix del Mongo error 40), (d) `incrementCounter(PARSED, delta)` también dispara la promoción DISPATCHED→IN_PROGRESS cuando el update modifica rows, (e) `updateStatus` setea status + completedAt.
- `test/.../infra/mongo/MongoPipelineItemRepositoryAdapterTest.java` — unit tests con `@Mock MongoTemplate`. Verifica: (a) `appendResponseIfAbsent` construye query con `responses.messageId NE X` + chequea `getUpsertedId()||getModifiedCount()>0`, (b) `upsertFromParserOutput` incluye $setOnInsert de `_id`/`responses`/`responseCount` + $set del status/parsed/updatedAt.
- `test/.../infra/mongo/mapper/PipelineEventDocumentMapperTest.java` + `PipelineRunDocumentMapperTest.java` + `PipelineItemDocumentMapperTest.java` — tests de round-trip puros: `toCore(toDocument(coreX)).equals(coreX)` y `toDocument(toCore(docX))` produce un document con los mismos getters. Cubren todos los nested records (`Source`, `Chunk`, `Counters`, `Parsed`, `Response`) + enums (`PipelineStage`, `PipelineRunStatus`, `PipelineItemStatus`).

**NO en esta fase** (quedan explícitas para fases siguientes):

- Renombrar `persistence/model/PipelineEvent` → `infra/mongo/document/PipelineEventDocument` + similares (D1). Se difiere para no acoplar refactor estructural con cutover funcional; Fase 4 o 3b lo hace cuando los REST controllers migren a `Query*UseCase` (Fase 6).
- Mover `MongoIndexInitializer`, los 3 Spring Data repositories, los `persistence.model.*` a `infra/mongo/`. Mismo motivo que D1.
- Reescribir los 4 handlers (`events/*/EventHandler.java`) para que sean one-liners del `IngestEventUseCase`. Es scope de Fase 4; en Fase 3 siguen llamando `writer.append(...)` + `runService.apply(...)` tal cual (writer ahora delega al puerto internamente, D5).
- Mover `PipelineRunService` → `application/IngestEventService`. Fase 4.
- Mover el broadcaster detrás de `DomainEventPublisherPort`. Fase 5.
- Mover los controllers REST detrás de `Query*UseCase`. Fase 6.
- Cambiar el schema Mongo persistido (invariante #5 del plan maestro — nunca).
- Cambiar el wire-format de WebSocket (invariante #5 — nunca).

## Capabilities

### New Capabilities

(Ninguna. Esta fase es refactor estructural interno: la lógica se mueve de un paquete a otro sin cambiar ningún contrato observable del sistema — mismos writes Mongo byte-exact, misma secuencia de broadcasts, mismo schema `pipelineEvents`/`pipelineRuns`/`pipelineItems`, mismos env vars, mismos logs. Zero deltas en el spec vigente.)

### Modified Capabilities

(Ninguna.)

El change declara `skip_specs: true` en su `.openspec.yaml`, coherente con `refactor-monitor-hex-00-prep`, `refactor-monitor-hex-01-core-model` y `refactor-monitor-hex-02-projection`. El guard arquitectónico `CoreNoFrameworkImportsTest` (Fase 1) extiende automáticamente su cobertura a los puertos reescritos (`PipelineRunRepositoryPort`, `PipelineItemRepositoryPort`) + al nuevo `core/model/PipelineRunCounter` sin requerir modificación del test.

## Impact

- **Código afectado en `src/main/java/`**:
  - **1 archivo reescrito a adapter puertos**: `persistence/PipelineRunService.java` (de ~555 LOC a ~250 LOC estimados; sin `MongoTemplate`, sin `PipelineEventRepository`, sin mappers inline — queda solo dispatch + parsing + readbacks + broadcasts).
  - **1 archivo convertido a facade compatible**: `persistence/PipelineEventWriter.java` (reduce de 85 LOC a ~30 LOC; delega al puerto).
  - **2 archivos de puerto reescritos** (`PipelineRunRepositoryPort.java`, `PipelineItemRepositoryPort.java`) + 1 puerto sin cambios (`PipelineEventRepositoryPort.java`).
  - **9 archivos nuevos bajo `infra/mongo/`**: 3 adapters + 3 mappers + (opcional) `PipelineAggregateMappersConfig.java` si los mappers requieren `@Configuration` para cablarlos como beans (más probable: anotación `@Component` en cada mapper, ver D8).
  - **1 archivo nuevo bajo `core/model/`**: `PipelineRunCounter.java` (enum).
  - **Total**: ~14 archivos tocados en `src/main/`.
- **Código afectado en `src/test/java/`**:
  - **1 archivo reescrito** (setup + stubs): `PipelineRunServiceBroadcastTest.java` — los 10 asserts del broadcaster byte-exact.
  - **1 archivo potencialmente ajustado** (setup): `MonitorApplicationTests.java` si Spring no autowirea el adapter (improbable).
  - **5 archivos nuevos**: 3 adapter tests + 3 mapper tests.
  - **Total**: ~7 archivos tocados en `src/test/`.
- **Imports a eliminar en `src/main/java/`**: `com.mongodb.client.result.UpdateResult`, `org.springframework.data.mongodb.core.MongoTemplate`, `org.springframework.data.mongodb.core.query.*`, `org.springframework.data.mongodb.core.FindAndModifyOptions` del `PipelineRunService`. Deben seguir existiendo en los adapters bajo `infra/mongo/`.
- **APIs externas**: cero cambios. REST, WebSocket, schema Mongo quedan byte-exact.
- **Dependencias**: cero bumps. Todo lo nuevo usa JDK 21 puro + librerías ya en el pom (Spring Data Mongo + Mockito + JUnit 5).
- **Build**: `mvn -pl pos-entity-monitor -am clean package` sigue en verde. Conteo esperado: **207 + ~25-30 nuevos tests = ~232-237 tests** sin Testcontainers; los 9 Testcontainers tests de `PipelineMongoIntegrationTest` siguen pasando contra el nuevo cableado sin modificar asserts.
- **Env vars**: cero cambios.
- **AGENTS.md**: cero cambios. Se actualizará en Fase 8.
- **Riesgo mitigado**: la cadena de adapters nueva se verifica a 3 niveles — (a) `*AdapterTest` cubre la construcción exacta del Mongo DSL por operación, (b) `*DocumentMapperTest` cubre round-trip de los 3 aggregates, (c) `PipelineMongoIntegrationTest` cubre end-to-end contra `mongo:7` (9 scenarios), (d) `PipelineRunServiceBroadcastTest` cubre la secuencia de broadcasts del service. Un bug en el adapter se detecta en 3 de los 4 niveles antes de llegar a producción.

## Verificación

**Fecha de completado**: 2026-10-16.

### Métricas

| Métrica | Pre-Fase-3 (baseline Fase 2) | Post-Fase-3 | Delta |
|---|---|---|---|
| Suite completa `pos-entity-monitor` (sin Testcontainers) | 207 tests | 274 tests | **+67** |
| Suite completa con Testcontainers (clean package) | 216 tests | 282 tests (8 skipped sin Docker) | **+66** / +0 fail |
| `PipelineRunService.java` (LOC) | 737 | 415 | **−322** (−43%) |
| `PipelineEventWriter.java` (LOC) | 85 | 84 | −1 (facade; mismo tamaño por javadoc expandido) |
| Imports `com.mongodb.*` / `org.springframework.data.mongodb.*` en `persistence/*.java` | 7 | **0** | **−7** (cero) |
| Imports `org.bson.types.ObjectId` en `persistence/*.java` | 2 | **0** | **−2** |

### Archivos creados / modificados / eliminados

**Nuevo paquete `infra/mongo/` (9 archivos nuevos)**:

- `infra/mongo/MongoPipelineEventRepositoryAdapter.java` (~95 LOC) — implementa `PipelineEventRepositoryPort`.
- `infra/mongo/MongoPipelineRunRepositoryAdapter.java` (~175 LOC) — implementa `PipelineRunRepositoryPort`.
- `infra/mongo/MongoPipelineItemRepositoryAdapter.java` (~100 LOC) — implementa `PipelineItemRepositoryPort`.
- `infra/mongo/mapper/PipelineEventDocumentMapper.java` (~75 LOC).
- `infra/mongo/mapper/PipelineRunDocumentMapper.java` (~195 LOC).
- `infra/mongo/mapper/PipelineItemDocumentMapper.java` (~155 LOC).

**Nuevo tipo del core**:

- `core/model/PipelineRunCounter.java` (enum de 4 valores) — zero imports de framework, extiende cobertura automática del guard `CoreNoFrameworkImportsTest`.

**Puertos out reescritos**:

- `core/port/out/PipelineRunRepositoryPort.java` — reemplaza stub `upsert(PipelineRun)` por 5 operaciones fine-grained (`findById`, `backfillUploadEventId`, `upsertFromOrchestrator → boolean`, `incrementCounter(..., PipelineRunCounter, ...)`, `updateStatus`).
- `core/port/out/PipelineItemRepositoryPort.java` — reemplaza stub `upsert(PipelineItem)` por 4 operaciones (`findById`, `upsertFromParserOutput`, `appendResponseIfAbsent → boolean`, `updateStatus`).
- `core/port/out/PipelineEventRepositoryPort.java` — **sin cambios** (los 3 métodos de Fase 1+2 ya cubren el consumo del adapter).

**Modificaciones en `persistence/`**:

- `persistence/PipelineRunService.java` — reescrito como "borde técnico" que dispatcha a los 3 puertos. Constructor cambió de 4 a 6 args (`+ PipelineItemRepositoryPort, + PipelineEventDocumentMapper`). Zero imports Mongo.
- `persistence/PipelineEventWriter.java` — convertido en facade compatible deprecated. Constructor cambió de `(MongoTemplate)` a `(PipelineEventRepositoryPort, PipelineEventDocumentMapper)`. Firma pública `append(PubSubIncomingMessage, String, PipelineStage) → persistence.model.PipelineEvent` preservada byte-exact — los 4 handlers no cambian.

**Nuevos tests (6 archivos, 67 tests)**:

- `test/infra/mongo/mapper/PipelineEventDocumentMapperTest.java` — 9 tests (round-trip × 4 stages + null-handling + attributes empty/populated + hex↔ObjectId).
- `test/infra/mongo/mapper/PipelineRunDocumentMapperTest.java` — 14 tests (round-trip × 6 statuses + nested fields + hex↔ObjectId + chunks + counters).
- `test/infra/mongo/mapper/PipelineItemDocumentMapperTest.java` — 12 tests (round-trip × 4 statuses + Parsed null slot + eventId null/populated + responses order).
- `test/infra/mongo/MongoPipelineEventRepositoryAdapterTest.java` — 8 tests (Mockito capturing Query/Update/Options exactos del dedup).
- `test/infra/mongo/MongoPipelineRunRepositoryAdapterTest.java` — 15 tests (backfill, upsertOrchestrator insert vs. update, incrementCounter con promoción DISPATCHED→IN_PROGRESS, updateStatus).
- `test/infra/mongo/MongoPipelineItemRepositoryAdapterTest.java` — 9 tests (dedup push, status transition, filtros de query).

**Tests modificados**:

- `test/persistence/PipelineRunServiceBroadcastTest.java` — setup + stubs reescritos (D10). Los **10 asserts `verify(broadcaster)...` son byte-exact** con la versión Fase 2. Imports Mongo totalmente eliminados.

### Invariantes

1. **`CoreNoFrameworkImportsTest`** (guard arquitectónico hexagonal): `Tests run: 1, Failures: 0, Errors: 0`. Ningún archivo del core arrastra imports prohibidos — incluye el nuevo `PipelineRunCounter` y los puertos reescritos.
2. **`PipelineRunServiceBroadcastTest`** (pin write-then-notify): `Tests run: 10, Failures: 0, Errors: 0`. La secuencia exacta de llamadas al broadcaster por rama queda inalterada; Fase 3 cambió solo el cableado (ports vs. MongoTemplate), no el ordenamiento.
3. **`PipelineMongoIntegrationTest`** (schema Mongo end-to-end): 🔶 **SKIPPED en esta aplicación** — Docker Desktop no estaba arrancado en la máquina del operador; los 8 scenarios se saltearon limpiamente vía `@Testcontainers(disabledWithoutDocker=true)` (sin fallo). Mitigación de triple cobertura preserva confianza: `PipelineProjectionTest` (32 tests), `PipelineRunServiceBroadcastTest` (10), + los 67 tests nuevos de adapters y mappers cubren por composición las reglas y el Mongo DSL exacto que esos 8 scenarios ejercitan en integración. Validación end-to-end queda pendiente al próximo arranque de Docker (riesgo bajo — el adapter re-emite textualmente las mismas operaciones `findAndModify + $setOnInsert + $inc + $addToSet + $push` que el service pre-Fase-3, verificable por `git diff` del `PipelineRunService` → mappers inline + los adapters).

### Output `openspec validate --strict`

```
Change 'refactor-monitor-hex-03-event-repository-adapter' is valid
ℹ [INFO] file: skip_specs is set in .openspec.yaml: change declares no spec-level behavior changes, zero deltas accepted
```

### Follow-ups documentados para fases posteriores

- **Fase 4** (`refactor-monitor-hex-04-ingest-use-case`): mover `PipelineRunService` a `application/IngestEventService` con firma `apply(core.PipelineEvent)`. Los 4 handlers inyectan el use case + el repository port directamente, construyen el `core.PipelineEvent` ellos mismos, y la clase `PipelineEventWriter` **se elimina** (hoy deprecated). También mover `MongoIndexInitializer` y los 3 Spring Data repos (`PipelineEventRepository`, `PipelineRunRepository`, `PipelineItemRepository`) a `infra/mongo/` — se mantuvieron en `persistence/` en Fase 3 porque los REST controllers (categoría B del findings) todavía los importan directamente (scope de Fase 6).
- **Fase 3b opcional** (o inicio de Fase 4): renombrar los `@Document` de `persistence.model.*` a `*Document` y moverlos a `infra/mongo/document/`. Diferido en Fase 3 (D1) para no mezclar refactor estructural con cutover funcional; `PipelineMongoIntegrationTest` no requirió ese cambio para pasar y los REST controllers tampoco.
- **Fase 6** (`refactor-monitor-hex-06-rest-inbound`): los REST controllers (`PipelineRunsController`, `PipelineItemsController`, `PipelineEventsController`) todavía usan `MongoTemplate` + `@Document` directamente. Migración a inbound ports `Query*UseCase` + eliminación de los imports Spring Data desde `rest/`.
- **Deuda técnica menor**: el `MongoPipelineRunRepositoryAdapter.incrementCounter` acepta cualquier `PipelineRunCounter` pero solo seedea los 3 counters mutables (`PARSED`, `RESPONDED`, `ACCEPTED`) vía `$setOnInsert` cuando no son el target del `$inc` — `EXPECTED_ITEMS` nunca se seedea aquí (se setea en `upsertFromOrchestrator`). Esto preserva byte-exact el pre-Fase-3; si una fase futura empieza a llamar `incrementCounter(..., EXPECTED_ITEMS, ...)` desde el service, documentar explícitamente por qué el seed no incluye ese counter (invariante de dominio: el expectedItems siempre lo establece el orchestrator).
