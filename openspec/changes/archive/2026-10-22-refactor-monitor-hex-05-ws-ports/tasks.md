# Tasks

## 1. Mover `ExternalEndpointStatus` a `core/model/`

- [x] 1.1 `git mv pos-entity-monitor/src/main/java/org/poscompiler/monitor/health/ExternalEndpointStatus.java pos-entity-monitor/src/main/java/org/poscompiler/monitor/core/model/ExternalEndpointStatus.java`.
- [x] 1.2 Cambiar `package org.poscompiler.monitor.health;` → `package org.poscompiler.monitor.core.model;` en el archivo movido.
- [x] 1.3 Verificar que el javadoc del archivo no referencia `health/*` ni infra; ajustar comentarios si necesario (preservando el enum anidado `Status { UP, DOWN, UNKNOWN }` byte-exact).
- [x] 1.4 Verificar imports del archivo: cero imports de framework (`com.google.*`, `org.springframework.*`, `com.mongodb.*`, `com.fasterxml.jackson.*`). Solo JDK (`java.time.Instant`).
- [x] 1.5 Actualizar los consumidores con el nuevo import `org.poscompiler.monitor.core.model.ExternalEndpointStatus`:
  - [x] 1.5.1 `health/ExternalHealthRegistry.java`.
  - [x] 1.5.2 `health/ExternalHealthProber.java`.
  - [x] 1.5.3 `ws/PipelineChangeBroadcaster.java` (se eliminará en Grupo 4; para dejar compilable el estado intermedio).
  - [x] 1.5.4 `ws/PipelineWebSocketHandler.java`.
  - [x] 1.5.5 `ws/ExternalHealthChangedEvent.java` (factory `.from(status)`).
  - [x] 1.5.6 `ws/ExternalHealthSnapshotEvent.java` (factory `.of(statuses)`).
- [x] 1.6 Actualizar los tests con el nuevo import:
  - [x] 1.6.1 `test/health/ExternalEndpointStatusTest.java` (y mover el archivo también a `test/core/model/` para que viva junto al record).
  - [x] 1.6.2 `test/health/ExternalHealthRegistryTest.java`.
  - [x] 1.6.3 `test/health/ExternalHealthProberTest.java`.
  - [x] 1.6.4 `test/ws/PipelineChangeBroadcasterTest.java` (se dividirá en Grupo 5; dejar compilable el estado intermedio).
  - [x] 1.6.5 `test/ws/PipelineWebSocketHandlerTest.java`.
  - [x] 1.6.6 `test/ws/ExternalHealthEventTest.java` (wire-format test).
  - [x] 1.6.7 `test/ws/PipelineWebSocketIntegrationTest.java` (end-to-end).
- [x] 1.7 Compilar: `mvn -pl pos-entity-monitor -am test-compile -q`. Zero errores.
- [x] 1.8 Correr tests clave para validar que el move no rompió nada: `mvn -pl pos-entity-monitor -am test "-Dtest=ExternalHealthEventTest+ExternalHealthRegistryTest+ExternalEndpointStatusTest"`. Verdes.
- [x] 1.9 Verificar: `rg "import org.poscompiler.monitor.health.ExternalEndpointStatus" pos-entity-monitor/src/` → **vacío**.
- [x] 1.10 Verificar: `rg "import org.poscompiler.monitor.core.model.ExternalEndpointStatus" pos-entity-monitor/src/` → ≥6 matches (main) + ≥5 matches (test).

## 2. Crear `core/port/out/DomainEventPublisherPort`

- [x] 2.1 Crear `pos-entity-monitor/src/main/java/org/poscompiler/monitor/core/port/out/DomainEventPublisherPort.java`:
  - [x] 2.1.1 Package: `org.poscompiler.monitor.core.port.out`.
  - [x] 2.1.2 Interface pública con javadoc de clase que explica: puerto outbound, best-effort, no-op cuando WS está deshabilitado, write-then-notify preservado por el adapter, zero conocimiento de topics o serialización.
  - [x] 2.1.3 Firma 1: `void runCreated(String correlationId);` + javadoc del contrato observacional.
  - [x] 2.1.4 Firma 2: `void runUpdated(String correlationId);` + javadoc.
  - [x] 2.1.5 Firma 3: `void itemUpdated(String fileName, String correlationId);` + javadoc.
  - [x] 2.1.6 Firma 4: `void externalHealthChanged(core.model.ExternalEndpointStatus status);` + javadoc.
