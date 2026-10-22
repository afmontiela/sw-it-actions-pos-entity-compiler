# Tasks

## 1. Crear `application/IngestEventService` absorbiendo `PipelineRunService` + `PipelineEventWriter`

- [x] 1.1 Crear directorio `pos-entity-monitor/src/main/java/org/poscompiler/monitor/application/` (nuevo paquete, no existía).
- [x] 1.2 Crear `application/IngestEventService.java`:
  - [x] 1.2.1 `@Service` + implementa `core.port.in.IngestEventUseCase`.
  - [x] 1.2.2 Constructor con **5 args**: `(PipelineEventRepositoryPort, PipelineRunRepositoryPort, PipelineItemRepositoryPort, PipelineChangeBroadcaster, PipelineProjection)`. **No** incluye `PipelineEventDocumentMapper` (ver design D8/R1).
  - [x] 1.2.3 Logger estático `Logger log = LoggerFactory.getLogger(IngestEventService.class)`.
  - [x] 1.2.4 Preservar las constantes `ATTR_GCS_MESSAGE_ID`, `ATTR_SOURCE_BUCKET`, `ATTR_SOURCE_OBJECT_ID`, `ATTR_SOURCE_GENERATION`, `ATTR_CORRELATION_ID`, `ATTR_FILE_NAME`, `ATTR_MODULE_NAME` desde `PipelineRunService` (copy verbatim).
  - [x] 1.2.5 Preservar los helpers privados `extractXmlData`, `extractAcceptedCount`, `tryParseJson`, `intOrNull`, `coreChunkFromPayload`, `stripNamespace` desde `PipelineRunService` (copy verbatim; parsing inline por D7).
- [x] 1.3 Implementar el entry point `public void ingest(IncomingMessage message, String listener, PipelineStage stage)`:
  - [x] 1.3.1 Log INFO uniforme: `log.info("{} event: messageId={} publishTime={} attributes={} payloadUtf8={}", listener, message.messageId(), message.publishTime(), message.attributes(), message.payloadAsUtf8())`.
  - [x] 1.3.2 Construir `core.model.PipelineEvent` desde el `IncomingMessage` + attrs:
    - `receivedAt = Instant.now()`
    - `correlationId = attrs.get(ATTR_CORRELATION_ID)`
    - `fileName = attrs.get(ATTR_FILE_NAME)`
    - `moduleName = attrs.get(ATTR_MODULE_NAME)`
    - resto de campos: `(_id = null, listener, stage, messageId, publishTime, attributes, payload, receivedAt, correlationId, fileName, moduleName, payloadAsUtf8)`.
    - Nota: usar los mismos nombres de param que el `PipelineEventWriter.append` actual para preservar byte-exact.
  - [x] 1.3.3 Llamar `coreEvent = eventRepositoryPort.append(coreEvent)` (el adapter devuelve el core event con `_id` populado).
  - [x] 1.3.4 Dispatchar `switch(stage)` a los 4 applyXxx package-private. Default lanza `IllegalStateException("unexpected stage: " + stage)`.
- [x] 1.4 Implementar los 4 branch methods **package-private** (ver design D4):
  - [x] 1.4.1 `void applyGcsUpload(core.PipelineEvent event)` — copy de `PipelineRunService.applyGcsUpload` byte-exact (ya consume los puertos tras Fase 3).
  - [x] 1.4.2 `void applyOrchestrator(core.PipelineEvent event)` — copy byte-exact.
  - [x] 1.4.3 `void applyParserOutput(core.PipelineEvent event)` — copy byte-exact.
  - [x] 1.4.4 `void applyMessagingResponse(core.PipelineEvent event)` — copy byte-exact.
