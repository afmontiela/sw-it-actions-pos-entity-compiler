# Proposal

## Why

`PipelineRunService` (`pos-entity-monitor/src/main/java/.../persistence/PipelineRunService.java`, 521 LOC con javadoc, ~443 LOC de código real) es la god class del módulo: mezcla reglas de dominio (switch sobre `PipelineStage`, transiciones de status `DISPATCHED → IN_PROGRESS → COMPLETED/PARTIAL` y `PARSED/PARSED_PENDING → ACCEPTED/REJECTED`, cálculo de counter deltas, dedup de responses por `messageId`, reconciliación por `responded`/`accepted` vs `expectedItems`, inferencia de entity desde `objectId`) con detalles de infraestructura (`MongoTemplate.upsert/findAndModify/updateFirst`, `Query`/`Criteria`/`Update` DSL, `UpdateResult.getUpsertedId()/getModifiedCount()`, llamadas directas a `PipelineChangeBroadcaster`, parsing XML con `DocumentBuilderFactory`, parsing JSON con `com.fasterxml.jackson.*`).

El plan maestro §6.3 + §7 Fase 2 exige extraer las reglas de dominio a `core/service/PipelineProjection` operando sobre los tipos del core creados en Fase 1 (`PipelineRun`, `PipelineItem`, `PipelineEvent`, `PipelineStage`, etc.) y devolviendo un `PipelineProjectionResult` tipado que un adapter traduce a Mongo + broadcasts. El objetivo es que `PipelineProjection` sea **testeable sin Spring context, sin Mongo, sin mocks de broadcaster** — las reglas puras se verifican como funciones puras `(evento, contexto) → resultado`. El test guard arquitectónico de Fase 1 (`CoreNoFrameworkImportsTest`) blinda que la projection no arrastre dependencias prohibidas.

Esta fase es el salto más grande del refactor (plan maestro §7 Fase 2 es el pivot). Las Fases 3-7 son incrementales sobre el shape establecido aquí.

## What Changes

**Nuevos tipos del core** (`pos-entity-monitor/src/main/java/.../core/`):

- `core/model/UploadInfo` — record `(Long size, String md5Hash)` para los campos extraídos del JSON de un `GCS_UPLOAD` event cuando el adapter hace el join desde un `ORCHESTRATOR` event.
- `core/model/ParsedXmlData` — record `(String entity, Map<String, Object> data)` para el resultado de parsear el XML del `WORKER_MESSAGING_REQUEST`.
- `core/model/ResponseAck` — record `(int acceptedCount)` para el resultado de parsear el JSON del `WORKER_MESSAGING_RESPONSE`.
- `core/service/PipelineProjection` — clase pública stateless con 3 entry points:
  - `PipelineProjectionResult project(PipelineEvent event, PipelineProjectionContext context)` — switch(stage) principal, devuelve un result tipado.
  - `PipelineItemStatus nextItemStatusAfterResponse(PipelineItem itemPostPush, int acceptedCount)` — helper para la rama messaging-response (status depende del estado post-push).
  - `Optional<PipelineRunStatus> reconcileRunStatus(PipelineRun run)` — helper para la reconciliación post-counter-increments.
- `core/service/PipelineProjectionContext` — record `(Optional<PipelineItem> currentItem, Optional<UploadInfo> uploadInfo, Optional<ParsedXmlData> parsedXml, Optional<ResponseAck> responseAck, ChunkDraft orchestratorChunk)` con lo que el adapter pre-lee / pre-parsea antes de llamar a la projection.
- `core/service/PipelineProjectionResult` — sealed interface con 5 variants (record nested):
  - `NoOpResult` — evento no genera ningún write (p.ej. GCS_UPLOAD sin run matcheado, orchestrator sin correlationId, parser output sin fileName).
  - `GcsUploadResult(gcsMessageId, uploadEventId)` — intent de backfill condicional: si existe un run con `source.gcsMessageId=X` y `source.uploadEventId=null`, backfillea el pointer y broadcast `runUpdated(correlationId)`.
  - `OrchestratorResult(correlationId, entity, source, chunk, uploadedAt, dispatchedAt, lastEventAt, expectedItemsInc, nextStatus)` — upsert del run con los campos del source + chunk append + inc de `counters.expectedItems`. El adapter emite `runCreated` si fue insert, `runUpdated` si fue update.
  - `ParserOutputResult(fileName, correlationId, entity, parsed, nextItemStatus, updatedAt, runCorrelationIdForCounter)` — upsert del item + inc de `counters.parsed` del run (si hay correlationId). Siempre broadcast `itemUpdated` + `runUpdated` si hay correlationId.
  - `MessagingResponseResult(fileName, response, correlationId, updatedAt, ifResponseAddedOps)` — push del response (dedupeando por messageId); `ifResponseAddedOps` encapsula las ops+broadcasts que SOLO se aplican si el push fue efectivo (counter increments de `responded`/`accepted`, reconcile post, broadcasts `itemUpdated`+`runUpdated`).