- [x] 2.2 Verificar imports: solo `core.model.ExternalEndpointStatus` + JDK. Zero framework, zero Jackson, zero WebSocket.
- [x] 2.3 Compilar: `mvn -pl pos-entity-monitor -am compile -q`. Zero errores.
- [x] 2.4 Verificar guard: `mvn -pl pos-entity-monitor -am test "-Dtest=CoreNoFrameworkImportsTest"`. Verde.

## 3. Crear `infra/websocket/WebSocketSessionRegistry` + test

- [x] 3.1 Crear `pos-entity-monitor/src/main/java/org/poscompiler/monitor/infra/websocket/WebSocketSessionRegistry.java`:
  - [x] 3.1.1 Package: `org.poscompiler.monitor.infra.websocket`.
  - [x] 3.1.2 `@Component`. Depende de `PipelineWsProperties` + `JsonMapper` propio (`JsonMapper.builder().build()`).
  - [x] 3.1.3 Campo `private final ConcurrentHashMap<String, Set<WebSocketSession>> sessionsByTopic = new ConcurrentHashMap<>();`.
  - [x] 3.1.4 `public void register(WebSocketSession session, String topic)` — idempotente, mismo comportamiento que el broadcaster actual (crea Set si no existe, usa `ConcurrentHashMap.newKeySet()`).
  - [x] 3.1.5 `public void unregister(WebSocketSession session, String topic)` — idempotente.
  - [x] 3.1.6 `public void removeSession(WebSocketSession session)` — remueve de todos los topics.
  - [x] 3.1.7 `public int sessionCount(String topic)` — para tests + health page futuro.
  - [x] 3.1.8 `public Set<WebSocketSession> sessionsOf(String topic)` — devuelve vista NO mutable (`Collections.unmodifiableSet(set)` o el set vacío si no existe el topic) para que el adapter itere sin poder mutar el estado del registry.
  - [x] 3.1.9 `public void sendTargetedSnapshot(WebSocketSession session, Object payload, String type)` — serializa `payload` con `mapper`, envía via `session.sendMessage(TextMessage)`, maneja IOException + session-closed exactamente como el broadcaster actual (log WARN + `removeSession`). Short-circuit si `!properties.isEnabled()` o `session==null` o `!session.isOpen()` o `payload==null`.
  - [x] 3.1.10 Javadoc denso describiendo cada método (idempotencia, thread-safety, short-circuit por flag, invariantes de limpieza de sesión).
- [x] 3.2 Crear `pos-entity-monitor/src/test/java/org/poscompiler/monitor/infra/websocket/WebSocketSessionRegistryTest.java`:
  - [x] 3.2.1 Setup: `PipelineWsProperties enabled/disabled` igual que el broadcaster test actual + helper `openSession(id)` que crea un `mock(WebSocketSession.class)` con `when(.isOpen()).thenReturn(true)`.
  - [x] 3.2.2 Test: `registerIsIdempotentForSameSessionAndTopic` — registrar la misma sesión 2 veces en el mismo topic → `sessionCount(topic) == 1`.
  - [x] 3.2.3 Test: `unregisterIsIdempotentOnUnknownSession` — unregister sin register previo no lanza.
  - [x] 3.2.4 Test: `removeSessionClearsAllTopics` — register en 2 topics, `removeSession(s)`, `sessionCount(topic1)` y `sessionCount(topic2)` ambos 0.
  - [x] 3.2.5 Test: `sessionCountReflectsRegistrations` — 3 sesiones distintas en el mismo topic → `sessionCount == 3`.
  - [x] 3.2.6 Test: `sessionsOfReturnsImmutableView` — intento de mutar la vista lanza `UnsupportedOperationException` (o es inmutable por diseño).
  - [x] 3.2.7 Test: `sendTargetedSnapshotWhenEnabledWritesSerializedPayload` — payload simple, verifica que `session.sendMessage(TextMessage)` recibió el JSON esperado.
  - [x] 3.2.8 Test: `sendTargetedSnapshotNoOpWhenDisabled` — flag=false, verifica `never()` sobre `session.sendMessage`.
  - [x] 3.2.9 Test: `sendTargetedSnapshotNoOpWhenSessionClosed` — `session.isOpen()==false`, `never()` sobre `sendMessage`.
  - [x] 3.2.10 Test: `sendTargetedSnapshotIoErrorRemovesSession` — `doThrow(IOException).when(session).sendMessage(any())`, registrar la sesión en 2 topics, llamar snapshot, verificar `sessionCount(topic1)==0 && sessionCount(topic2)==0`.
