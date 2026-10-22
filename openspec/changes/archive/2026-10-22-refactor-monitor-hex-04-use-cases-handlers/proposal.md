# Proposal

## Why

Fase 3 cerró el bucle "puertos declarados ↔ adapters reales" (3 adapters bajo `infra/mongo/` + 3 mappers + reescritura de `PipelineRunService` para consumir los 3 puertos), pero dejó dos clases transicionales en `persistence/`:

- **`PipelineRunService`** (415 LOC): adapter delgado que recibe `persistence.model.PipelineEvent`, lo traduce a core via `PipelineEventDocumentMapper`, hace `switch(stage)` sobre 4 ramas y dispatcha a los puertos. Es efectivamente un use case orchestrator mal nombrado y mal ubicado (vive en `persistence/`, un paquete que ya no es su hogar natural).
- **`PipelineEventWriter`** (84 LOC): facade `@Deprecated` que recibe `(PubSubIncomingMessage, listener, stage)`, construye el `core.PipelineEvent` desde el mensaje Pub/Sub + attrs, llama al puerto, y devuelve `persistence.model.PipelineEvent` para que los handlers lo pasen al service. Es puro boilerplate transicional.

Los 4 handlers (`events/<fuente>/*EventHandler`) hoy ejecutan 3 líneas idénticas: `log.info(...)` + `event = eventWriter.append(message, LISTENER, STAGE)` + `runService.apply(event)`. Esta secuencia duplicada ("log + append + apply") es el síntoma del plan maestro §6.2: "los handlers deben quedar como one-liners que llamen al caso de uso".

El plan maestro §7 Fase 4 pide: (a) crear `IngestEventService` implementando `IngestEventUseCase` (inbound port ya declarado en Fase 1), (b) reescribir los 4 handlers como one-liners, (c) **eliminar `PipelineRunService` como god class** — su lógica se distribuye entre `IngestEventService` + los puertos ya cableados en Fase 3. Como follow-up documentado en el proposal de Fase 3, `PipelineEventWriter` también se elimina (su `append` queda absorbido en el use case).

Esta fase también centraliza el **logging** (invariante del plan: "la secuencia fija 'log + append + apply + broadcast' que hoy vive implícita entre `PubSubListenerRegistrar.dispatch` y cada handler se centraliza en `IngestEventService`") usando un formato uniforme `"{listener} event: messageId=... publishTime=... attributes=... payloadUtf8=..."` que preserva byte-exact el contenido estructurado verificado por los 4 `*EventHandlerTest` (los tests actuales afirman sobre el contenido — `messageId=...`, `publishTime=...`, `attributes...` — nunca sobre el prefijo del log, confirmado por lectura directa).

## What Changes

**Nueva clase en `application/`**:

- `application/IngestEventService.java` — implementa `core.port.in.IngestEventUseCase`. Firma pública: `void ingest(IncomingMessage message, String listener, PipelineStage stage)`. Responsabilidades:
  1. Loggear a INFO: `"{listener} event: messageId={} publishTime={} attributes={} payloadUtf8={}"` (consolida los 4 formatos actuales de handler a uno solo, parametrizado por listener name).
  2. Construir el `core.model.PipelineEvent` desde el `IncomingMessage` + attrs (extrae `x-correlation-id` → `correlationId`, `x-file-name` → `fileName`, `x-module-name` → `moduleName`, `Instant.now()` → `receivedAt`).
  3. Delegar al `PipelineEventRepositoryPort.append(coreEvent)` para dedupe idempotente por `(listener, messageId)`.
  4. Dispatchar por `stage` a 4 ramas `applyXxx` (hoy inline en `PipelineRunService`): GCS backfill, orchestrator upsert + broadcast runCreated/runUpdated, parser output upsert + incrementCounter + broadcasts, messaging response dedup push + reconcile.
  5. Mantener el pattern write-then-notify: broadcasts fire **solo después** de que el puerto confirme el write.

  Constructor: `(PipelineEventRepositoryPort, PipelineRunRepositoryPort, PipelineItemRepositoryPort, PipelineChangeBroadcaster, PipelineProjection)` — **5 args**, sin el `PipelineEventDocumentMapper` que necesitaba el service post-Fase-3 (el use case construye el core.PipelineEvent desde cero, nunca traduce doc→core).