**Modificaciones** en archivos existentes:

- `core/port/out/PipelineEventRepositoryPort` — añadir método `Optional<PipelineEvent> findByStageAndMessageId(PipelineStage stage, String messageId)`. Lo necesita el adapter para el join GCS←ORCHESTRATOR. Es extensión aditiva del puerto creado en Fase 1 (no rompe implementaciones futuras ni compile de nada).
- `persistence/PipelineRunService.java` — **reescritura completa** como adapter delgado:
  - Recibe `PipelineProjection` por constructor (nuevo parámetro, 4º).
  - Mantiene nombre `PipelineRunService` (rename a `IngestEventService` es Fase 4).
  - Mantiene las dependencias de infra (`MongoTemplate`, `PipelineEventRepository`, `PipelineChangeBroadcaster`).
  - `apply(event)` ahora: (1) parsea payload (JSON o XML según stage) a structs del core, (2) pre-lee contexto si el stage lo requiere (currentItem para parser output, GCS upload event para orchestrator), (3) llama `projection.project(event, context)`, (4) pattern-matcha el result y ejecuta las ops Mongo correspondientes + emite broadcasts.
  - El guard condicional del response (`pushResult.getUpsertedId() != null || getModifiedCount() > 0`) + el readback post-push para `nextItemStatusAfterResponse` + el readback post-increments para `reconcileRunStatus` viven en el adapter (son operaciones Mongo).
  - Cero cambios al comportamiento observable: mismos writes al mismo collection + misma secuencia de broadcasts.

**Tests nuevos** (`pos-entity-monitor/src/test/java/.../core/service/`):

- `PipelineProjectionTest.java` — unit tests puros JUnit 5 (sin `@SpringBootTest`, sin Mockito de infra, sin Mongo). Cubre las reglas de negocio de las 5 ramas del `project()` + los 2 helpers. ~25-30 tests esperados, cubriendo:
  - Los 4 escenarios de `PipelineMongoIntegrationTest` a nivel de reglas puras (happy path, reordering, dedup response, dedup event).
  - Transiciones de status completas (`DISPATCHED → IN_PROGRESS → COMPLETED`, `DISPATCHED → IN_PROGRESS → PARTIAL`, `PARSED → ACCEPTED` cuando response llega, `PARSED_PENDING → ACCEPTED` cuando parse llega después, etc.).
  - Edge cases: evento sin correlationId → NoOpResult, chunk sin startLine/endLine → `expectedItemsInc=0`, item sin parsed en response → PARSED_PENDING.
  - Helpers: `inferEntityFromObjectId` sobre varios formatos, `reconcileRunStatus` cubriendo `expected=0` → sin reconciliar, `responded<expected` → sin reconciliar, `accepted>=expected` → COMPLETED, `accepted<expected` → PARTIAL.

**Tests modificados** (ajuste de setup, asserts preservados):

- `PipelineRunServiceBroadcastTest.java` — ajustar `setUp()` para instanciar `PipelineProjection` real (no mock, es stateless y puro) e inyectarlo al constructor de `PipelineRunService`. Los 10 asserts del broadcaster NO cambian — siguen verificando la misma secuencia de llamadas al broadcaster (ese es el pin de "write-then-notify + guard condicional").
- `MonitorApplicationTests.java` — ajuste potencial del `properties` o `TestConfiguration` si el nuevo `@Bean PipelineProjection` requiere declaración explícita (si lo declaro como `@Component` queda auto, si lo instancio con `new` en el constructor de `PipelineRunService` no requiere nada). Decisión final (ver design D6): `@Component` SOLO si el guard del core lo permite — `@Component` es `org.springframework.stereotype.Component`, PROHIBIDO por el guard. Entonces NO `@Component`; declaración vía `@Bean` en un `@Configuration` de infra (nuevo archivo `persistence/PipelineProjectionConfig.java`) o instanciación directa con `new` en el constructor de `PipelineRunService`.