- [x] 3.3 Compilar + correr: `mvn -pl pos-entity-monitor -am test "-Dtest=WebSocketSessionRegistryTest"`. Todos verdes (12/12, 2 extras: null-session + unknown-topic-sessionsOf).

## 4. Crear `infra/websocket/PipelineChangeBroadcasterAdapter` + test

- [x] 4.1 Crear `pos-entity-monitor/src/main/java/org/poscompiler/monitor/infra/websocket/PipelineChangeBroadcasterAdapter.java`:
  - [x] 4.1.1 Package: `org.poscompiler.monitor.infra.websocket`.
  - [x] 4.1.2 `@Component` + `implements DomainEventPublisherPort`.
  - [x] 4.1.3 Constructor con 2 args: `(WebSocketSessionRegistry sessionRegistry, PipelineWsProperties properties)`.
  - [x] 4.1.4 Campo privado `JsonMapper mapper = JsonMapper.builder().build();`.
  - [x] 4.1.5 `runCreated(correlationId)` — short-circuit si `!properties.isEnabled()` o `correlationId==null`; construye `PipelineChangeEvent.runCreated(cid)`; invoca `broadcastToTopic(TOPIC_RUNS, event, event.type())`.
  - [x] 4.1.6 `runUpdated(correlationId)` — mismo patrón con `PipelineChangeEvent.runUpdated(cid)`.
  - [x] 4.1.7 `itemUpdated(fileName, correlationId)` — short-circuit si `!enabled || fileName==null`; construye `PipelineChangeEvent.itemUpdated(fileName, cid)`; invoca `broadcastToTopic(TOPIC_ITEMS, event, event.type())`.
  - [x] 4.1.8 `externalHealthChanged(status)` — short-circuit si `!enabled || status==null`; construye `ExternalHealthChangedEvent.from(status)`; invoca `broadcastToTopic(TOPIC_EXTERNAL_HEALTH, event, ExternalHealthChangedEvent.TYPE)`.
  - [x] 4.1.9 Helper `private void broadcastToTopic(String topic, Object event, String eventTypeForLog)` que: obtiene `sessionRegistry.sessionsOf(topic)`, serializa `event` con `mapper` a `TextMessage`, itera sesiones (chequea `isOpen()`, invoca `sendMessage`, atrapa IOException/IllegalStateException + log WARN + `sessionRegistry.removeSession(session)`).
  - [x] 4.1.10 Helper `private TextMessage serialize(Object event, String typeForLog)` — igual que el broadcaster actual (catch RuntimeException + log WARN + return null).
  - [x] 4.1.11 Javadoc denso describiendo write-then-notify, short-circuit, limpieza de sesiones muertas.
- [x] 4.2 Crear `pos-entity-monitor/src/test/java/org/poscompiler/monitor/infra/websocket/PipelineChangeBroadcasterAdapterTest.java`:
  - [x] 4.2.1 Setup: `PipelineWsProperties enabled/disabled` + helper `openSession(id)` idéntico al del registry test. Instancia `WebSocketSessionRegistry registry = new WebSocketSessionRegistry(enabled)` (real; es parte del cableado natural). Instancia `PipelineChangeBroadcasterAdapter adapter = new PipelineChangeBroadcasterAdapter(registry, enabled)`.
  - [x] 4.2.2 Test: `runUpdatedFansOutToAllRunsSubscribers` (migrado desde `PipelineChangeBroadcasterTest`).
  - [x] 4.2.3 Test: `itemUpdatedIsNotDeliveredToRunsOnlySubscribers` (migrado).
  - [x] 4.2.4 Test: `runCreatedUsesCorrectType` (migrado).
  - [x] 4.2.5 Test: `externalHealthChangedFansOutToExternalHealthSubscribers` (migrado).
  - [x] 4.2.6 Test: `disabledAdapterShortCircuitsAllPublishMethods` — verifica que con `disabled`, `runCreated`/`runUpdated`/`itemUpdated`/`externalHealthChanged` no invocan `sendMessage` en sesiones registradas (que el registry sí acepta).
  - [x] 4.2.7 Test: `closedSessionIsRemovedOnBroadcast` — `session.isOpen()==false`, publisher.runUpdated(cid), verifica `registry.sessionCount(TOPIC_RUNS)==0`.
  - [x] 4.2.8 Test: `ioExceptionOnSendRemovesSessionFromAllTopics` — register en 2 topics + `doThrow(IOException)`, llama publish del topic 1, verifica `sessionCount` en ambos topics ==0.
  - [x] 4.2.9 Test: `nullCorrelationIdSkipsBroadcast` (preserva el guard del broadcaster actual).
  - [x] 4.2.10 Test: `nullFileNameSkipsBroadcast` (idem para itemUpdated).
