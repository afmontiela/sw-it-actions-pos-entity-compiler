# Design

## Context

Fase 2 del refactor hexagonal — primera fase que **modifica archivos existentes** (hasta ahora las Fases 0 y 1 fueron puramente aditivas). El target principal es `PipelineRunService` (`persistence/PipelineRunService.java`, 521 LOC con javadoc) que se parte en:

- **Núcleo puro** → nuevo `core/service/PipelineProjection` + 3 nuevos records del core (`UploadInfo`, `ParsedXmlData`, `ResponseAck`) + 1 sealed interface de results (`PipelineProjectionResult` con 5 variants) + 1 record de context (`PipelineProjectionContext`). Zero imports de framework.
- **Adapter delgado** → `PipelineRunService` reescrito como ~150 LOC que: parsea payload JSON/XML, pre-lee context de Mongo si corresponde, llama `projection.project(event, context)`, pattern-matcha el result y traduce a `MongoTemplate.upsert/findAndModify/updateFirst` + emisiones del `PipelineChangeBroadcaster`. Mantiene nombre y constructor (+1 parámetro) para preservar máximamente los imports existentes.

Fuentes autoritativas:
- `refactor-hexagonal-pos-entity-monitor.md` §6.3 (hotspot "PipelineRunService") y §7 Fase 2 (criterio de aceptación: los 4 escenarios de `PipelineMongoIntegrationTest` siguen pasando sin modificación de asserts).
- Findings de `refactor-monitor-hex-00-prep`: `PipelineRunServiceBroadcastTest` catalogado como 🔴 Fases 2+4 (reescritura parcial en Fase 2, parcial más en Fase 4); `PipelineMongoIntegrationTest` catalogado como 🔒 inmovible (los 9 tests deben pasar byte-exact).
- `refactor-monitor-hex-01-core-model` entregó los 15 tipos del core + el test guard `CoreNoFrameworkImportsTest` que automáticamente extiende cobertura a los nuevos archivos de `core/service/`.

Observaciones clave del código actual (`PipelineRunService.apply`, resumen de las 4 ramas):
- `applyGcsUpload`: ÚNICO lugar que usa `findAndModify(returnNew=true)` para hacer un backfill condicional atómico (`source.uploadEventId == null` guard). La atomicidad previene race con una re-delivery del mismo upload.
- `applyOrchestrator`: 2 reads previos (join con `GCS_UPLOAD` via `eventRepository.findByStageAndMessageId`; parse del JSON del upload para `size`/`md5Hash`), 1 upsert con guard `getUpsertedId() != null` para distinguir create vs update → emite `runCreated` o `runUpdated`.
- `applyParserOutput`: 1 read previo (`findById(fileName)` para detectar `PARSED_PENDING`), 1 upsert, 1 broadcast item, 1 counter inc (`parsed+=1`) → broadcast run.
- `applyMessagingResponse`: 1 upsert con dedup query (`responses.messageId ne X`) + guard `getUpsertedId() != null || getModifiedCount() > 0` → SI efectivo: 1 readback (`findById` del item post-push) para decidir nextStatus, 1 update del status, 2 counter incs (`responded+=1`, `accepted+=acceptedCount`), 1 reconcile (readback del run + comparación counter → status COMPLETED/PARTIAL), 2 broadcasts.

El guard condicional del response es el **detalle semántico más delicado** del service: `PipelineRunServiceBroadcastTest.messagingResponseReentryIsNoBroadcast` verifica que una re-delivery de Pub/Sub (ya persistida) NO re-broadcastea. Perder ese guard rompe el UX (clientes refresh por eventos que no cambiaron nada) y rompe el test.

Ver `proposal.md` sección "Why" para la motivación completa.

## Goals / Non-Goals

**Goals:**

- `PipelineProjection` del core es puro: dado `(event, context)` siempre devuelve el mismo `PipelineProjectionResult` (determinístico, sin side effects, sin I/O).
- `PipelineProjection` es testeable con `new PipelineProjection()` + arreglos de records del core, sin `@SpringBootTest`, sin Mockito, sin Mongo, sin broadcaster.
- `PipelineRunService` queda como adapter delgado — toda la lógica de dominio (switch, transiciones, counter arithmetic, dedup rules, reconciliación) vive en el core. El service sólo traduce `*Result` → Mongo DSL + broadcasts.
- Los 174 tests existentes (+ 1 guard de Fase 1) siguen pasando con ajuste mínimo de setup: solamente `PipelineRunServiceBroadcastTest` requiere actualizar el `setUp()` para pasar un `PipelineProjection` real al constructor. Los asserts del broadcaster son idénticos (invariante del "write-then-notify" preservado).
- Las 9 scenarios de `PipelineMongoIntegrationTest` pasan byte-exact (asserts intactos).
- El test guard `CoreNoFrameworkImportsTest` sigue pasando — ningún import prohibido entra al nuevo `core/service/*`.