- Parsing inline (D7 de Fase 3 preservado): los helpers `extractXmlData`, `extractAcceptedCount`, `tryParseJson`, `intOrNull`, `coreChunkFromPayload`, `stripNamespace` se mueven tal cual desde `PipelineRunService` a `IngestEventService` (zero cambio funcional). Constantes `ATTR_GCS_MESSAGE_ID`, `ATTR_SOURCE_BUCKET`, `ATTR_SOURCE_OBJECT_ID`, `ATTR_SOURCE_GENERATION`, `ATTR_CORRELATION_ID`, `ATTR_FILE_NAME`, `ATTR_MODULE_NAME` también. Follow-up `refactor-monitor-hex-04b-extract-parsers` (opcional) queda documentado para extraer parsing a `infra/parsing/*` si el use case crece por sumar nuevas entidades.

**Handlers reescritos a one-liners** (4 archivos, cambio mecánico idéntico):

- `events/filestorage/GcsUploadEventHandler.java`
- `events/orchestrator/ExratesOrchestratorEventHandler.java`
- `events/worker/messaging/WorkerMessagingRequestEventHandler.java`
- `events/worker/messaging/WorkerMessagingResponseEventHandler.java`

Cada handler queda como:

```java
@Component("<beanName>")
public class XxxEventHandler implements PubSubMessageHandler {
    private static final String LISTENER = "<listener-name>";
    private static final PipelineStage STAGE = PipelineStage.XXX;

    private final IngestEventUseCase ingestEventUseCase;

    public XxxEventHandler(IngestEventUseCase ingestEventUseCase) {
        this.ingestEventUseCase = ingestEventUseCase;
    }

    @Override
    public void handle(PubSubIncomingMessage message) {
        ingestEventUseCase.ingest(toIncomingMessage(message), LISTENER, STAGE);
    }

    private static IncomingMessage toIncomingMessage(PubSubIncomingMessage m) {
        return new IncomingMessage(m.messageId(), m.publishTime(), m.payload(), m.attributes());
    }
}
```

El helper `toIncomingMessage` es local al handler (una línea; traducción de `pubsub.*` → `core.model.*` que vive en el borde donde es relevante). El log, el append, el apply y los broadcasts desaparecen del handler. Zero imports a `persistence.*` o `com.google.cloud.*` desde el handler (solo `pubsub.PubSubIncomingMessage` + `pubsub.PubSubMessageHandler` + `core.model.IncomingMessage` + `core.model.PipelineStage` + `core.port.in.IngestEventUseCase`).

**Clases eliminadas**:

- `persistence/PipelineRunService.java` (415 LOC) → su lógica se mueve íntegra a `application/IngestEventService.java` + se preservan sus 4 branch methods como `applyGcsUpload`/`applyOrchestrator`/`applyParserOutput`/`applyMessagingResponse` (package-private) para que los tests sigan pudiendo ejercitar cada rama en aislamiento.
- `persistence/PipelineEventWriter.java` (84 LOC) → absorbido completamente por `IngestEventService.ingest()`. La construcción del `core.PipelineEvent` desde `IncomingMessage` + attrs vive ahora en el use case.

**Tests reescritos** (4 handlers + 1 service):

- `test/events/filestorage/GcsUploadEventHandlerTest.java` — pasa de 2 tests (`logsInfoLineWithAllFieldsAndPersists` + `logsHexFallbackForNonUtf8Payload`) a 2 tests nuevos (`handleDelegatesToIngestUseCaseWithCorrectStage` + `handleTranslatesPubSubMessageToIncomingMessage`). Elimina `ListAppender` (log ya no vive en el handler). Verifica con Mockito que el handler llama al use case con los args correctos.
- `test/events/orchestrator/ExratesOrchestratorEventHandlerTest.java` — ídem.
- `test/events/worker/messaging/WorkerMessagingRequestEventHandlerTest.java` — ídem.
- `test/events/worker/messaging/WorkerMessagingResponseEventHandlerTest.java` — ídem.
- `test/persistence/PipelineRunServiceBroadcastTest.java` → **movido y renombrado** a `test/application/IngestEventServiceBroadcastTest.java`. Los 10 asserts `verify(broadcaster)...` siguen byte-exact. Setup cambia solo en el constructor (instancia `IngestEventService` sin `PipelineEventDocumentMapper`). Los helpers `event()`/`orchestratorEvent()`/`parserEvent()`/`responseEvent()` ahora construyen `IncomingMessage` + lo pasan via `ingest(message, listener, stage)` en vez de llamar directamente a los applyXxx (o se preservan los applyXxx package-private; ver D4 del design para la decisión).