- [x] 4.3 Correr: `mvn -pl pos-entity-monitor -am test "-Dtest=PipelineChangeBroadcasterAdapterTest"`. Todos verdes (11/11).

## 5. Modificar los call sites + eliminar `PipelineChangeBroadcaster`

- [x] 5.1 Modificar `application/IngestEventService.java`:
  - [x] 5.1.1 Reemplazar import `org.poscompiler.monitor.ws.PipelineChangeBroadcaster` por `org.poscompiler.monitor.core.port.out.DomainEventPublisherPort`.
  - [x] 5.1.2 Renombrar campo `broadcaster` → `eventPublisher` + cambiar su tipo.
  - [x] 5.1.3 Ajustar firma del constructor (arg 4 cambia de tipo).
  - [x] 5.1.4 Reemplazar 3 call sites: `broadcaster.runCreated(...)`, `broadcaster.runUpdated(...)`, `broadcaster.itemUpdated(...)` → `eventPublisher.runCreated(...)` etc.
  - [x] 5.1.5 Compilar: `mvn -pl pos-entity-monitor -am compile`. Zero errores.
- [x] 5.2 Modificar `health/ExternalHealthProber.java`:
  - [x] 5.2.1 Reemplazar import `org.poscompiler.monitor.ws.PipelineChangeBroadcaster` por `org.poscompiler.monitor.core.port.out.DomainEventPublisherPort`.
  - [x] 5.2.2 Renombrar campo `broadcaster` → `eventPublisher` + cambiar su tipo.
  - [x] 5.2.3 Ajustar firma del constructor + visibility-for-test constructor (arg 3 cambia de tipo).
  - [x] 5.2.4 Reemplazar `broadcaster::externalHealthChanged` por `eventPublisher::externalHealthChanged`.
- [x] 5.3 Modificar `ws/PipelineWebSocketHandler.java`:
  - [x] 5.3.1 Reemplazar import `PipelineChangeBroadcaster` por `infra.websocket.WebSocketSessionRegistry`.
  - [x] 5.3.2 Renombrar campo `broadcaster` → `sessionRegistry` + cambiar su tipo.
  - [x] 5.3.3 Ajustar constructor (arg 1 cambia de tipo).
  - [x] 5.3.4 Reemplazar `broadcaster.register(session, topic)` → `sessionRegistry.register(session, topic)`.
  - [x] 5.3.5 Reemplazar `broadcaster.unregister(session, topic)` → `sessionRegistry.unregister(session, topic)`.
  - [x] 5.3.6 Reemplazar `broadcaster.removeSession(session)` → `sessionRegistry.removeSession(session)`.
  - [x] 5.3.7 Reemplazar `broadcaster.sendExternalHealthSnapshot(session, endpoints)` → `sessionRegistry.sendTargetedSnapshot(session, ExternalHealthSnapshotEvent.of(endpoints), ExternalHealthSnapshotEvent.TYPE)`.
  - [x] 5.3.8 Verificar que el `ObjectProvider<ExternalHealthRegistry>` sigue intacto (zero cambio).
- [x] 5.4 Modificar `health/ExternalHealthRegistry.java`:
  - [x] 5.4.1 Cambiar tipos de retorno: `snapshot()` → `List<core.model.ExternalEndpointStatus>`, `get(name)` → `Optional<core.model.ExternalEndpointStatus>` (resolve automático vía import; firma byte-exact).
  - [x] 5.4.2 Si hay un campo `Map<String, infra.ExternalEndpointStatus>` interno, cambiar a `Map<String, core.model.ExternalEndpointStatus>`.
  - [x] 5.4.3 Cualquier construcción de `new ExternalEndpointStatus(...)` interna usa el nuevo tipo del core.
- [x] 5.5 Verificar que nada en `src/main/` importa aún `PipelineChangeBroadcaster`: `rg "PipelineChangeBroadcaster[^A]" pos-entity-monitor/src/main/java/` → solo matches en `PipelineChangeBroadcaster.java` (clase vieja, se elimina en Grupo 7) + javadoc del Adapter + del Registry (comentarios "former ws.PipelineChangeBroadcaster"). Zero `import` activo ni `new PipelineChangeBroadcaster(...)` fuera.
- [x] 5.6 Verificar que ningún `src/test/` lo importa (preparando para el delete): `rg "import org.poscompiler.monitor.ws.PipelineChangeBroadcaster;" pos-entity-monitor/src/test/java/` → se verifica en Grupo 6 tras ajustar los 3 tests.
- [x] 5.7 Compilar main: `mvn -pl pos-entity-monitor -am compile`. Zero errores.