**Non-Goals:**

- NO renombrar `PipelineRunService` → `IngestEventService` ni moverlo a `application/`. Eso es Fase 4.
- NO introducir `PipelineEventRepositoryPort` como adapter real (sigue siendo la interface de Fase 1 con un método adicional, pero el service sigue inyectando el `PipelineEventRepository` concreto de Spring Data). Fase 3 implementa el adapter.
- NO introducir `DomainEventPublisherPort` como adapter real (`PipelineRunService` sigue inyectando el `PipelineChangeBroadcaster` concreto). Fase 5 implementa.
- NO modificar los 4 handlers de `events/*/EventHandler.java`. Son clientes de `PipelineRunService` y no cambian aquí.
- NO modificar el schema persistido Mongo ni el wire-format WS (invariantes #5).
- NO introducir ArchUnit ni nuevas dependencias — mantener JDK 21 + librerías ya en el pom.

## Decisions

### D1 — `PipelineProjection` es stateless, sin anotaciones Spring

Clase `public final class PipelineProjection` instanciable con `new`. Sin `@Component`, sin `@Service` (están prohibidos por el guard del core). Todos los métodos son `public` y sin `this`-state mutable; la clase es efectivamente una colección de funciones puras agrupadas.

Rationale:
- Permite `new PipelineProjection()` en los tests del core sin ningún framework.
- Mantiene el guard del core (0 imports de Spring).
- El wiring Spring se hace en infra (ver D6).

Alternativas descartadas:
- **Interface `PipelineProjection` + impl `DefaultPipelineProjection`**: innecesario — hay 1 solo implementor, 0 tests necesitan mockearlo (es puro, se usa real), y la interface añade boilerplate sin beneficio. Si en el futuro una entidad distinta a `exrates` requiere projection específica, se extrae la interface en ese momento.
- **Métodos estáticos**: posible, pero bloquea cualquier evolución futura (p.ej. inyectar un `Clock` para timestamps) sin romper call-sites. Instance method con instancia stateless es más flexible.

### D2 — Shape del `PipelineProjectionResult`: sealed interface, 1 variant por stage + NoOp

```java
public sealed interface PipelineProjectionResult permits
        PipelineProjectionResult.NoOpResult,
        PipelineProjectionResult.GcsUploadResult,
        PipelineProjectionResult.OrchestratorResult,
        PipelineProjectionResult.ParserOutputResult,
        PipelineProjectionResult.MessagingResponseResult {

    record NoOpResult(String reason) implements PipelineProjectionResult {}

    record GcsUploadResult(String gcsMessageId, String uploadEventId)
            implements PipelineProjectionResult {}

    record OrchestratorResult(
            String correlationId,
            String entity,
            PipelineRun.Source source,
            PipelineRun.Chunk chunk,
            Instant uploadedAt,
            Instant dispatchedAt,
            Instant lastEventAt,
            int expectedItemsInc,
            PipelineRunStatus nextStatus
    ) implements PipelineProjectionResult {}

    record ParserOutputResult(
            String fileName,
            String correlationId,
            String entity,
            PipelineItem.Parsed parsed,
            PipelineItemStatus nextItemStatus,
            Instant updatedAt
    ) implements PipelineProjectionResult {}

    record MessagingResponseResult(
            String fileName,
            PipelineItem.Response response,
            String correlationId,
            Instant updatedAt,
            IfResponseAdded ifResponseAdded
    ) implements PipelineProjectionResult {
        public record IfResponseAdded(
                int respondedInc,
                int acceptedInc,
                boolean reconcileRunStatusAfter,
                Instant counterLastEventAt
        ) {}
    }
}
```

Rationale (plan maestro §6.3 + D2 confirmado con el usuario):
- **Pattern matching exhaustivo** en el adapter: `switch (result) { case GcsUploadResult g -> ... case OrchestratorResult o -> ... }` — el compilador obliga a cubrir las 5 variants, igual que el `switch(stage)` actual obliga a cubrir los 4 stages.
- **Cada variant lleva EXACTAMENTE los campos que su rama necesita** (no un mapa genérico), lo cual hace el adapter trivial de leer: `OrchestratorResult.source` es el `Source` ya construido, no un conjunto de attributes a desenroscar.
- **`IfResponseAdded` nested** en `MessagingResponseResult` expresa la dependencia condicional explícitamente: los campos ahí dentro SOLO se aplican si el push del response efectivamente modificó Mongo. El adapter patterns-matchea `MessagingResponseResult r`, ejecuta `pushResult = mongo.upsert(...)`, chequea `wasModified(pushResult)`, y SI sí ejecuta las ops+broadcasts de `r.ifResponseAdded()`.

Alternativas descartadas:
- **Operaciones semánticas de alto nivel (`AppendChunkOp`, `IncrementCounterOp`, `TransitionStatusOp`, ...)**: considerado y rechazado por el usuario — introduce un mini-DSL que Fase 3 heredaría y no gana nada sobre pattern-match tipado por stage.
- **Un único record plano `(List<MongoOp> ops, List<Broadcast> broadcasts, Conditions conditions)`**: destruye el type-safety que motiva el refactor; vuelve a los `Map<String, Object>` encubiertos.
- **`PipelineProjectionResult` como clase abstracta con subclases**: records sealed son estrictamente mejor para value objects inmutables (equals/hashCode/toString automáticos, menos boilerplate, exhaustive pattern-match).

### D3 — `PipelineProjectionContext`: readbacks pre-llamada

```java
public record PipelineProjectionContext(
        Optional<PipelineItem> currentItem,     // pre-read for parser output (detect PARSED_PENDING)
        Optional<UploadInfo> uploadInfo,        // pre-read + parsed from matching GCS_UPLOAD event
        Optional<ParsedXmlData> parsedXml,      // pre-parsed from WORKER_MESSAGING_REQUEST payload
        Optional<ResponseAck> responseAck,      // pre-parsed from WORKER_MESSAGING_RESPONSE payload
        Optional<PipelineRun.Chunk> orchestratorChunk  // pre-parsed from ORCHESTRATOR payload
) {}
```

Rationale:
- El adapter es el único que puede leer Mongo o parsear payloads JSON/XML. La projection consume el result de ambas operaciones a través del context.
- Todos los slots son `Optional` porque cada stage usa un subconjunto distinto: GCS_UPLOAD no usa ninguno (es puramente event-driven), ORCHESTRATOR usa `uploadInfo` + `orchestratorChunk`, WORKER_MESSAGING_REQUEST usa `currentItem` + `parsedXml`, WORKER_MESSAGING_RESPONSE usa `responseAck`.
- El context NO contiene el `PipelineRun` actual (es sólo para `currentItem` y `uploadInfo`). El reconcile post-counter-increments del response usa un helper separado (`projection.reconcileRunStatus(run)`) que el adapter invoca después del readback.

Alternativa descartada:
- **Context cargado "a demanda"** (callback hooks): acopla la projection al adapter con callbacks, destruye la pureza. Preferible pre-cargar en el adapter y pasar.

### D4 — Entry points secundarios para readback post-write

La rama messaging-response tiene una secuencia `push → read → status update → counter increments → read → reconcile` que no se puede expresar como una sola llamada a `project()` porque el estado post-push es necesario para decidir el nextStatus. Dos helpers públicos adicionales:

```java
public PipelineItemStatus nextItemStatusAfterResponse(PipelineItem itemPostPush, int acceptedCount);
public Optional<PipelineRunStatus> reconcileRunStatus(PipelineRun run);
```

Rationale:
- **`nextItemStatusAfterResponse`**: lógica pura — el adapter lee el item post-push de Mongo y le pasa + el `acceptedCount` del response; la projection decide: `item.parsed() == null → PARSED_PENDING`, `acceptedCount > 0 → ACCEPTED`, `acceptedCount == 0 → REJECTED`. Devuelve `Optional<PipelineItemStatus>` sería más puro, pero siempre hay un next status (no hay "no cambiar"), así que `PipelineItemStatus` directo.
- **`reconcileRunStatus`**: lógica pura — dado un `PipelineRun`, devuelve `Optional<PipelineRunStatus>` donde `empty` significa "no reconciliar" (counters incompletos: `expected==null || expected<=0 || responded<expected`), `COMPLETED` si `accepted>=expected`, `PARTIAL` si no. El adapter aplica el update sólo si el Optional está presente.

Alternativa descartada:
- **Un único `project()` que devuelve un result con "lambdas" o continuations**: imposible mantener puro + sin dependencias — las lambdas que operan sobre `PipelineItem` ya persistido requieren acceso al Mongo o al stub, destruyendo el isolation.
- **Mover el readback+reconcile al `MessagingResponseResult.ifResponseAdded`** con una especificación tipada tipo `List<ConditionalOp>`: posible pero complica el shape sin ganar legibilidad; los 2 helpers son explícitos y testeables.

### D5 — El adapter maneja todas las decisiones Mongo-específicas, incluyendo el guard condicional

```java
case MessagingResponseResult r -> {
    UpdateResult pushResult = mongoTemplate.upsert(
        toDedupQuery(r.fileName(), r.response().messageId()),
        toPushUpdate(r),
        PipelineItem.class);
    boolean responseAdded = pushResult.getUpsertedId() != null
                         || pushResult.getModifiedCount() > 0;
    if (!responseAdded) {
        return; // Pub/Sub re-delivery, nothing to broadcast
    }
    // readback for nextStatus
    PipelineItem itemPostPush = mongoTemplate.findById(r.fileName(), PipelineItem.class);
    PipelineItemStatus nextStatus = projection.nextItemStatusAfterResponse(
        itemPostPush, r.response().acceptedCount());
    mongoTemplate.updateFirst(byId(r.fileName()), setStatus(nextStatus), PipelineItem.class);
    broadcaster.itemUpdated(r.fileName(), r.correlationId());
    // conditional counter + reconcile
    if (r.correlationId() != null) {
        var ifAdded = r.ifResponseAdded();
        incrementRunCounter(r.correlationId(), "counters.responded", ifAdded.respondedInc(),
                            ifAdded.counterLastEventAt());
        if (ifAdded.acceptedInc() > 0) {
            incrementRunCounter(r.correlationId(), "counters.accepted", ifAdded.acceptedInc(), null);
        }
        if (ifAdded.reconcileRunStatusAfter()) {
            PipelineRun runPostIncs = mongoTemplate.findById(r.correlationId(), PipelineRun.class);
            projection.reconcileRunStatus(runPostIncs).ifPresent(status ->
                mongoTemplate.updateFirst(byId(r.correlationId()),
                    new Update().set("status", status).set("completedAt", r.updatedAt()),
                    PipelineRun.class));
        }
        broadcaster.runUpdated(r.correlationId());
    }
}
```

Rationale:
- Los detalles Mongo (`$setOnInsert` cannot share path with `$inc`/`$push` — error 40), los chequeos de `UpdateResult`, el orden exacto de las operaciones y los broadcasts son del adapter.
- La projection decide QUÉ hacer (incrementos, status finales); el adapter decide CÓMO ejecutarlo.
- Esto preserva el guard condicional del response (`responseAdded` check) exacto, que es lo que `PipelineRunServiceBroadcastTest.messagingResponseReentryIsNoBroadcast` verifica.

### D6 — Wiring del `PipelineProjection` como bean: `@Configuration` en infra

El core no puede llevar `@Component` (prohibido por el guard). Opción elegida: nuevo archivo `persistence/PipelineProjectionConfig.java` con:

```java
package org.poscompiler.monitor.persistence;

import org.poscompiler.monitor.core.service.PipelineProjection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class PipelineProjectionConfig {
    @Bean
    public PipelineProjection pipelineProjection() {
        return new PipelineProjection();
    }
}
```

Rationale:
- Mantiene el `core/service/PipelineProjection` libre de anotaciones Spring (requisito del guard).
- Un `@Configuration` por bean es el patrón de wiring canónico en Boot cuando no se usa `@Component` en la clase misma.
- Alternativa descartada: `new PipelineProjection()` directo dentro del constructor de `PipelineRunService`. Posible pero rompe el principio DI — si en el futuro queremos mockear la projection (test de propagación de excepciones del projection al handler) tendríamos que modificar `PipelineRunService` para aceptar un parámetro, es lo mismo. Preferible wiring Spring desde ya.
- Alternativa descartada: declarar `@Bean` en una `@Configuration` existente. Las existentes (`PipelineRestConfig`, `PipelineCorsConfig`, `PubSubAutoConfiguration`, etc.) tienen scope definido; mezclar un bean de persistence ahí sería incoherente. Un `@Configuration` dedicado es claro.

### D7 — Puerto `PipelineEventRepositoryPort` crece con `findByStageAndMessageId`

El adapter necesita hacer el join `ORCHESTRATOR → GCS_UPLOAD` para extraer `size`/`md5Hash`/`uploadedAt`. Hoy lo hace vía `PipelineEventRepository.findByStageAndMessageId` (Spring Data derived method). En Fase 1 el puerto `PipelineEventRepositoryPort` sólo expuso `append` + `findById`.

Esta fase AÑADE al puerto:

```java
Optional<PipelineEvent> findByStageAndMessageId(PipelineStage stage, String messageId);
```

Rationale:
- La firma mínima de Fase 1 (D5) explícitamente diferió este método; Fase 2 lo necesita.
- No rompe nada: es extensión aditiva de la interface. Cero implementaciones existentes del puerto (el adapter Mongo lo introduce Fase 3), así que no hay stubs a actualizar.
- Mantiene el test guard verde: la firma usa `PipelineEvent` (core) + `PipelineStage` (core) + `Optional<>` (JDK) — zero imports prohibidos.
- `PipelineRunService` en esta fase **sigue inyectando el `PipelineEventRepository` concreto de Spring Data** (no el puerto). El puerto sólo se usa en Fase 3+. Agregar el método ahora es "preparar el contrato" — no cablea ni rompe nada.

### D8 — Nombre y constructor de `PipelineRunService` preservados

El service mantiene su clase `PipelineRunService` en el mismo paquete (`persistence/`). El constructor cambia a:

```java
public PipelineRunService(MongoTemplate mongoTemplate,
                          PipelineEventRepository eventRepository,
                          PipelineChangeBroadcaster broadcaster,
                          PipelineProjection projection) { ... }
```

Rationale:
- Preservar nombre + paquete minimiza el blast radius: los 4 handlers de `events/*` siguen importando `PipelineRunService` sin cambios (el rename a `IngestEventService` + mudanza a `application/` es Fase 4).
- Añadir un parámetro al constructor es cambio mecánico en 1 solo test (`PipelineRunServiceBroadcastTest.setUp()` crea un `new PipelineProjection()` y lo pasa). Spring auto-wira el bean de D6 en producción.
- Alternativa descartada: renombrar ya en Fase 2. Rompería imports en 4 handlers + duplicaría el trabajo con Fase 4 — mejor hacerlo de una.

### D9 — Parsing XML/JSON vive en el adapter

Confirmado con el usuario: `com.fasterxml.jackson.*` está prohibido en el core por el guard de Fase 1. Por simetría, el parsing XML con `javax.xml.parsers.*` (JDK built-in, técnicamente permitido en el core) también se queda en el adapter. Rationale:

- Cohesión: el adapter es el "borde técnico" — todo el parsing técnico vive ahí, la projection es puramente lógica.
- Simplicidad: el adapter tiene 2 helpers privados `parseUploadJson(payloadRaw) → Optional<UploadInfo>` y `parseResponseJson(payloadRaw) → ResponseAck` + 1 `parseXml(payloadRaw) → ParsedXmlData` + 1 `parseOrchestratorChunk(event) → PipelineRun.Chunk`. Estos helpers mueven la lógica actual de `PipelineRunService.extractXmlData`/`extractAcceptedCount`/`chunkFromPayload`/`tryParseJson` sin alterarla.
- Testing: los parsers del adapter se testean implicitamente por los tests existentes del service (los 10 broadcast tests + 9 integration tests ya pasan XML/JSON reales por las ramas). No se añade un test de "parser" aislado — es sobre-ingeniería.

### D10 — `PipelineProjectionTest` sin Spring, sin Mockito

Toda la validación de reglas puras de `PipelineProjection` se hace con:
- JUnit 5 (`@Test`, `@ParameterizedTest` opcional).
- Constructores de records del core — zero mocks, zero stubs. Un escenario = construir un `PipelineEvent` + `PipelineProjectionContext`, llamar `projection.project(event, context)`, assert sobre el `PipelineProjectionResult`.
- Para los 2 helpers (`nextItemStatusAfterResponse`, `reconcileRunStatus`): construir un `PipelineItem` o `PipelineRun` con los campos relevantes, llamar el helper, assert sobre el result.

Rationale:
- Verifica el principio del refactor (projection pura).
- Los tests son extremadamente rápidos (sin contexto, sin arranque de Spring, sin Mongo) — < 100 ms para 25-30 tests.
- Complementa (no reemplaza) a `PipelineMongoIntegrationTest` que verifica la cadena completa.

Alternativa descartada:
- **Mocks del context**: innecesario — los records son value objects construibles directamente.
- **Testing con `@SpringBootTest`**: destruye el beneficio de que la projection sea pura (pierde la velocidad + la claridad).

## Risks / Trade-offs

| Riesgo | Mitigación |
|---|---|
| Reescribir `PipelineRunService` introduce un bug sutil en una rama (p.ej. omitir el guard condicional del response, o el readback-para-nextStatus). | **Triple red de seguridad**: (a) `PipelineProjectionTest` cubre las reglas puras en isolation, (b) `PipelineRunServiceBroadcastTest` (10 asserts, pin del write-then-notify + guard) sigue pasando con setup ajustado, (c) `PipelineMongoIntegrationTest` (9 scenarios inmovibles 🔒) cubre la cadena end-to-end contra `mongo:7`. Un bug nuevo en el adapter se detecta en 2-3 de los 3 niveles. |
| El shape del `*Result` sealed queda sobre-ajustado a la rama GCS_UPLOAD (que es el único write condicional sin `correlationId`) y no se adapta al añadir una entidad nueva. | Añadir una entidad (p.ej. `prices`) NO introduce un stage nuevo — los 4 stages son estables (ver findings §1 Fase 0). El sealed interface cubre los 4 stages conocidos + NoOp; añadir un stage nuevo requiere extender `PipelineStage` (que ya rompe otros switches) y añadir una variant al sealed — es un cambio localizado y seguro. |
| El `IfResponseAdded` nested en `MessagingResponseResult` es un pequeño mini-DSL — podría crecer en complejidad si Fase 3 añade más condiciones. | Si Fase 3 descubre que N ramas requieren dependencias condicionales similares, se extrae `IfResponseAdded` como `sealed interface ConditionalEffect`. Hoy es un detalle local a 1 rama, no vale la pena abstracción prematura. |
| El puerto `PipelineEventRepositoryPort` crece con `findByStageAndMessageId` en Fase 2, pero el service sigue inyectando el `PipelineEventRepository` concreto hasta Fase 3. | Documentado en D7. El puerto queda "preparado" para la Fase 3 sin introducir cablado prematuro. La incoherencia (puerto declarado pero no usado) es temporal y queda resuelta en Fase 3. |
| El `PipelineProjectionConfig.java` nuevo en `persistence/` mezcla configuración de persistence con un bean que semánticamente es del core. | Es una decisión intencional de D6 — el core no puede tener `@Configuration`, así que el bean se declara en infra. `persistence/` es el paquete que ya aloja `PipelineRunService` que depende de la projection, así que la cercanía es natural. El wiring se puede mover en Fase 3 o 4 cuando el `IngestEventService` migre a `application/`. |
| Añadir un parámetro al constructor de `PipelineRunService` rompe tests que no estén en el inventario de Fase 0. | El inventario de Fase 0 (findings §3) confirmó que SOLO `PipelineRunServiceBroadcastTest` instancia `PipelineRunService` directamente. Los otros 10 tests que lo exercitan vía context (ej. `PipelineMongoIntegrationTest`) usan `@Autowired` y Spring inyecta el bean nuevo sin cambios. |
| El criterio "174 tests sin modificación" sube a 175 (Fase 1) y ahora a ~202 (Fase 2) con los nuevos `PipelineProjectionTest`. Podría confundirse con regresión. | Documentado explícitamente en tasks sección 6 (verificación): el conteo esperado es 174 (originales) + 1 (Fase 1 guard) + N (Fase 2 projection tests, ~25-30). La diferencia es puramente aditiva. |

## Migration Plan

Deployment: el change es puramente estructural interno. No afecta ningún binary deployable fuera del `pos-entity-monitor-0.1.0-SNAPSHOT.jar`. Rollback: `git revert <commit>` restaura el `PipelineRunService` monolítico; cero efectos cascada (no se cambian schemas, configs, env vars, ni dependencias de terceros).

## Open Questions

Ninguna. Las 3 decisiones materiales (scope, result shape, parsing location) se resolvieron con el usuario antes de crear este change. Las decisiones secundarias (nombre preservado D8, wiring vía `@Configuration` D6, puerto crece D7) son derivables del plan maestro + invariantes.