**Nuevo test**:

- `test/application/IngestEventServiceLogTest.java` — 2 tests: (a) `ingestLogsListenerPrefixedInfoLine` verifica el formato uniforme `"{listener} event: ..."` con los 4 listener names, (b) `ingestLogsHexFallbackForNonUtf8Payload` preserva el fallback hex. Usa `ListAppender<ILoggingEvent>` + mocks de los 3 ports (el log ocurre antes del append, así que los mocks pueden ser no-op).

**Lo que NO cambia**:

- `core.port.in.IngestEventUseCase.java` — sin cambios (ya declarado en Fase 1 con la firma exacta `ingest(IncomingMessage, String, PipelineStage)`).
- Los 3 puertos out — sin cambios.
- Los 3 adapters Mongo + 3 mappers (Fase 3) — sin cambios.
- `PipelineProjection` (Fase 2) — sin cambios.
- `PipelineChangeBroadcaster` + wire-formats WS — sin cambios (Fase 5 los toca).
- `PubSubListenerRegistrar` + framework `pubsub/*` — sin cambios (invariante #1 del plan).
- Schema Mongo + REST + env vars — zero cambios observables.

## Capabilities

### New Capabilities

(Ninguna. Esta fase es refactor estructural: la lógica se mueve de `persistence/*` a `application/*` sin cambiar ningún contrato observable del sistema — mismos writes Mongo byte-exact, misma secuencia de broadcasts, mismo schema, mismos env vars, mismos tests end-to-end. Zero deltas en el spec vigente.)

### Modified Capabilities

(Ninguna.)

El change declara `skip_specs: true` en su `.openspec.yaml`, coherente con `refactor-monitor-hex-00-prep` → `refactor-monitor-hex-03-event-repository-adapter`. El guard arquitectónico `CoreNoFrameworkImportsTest` sigue verde (los handlers delgados reducen aún más el acoplamiento del core con infra).

## Impact

- **Código afectado en `src/main/java/`**:
  - **1 archivo nuevo**: `application/IngestEventService.java` (~380-410 LOC estimados; absorbe toda la lógica del `PipelineRunService` + la construcción del core event del `PipelineEventWriter` + el logging centralizado).
  - **2 archivos eliminados**: `persistence/PipelineRunService.java` (415 LOC), `persistence/PipelineEventWriter.java` (84 LOC) — total ~499 LOC removidos de `persistence/`.
  - **4 handlers reescritos**: cada uno pasa de ~45 LOC a ~25 LOC (one-liner + helper `toIncomingMessage` + constantes). Reducción total: ~80 LOC.
  - **Total**: ~7 archivos tocados en `src/main/`. LOC neto: ~−200 (menos código total; mismo comportamiento).
- **Código afectado en `src/test/java/`**:
  - **4 archivos reescritos**: los 4 `*EventHandlerTest` (eliminación de `ListAppender` + verificación de delegación a use case). Reducción esperada de ~30 LOC por archivo.
  - **1 archivo movido + renombrado**: `test/persistence/PipelineRunServiceBroadcastTest.java` → `test/application/IngestEventServiceBroadcastTest.java`. Los 10 asserts broadcast byte-exact.
  - **1 archivo nuevo**: `test/application/IngestEventServiceLogTest.java` (2 tests para log centralizado).
  - **Total**: ~6 archivos tocados en `src/test/`. 274 tests pre-Fase-4 → **~272 post-Fase-4** (−2 tests "logs" migrados de handlers + 2 tests nuevos de logging centralizado = neto 0 ± 2 según cómo se desglosen).
- **Imports a eliminar en `src/main/java/`**:
  - De los 4 handlers: `org.poscompiler.monitor.persistence.PipelineEventWriter`, `org.poscompiler.monitor.persistence.PipelineRunService`, `org.poscompiler.monitor.persistence.model.PipelineEvent`, `org.poscompiler.monitor.persistence.model.PipelineStage` (reemplazado por el enum core), `org.slf4j.Logger`, `org.slf4j.LoggerFactory`.
  - Imports nuevos en handlers: `org.poscompiler.monitor.core.model.IncomingMessage`, `org.poscompiler.monitor.core.model.PipelineStage` (core), `org.poscompiler.monitor.core.port.in.IngestEventUseCase`.
- **APIs externas**: cero cambios. REST, WebSocket, schema Mongo, ACK/NACK, env vars, logs estructurados — todo byte-exact.
- **Dependencias**: cero bumps.
- **Build**: `mvn -pl pos-entity-monitor -am clean package` sigue en verde. Conteo esperado: **~272 tests** (sin Testcontainers; con Docker: ~280). Los 8-9 tests de `PipelineMongoIntegrationTest` siguen pasando contra el nuevo cableado sin modificar asserts (Spring Boot autowirea `IngestEventService` + los 3 adapters + los 3 ports igual que antes autowireaba `PipelineRunService` + los adapters — los handlers inyectan la nueva interfaz pero el grafo de dependencies termina en los mismos adapters Mongo).
- **Env vars**: cero cambios.
- **AGENTS.md**: cero cambios. Se actualizará en Fase 8.
- **Riesgo mitigado**: la eliminación de `PipelineRunService` y `PipelineEventWriter` se verifica a 3 niveles — (a) `IngestEventServiceBroadcastTest` cubre los 10 verify(broadcaster) byte-exact (mismo pin de write-then-notify que Fase 2/3), (b) `IngestEventServiceLogTest` cubre el log centralizado uniforme, (c) `PipelineMongoIntegrationTest` cubre end-to-end contra `mongo:7` (si Docker disponible). El guard `CoreNoFrameworkImportsTest` sigue verde porque ningún archivo nuevo del core cambia y los handlers reducen (no incrementan) su footprint de imports.

## Verificación

Fase 4 cerrada en verde el 16 de octubre de 2026. Todo lo verificado:

### Tests

- `mvn -pl pos-entity-monitor -am test '-Dtest=!PipelineMongoIntegrationTest'` → **279 tests, 0 fallos, 0 errores, 0 skipped**.
- `mvn -pl pos-entity-monitor -am clean package` → **BUILD SUCCESS, 287 tests, 0 fallos, 8 skipped** (los 8 scenarios de `PipelineMongoIntegrationTest` requieren Docker Desktop que no estaba corriendo; el `@Testcontainers(disabledWithoutDocker = true)` los saltea limpio, exactamente lo esperado).
- JAR generado: `pos-entity-monitor-0.1.0-SNAPSHOT.jar`.
- Conteo pre-Fase-4: 274 tests. Conteo post-Fase-4 sin Docker: 279 (+5 netos; los 10 broadcast tests se preservaron byte-exact en la clase renombrada, se añadieron los 5 del nuevo `IngestEventServiceLogTest`, y los 8 handler tests se reescribieron sin cambiar la cantidad).
- Cobertura por los 3 pins acordados en el design:
  - **Write-then-notify**: `IngestEventServiceBroadcastTest` → 10/10 verdes, 10 `verify(broadcaster)` byte-exact con la versión pre-Fase-4 (migración limpia desde `PipelineRunServiceBroadcastTest` via `git mv` + rename class + rewrite setup; los 10 asserts no mutaron).
  - **Log centralizado uniforme**: `IngestEventServiceLogTest` → 5/5 verdes (4 por listener con prefijo `"{listener} event:"` + 1 fallback hex para payload no-UTF-8).
  - **Guard arquitectónico**: `CoreNoFrameworkImportsTest` → verde (Fase 4 no toca el core; solo añade un consumidor en `application/` y elimina 2 en `persistence/`).
- End-to-end integración (Testcontainers): `PipelineMongoIntegrationTest` fue migrado al `IngestEventUseCase` + readback via `MongoTemplate` para recuperar el `ObjectId` asignado por el adapter. Compilación verde; ejecución pendiente de Docker (igual contrato que Fase 3).

### Métricas de código

- `application/IngestEventService.java`: **477 LOC** (incluye javadoc denso; el código ejecutable estimado es ~290 LOC — absorbe la totalidad del `PipelineRunService` 415 LOC y del `PipelineEventWriter` 84 LOC, incluyendo los 7 constantes de attrs + 6 helpers de parsing).
- Handlers post-Fase-4: `GcsUploadEventHandler` 39 LOC, `ExratesOrchestratorEventHandler` 44, `WorkerMessagingRequestEventHandler` 44, `WorkerMessagingResponseEventHandler` 42 (promedio ~42). Pre-Fase-4 tenían ~45-55 LOC (incluían logger field, 2 inyecciones de deps + log statement de 5 líneas + append + apply). Reducción en LOC es modesta (~5-15 por handler), pero elimina:
  - El `Logger log` field + imports SLF4J (ya no logean localmente).
  - 2 inyecciones de deps a `persistence.*` (reemplazadas por 1 inyección al port de `core.port.in.*`).
  - El bloque `log.info("<prefix> event: ...")` de 5 líneas + el `eventWriter.append(message, LISTENER, STAGE)` + el `runService.apply(event)`.
  - Reemplazados por el one-liner `ingestEventUseCase.ingest(toIncomingMessage(message), LISTENER, STAGE);` + el helper `toIncomingMessage(PubSubIncomingMessage)` de 3 líneas.
- Eliminado: `persistence/PipelineRunService.java` (415 LOC) + `persistence/PipelineEventWriter.java` (84 LOC) = **−499 LOC removidos de `persistence/*`**.
- Tests: `IngestEventServiceBroadcastTest` 261 LOC (byte-exact copia del `PipelineRunServiceBroadcastTest` 262 LOC pre-Fase-4; diff literal: 1 línea del constructor que pasó de 6 args a 5), `IngestEventServiceLogTest` 193 LOC nuevos.

### Greps de verificación

- `rg "^import.*PipelineRunService|^import.*PipelineEventWriter" pos-entity-monitor/src/` → **vacío** (ningún archivo del repo las importa; clases eliminadas).
- `rg -l "import org.poscompiler.monitor.persistence" pos-entity-monitor/src/main/java/org/poscompiler/monitor/events/` → **vacío** (los 4 handlers no importan nada de `persistence/*`).
- `rg -c "import org.poscompiler.monitor.core.port.in.IngestEventUseCase" pos-entity-monitor/src/main/java/org/poscompiler/monitor/events/` → **4 matches** (uno por handler, exactamente lo esperado).
- `rg "PipelineRunService|PipelineEventWriter" pos-entity-monitor/src/main/java/` → quedan **16 referencias en bloques `{@link}`/`{@code}` del javadoc** (en archivos como `PipelineRunRepository`, `PipelineEventRepository`, `PipelineChangeBroadcaster`, `ResponseAck`, etc.). No afectan el compile ni el bytecode; su limpieza queda explícitamente para **Fase 8 (`refactor-monitor-hex-08-cleanup-verify`)** que ya está planificada para auditar y actualizar comentarios obsoletos.

### Validación OpenSpec

- `npx openspec validate refactor-monitor-hex-04-use-cases-handlers --strict` → **Change is valid** con `[INFO]` confirmando `skip_specs: true` (change refactor estructural puro, zero deltas).

### Decisiones del usuario cumplidas

- **D1 scope**: eliminación completa de `PipelineRunService` + `PipelineEventWriter` ejecutada. `IngestEventService` en `application/` absorbió toda la lógica. Zero clases shim.
- **D2 logging**: centralizado con formato uniforme `"{listener} event: messageId=... publishTime=... attributes=... payloadUtf8=..."` en `IngestEventService.ingest()`. 4 formatos distintos pre-Fase-4 → 1 formato parametrizado por listener name.
- **D3 parsing**: helpers inline en `IngestEventService` (`extractXmlData`, `extractAcceptedCount`, `tryParseJson`, `intOrNull`, `coreChunkFromPayload`, `stripNamespace`) + 7 constantes de attrs. Zero extracción a `infra/parsing/*`; follow-up `refactor-monitor-hex-04b-extract-parsers` queda documentado como opcional.

### Riesgo R2 (log prefix cambió para GCS)

Confirmado: el log del handler GCS cambia de prefix `"GCS upload event:"` → `"gcs-upload event:"`. Los otros 3 handlers (orchestrator, worker-messaging-request/response) ya usaban el prefix `"{listener} event:"` desde su creación, así que son idénticos. **Acción pendiente operacional** (fuera del scope del change): comunicar al equipo de ops/observabilidad para actualizar queries en Kibana / GCP Logging / Datadog que filtren por `"GCS upload event"` — reemplazarlas por `"gcs-upload event"`.

### Follow-ups documentados

- **Fase 5 (`refactor-monitor-hex-05-ws-ports`)**: extraer `DomainEventPublisherPort` del broadcaster concreto. `IngestEventService` pasará a depender del puerto en vez del broadcaster — cambio mecánico en el constructor + mocks del test. Los 10 asserts de `IngestEventServiceBroadcastTest` siguen válidos byte-exact (el mock cambia de tipo, los `verify(...)` no cambian).
- **Fase 4b opcional (`refactor-monitor-hex-04b-extract-parsers`)**: extraer parsing a `infra/parsing/*` como beans dedicados (`OrchestratorPayloadParser`, `ParserXmlExtractor`, `MessagingResponsePayloadParser`). Reduce el `IngestEventService` a ~250 LOC y habilita testing granular + Open/Closed sobre nuevas entidades. No bloquea nada.
- **Fase 8 (`refactor-monitor-hex-08-cleanup-verify`)**: limpiar las 16 referencias a `PipelineRunService`/`PipelineEventWriter` que quedaron en bloques javadoc de archivos aún vigentes (`PipelineRunRepository`, `PipelineChangeBroadcaster`, `PipelineProjection`, etc.). Añadir un guard arquitectónico que valide que `application/*` no importa `com.google.cloud.*` ni `com.mongodb.*`. Actualizar `AGENTS.md` con la nueva ubicación del use case + el cambio del log prefix de GCS (R2).

### Estado del repositorio tras Fase 4

```
D  pos-entity-monitor/src/main/java/org/poscompiler/monitor/persistence/PipelineEventWriter.java
D  pos-entity-monitor/src/main/java/org/poscompiler/monitor/persistence/PipelineRunService.java
??  pos-entity-monitor/src/main/java/org/poscompiler/monitor/application/IngestEventService.java
M  pos-entity-monitor/src/main/java/org/poscompiler/monitor/events/filestorage/GcsUploadEventHandler.java
M  pos-entity-monitor/src/main/java/org/poscompiler/monitor/events/orchestrator/ExratesOrchestratorEventHandler.java
M  pos-entity-monitor/src/main/java/org/poscompiler/monitor/events/worker/messaging/WorkerMessagingRequestEventHandler.java
M  pos-entity-monitor/src/main/java/org/poscompiler/monitor/events/worker/messaging/WorkerMessagingResponseEventHandler.java
RM pos-entity-monitor/src/test/java/org/poscompiler/monitor/persistence/PipelineRunServiceBroadcastTest.java → application/IngestEventServiceBroadcastTest.java
??  pos-entity-monitor/src/test/java/org/poscompiler/monitor/application/IngestEventServiceLogTest.java
M  pos-entity-monitor/src/test/java/org/poscompiler/monitor/events/filestorage/GcsUploadEventHandlerTest.java
M  pos-entity-monitor/src/test/java/org/poscompiler/monitor/events/orchestrator/ExratesOrchestratorEventHandlerTest.java
M  pos-entity-monitor/src/test/java/org/poscompiler/monitor/events/worker/messaging/WorkerMessagingRequestEventHandlerTest.java
M  pos-entity-monitor/src/test/java/org/poscompiler/monitor/events/worker/messaging/WorkerMessagingResponseEventHandlerTest.java
M  pos-entity-monitor/src/test/java/org/poscompiler/monitor/persistence/PipelineMongoIntegrationTest.java
```

Total: **1 archivo nuevo + 2 eliminados + 4 handlers reescritos + 1 test movido+renombrado + 1 test nuevo + 4 handler tests reescritos + 1 test de integración migrado al use case**. Zero cambios en los 4 artefactos del change OpenSpec (quedarán modificados al final al marcar las 79 tasks + añadir esta sección).