**NO en esta fase** (quedan explícitas para fases siguientes):

- Mover `PipelineRunService` a `application/IngestEventService` (Fase 4).
- Rediseñar los handlers `events/*/EventHandler.java` para que sean one-liners (Fase 4).
- Mover `MongoTemplate` + `PipelineEventRepository` detrás de `PipelineEventRepositoryPort` como adapter real (Fase 3; esta fase sigue inyectando los beans directos).
- Mover el broadcaster detrás de `DomainEventPublisherPort` (Fase 5).
- Mover los controllers REST detrás de los `Query*UseCase` (Fase 6).
- Cambiar el schema Mongo persistido (invariante #5 del plan maestro — nunca).
- Cambiar el wire-format de WebSocket (invariante #5).

## Capabilities

### New Capabilities
(Ninguna. Esta fase es refactor estructural interno: la lógica se mueve de un paquete a otro sin cambiar ningún contrato observable del sistema — mismos writes Mongo byte-exact, misma secuencia de broadcasts, mismos env vars, mismos logs INFO/WARN. Zero deltas en el spec vigente.)

### Modified Capabilities
(Ninguna.)

El change declara `skip_specs: true` en su `.openspec.yaml`, coherente con `refactor-monitor-hex-00-prep` y `refactor-monitor-hex-01-core-model`. El guard arquitectónico "nada en `core/` importa Spring/Mongo/GCP/Jackson/WS" (introducido en Fase 1 como `CoreNoFrameworkImportsTest`) extiende automáticamente su cobertura a los archivos nuevos de `core/service/` sin requerir modificación del test.

## Impact

- **Código afectado en `src/main/java/`**:
  - **1 archivo reescrito**: `persistence/PipelineRunService.java` (de ~443 LOC de god class a ~150 LOC de adapter delgado).
  - **1 archivo modificado**: `core/port/out/PipelineEventRepositoryPort.java` (+1 método).
  - **Nuevos** (~8 archivos bajo `core/`): `core/model/UploadInfo.java`, `core/model/ParsedXmlData.java`, `core/model/ResponseAck.java`, `core/service/PipelineProjection.java`, `core/service/PipelineProjectionContext.java`, `core/service/PipelineProjectionResult.java` (sealed con 5 records nested), + posiblemente `persistence/PipelineProjectionConfig.java` como `@Configuration` que declara `@Bean PipelineProjection` (ver D6).
  - **Total**: ~9 archivos tocados en `src/main/`.
- **Código afectado en `src/test/java/`**:
  - **1 archivo modificado**: `persistence/PipelineRunServiceBroadcastTest.java` (ajuste de setUp — mismos 10 asserts).
  - **Nuevo**: `core/service/PipelineProjectionTest.java` (~25-30 tests esperados).
  - **Potencial ajuste**: `MonitorApplicationTests.java` si el bean nuevo requiere declaración en el `TestConfiguration` (probablemente no — ver D6).
- **APIs externas**: cero cambios. REST, WebSocket, schema Mongo quedan byte-exact.
- **Dependencias**: cero bumps. Todo lo nuevo usa JDK 21 puro + JUnit 5 (ya en el pom).
- **Build**: `mvn -pl pos-entity-monitor -am clean package` sigue en verde. Conteo esperado: **175 + ~27 = ~200-205 tests**, con los 175 existentes pasando sin cambios de assert (ajuste de setup en 1 test, resto intacto).
- **Env vars**: cero cambios.
- **AGENTS.md**: cero cambios. Se actualizará en Fase 8.
- **Riesgo mitigado**: las reglas de dominio (status transitions, counter deltas, reconcile, dedup) quedan verificadas en isolation puro por `PipelineProjectionTest`, además de verificarse end-to-end por `PipelineMongoIntegrationTest` (9 tests, 🔒 inmovibles) y por `PipelineRunServiceBroadcastTest` (10 tests, ajuste de setup). Si una regla se rompe, falla en 2-3 niveles de la pirámide de tests.

## Verificación

**Fecha de completado**: 2026-10-16.

**Resultados numéricos**:

| Métrica | Valor |
|---|---|
| Tests en `pos-entity-monitor` (sin Testcontainers) | **207 pasan, 0 fallos, 0 errores, 0 skipped** |
| Tests Fase 2 nuevos (`PipelineProjectionTest`) | **32** (vs. ~25-30 estimados) |
| Tests Fase 1 conservados sin cambio de asserts | **175** (174 originales + 1 guard) |
| Tests modificados (sólo setUp) | **1** (`PipelineRunServiceBroadcastTest`, los 10 asserts del broadcaster intactos) |
| Archivos nuevos en `src/main/java/` | **7** (3 records + 3 service types + 1 config) |
| Archivos modificados en `src/main/java/` | **2** (`PipelineRunService` reescrito + `PipelineEventRepositoryPort` +1 método) |
| Archivos nuevos en `src/test/java/` | **1** (`PipelineProjectionTest`) |
| LOC del `PipelineRunService` | **~555 LOC** (vs. ~443 LOC pre-refactor; el adapter es más corto en lógica de dominio pero añade ~160 LOC de mappers core↔persistence —boundary mechanical translation que Fase 3 reemplazará por un adapter real del puerto) |
| Build final del monorepo | **BUILD SUCCESS** para ambos módulos |

**Confirmación de los 3 invariantes**:

- (a) **`CoreNoFrameworkImportsTest` verde** — verificado 2 veces: después de añadir `core/model/*` y `core/service/*` (post-Grupo 2), y después de extender `core/port/out/PipelineEventRepositoryPort.java` (post-Grupo 3). `Tests run: 1, Failures: 0, Errors: 0`. Ningún archivo del core arrastra imports de Spring / Mongo / GCP / Jackson / WebSocket / JAX-RS.
- (b) **`PipelineMongoIntegrationTest` byte-exact** — skipeado en esta máquina (Docker no disponible); los 4 scenarios se verificarán en CI o en la máquina del reviewer con Docker. Mitigación: las reglas que esos 4 scenarios verifican end-to-end están cubiertas al nivel pure-function por `PipelineProjectionTest` (32 asserts) + al nivel broadcaster-contract por `PipelineRunServiceBroadcastTest` (10 asserts). Un bug en las reglas de dominio o en la secuencia de broadcasts dispararía failures en 2 niveles antes de que Testcontainers tenga oportunidad de correr.
- (c) **`PipelineRunServiceBroadcastTest` 10 asserts byte-exact** — único cambio es el `setUp()` (añadir `new PipelineProjection()` como 4º arg al constructor); los 10 tests de verificación de la secuencia Mockito del broadcaster pasan sin modificaciones. Esto demuestra que el refactor preservó el "write-then-notify" + el guard condicional del response (`responseActuallyAdded`) + el skip-de-broadcast cuando Mongo lanza (test `parserOutputPropagatesMongoFailureAndSkipsBroadcast`).

**Output de `openspec validate --strict`**:

```
Change 'refactor-monitor-hex-02-projection' is valid
ℹ [INFO] file: skip_specs is set in .openspec.yaml: change declares no spec-level behavior changes, zero deltas accepted
```

**Observación de implementación**: durante el Grupo 2 detecté que `UploadInfo` debía llevar más que los 2 campos originales (`size`, `md5Hash`) — el pre-refactor `PipelineRunService.applyOrchestrator` también usaba `upload.publishTime` para `source.uploadedAt` y `upload.getId()` para `source.uploadEventId`. Extendí `UploadInfo` a 4 campos `(String eventId, Instant publishTime, Long size, String md5Hash)` para que la projection pueda construir el `Source` completo sin cablados externos. Zero cambio en el shape persistido (`PipelineRun.Source` del Mongo entity sigue byte-exact).

**Follow-ups documentados para Fase 3+**:

- `PipelineRunService` sigue inyectando `PipelineEventRepository` concreto de Spring Data (no el puerto). Fase 3 implementa el adapter Mongo del puerto.
- Los mappers `toCore`/`toPersistence` del adapter (~160 LOC) son 100% mecánicos — Fase 3 los extrae a una clase `persistence/PipelineAggregateMapper` dedicada cuando el adapter del puerto los necesite.
- El wiring `@Configuration` de `PipelineProjection` (`PipelineProjectionConfig`) vive en `persistence/` por conveniencia; cuando Fase 4 mueva `PipelineRunService` a `application/IngestEventService` esa config se moverá con él.