- [x] 1.5 Verificar imports del archivo: **cero** imports de `com.mongodb.*`, `org.bson.*`, `persistence.*`, `com.google.cloud.*`. Permitidos: `core.model.*`, `core.port.in.*`, `core.port.out.*`, `core.service.*`, `websocket.PipelineChangeBroadcaster`, Spring `@Service`, SLF4J, Jackson `JsonNode`/`ObjectMapper`, JDK (`java.time.*`, `java.util.*`, `java.util.regex.*`, XML parsers).
- [x] 1.6 Compilar: `mvn -pl pos-entity-monitor -am compile`. Zero errores.

## 2. Reescribir los 4 handlers a one-liners

- [x] 2.1 `events/filestorage/GcsUploadEventHandler.java`:
  - [x] 2.1.1 Eliminar campos: `Logger log`, `PipelineEventWriter eventWriter`, `PipelineRunService runService`.
  - [x] 2.1.2 Inyectar: `IngestEventUseCase ingestEventUseCase`.
  - [x] 2.1.3 Preservar constantes: `LISTENER = "gcs-upload"`, nueva constante `STAGE = PipelineStage.GCS_UPLOAD`.
  - [x] 2.1.4 Reescribir `handle(PubSubIncomingMessage)` a `ingestEventUseCase.ingest(toIncomingMessage(message), LISTENER, STAGE);` (1 línea).
  - [x] 2.1.5 Añadir helper `private static IncomingMessage toIncomingMessage(PubSubIncomingMessage m) { return new IncomingMessage(m.messageId(), m.publishTime(), m.payload(), m.attributes()); }`.
  - [x] 2.1.6 Verificar imports eliminados: `persistence.PipelineEventWriter`, `persistence.PipelineRunService`, `persistence.model.PipelineEvent`, `persistence.model.PipelineStage`, `org.slf4j.*`.
  - [x] 2.1.7 Verificar imports añadidos: `core.model.IncomingMessage`, `core.model.PipelineStage`, `core.port.in.IngestEventUseCase`.
- [x] 2.2 `events/orchestrator/ExratesOrchestratorEventHandler.java`:
  - [x] 2.2.1 Mismo patrón que 2.1 con `LISTENER = "orchestrator-exrates"`, `STAGE = PipelineStage.ORCHESTRATOR`.
- [x] 2.3 `events/worker/messaging/WorkerMessagingRequestEventHandler.java`:
  - [x] 2.3.1 Mismo patrón con `LISTENER = "worker-messaging-request"`, `STAGE = PipelineStage.WORKER_MESSAGING_REQUEST`.
- [x] 2.4 `events/worker/messaging/WorkerMessagingResponseEventHandler.java`:
  - [x] 2.4.1 Mismo patrón con `LISTENER = "worker-messaging-response"`, `STAGE = PipelineStage.WORKER_MESSAGING_RESPONSE`.
- [x] 2.5 Compilar: `mvn -pl pos-entity-monitor -am compile`. Zero errores.
- [x] 2.6 Verificar: `rg "import org.poscompiler.monitor.persistence" pos-entity-monitor/src/main/java/org/poscompiler/monitor/events/` → zero matches.
- [x] 2.7 Verificar: `rg "import org.poscompiler.monitor.core.port.in.IngestEventUseCase" pos-entity-monitor/src/main/java/org/poscompiler/monitor/events/` → 4 matches (uno por handler).

## 3. Reescribir los 4 `*EventHandlerTest`

