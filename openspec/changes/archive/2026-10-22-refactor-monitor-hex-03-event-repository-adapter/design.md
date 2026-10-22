# Design

## Context

Fase 3 del refactor hexagonal — primera fase que **cablea realmente los puertos out** declarados en Fase 1. Hasta ahora los 3 puertos (`PipelineEventRepositoryPort`, `PipelineRunRepositoryPort`, `PipelineItemRepositoryPort`) existen como interfaces sin implementación; el `PipelineRunService` (reescrito en Fase 2 como adapter delgado sobre `PipelineProjection`) sigue inyectando `MongoTemplate` + `PipelineEventRepository` concretos.

Ver `proposal.md` sección "Why" para la motivación completa.

Target principal: crear el nuevo paquete `infra/mongo/` con 3 adapters + 3 mappers que absorben toda la lógica Mongo (query construction, dedup atómico, `$setOnInsert` vs `$inc` separation, atomic `findAndModify`, promoción DISPATCHED→IN_PROGRESS); el `PipelineRunService` queda inyectando SOLO los 3 puertos del core + `PipelineChangeBroadcaster` + `PipelineProjection`.

Fuentes autoritativas:
- `refactor-hexagonal-pos-entity-monitor.md` §5 (target structure con `infra/mongo/`), §6.3 (hotspot "PipelineRunService"), §7 Fase 3 (criterio de aceptación: `PipelineMongoIntegrationTest` pasa contra los nuevos adapters sin cambiar schema Mongo persistido).
- Findings de `refactor-monitor-hex-00-prep`: `PipelineMongoIntegrationTest` catalogado 🔒 (9 scenarios, asserts byte-exact); `PipelineRunServiceBroadcastTest` catalogado 🔴 Fases 2+4 (ya reescrito parcial en Fase 2, se reescribe el setup+stubs otra vez en Fase 3); los 4 handlers y sus tests marcados 🔴 Fase 4 (se preservan en Fase 3 vía la facade compatible `PipelineEventWriter`).
- `refactor-monitor-hex-02-projection` design.md D1-D10 — el shape de `PipelineProjectionResult` (sealed interface con 5 variants) es la contraparte core del adapter — cada variant mapea a 1 llamada al puerto correspondiente. Los records inline `OrchestratorResult`, `ParserOutputResult`, `MessagingResponseResult` definidos ahí son el input tipado del adapter.

Observaciones clave del `PipelineRunService` actual (post-Fase-2, 555 LOC):
- 4 ramas `applyXxx` cada una con pattern-match del `PipelineProjectionResult` + ejecución inline de MongoTemplate.
- `applyGcsUpload` → `mongoTemplate.findAndModify(... source.uploadEventId=null guard)`. Devuelve `PipelineRun matched` (nullable); si no-null → broadcast runUpdated.
- `applyOrchestrator` → readback vía `eventRepository.findByStageAndMessageId(GCS_UPLOAD, gcsMessageId)`, parse JSON del upload para size/md5Hash, upsert del run + distinguir INSERT vs UPDATE por `getUpsertedId()`.
- `applyParserOutput` → readback vía `mongoTemplate.findById(fileName)` para detectar `PARSED_PENDING`, upsert item, `incrementRunCounter("counters.parsed", 1, updatedAt)` + promoción DISPATCHED→IN_PROGRESS.
- `applyMessagingResponse` → push dedup (`responses.messageId NE X`) + guard `getUpsertedId()||getModifiedCount()>0`, readback `findById(fileName)` para `nextItemStatusAfterResponse`, 2 counter increments (`responded`+1, `accepted`+acceptedCount), readback `findById(correlationId)` para `reconcileRunStatus`, status update + completedAt.
- `incrementRunCounter(cid, field, delta, lastEventAt)` helper que usa `COUNTER_FIELDS = ["counters.parsed", "counters.responded", "counters.accepted"]` para hacer `$setOnInsert` solo de los OTROS counters + `$inc` del target (fix del Mongo error 40). Al final verifica si el counter es `parsed` o `responded` y hace un `updateFirst` con guard `status==DISPATCHED` + `set("status", IN_PROGRESS)` — promoción atómica.
- ~160 LOC de mappers inline `toCore`/`toPersistence` para los 7+ tipos core↔persistence (incluye enums y nested records).

## Goals / Non-Goals

**Goals:**