## 6. Ajustar los 3 tests de call sites (mocks al nuevo tipo)

- [x] 6.1 `test/application/IngestEventServiceBroadcastTest.java`:
  - [x] 6.1.1 Reemplazar import `org.poscompiler.monitor.ws.PipelineChangeBroadcaster` por `org.poscompiler.monitor.core.port.out.DomainEventPublisherPort`.
  - [x] 6.1.2 Renombrar campo `broadcaster` → `eventPublisher` (opcional pero recomendado para consistencia con main).
  - [x] 6.1.3 Cambiar `mock(PipelineChangeBroadcaster.class)` → `mock(DomainEventPublisherPort.class)` en `@BeforeEach`.
  - [x] 6.1.4 Cambiar los 10 `verify(broadcaster)...` → `verify(eventPublisher)...` (si se renombró el campo); los nombres de método son byte-exact.
  - [x] 6.1.5 Correr: `mvn -pl pos-entity-monitor -am test "-Dtest=IngestEventServiceBroadcastTest"`. **10/10 verdes, byte-exact**.
- [x] 6.2 `test/health/ExternalHealthProberTest.java`:
  - [x] 6.2.1 Reemplazar import `PipelineChangeBroadcaster` por `DomainEventPublisherPort`.
  - [x] 6.2.2 Cambiar `mock(PipelineChangeBroadcaster.class)` → `mock(DomainEventPublisherPort.class)`.
  - [x] 6.2.3 Si el campo se renombra, actualizar todos los `verify(...)` acordemente. Los nombres de método son byte-exact.
  - [x] 6.2.4 Correr: `mvn -pl pos-entity-monitor -am test "-Dtest=ExternalHealthProberTest"`. 23/23 verdes.
- [x] 6.3 `test/ws/PipelineWebSocketHandlerTest.java`:
  - [x] 6.3.1 Reemplazar import `PipelineChangeBroadcaster` por `infra.websocket.WebSocketSessionRegistry`.
  - [x] 6.3.2 Cambiar `mock(PipelineChangeBroadcaster.class)` → `mock(WebSocketSessionRegistry.class)`.
  - [x] 6.3.3 Ajustar las verificaciones:
    - `verify(broadcaster).register(session, topic)` → `verify(sessionRegistry).register(session, topic)`.
    - `verify(broadcaster).unregister(session, topic)` → `verify(sessionRegistry).unregister(session, topic)`.
    - `verify(broadcaster).removeSession(session)` → `verify(sessionRegistry).removeSession(session)`.
    - `verify(broadcaster).sendExternalHealthSnapshot(session, list)` → `verify(sessionRegistry).sendTargetedSnapshot(eq(session), argThat(instanceof ExternalHealthSnapshotEvent), eq(ExternalHealthSnapshotEvent.TYPE))`. Los asserts sobre el payload exacto se cubren en los wire-format tests.
  - [x] 6.3.4 Correr: `mvn -pl pos-entity-monitor -am test "-Dtest=PipelineWebSocketHandlerTest"`. 18/18 verdes.

## 7. Eliminar `PipelineChangeBroadcaster.java` + dividir `PipelineChangeBroadcasterTest`

- [x] 7.1 Verificar último: `rg "PipelineChangeBroadcaster[^A]" pos-entity-monitor/src/` → debe mostrar solo `PipelineChangeBroadcaster.java` + `PipelineChangeBroadcasterTest.java` + referencias en bloques javadoc. Zero `import` activo ni `new PipelineChangeBroadcaster(...)` fuera de esos 2 archivos.
- [x] 7.2 `git rm pos-entity-monitor/src/main/java/org/poscompiler/monitor/ws/PipelineChangeBroadcaster.java`.
- [x] 7.3 `git rm pos-entity-monitor/src/test/java/org/poscompiler/monitor/ws/PipelineChangeBroadcasterTest.java` (los escenarios ya fueron migrados en Grupos 3 + 4).
- [x] 7.4 Compilar: `mvn -pl pos-entity-monitor -am compile`. Zero errores.
- [x] 7.5 Correr test suite completa (sin Testcontainers): `mvn -pl pos-entity-monitor -am test "-Dtest=!PipelineMongoIntegrationTest"`. **286 tests, 0 fallos** (278 pre-Fase-5 + 12 WebSocketSessionRegistryTest + 11 PipelineChangeBroadcasterAdapterTest + 1 extra PipelineWebSocketHandlerTest − 17 PipelineChangeBroadcasterTest eliminado).