- [x] 3.1 `test/events/filestorage/GcsUploadEventHandlerTest.java`:
  - [x] 3.1.1 Eliminar: `ListAppender<ILoggingEvent>`, `Logger`, `@BeforeEach` que configura el appender, cualquier assert sobre `appender.list`.
  - [x] 3.1.2 Eliminar: mocks de `PipelineEventWriter` y `PipelineRunService`, verificaciones `verify(eventWriter)...` y `verify(runService)...`.
  - [x] 3.1.3 Añadir mock: `IngestEventUseCase useCase = mock(IngestEventUseCase.class);`
  - [x] 3.1.4 Instanciar: `GcsUploadEventHandler handler = new GcsUploadEventHandler(useCase);`
  - [x] 3.1.5 Test 1 `handleDelegatesToIngestUseCaseWithCorrectStageAndListener`:
    - Construir `PubSubIncomingMessage` con `messageId`, `publishTime`, `payload` ("hello" UTF-8), `attributes` (map con 2-3 entries).
    - Llamar `handler.handle(msg)`.
    - `ArgumentCaptor<IncomingMessage>` + `verify(useCase).ingest(captor.capture(), eq("gcs-upload"), eq(PipelineStage.GCS_UPLOAD))`.
    - Afirmar: `captured.messageId() == "msg-1"`, `captured.publishTime() == publishTime`, `arrayEquals(captured.payload(), "hello".getBytes(UTF_8))`, `captured.attributes().equals(attrs)`.
  - [x] 3.1.6 Test 2 `handleTranslatesPayloadByteExactIncludingNonUtf8` (reemplaza al antiguo `logsHexFallbackForNonUtf8Payload`):
    - Construir mensaje con `payload = new byte[]{(byte)0xFF, (byte)0xFE}` (no es UTF-8 válido).
    - Llamar handler, capturar.
    - Afirmar que el payload del `IncomingMessage` capturado es byte-exact (`assertArrayEquals(new byte[]{(byte)0xFF, (byte)0xFE}, captured.payload())`). El fallback hex es responsabilidad de `payloadAsUtf8()` del core.IncomingMessage y se testea en el service.
- [x] 3.2 `test/events/orchestrator/ExratesOrchestratorEventHandlerTest.java`:
  - [x] 3.2.1 Mismo patrón con `verify(useCase).ingest(..., eq("orchestrator-exrates"), eq(PipelineStage.ORCHESTRATOR))`.
- [x] 3.3 `test/events/worker/messaging/WorkerMessagingRequestEventHandlerTest.java`:
  - [x] 3.3.1 Mismo patrón con `verify(useCase).ingest(..., eq("worker-messaging-request"), eq(PipelineStage.WORKER_MESSAGING_REQUEST))`.
- [x] 3.4 `test/events/worker/messaging/WorkerMessagingResponseEventHandlerTest.java`:
  - [x] 3.4.1 Mismo patrón con `verify(useCase).ingest(..., eq("worker-messaging-response"), eq(PipelineStage.WORKER_MESSAGING_RESPONSE))`.
- [x] 3.5 Correr: `mvn -pl pos-entity-monitor -am test -Dtest='*EventHandlerTest'`. 8 tests → **8 verdes**.

## 4. Migrar `PipelineRunServiceBroadcastTest` → `IngestEventServiceBroadcastTest`

- [x] 4.1 `git mv pos-entity-monitor/src/test/java/org/poscompiler/monitor/persistence/PipelineRunServiceBroadcastTest.java pos-entity-monitor/src/test/java/org/poscompiler/monitor/application/IngestEventServiceBroadcastTest.java`.
- [x] 4.2 Renombrar la clase: `class PipelineRunServiceBroadcastTest` → `class IngestEventServiceBroadcastTest`.
- [x] 4.3 Cambiar paquete: `package org.poscompiler.monitor.persistence;` → `package org.poscompiler.monitor.application;`.
- [x] 4.4 Ajustar imports:
  - Eliminar: `org.poscompiler.monitor.persistence.PipelineRunService`, `org.poscompiler.monitor.persistence.model.*` (si quedan referencias).
  - Añadir: `org.poscompiler.monitor.application.IngestEventService`.
- [x] 4.5 Cambiar el campo bajo test: `PipelineRunService service` → `IngestEventService service`.
- [x] 4.6 Ajustar el constructor en `@BeforeEach`:
  - Antes (Fase 3): `new PipelineRunService(eventRepositoryPort, runRepositoryPort, itemRepositoryPort, broadcaster, projection, eventDocumentMapper)` (6 args).
  - Después (Fase 4): `new IngestEventService(eventRepositoryPort, runRepositoryPort, itemRepositoryPort, broadcaster, projection)` (5 args).
  - Eliminar el mock de `PipelineEventDocumentMapper` del setup.