- `PipelineRunService` deja de importar `com.mongodb.*`, `org.springframework.data.mongodb.*`, y `PipelineEventRepository`. Solo depende de los 3 puertos del core + `PipelineChangeBroadcaster` + `PipelineProjection`.
- Los 3 adapters nuevos encapsulan EXACTAMENTE la misma lógica Mongo que hoy está en el service (query shape, dedup, $setOnInsert vs $inc, atomic findAndModify, promoción DISPATCHED→IN_PROGRESS) — observable idéntico.
- El `PipelineMongoIntegrationTest` (9 scenarios, 🔒) pasa contra los nuevos adapters SIN modificar sus asserts; solo cambian los helpers si es necesario.
- Los `*DocumentMapper` extraen los ~160 LOC de mappers inline del service → quedan como clases dedicadas con tests de round-trip propios.
- Los 4 handlers y sus 4 tests 🔴 Fase 4 **NO cambian** (preservan `PipelineEventWriter.append(...)` + `runService.apply(persistenceEvent)` byte-exact) — la facade compatible del writer absorbe el cambio sin propagarlo arriba (D5).
- Los 10 asserts del `PipelineRunServiceBroadcastTest` preservados byte-exact; solo cambian setUp + stubs (los puertos son mockeables con 1 línea cada uno).
- Zero cambios al schema Mongo persistido (invariante #5): mismos `_id`, mismos nombres de campos, mismas colecciones. Verificado por `PipelineMongoIntegrationTest`.
- Zero cambios al wire-format WS (invariante #5): mismos tipos de evento con mismo contenido. Verificado por `PipelineChangeEventTest` + `PipelineWebSocketIntegrationTest`.
- Zero cambios de API HTTP del REST (invariante #5): los controllers no se tocan en Fase 3. Verificado por `PipelineRunsControllerTest` + similares.
- `CoreNoFrameworkImportsTest` sigue verde — ningún import de framework entra al core (los puertos reescritos solo usan JDK + types del core + records de `core.service.PipelineProjectionResult`).

**Non-Goals:**

- NO renombrar `persistence/model/{PipelineEvent,PipelineRun,PipelineItem,PipelineStage}` → `infra/mongo/document/*Document.java`. Se difiere (D1). El plan maestro §5 target structure lo pinta pero no exige que ocurra todo en Fase 3.
- NO mover `MongoIndexInitializer` ni los 3 Spring Data repositories (`PipelineEventRepository`, `PipelineRunRepository`, `PipelineItemRepository`) a `infra/mongo/`. Siguen en `persistence/` porque los REST controllers (categoría B del findings §2) los consumen directo hasta Fase 6.
- NO eliminar `PipelineEventWriter`. Queda como facade con la misma firma pública pero delegando al puerto internamente (D5). Fase 4 lo elimina cuando los handlers migren a `IngestEventService`.
- NO reescribir los 4 handlers (`events/*/EventHandler.java`) ni sus 4 tests (🔴 Fase 4). Preservan 100% su código actual (importan `persistence.model.*`, llaman `writer.append(...)` + `runService.apply(persistenceEvent)`).
- NO mover `PipelineRunService` → `application/IngestEventService` ni renombrarlo. Es Fase 4.
- NO mover `PipelineChangeBroadcaster` detrás de `DomainEventPublisherPort`. Fase 5.
- NO migrar los controllers REST a `Query*UseCase`. Fase 6.
- NO cambiar schema Mongo ni wire-format WS (invariantes #5 del plan maestro).

## Decisions

### D1 — NO renombrar @Document ni mover el stack de persistence a `infra/mongo/`

El plan maestro §5 target structure pinta un `infra/mongo/document/PipelineEventDocument.java` + `MongoIndexInitializer` + los 3 Spring Data repositories todos bajo `infra/mongo/`. Fase 3 NO lo hace: los `persistence/model/{PipelineEvent,PipelineRun,PipelineItem,PipelineStage}.java` permanecen con sus nombres actuales en su paquete actual.

Rationale:

- **Blast radius**: renombrar los @Document toca ~15 archivos (los 4 handlers, 3 REST controllers, 3 REST mappers, `MongoIndexInitializer`, `PipelineEventWriter`, `PipelineRunService`, `PipelineMongoIntegrationTest`, `PipelineRunServiceBroadcastTest`). Mezclar refactor estructural ("renombrar clase") con cutover funcional ("introducir puertos") produce diffs grandes difíciles de revisar.
- **Los REST controllers categoría B del findings §2** (`PipelineRunsController`, `PipelineItemsController`, `PipelineEventsController`) importan `persistence.model.{PipelineRun,PipelineItem,PipelineEvent}` directo + usan `MongoTemplate` para queries dinámicas. Fase 6 los migra a `Query*UseCase`; renombrar @Document ANTES de ese cutover rompe los controllers y obliga a tocarlos aquí sin motivo.
- **El principio hexagonal se cumple sin el rename**: la separación lógica entre dominio y persistencia la impone el guard `CoreNoFrameworkImportsTest`, no la ubicación física de los @Document. Los nuevos adapters bajo `infra/mongo/` consumen `persistence.model.*` como "document types" sin que el core los vea.
- **Diferimiento programado**: Fase 4 (handlers → `IngestEventService`) o una Fase 3b dedicada pueden hacer el rename+move cuando sea atómico (sin repositorios ni controllers viejos consumiéndolos). En ese momento el blast radius se reduce porque los call-sites ya habrán migrado al nuevo stack.

Alternativa descartada:

- **Hacer el rename en Fase 3**: ejecutable pero duplica el trabajo. El `PipelineRunServiceBroadcastTest` necesitaría migrar `persistence.model.PipelineEvent` → `infra.mongo.document.PipelineEventDocument` en todos sus helpers; `PipelineMongoIntegrationTest` 🔒 cambiaría imports; los 4 handlers 🔴 ídem. Preferible esperar a que esos tests ya cambien por otro motivo (Fase 4).

### D2 — Un adapter por aggregate, bajo `infra/mongo/` sibling de `persistence/`

Nuevo paquete `org.poscompiler.monitor.infra.mongo` con:

- `MongoPipelineEventRepositoryAdapter` implementa `PipelineEventRepositoryPort`.
- `MongoPipelineRunRepositoryAdapter` implementa `PipelineRunRepositoryPort`.
- `MongoPipelineItemRepositoryAdapter` implementa `PipelineItemRepositoryPort`.
- Sub-paquete `infra/mongo/mapper/` con 3 mappers 1:1 con los adapters: `PipelineEventDocumentMapper`, `PipelineRunDocumentMapper`, `PipelineItemDocumentMapper`.

Rationale:

- **1 adapter por aggregate** mapea 1:1 con los 3 puertos del core, mantiene cohesión por entidad de dominio, y evita acoplar el adapter de `Event` con el de `Run` (hoy el service los mezcla por conveniencia).
- **`infra/mongo/` como paquete nuevo** anticipa la target structure del plan maestro §5 sin forzar el rename de los @Document (D1). Fase 3 es la primera que crea algo bajo `infra/`; Fases 5-7 extenderán con `infra/websocket/`, `infra/http/`, etc.
- **Mappers en sub-paquete `infra/mongo/mapper/`** separa concerns: adapter = Mongo ops, mapper = translation. Facilita testing (un bug de traducción se detecta en el mapper test; un bug de query construction se detecta en el adapter test).

Alternativa descartada:

- **Un solo `MongoAggregateRepositoryAdapter` que implementa los 3 puertos**: viola cohesión; sería un dios class de ~400+ LOC con mezcla de 3 responsabilidades. Preferible 3 clases pequeñas.
- **Mappers inline dentro de cada adapter como métodos privados** (status quo del service pre-Fase-3): posible pero pierde reusabilidad — hoy los mappers son 100% mecánicos y pueden testearse de forma aislada; inlined pierden esa oportunidad y crecen el adapter test con casos redundantes.

### D3 — Shape de los puertos de persistencia: fine-grained por operación de dominio (NO `UpsertSpec` genérico)

Confirmado con el usuario antes de empezar Fase 3. El plan maestro §6.7 menciona `UpsertSpec` como alternativa; se descartó.

Los 3 puertos exponen métodos fine-grained que mapean 1:1 a las variants del `PipelineProjectionResult` sealed interface:

```java
public interface PipelineEventRepositoryPort {
    PipelineEvent append(PipelineEvent event);                                        // Fase 1
    Optional<PipelineEvent> findById(String id);                                      // Fase 1
    Optional<PipelineEvent> findByStageAndMessageId(PipelineStage stage, String msgId); // Fase 2
}

public interface PipelineRunRepositoryPort {
    Optional<PipelineRun> findById(String correlationId);
    /** Atomic backfill. @return matched run's correlationId, or empty if none matched. */
    Optional<String> backfillUploadEventId(String gcsMessageId, String uploadEventId);
    /** @return true if the upsert INSERTED a new document (runCreated), false if UPDATED (runUpdated). */
    boolean upsertFromOrchestrator(PipelineProjectionResult.OrchestratorResult result);
    /** Increments counters.<counter> by delta; sets lastEventAt if non-null; promotes
     *  DISPATCHED→IN_PROGRESS when counter is PARSED or RESPONDED. */
    void incrementCounter(String correlationId, PipelineRunCounter counter, int delta, Instant lastEventAt);
    void updateStatus(String correlationId, PipelineRunStatus status, Instant completedAt);
}

public interface PipelineItemRepositoryPort {
    Optional<PipelineItem> findById(String fileName);
    /** Upsert item on parser output. @return nothing (always a mutation; item.updated broadcast is unconditional). */
    void upsertFromParserOutput(PipelineProjectionResult.ParserOutputResult result);
    /** Dedup push by response.messageId. @return true if push was effective (new response added), false if duplicate. */
    boolean appendResponseIfAbsent(PipelineProjectionResult.MessagingResponseResult result);
    void updateStatus(String fileName, PipelineItemStatus status);
}
```

Rationale:

- **Mapeo 1:1 a `PipelineProjectionResult` variants**: cada variant del sealed interface → 1 método del puerto. El pattern-match del service queda legible: `case OrchestratorResult o -> boolean wasInserted = runRepo.upsertFromOrchestrator(o); if (wasInserted) broadcaster.runCreated(o.correlationId()); else broadcaster.runUpdated(...);`.
- **Boolean returns preservan la distinción write-then-notify**: `upsertFromOrchestrator → boolean wasInserted` reemplaza el `UpdateResult.getUpsertedId() != null` que hoy el service inspecciona. `appendResponseIfAbsent → boolean wasAdded` reemplaza el `getUpsertedId()||getModifiedCount()>0` guard. El service NO ve el `UpdateResult`.
- **El adapter owns los detalles del Mongo DSL**: construcción de `Query`/`Criteria`, uso correcto de `$setOnInsert` vs `$inc` (fix del Mongo error 40), `FindAndModifyOptions.returnNew(true)` para el backfill atómico — todo adentro del adapter.
- **Las 2 lecturas del service** (`findById(fileName)` post-push + `findById(correlationId)` post-counter-increments) usan `findById` del puerto correspondiente — no se añaden readback-specific methods.
- **El acoplamiento del puerto a `PipelineProjectionResult.*`** es intencional: ambos son del core, ambos fueron creados en Fase 2 con shape 1:1 por diseño. Si en el futuro una regla cambia (p.ej. añadir un campo a `OrchestratorResult`), el puerto cambia también — eso es correcto, porque la operación de persistencia cambia también.

Alternativa descartada:

- **`UpsertSpec` genérico (plan maestro §6.7)**: `upsert(UpsertSpec)` + un tipo de dominio con `(Query, Update)` tipado. Más abstracto, más flexible — pero mezcla concerns: la projection necesitaría generar el `UpsertSpec` incluyendo nombres de paths Mongo (`"counters.parsed"`), lo que ES infra. Rompería el principio del core (zero conocimiento de Mongo).
- **Métodos CRUD puros (`save(Run)`, `delete(cid)`)**: posible pero pierde atomicidad. Los counters se incrementan con `$inc`, no con `read+modify+save` (eso sería un race condition abierto con los 4 handlers paralelos). Los puertos fine-grained preservan la atomicidad porque cada método es una operación Mongo atómica única.

### D4 — Reescritura de los puertos Fase 1: `upsert(Run)` / `upsert(Item)` ELIMINADOS

Los puertos de Fase 1 tenían stubs `upsert(PipelineRun)` y `upsert(PipelineItem)` deliberadamente genéricos ("Fase 3 may split this into finer-grained operations"). Fase 3 los REEMPLAZA por los 4-5 métodos fine-grained de D3.

Rationale:

- Los stubs eran demasiado coarse para preservar atomicidad: un `save(run)` haría `$set` de todo el documento, perdiendo el `$inc` atómico de counters y el `$setOnInsert` para seeded fields.
- Nadie los usa aún (Fase 1 fue puramente aditiva). Reemplazarlos cero rompe nada.
- Los javadoc de Fase 1 ya advertían del split futuro.

Impacto:

- `PipelineRunRepositoryPort` y `PipelineItemRepositoryPort` son re-escritos; el guard `CoreNoFrameworkImportsTest` sigue verde (los nuevos métodos solo usan JDK + types del core + `PipelineProjectionResult.*`).
- Los 1 import nuevo que entra a los puertos es `org.poscompiler.monitor.core.service.PipelineProjectionResult.*` (ya existente, misma raíz del core).

### D5 — `PipelineEventWriter`: facade compatible, no eliminación

Confirmado con el usuario: "fusionar en el adapter" se interpreta pragmáticamente como "la LÓGICA de persistencia (findAndModify + $setOnInsert) vive en 1 solo lugar (el adapter); el writer puede quedarse como shim si eso simplifica el blast radius a los call-sites".

`PipelineEventWriter` queda con:

- Misma firma pública: `public PipelineEvent append(PubSubIncomingMessage message, String listener, PipelineStage stage)` donde el return type es `persistence.model.PipelineEvent` (NO el `core.model.PipelineEvent`).
- Internamente: construye un `core.model.PipelineEvent` desde el mensaje (extracción de `x-correlation-id` / `x-file-name` / `x-module-name` de attributes, mapeo de `PubSubIncomingMessage.publishTime()` → core.publishTime, `Instant.now()` → core.receivedAt, `message.payloadAsUtf8()` → core.payloadRaw), convierte `persistence.model.PipelineStage` → `core.model.PipelineStage` via mapper, llama `eventRepositoryPort.append(coreEvent)`, mapea el result core→document via `PipelineEventDocumentMapper.toDocument(coreEvent)`, lo retorna.
- Reduce LOC de 85 a ~30-40. Se marca `@Deprecated(since = "Fase 3; use PipelineEventRepositoryPort directly or IngestEventService (Fase 4)")`.

Rationale:

- **Preserva los 4 handlers y sus 4 tests 🔴 Fase 4** sin ningún cambio: `events/*/EventHandler.java` siguen haciendo `PipelineEvent event = eventWriter.append(message, LISTENER, PipelineStage.XXX); runService.apply(event);`. Fase 4 los reescribirá cuando el `IngestEventService` esté listo; mezclar ese cambio con Fase 3 es doble reescritura.
- **Preserva `PipelineMongoIntegrationTest` 🔒** sin modificar asserts: la línea 83 (`@Autowired PipelineEventWriter writer`) + línea 227-228 (`writer.append(msg, "gcs-upload", PipelineStage.GCS_UPLOAD)` dos veces para dedup test) + línea 311 (helper `ingestAndReturn`) siguen compilando sin cambios.
- **Fusión funcional preservada**: la lógica Mongo (findAndModify + $setOnInsert) vive EXCLUSIVAMENTE en `MongoPipelineEventRepositoryAdapter.append`. El writer NO toca `MongoTemplate` ni construye `Query`/`Update`. No hay 2 fuentes de lógica Mongo.

Alternativa descartada:

- **Eliminar writer + extracción al handler**: adelanta Fase 4 (reescritura de los 4 handlers + sus 4 tests). Mejor atomizar cambios por fase.
- **Eliminar writer + extracción a helper estático `PubSubEventMapper`**: posible, pero los 4 handlers aún cambiarían 1 línea (construir core event + llamar puerto) y los 4 tests cambiarían el mock del `PipelineEventWriter` → `PipelineEventRepositoryPort`. Doble reescritura.

### D6 — `PipelineRunService.apply(persistence.model.PipelineEvent)` preserva el entry point

El service sigue aceptando `persistence.model.PipelineEvent` como argumento de `apply(...)` (lo que los 4 handlers le pasan desde `writer.append(...)`). Internamente convierte a `core.model.PipelineEvent` via mapper (ya existe en Fase 2, se extrae al `PipelineEventDocumentMapper.toCore` en Fase 3).

Rationale:

   100|- Preserva los 4 handlers sin cambios (D5): `runService.apply(persistenceEvent)` sigue siendo la llamada que hacen.
- La conversión persistence→core es trivial via el mapper nuevo; el service ya la hace hoy inline (en Fase 2).
- Fase 4 cambia el entry point: `IngestEventService.ingest(IncomingMessage, PipelineStage)` recibe el core.IncomingMessage directo, no el `persistence.model.PipelineEvent`. Pero en Fase 3 el adapter preserva la firma `apply(persistence.model.PipelineEvent)` para no propagar el cambio hacia arriba.

Alternativa descartada:

- **Cambiar la firma a `apply(core.model.PipelineEvent)`**: requeriría tocar los 4 handlers (categoría 🔴 Fase 4) para que conviertan antes de llamar. Doble reescritura.

### D7 — Parsing XML/JSON **se queda en el service** (no sube al puerto ni baja al adapter)

El service hoy tiene 4 helpers de parsing: `extractXmlData(payloadRaw)` (DocumentBuilderFactory), `extractAcceptedCount(payloadRaw)` (Jackson), `tryParseJson(raw)` (Jackson), `coreChunkFromPayload(event)` (Jackson). Fase 3 los **preserva en el service** sin moverlos.

Rationale:

- El parsing NO es responsabilidad del puerto de persistencia (parsing ≠ persistir).
- El parsing TAMPOCO es responsabilidad del adapter Mongo (el adapter recibe un `ParserOutputResult` ya con `ParsedXmlData parsed` dentro; no toca el payload raw).
   110|- El parsing podría estar en el core (sin dependencias de framework; `DocumentBuilderFactory` es JDK puro), pero Jackson NO lo es — está prohibido por el guard. Mover solo XML pero no JSON crearía incoherencia.
- Fase 4 moverá los 4 helpers a `IngestEventService` (`application/`) donde la projection los invoca antes de `project(event, context)`. En Fase 3 quedan en el service como estaban en Fase 2 — zero cambio.

### D8 — Mappers wiring: `@Component` por mapper, no `@Configuration` global

Los 3 mappers (`PipelineEventDocumentMapper`, `PipelineRunDocumentMapper`, `PipelineItemDocumentMapper`) son clases stateless. Para que los adapters los inyecten, cada mapper se anota `@Component` (no `@Configuration + @Bean`).

Rationale:

- Son clases con 0 state + 0 deps externas → trivialmente wire-ables como `@Component`. No requieren configuración.
- Un `@Configuration` por mapper añade boilerplate sin beneficio. Un `@Configuration` global con 3 `@Bean` methods es viable pero menos descubrible (hay que buscar la config para saber de dónde sale el bean).
- Los mappers viven en `infra/mongo/mapper/` → están fuera del core, así que `@Component` NO viola el guard (`CoreNoFrameworkImportsTest` scan solo `core/*`).

Alternativa descartada:

- **Static utility class con métodos `static toCore` / `static toDocument`**: posible, pero obliga al adapter a importar las clases estáticamente en vez de recibirlas por constructor. Preferible DI canónica Spring.
   120|- **Un `@Configuration MongoMappersConfig` con 3 `@Bean`**: funcional pero más overhead; preferible `@Component` directo.

### D9 — Tests nuevos de adapters y mappers: Mockito puro + round-trip

**Adapter tests** (`Mongo*RepositoryAdapterTest.java`): JUnit 5 + Mockito puro. Sin `@SpringBootTest`, sin Testcontainers, sin Mongo real. Mockean `MongoTemplate` (y `PipelineEventRepository` para el EventAdapter) + inyectan el adapter con el constructor. Cada test verifica:

- La construcción exacta del `Query` y `Update` que se pasa a `MongoTemplate.upsert`/`findAndModify`/`updateFirst` (usando `ArgumentCaptor<Query>` + `ArgumentCaptor<Update>` + inspección del Document resultante).
- La traducción correcta del `UpdateResult`/`FindAndModifyOptions` al return value del puerto (p.ej. `getUpsertedId() != null → true` para `upsertFromOrchestrator`).
- Los casos edge: `backfillUploadEventId` cuando no hay match (returns `Optional.empty()`), `appendResponseIfAbsent` cuando `modifiedCount==0 && upsertedId==null` (returns `false`), promoción DISPATCHED→IN_PROGRESS solo cuando counter es PARSED o RESPONDED (y no cuando es ACCEPTED).

**Mapper tests** (`*DocumentMapperTest.java`): JUnit 5 puro. Round-trip asserts:

- `assertEquals(core, mapper.toCore(mapper.toDocument(core)))` para cada core type.
- Para document types (que son mutables, no records): construir un document → `toCore` → `toDocument` → comparar getters uno por uno.
   130|- Cubre todos los nested records (`Source`, `Chunk`, `Counters`, `Parsed`, `Response`) + conversión de enums (`PipelineStage`, `PipelineRunStatus`, `PipelineItemStatus`) + manejo de null (campos nullable como `uploadEventId`, `md5Hash`, etc.).

Rationale:

- Adapter tests son el único lugar donde se puede verificar byte-exact la construcción del Mongo DSL sin levantar Mongo real. `PipelineMongoIntegrationTest` cubre end-to-end, pero no es diagnóstico (si falla por una query mal construida, el error es un `assertion failed` sobre `pipelineRuns.counters.parsed==5`, no una comparación de Query).
- Mapper tests detectan field-name mismatches al vuelo: si alguien renombra un campo en `core.model.PipelineRun.Source` pero olvida actualizar `PipelineRunDocumentMapper`, el round-trip falla.
- Mockito puro + JUnit 5 son los únicos frameworks necesarios → tests rapidísimos (< 50 ms cada uno).

### D10 — Reescritura del `PipelineRunServiceBroadcastTest`: setup + stubs, 10 asserts byte-exact

Confirmado con los findings: `PipelineRunServiceBroadcastTest` 🔴 Fases 2+4 se reescribió parcial en Fase 2 (solo el setUp para añadir `PipelineProjection`). Fase 3 reescribe setUp + stubs otra vez.

Cambios en el setUp:

```java
@BeforeEach
void setUp() {
    eventPort = mock(PipelineEventRepositoryPort.class);
    runPort = mock(PipelineRunRepositoryPort.class);
   140|    itemPort = mock(PipelineItemRepositoryPort.class);
    broadcaster = mock(PipelineChangeBroadcaster.class);
    PipelineProjection projection = new PipelineProjection();
    service = new PipelineRunService(eventPort, runPort, itemPort, broadcaster, projection);
}
```

Cambios en los 10 tests:

- `gcsUploadWithMatchingRunBroadcastsRunUpdated`: `when(runPort.backfillUploadEventId(any(), any())).thenReturn(Optional.of("cid-match"))` (en vez de stub de `mongo.findAndModify`).
- `gcsUploadWithoutMatchingRunDoesNotBroadcast`: `when(runPort.backfillUploadEventId(any(), any())).thenReturn(Optional.empty())`.
- `orchestratorInsertBroadcastsRunCreated`: `when(eventPort.findByStageAndMessageId(eq(GCS_UPLOAD), any())).thenReturn(Optional.empty())` + `when(runPort.upsertFromOrchestrator(any())).thenReturn(true)`.
- `orchestratorUpdateBroadcastsRunUpdated`: ídem, `thenReturn(false)`.
- `orchestratorWithoutCorrelationIdDoesNotBroadcast`: no cambia (early return en el service, el puerto no se invoca).
- `parserOutputBroadcastsItemUpdatedThenRunUpdated`: `when(itemPort.findById(any())).thenReturn(Optional.empty())` + nada que stubear en la cadena del puerto.
   150|- `parserOutputWithoutCorrelationIdOnlyBroadcastsItem`: ídem.
- `parserOutputPropagatesMongoFailureAndSkipsBroadcast`: `doThrow(new RuntimeException("boom")).when(itemPort).upsertFromParserOutput(any())`.
- `messagingResponseFirstTimeBroadcastsItemAndRunUpdated`: `when(itemPort.appendResponseIfAbsent(any())).thenReturn(true)` + `when(itemPort.findById(any())).thenReturn(Optional.of(item))`.
- `messagingResponseReentryIsNoBroadcast`: `when(itemPort.appendResponseIfAbsent(any())).thenReturn(false)`.

**Los 10 `verify(broadcaster)...` asserts son byte-exact** — ese es el pin del write-then-notify + guard condicional del response.

Rationale:

- Mockear puertos es MÁS SIMPLE que mockear `MongoTemplate` + `PipelineEventRepository`: 1 línea `thenReturn(true)` reemplaza 3-4 líneas de `when(mock(UpdateResult.class).getUpsertedId()).thenReturn(mock(BsonValue.class))`.
- Los asserts del broadcaster se preservan EXACTAMENTE → cualquier regresión en write-then-notify falla igual que antes.
- El test queda estrictamente aislado del Mongo DSL — un cambio en la query construction NO rompe el broadcast test (el adapter test cubre eso).

### D11 — `PipelineMongoIntegrationTest` 🔒 pasa sin modificar asserts

El test (9 scenarios con `mongo:7`) es 🔒 inmovible según los findings. Fase 3 debe mantenerlo pasando byte-exact.

Impacto en el test:
   160|
- Las líneas 83 (`@Autowired PipelineEventWriter writer`) + 86 (`@Autowired PipelineRunService runService`) + 89 (`@Autowired MongoTemplate mongoTemplate`) siguen funcionando — todos los beans siguen existiendo con esos nombres.
- La línea 311 (`writer.append(env.message, env.listener, env.stage)`) sigue funcionando — el writer preserva su firma (D5).
- La línea 227-228 (dedup test con `writer.append(msg, "gcs-upload", PipelineStage.GCS_UPLOAD)` dos veces, assertando que `first.getId()` igual a `second.getId()`) sigue funcionando — ambos retornan `persistence.model.PipelineEvent` con `ObjectId` id.
- Los 9 `assertThat(...)` sobre `run.getStatus()`, `run.getCounters().getParsed()`, `item.getStatus()`, `item.getResponses().size()`, etc. son byte-exact — porque el schema Mongo no cambia (invariante #5).

Rationale: la fusión funcional (D5) + la preservación del return type del writer (persistence.model.PipelineEvent, D6) + la no-renombre de los @Document (D1) juntas garantizan que el test no requiere ningún ajuste.

Mitigación de riesgo: si por algún motivo alguno de los 9 asserts falla al correr Testcontainers en CI, es señal de que la fusión funcional (D5) introdujo un bug en el camino `writer → port → adapter → MongoTemplate`. Los adapter tests (D9) detectan el bug antes.

## Risks / Trade-offs

| Riesgo | Mitigación |
|---|---|
| El writer facade (D5) introduce un bug sutil en el mapeo persistence.model.PipelineStage ↔ core.model.PipelineStage, haciendo que el stage del evento llegue mal al puerto. | `PipelineEventDocumentMapperTest` cubre round-trip exhaustivo de los 4 stages. `PipelineMongoIntegrationTest` 🔒 falla si el stage se mapea mal (el dedup `stage_messageId` index deja de funcionar y los 4 scenarios se desincronizan). |
| El adapter `upsertFromOrchestrator → boolean wasInserted` basado en `UpdateResult.getUpsertedId() != null` es sensible al orden de ops en MongoTemplate — un bug sutil podría devolver `true` siempre o `false` siempre. | `PipelineRunServiceBroadcastTest` tiene 2 tests específicos (`orchestratorInsertBroadcastsRunCreated` y `orchestratorUpdateBroadcastsRunUpdated`) que fallan inmediatamente si el booleano no distingue. `PipelineMongoIntegrationTest.broadcasterReceivesExpectedEventSequenceOnHappyPath` también lo verifica end-to-end con `verify(broadcaster).runCreated(corr)` seguido de nunca `runUpdated(corr)` en el primer orchestrator. |
   170|| `MongoPipelineRunRepositoryAdapter.incrementCounter` tiene que preservar el fix del Mongo error 40 (los counters que NO se incrementan en esta llamada se seedean con `$setOnInsert`, el counter target solo se `$inc`). Si el adapter lo pierde, los primeros eventos de un run nuevo abortan con `WriteError{code=40}`. | `MongoPipelineRunRepositoryAdapterTest` (D9) tiene un test dedicado: `incrementCounter(RESPONDED, 1)` captura el `Update` con `ArgumentCaptor` y assertea que `$inc` tiene solo `counters.responded` y `$setOnInsert` tiene `counters.parsed` + `counters.accepted` (pero NO `counters.responded`). `PipelineMongoIntegrationTest.fullRunOfFiveItemsReachesCompletedState` también lo verifica contra Mongo real. |
| La promoción DISPATCHED→IN_PROGRESS se mueve de `incrementRunCounter` (en el service) al adapter. Si el adapter la olvida, los runs quedan en DISPATCHED para siempre y el UI muestra el status incorrecto. | Test dedicado en `MongoPipelineRunRepositoryAdapterTest`: tras `incrementCounter(PARSED, 1)` sobre un run con `status==DISPATCHED`, verificar que `MongoTemplate.updateFirst` recibió un `Query` con `status==DISPATCHED` y un `Update` con `set("status", IN_PROGRESS)`. `PipelineMongoIntegrationTest` también cubre esto en el happy path (el `assertStatus COMPLETED` solo pasa si el run transitó DISPATCHED→IN_PROGRESS→COMPLETED). |
| El `appendResponseIfAbsent` del itemPort debe retornar `false` cuando una re-delivery de Pub/Sub trae el mismo `messageId` ya presente en `responses[]`. Si retorna `true` por error, el service dispara broadcasts duplicados Y double-incrementa `counters.responded`/`accepted`. | `PipelineRunServiceBroadcastTest.messagingResponseReentryIsNoBroadcast` + `PipelineMongoIntegrationTest.broadcasterSkipsDuplicateResponseReentry` + `PipelineMongoIntegrationTest.dedupedResponsesDoNotGrowTheArrayTwice` todos cubren esta semántica. El adapter test lo verifica a nivel de query construction (dedup query con `responses.messageId NE X`). |
| Los adapters reciben `PipelineProjectionResult.*` records del core; cambios futuros a esos records (p.ej. añadir un campo a `OrchestratorResult`) rompen la compilación del adapter. | Esto es por diseño (D3): el adapter y la projection comparten el shape de los results. Un cambio al result SIEMPRE requiere actualizar el adapter y el service. Es Fail-fast at compile time, no runtime surprise. |
| El scope de "no renombrar @Document" (D1) deja incoherencia visual entre el plan maestro §5 target structure y lo real post-Fase-3. | Documentado en Non-Goals + D1. Fase 4 o 3b hacen el rename cuando los REST controllers migren a `Query*UseCase` (Fase 6). El principio hexagonal se cumple sin el rename físico. |
| El `PipelineEventWriter` deprecated queda como shim durante Fase 3-4. Algún tercero podría usarlo nuevo accidentalmente. | El `@Deprecated(since="Fase 3; use PipelineEventRepositoryPort directly or IngestEventService (Fase 4)")` sale como warning en IDE y en build (compiler). Los 4 handlers lo usarán hasta Fase 4; después se elimina. |
| El 1 test potencial de ajuste (`MonitorApplicationTests`) podría fallar si Spring no auto-wirea el adapter nuevo. | Improbable: el adapter inyecta `MongoTemplate` (ya en el context por `monitor.persistence.initialize-indexes=false` keep Mongo lazy) + `PipelineEventRepository` (Spring Data interface, auto-wired por `MongoRepositories` autoconfig). Si falla, el fix es añadir `@MockitoBean` al test. Documentado en tasks. |
| Conteo de tests crece: 207 (Fase 2) → ~235 (Fase 3). Podría confundirse con duplicación. | Documentado en Impact del proposal: los nuevos son adapter tests (3 clases × ~8-10 tests cada una) + mapper tests (3 clases × ~5-8 tests cada una). Son estrictamente aditivos; cubren el borde técnico que `PipelineProjectionTest` (puro) no cubre y que `PipelineMongoIntegrationTest` (Testcontainers) cubre pero no diagnostica. |

## Migration Plan

   180|Deployment: el change es puramente estructural interno. No afecta ningún binary deployable fuera del `pos-entity-monitor-0.1.0-SNAPSHOT.jar`. Rollback: `git revert <commit>` restaura el `PipelineRunService` monolítico con `MongoTemplate` + repos directos; cero efectos cascada (no se cambian schemas, configs, env vars, ni dependencias de terceros).

## Open Questions

Ninguna. Las 3 decisiones materiales (scope de reescritura, shape de puertos, fate del writer) se resolvieron con el usuario antes de crear este change. Las decisiones secundarias (ubicación de mappers D8, parsing en el service D7, no-renombre @Document D1, no-mover MongoIndexInitializer) son derivables del principio "minimizar blast radius por fase" + los invariantes del plan maestro.