## 8. Verificación integral

- [x] 8.1 `mvn -pl pos-entity-monitor -am test "-Dtest=CoreNoFrameworkImportsTest"`. **Verde** (el nuevo `DomainEventPublisherPort` + el `ExternalEndpointStatus` movido deben pasar el guard; cero imports de framework).
- [x] 8.2 `mvn -pl pos-entity-monitor -am test "-Dtest=PipelineChangeEventTest+ExternalHealthEventTest+PipelineWebSocketIntegrationTest"`. **Los 3 pins de wire-format verdes sin cambios** (criterio de aceptación del plan maestro). 7+6+6 = 19/19 verdes.
- [x] 8.3 `mvn -pl pos-entity-monitor -am test "-Dtest=IngestEventServiceBroadcastTest+PipelineChangeBroadcasterAdapterTest+WebSocketSessionRegistryTest+PipelineWebSocketHandlerTest+ExternalHealthProberTest"`. Suma de los 5 verdes: 10+11+12+18+23 = 74/74.
- [x] 8.4 `mvn -pl pos-entity-monitor -am clean package`. **BUILD SUCCESS**, JAR generado, **294 tests + 8 Testcontainers skipped**.
- [x] 8.5 Validación OpenSpec: `npx openspec validate refactor-monitor-hex-05-ws-ports --strict`. **Change is valid**.
- [x] 8.6 Verificar: `rg "import org.poscompiler.monitor.ws.PipelineChangeBroadcaster;" pos-entity-monitor/src/` → **vacío** (clase eliminada; cero referencias import).
- [x] 8.7 Verificar: `rg "import org.poscompiler.monitor.core.port.out.DomainEventPublisherPort" pos-entity-monitor/src/main/java/` → **3 matches** (`IngestEventService` + `ExternalHealthProber` + `PipelineChangeBroadcasterAdapter`).
- [x] 8.8 Verificar: `rg "import org.poscompiler.monitor.infra.websocket.WebSocketSessionRegistry" pos-entity-monitor/src/main/java/` → **1 match** (`PipelineWebSocketHandler`); el `PipelineChangeBroadcasterAdapter` NO necesita import explícito porque está en el mismo paquete que el registry.
- [x] 8.9 Verificar: `rg "import org.poscompiler.monitor.health.ExternalEndpointStatus" pos-entity-monitor/src/` → **vacío** (record movido al core).

## 9. Sección "Verificación" en proposal.md

- [x] 9.1 Añadir sección `## Verificación` al `proposal.md` del change con:
  - Conteo final de tests + distribución de los escenarios migrados.
  - LOC pre/post del broadcaster vs. las 2 clases nuevas.
  - Confirmación de los 3 pins (wire-format, broadcast byte-exact, guard arquitectónico).
  - Resultados numéricos de los 4 greps de verificación.
  - Follow-ups documentados para Fases 6/7/8.
- [x] 9.2 `git status` final del change esperado:
  - 3 archivos main nuevos (`DomainEventPublisherPort`, `WebSocketSessionRegistry`, `PipelineChangeBroadcasterAdapter`).
  - 1 archivo main movido (`ExternalEndpointStatus` → `core/model/`).
  - 1 archivo main eliminado (`PipelineChangeBroadcaster`).
  - 4 archivos main modificados (`IngestEventService`, `ExternalHealthProber`, `ExternalHealthRegistry`, `PipelineWebSocketHandler`).
  - 2 archivos test nuevos (`WebSocketSessionRegistryTest`, `PipelineChangeBroadcasterAdapterTest`).
  - 1 archivo test movido (`ExternalEndpointStatusTest` → `test/core/model/`).
  - 1 archivo test eliminado (`PipelineChangeBroadcasterTest`).
  - 5 archivos test modificados (`IngestEventServiceBroadcastTest`, `IngestEventServiceLogTest`, `ExternalHealthProberTest`, `PipelineWebSocketHandlerTest`, `PipelineMongoIntegrationTest`) + 3 touch-ups por el move del record (`ExternalHealthRegistryTest`, `ExternalHealthEventTest`, `PipelineWebSocketIntegrationTest`).
  - 4 archivos del change OpenSpec.