- [x] 4.7 Verificar que los 10 `verify(broadcaster)...` **permanecen byte-exact** (zero cambio textual).
- [x] 4.8 Verificar que los helpers `event()`, `orchestratorEvent()`, `parserEvent()`, `responseEvent()` y las llamadas `service.applyXxx(coreEvent)` **permanecen byte-exact** (zero cambio textual; se preservan las branch methods package-private por D4).
- [x] 4.9 Correr: `mvn -pl pos-entity-monitor -am test -Dtest=IngestEventServiceBroadcastTest`. 10 tests → **10 verdes**, 10 asserts byte-exact.

## 5. Crear `IngestEventServiceLogTest` (centralización del log)

- [x] 5.1 Crear `pos-entity-monitor/src/test/java/org/poscompiler/monitor/application/IngestEventServiceLogTest.java`.
- [x] 5.2 Setup:
  - Mocks de los 3 ports + broadcaster (`org.mockito.Mockito.mock`).
  - `PipelineProjection projection = new PipelineProjection()` (real; `PipelineProjection` es puro, zero deps externas).
  - `IngestEventService service = new IngestEventService(eventRepositoryPort, runRepositoryPort, itemRepositoryPort, broadcaster, projection);`.
  - Stub mínimo: `when(eventRepositoryPort.append(any())).thenAnswer(inv -> inv.getArgument(0, core.PipelineEvent.class))` (preserva el core event; el stage del log ocurre antes del append así que ni importa).
  - `ListAppender<ILoggingEvent> appender = new ListAppender<>(); ... logger.addAppender(appender); appender.start();`.
- [x] 5.3 Test 1 `ingestLogsListenerPrefixedInfoLineForAllFourListeners` (parametrizado o 4 tests separados):
  - Para cada `(listener, stage)` en `[("gcs-upload", GCS_UPLOAD), ("orchestrator-exrates", ORCHESTRATOR), ("worker-messaging-request", WORKER_MESSAGING_REQUEST), ("worker-messaging-response", WORKER_MESSAGING_RESPONSE)]`:
    - Construir `IncomingMessage msg = new IncomingMessage("msg-X", Instant.parse("..."), "body".getBytes(UTF_8), Map.of("x-correlation-id", "cid-X"))`.
    - `service.ingest(msg, listener, stage)`.
    - `String formatted = appender.list.get(N).getFormattedMessage();` (índice según el orden del test).
    - Afirmar: `formatted.startsWith(listener + " event: ")`, `formatted.contains("messageId=msg-X")`, `formatted.contains("publishTime=")`, `formatted.contains("attributes=")`, `formatted.contains("payloadUtf8=body")`.
- [x] 5.4 Test 2 `ingestLogsHexFallbackForNonUtf8Payload`:
  - `IncomingMessage msg = new IncomingMessage("msg-hex", publishTime, new byte[]{(byte)0xFF, (byte)0xFE}, Map.of())`.
  - `service.ingest(msg, "gcs-upload", PipelineStage.GCS_UPLOAD)`.
  - Afirmar: `appender.list.get(0).getFormattedMessage()` contiene `"payloadUtf8=0xfffe"` (o lo que corresponda al método `payloadAsUtf8()` del core.IncomingMessage).
- [x] 5.5 Correr: `mvn -pl pos-entity-monitor -am test -Dtest=IngestEventServiceLogTest`. ≥5 tests → **todos verdes**.

## 6. Eliminar `PipelineRunService` + `PipelineEventWriter` + validar

- [x] 6.1 Verificar que ningún `src/main/java/` referencia estas clases: `rg "PipelineRunService|PipelineEventWriter" pos-entity-monitor/src/main/java/`. **Debe ser vacío** antes de eliminar.
- [x] 6.2 Verificar que ningún `src/test/java/` referencia estas clases: `rg "PipelineRunService|PipelineEventWriter" pos-entity-monitor/src/test/java/`. Debe ser vacío (los 4 handler tests y el broadcast test ya fueron migrados).
- [x] 6.3 `git rm pos-entity-monitor/src/main/java/org/poscompiler/monitor/persistence/PipelineRunService.java`.
- [x] 6.4 `git rm pos-entity-monitor/src/main/java/org/poscompiler/monitor/persistence/PipelineEventWriter.java`.
- [x] 6.5 Compilar: `mvn -pl pos-entity-monitor -am compile`. Zero errores.

## 7. Verificación integral

- [x] 7.1 Correr guard arquitectónico: `mvn -pl pos-entity-monitor -am test -Dtest=CoreNoFrameworkImportsTest`. **Verde** (Fase 4 no toca el core).
- [x] 7.2 Correr test suite completa (sin Testcontainers): `mvn -pl pos-entity-monitor -am test '-Dtest=!PipelineMongoIntegrationTest'`. Esperado: **~272 tests verdes** (274 pre-Fase-4 − 8 handler tests viejos − 10 broadcast test movidos + 8 handler tests nuevos + 10 broadcast tests migrados + 5 nuevos log tests ≈ 274 ± 2).
- [x] 7.3 (Opcional, si Docker está corriendo) Correr Testcontainers: `mvn -pl pos-entity-monitor -am test -Dtest=PipelineMongoIntegrationTest`. 8-9 scenarios → **todos verdes**. Verifica end-to-end que el nuevo cableado produce los mismos documentos Mongo + mismos broadcasts.
- [x] 7.4 Build end-to-end: `mvn -pl pos-entity-monitor -am clean package`. **BUILD SUCCESS**.
- [x] 7.5 Validación OpenSpec: `npx openspec validate refactor-monitor-hex-04-use-cases-handlers --strict`. **Change is valid**.
- [x] 7.6 Verificar que `rg "PipelineRunService|PipelineEventWriter" pos-entity-monitor/` devuelve **vacío** (ningún archivo del módulo las menciona ya).
- [x] 7.7 Verificar que `rg "import org.poscompiler.monitor.persistence" pos-entity-monitor/src/main/java/org/poscompiler/monitor/events/` devuelve **vacío** (los 4 handlers no referencian `persistence/*`).
- [x] 7.8 Verificar que `rg "application.IngestEventService" pos-entity-monitor/src/main/java/` devuelve ≥0 matches (zero inyecciones directas; todos los consumidores usan la interfaz `IngestEventUseCase`) y `rg "core.port.in.IngestEventUseCase" pos-entity-monitor/src/main/java/` devuelve ≥4 matches (los 4 handlers).

## 8. Sección "Verificación" en proposal.md

- [x] 8.1 Añadir sección final `## Verificación` al `proposal.md` del change con:
  - Conteo final de tests (ejemplo: "272 tests verdes sin Docker, 8 Testcontainers skipped; con Docker: 280 verdes").
  - LOC del nuevo `IngestEventService` (ejemplo: "408 LOC").
  - LOC reducido en los 4 handlers (ejemplo: "handlers pre-Fase-4: ~45 LOC cada uno; post-Fase-4: ~25 LOC cada uno; −80 LOC total").
  - Confirmación de los 3 pins: `CoreNoFrameworkImportsTest` verde, `IngestEventServiceBroadcastTest` byte-exact (10/10), `PipelineMongoIntegrationTest` verde si Docker disponible.
  - Confirmación de los 4 greps de verificación (sección 7.6-7.8).
  - Follow-ups documentados para Fase 5 (DomainEventPublisherPort) + Fase 4b opcional (extract parsers).
  - Riesgo R2 (log prefix de GCS cambió): "comunicar al equipo de ops al mergear la fase".
- [x] 8.2 `git status` final del change:
  - Esperado: 1 archivo nuevo (`application/IngestEventService.java`), 2 eliminados (`persistence/PipelineRunService.java`, `persistence/PipelineEventWriter.java`), 4 modificados (handlers), 1 archivo nuevo + 1 movido + 4 modificados en tests, 4 archivos del change OpenSpec.
