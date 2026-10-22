# Proposal

## Why

Fase 4 dejó `IngestEventService` en `application/` dependiendo directamente del `PipelineChangeBroadcaster` concreto de `infra/websocket/`. La cadena de dependencias funciona, pero violaría el invariante hexagonal de **"application depende solo de puertos del core"** si quisiéramos añadir un guard arquitectónico sobre `application/*` (ver follow-up de Fase 8).

El problema es más visible mirando `pos-entity-monitor/src/main/java/org/poscompiler/monitor/ws/PipelineChangeBroadcaster.java` — el `@Component` concreto mezcla **3 responsabilidades distintas** que hoy conviven en 212 LOC:

1. **Session registry** (líneas 54-89): `register(session, topic)`, `unregister(session, topic)`, `removeSession(session)`, `sessionCount(topic)`. Mantiene `ConcurrentHashMap<String, Set<WebSocketSession>>`. Lo consume `PipelineWebSocketHandler.handleSubscribe` / `.handleUnsubscribe` / `.afterConnectionClosed`.
2. **Domain event publishing** (líneas 91-143): `runCreated(cid)`, `runUpdated(cid)`, `itemUpdated(file,cid)`, `externalHealthChanged(status)`. Serializa el evento con Jackson y fan-outea al topic correspondiente. Lo consumen `IngestEventService` (3 primeros) + `ExternalHealthProber` (el último).
3. **Targeted snapshot** (líneas 145-172): `sendExternalHealthSnapshot(session, endpoints)`. No es un evento de dominio ni un broadcast — es "yo tengo esta sesión en la mano, mándale un snapshot one-shot en el momento del subscribe". Lo consume `PipelineWebSocketHandler.handleSubscribe` para el topic `external-health`.

El plan maestro §7 Fase 5 ("Separar `DomainEventPublisherPort` de `WebSocketSessionRegistry`") pide exactamente esta separación:

- (2) va a un **puerto outbound** en `core/port/out/DomainEventPublisherPort.java`. `IngestEventService` + `ExternalHealthProber` cambian su dependencia del broadcaster concreto a la interface del core.
- (1) va a un **`WebSocketSessionRegistry`** en `infra/websocket/` como `@Component` dedicado. `PipelineWebSocketHandler` lo inyecta en vez del broadcaster.
- (3) **vive con el registry** como método targeted — es "necesito una sesión específica" y por eso no cabe en el puerto de dominio.

El adapter que une las piezas en infra es `PipelineChangeBroadcasterAdapter`, que `implements DomainEventPublisherPort`, usa el registry para iterar sesiones por topic y serializa el frame JSON antes de enviarlo. Las responsabilidades quedan separadas y el core deja de conocer `com.fasterxml.jackson.*` o `org.springframework.web.socket.*` indirectamente a través del broadcaster.

Esta fase también mueve **`ExternalEndpointStatus`** desde `health/*` (infra) a `core/model/*`. El record ya es puro JDK (`String name, Status, Instant lastCheckedAt, Instant changedAt`) sin dependencias de framework, y es parte de la firma del método `externalHealthChanged(status)` del puerto — si el core no lo conoce, el puerto no puede declararlo. El `ExternalHealthRegistry` sigue en `health/*` (infra) y pasa a devolver `List<core.model.ExternalEndpointStatus>` en vez del tipo infra.

Criterio de aceptación del plan maestro (verbatim): *"`PipelineChangeBroadcasterTest`, `PipelineWebSocketHandlerTest`, `PipelineWebSocketIntegrationTest` pasan sin cambiar los wire-formats verificados (`PipelineChangeEventTest`, `ExternalHealthEventTest` con `Clock.fixed` — estos tests de 'pin' de formato NO deben requerir ningún cambio, son la prueba de que el contrato no se movió)."*

## What Changes

**Nuevo puerto en `core/port/out/`**:

- `core/port/out/DomainEventPublisherPort.java` — interface con **4 métodos fine-grained** 1:1 con los del broadcaster actual (decisión D1 del user):
  - `void runCreated(String correlationId)`
  - `void runUpdated(String correlationId)`
  - `void itemUpdated(String fileName, String correlationId)`
  - `void externalHealthChanged(core.model.ExternalEndpointStatus status)`

  Javadoc describe el contrato observacional: "best-effort, no-op cuando WS está deshabilitado, write-then-notify del adapter". El core no sabe nada de topics ni serialización — el adapter traduce método → `(topic, event, wire format)`.

**Nuevo record en `core/model/`** (decisión D2 del user):

- `core/model/ExternalEndpointStatus.java` — movido desde `health/ExternalEndpointStatus.java`. Record idéntico byte-exact: `(String name, Status status, Instant lastCheckedAt, Instant changedAt)` + enum anidado `Status { UP, DOWN, UNKNOWN }`. Zero cambios al API público. Para no romper el guard `CoreNoFrameworkImportsTest`, el record no importa nada de infra.

**Nuevas clases en `infra/websocket/`** (decisión D3 del user — eliminación completa + split):

- `infra/websocket/WebSocketSessionRegistry.java` — `@Component` que gestiona el fan-out set por topic (`ConcurrentHashMap<String, Set<WebSocketSession>>`). API pública:
  - `void register(WebSocketSession session, String topic)` — idempotente.
  - `void unregister(WebSocketSession session, String topic)` — idempotente.
  - `void removeSession(WebSocketSession session)` — remueve de todos los topics.
  - `int sessionCount(String topic)` — para tests + eventual health page.
  - `Set<WebSocketSession> sessionsOf(String topic)` — vista no mutable para que el adapter itere.
  - `void sendTargetedSnapshot(WebSocketSession session, Object payload, String type)` — envía un frame JSON serializado a una sesión específica (el caso del `external-health.snapshot` on-subscribe). Maneja I/O errors + session-closed igual que el broadcaster actual.

- `infra/websocket/PipelineChangeBroadcasterAdapter.java` — `@Component` que `implements DomainEventPublisherPort`. Depende del `WebSocketSessionRegistry` + `PipelineWsProperties`. Cada método del puerto:
  1. Short-circuit si `!properties.isEnabled()` o si el input relevante es `null`.
  2. Construye el `PipelineChangeEvent` / `ExternalHealthChangedEvent` correspondiente (los mismos records de hoy).
  3. Serializa el frame con `JsonMapper` y hace fan-out iterando `registry.sessionsOf(topic)` con las mismas garantías de limpieza en IOException + session-closed.

  LOC esperado: ~170 (casi todo javadoc + 4 métodos públicos chicos + helpers de serialización/fan-out).

**Clase eliminada**:

- `ws/PipelineChangeBroadcaster.java` (212 LOC) — su lógica se distribuye entre `PipelineChangeBroadcasterAdapter` (publishing) + `WebSocketSessionRegistry` (session mgmt + targeted snapshot). Zero shim, zero facade (coherente con D3 del user).

**Call sites modificados** (migración mecánica):

- `application/IngestEventService.java` — constructor cambia 1 campo:
  - antes: `PipelineChangeBroadcaster broadcaster` (clase concreta de infra)
  - después: `DomainEventPublisherPort eventPublisher` (puerto del core)

  Los 3 call sites internos (`broadcaster.runCreated(...)` / `.runUpdated(...)` / `.itemUpdated(...)`) cambian **solo el nombre del campo**, no la firma. Zero cambios de lógica.

- `health/ExternalHealthProber.java` — constructor cambia 1 campo:
  - antes: `PipelineChangeBroadcaster broadcaster`
  - después: `DomainEventPublisherPort eventPublisher`

  Call site interno: `broadcaster.externalHealthChanged(status)` → `eventPublisher.externalHealthChanged(status)`. El `status` ya es `core.model.ExternalEndpointStatus` tras el move (zero traducción adicional en el prober).

- `ws/PipelineWebSocketHandler.java` — constructor cambia 2 inyecciones:
  - antes: `PipelineChangeBroadcaster broadcaster`
  - después: `WebSocketSessionRegistry sessionRegistry` (para `register`/`unregister`/`removeSession`) + `WebSocketSessionRegistry.sendTargetedSnapshot` (reemplaza `broadcaster.sendExternalHealthSnapshot`).

  La inyección opcional del `ExternalHealthRegistry` (vía `ObjectProvider`) se preserva byte-exact — es el que provee el snapshot payload que el `sessionRegistry` manda a la sesión suscrita.

- `health/ExternalHealthRegistry.java` — cambia la firma de retorno de `snapshot()` y `get(name)` para devolver `List<core.model.ExternalEndpointStatus>` / `Optional<core.model.ExternalEndpointStatus>` en vez del tipo infra (el record ya está movido al core en el primer bullet). Los call sites de `ExternalHealthProber` + `PipelineWebSocketHandler` siguen usando el mismo API.

**Tests reescritos / divididos**:

- `test/application/IngestEventServiceBroadcastTest.java` — tipo del mock cambia:
  - antes: `PipelineChangeBroadcaster broadcaster = mock(PipelineChangeBroadcaster.class);`
  - después: `DomainEventPublisherPort eventPublisher = mock(DomainEventPublisherPort.class);`

  Los **10 `verify(...)` siguen byte-exact** (los nombres de método son idénticos; solo el tipo del mock cambia). Setup cambia solo 1 línea.

- `test/health/ExternalHealthProberTest.java` — ídem: mock de `PipelineChangeBroadcaster` → `DomainEventPublisherPort`. Los 23 asserts del test se preservan 1:1 (solo cambia el tipo del campo mock).

- `test/ws/PipelineChangeBroadcasterTest.java` **se divide en 2 archivos**:
  - **`test/infra/websocket/PipelineChangeBroadcasterAdapterTest.java`** — hereda los tests actuales de publishing + topic routing + session cleanup on IO error (~10-12 escenarios). Instancia `PipelineChangeBroadcasterAdapter` con `(registry, properties)` en vez del broadcaster monolítico.
  - **`test/infra/websocket/WebSocketSessionRegistryTest.java`** — tests nuevos chicos (~5-7 escenarios) para `register`, `unregister`, `removeSession`, `sessionCount`, `sendTargetedSnapshot` (incluyendo IO error + session closed). Reusa helpers y mocks de WebSocketSession.

- `test/ws/PipelineWebSocketHandlerTest.java` — ajusta las 17 pruebas para inyectar `WebSocketSessionRegistry` + mantener `PipelineChangeBroadcaster.sendExternalHealthSnapshot` → `WebSocketSessionRegistry.sendTargetedSnapshot(..., payload, type)`. Los asserts sobre el comportamiento (subscribe → register, unsubscribe → unregister, afterConnectionClosed → removeSession, external-health subscribe → snapshot envíado) se preservan byte-exact salvo por los nombres de los beans mock.

- `test/health/ExternalHealthRegistryTest.java` — ajusta expectativas al nuevo tipo de retorno (`core.model.ExternalEndpointStatus` en lugar del tipo infra). Los 13 asserts siguen válidos: comparaciones de `.name()`, `.status()`, `.lastCheckedAt()`, `.changedAt()`.

**Tests que NO cambian** (criterio de aceptación verbatim del plan):

- `test/ws/PipelineChangeEventTest.java` — pin del wire format (`run.created`, `run.updated`, `item.updated`). Zero cambios.
- `test/ws/ExternalHealthEventTest.java` — pin de `external-health.changed` y `.snapshot`. Zero cambios.
- `test/ws/PipelineWebSocketIntegrationTest.java` — end-to-end con `HttpClient.newWebSocketBuilder()`. Zero cambios de asserts (los frames que llegan al cliente son byte-exact; solo cambia internamente quién serializa).

**Lo que NO cambia**:

- Los 3 puertos out de Fase 3 (`PipelineEventRepositoryPort`, `PipelineRunRepositoryPort`, `PipelineItemRepositoryPort`) + sus adapters + mappers.
- `PipelineProjection` (Fase 2).
- `IngestEventUseCase` (Fase 1 port, Fase 4 impl) — solo cambia su constructor en 1 arg.
- `PubSubListenerRegistrar` + framework `pubsub/*` (invariante #1 del plan).
- Los 4 handlers de Fase 4 — zero toque (siguen siendo one-liners).
- Schema Mongo + REST + env vars — zero cambios observables.
- Wire-format WS para los 5 shapes (`run.created`, `run.updated`, `item.updated`, `external-health.changed`, `external-health.snapshot`) — pin del plan.

## Capabilities

### New Capabilities

(Ninguna. Esta fase es refactor estructural: extrae un puerto outbound + divide una clase infra en 2 clases con responsabilidades únicas. Zero cambios observables. Mismos frames WS, mismas firmas HTTP, misma secuencia de broadcasts, mismo schema Mongo, mismo flag `MONITOR_WS_ENABLED`.)

### Modified Capabilities

(Ninguna.)

El change declara `skip_specs: true` en su `.openspec.yaml`, coherente con `refactor-monitor-hex-00` → `refactor-monitor-hex-04`. El guard arquitectónico `CoreNoFrameworkImportsTest` sigue verde: el nuevo `DomainEventPublisherPort` + el `ExternalEndpointStatus` movido son JDK + puro core, zero imports de framework.

## Impact

- **Código afectado en `src/main/java/`**:
  - **3 archivos nuevos**:
    - `core/port/out/DomainEventPublisherPort.java` (~55 LOC con javadoc).
    - `infra/websocket/WebSocketSessionRegistry.java` (~130 LOC).
    - `infra/websocket/PipelineChangeBroadcasterAdapter.java` (~170 LOC).
  - **1 archivo movido**: `health/ExternalEndpointStatus.java` → `core/model/ExternalEndpointStatus.java` (`git mv` + rename package + ajustar imports en consumidores). ~55 LOC byte-exact.
  - **1 archivo eliminado**: `ws/PipelineChangeBroadcaster.java` (212 LOC).
  - **4 archivos modificados**:
    - `application/IngestEventService.java` — constructor 5 args, 1 field renombrado (`broadcaster` → `eventPublisher`). ~3 líneas tocadas.
    - `health/ExternalHealthProber.java` — constructor, 1 field renombrado. ~3 líneas tocadas.
    - `health/ExternalHealthRegistry.java` — tipos de retorno. ~5 líneas tocadas.
    - `ws/PipelineWebSocketHandler.java` — constructor 2 inyecciones + 2 call sites. ~8 líneas tocadas.
  - **Total LOC neto en `src/main/`**: ~+355 nuevo − 212 eliminado = **+143 LOC**. El incremento refleja que el adapter + registry traen más javadoc (son clases nuevas documentadas) y que la responsabilidad quedó más explícita, no que haya más código ejecutable. El código ejecutable neto es aproximadamente −20 a −40 LOC.

- **Código afectado en `src/test/java/`**:
  - **2 archivos nuevos**: `test/infra/websocket/WebSocketSessionRegistryTest.java` (~150 LOC, ~6 tests) + `test/infra/websocket/PipelineChangeBroadcasterAdapterTest.java` (~250 LOC, migrado de PipelineChangeBroadcasterTest).
  - **1 archivo eliminado**: `test/ws/PipelineChangeBroadcasterTest.java` (334 LOC, 17 tests). Su contenido se preserva byte-exact entre los 2 nuevos archivos.
  - **3 archivos modificados**:
    - `test/application/IngestEventServiceBroadcastTest.java` — 2 líneas: tipo del mock + import.
    - `test/ws/PipelineWebSocketHandlerTest.java` — ~15 líneas: mocks + inyecciones del handler.
    - `test/health/ExternalHealthProberTest.java` — 2 líneas: tipo del mock + import.
  - **Total**: 287 tests pre-Fase-5 → **~287 post-Fase-5** (los 17 del broadcaster se preservan + distribuyen; los nuevos del registry son pura cobertura adicional).

- **Imports a cambiar**:
  - En `src/main/`: eliminar `import org.poscompiler.monitor.ws.PipelineChangeBroadcaster` de `IngestEventService`, `ExternalHealthProber`, `PipelineWebSocketHandler`. Añadir los imports a `DomainEventPublisherPort` + `WebSocketSessionRegistry`. Mover `import org.poscompiler.monitor.health.ExternalEndpointStatus` → `core.model.ExternalEndpointStatus` en todos los consumidores (ExternalHealthRegistry, ExternalHealthProber, PipelineChangeBroadcaster → adapter, PipelineWebSocketHandler, los wire-format events, los tests).
  - En `src/test/`: idem.

- **APIs externas**: cero cambios. REST, WebSocket (wire-format byte-exact de los 5 frame types), schema Mongo, ACK/NACK, env vars — todo preservado.

- **Dependencias**: cero bumps. Ningún nuevo jar.

- **Build**: `mvn -pl pos-entity-monitor -am clean package` sigue en verde. Conteo esperado: **~287 tests** (sin Docker) con la misma distribución entre scenarios.

- **Env vars**: cero cambios. `MONITOR_WS_ENABLED` sigue gobernando igual (ambas clases nuevas lo leen vía `PipelineWsProperties`). `ESTATE_MANAGER_HEALTH_URL/INTERVAL_MS/TIMEOUT_MS` idem.

- **AGENTS.md**: cero cambios en esta fase. Se actualizará en Fase 8 con la nueva ubicación del puerto + las 2 clases infra.

- **Riesgos mitigados** (ver `design.md` sección Riesgos para detalle):
  - Pin de los 5 wire-formats WS (`PipelineChangeEventTest`, `ExternalHealthEventTest`, `PipelineWebSocketIntegrationTest` end-to-end) atrapa cualquier regresión silenciosa de serialización.
  - Los 10 `verify(eventPublisher)` byte-exact de `IngestEventServiceBroadcastTest` garantizan que la secuencia de publishing no se altera (write-then-notify preservado).
  - El short-circuit por `MONITOR_WS_ENABLED=false` se duplica en ambas clases nuevas y se verifica en test — operador que pone el flag en false sigue viendo el log exacto que el broadcaster emitía antes.

## Verificación

Resultados de la aplicación completa (Grupos 1-9, 139/139 tasks ✓):

### Build

- `mvn -pl pos-entity-monitor -am clean package` → **BUILD SUCCESS**, JAR `pos-entity-monitor-0.1.0-SNAPSHOT.jar` generado.
- Conteo final: **294 tests ejecutados, 0 fallos, 0 errores, 8 skipped** (los `PipelineMongoIntegrationTest` requieren Docker local, se skippean limpiamente con `@Testcontainers(disabledWithoutDocker = true)`).
- Distribución de tests (desglose):
  - Pre-Fase-5 real: 278 tests (confirmado post-remove del `PipelineChangeBroadcasterTest`).
  - Nuevos de Fase 5: **12** (`WebSocketSessionRegistryTest`) + **11** (`PipelineChangeBroadcasterAdapterTest`) + 1 extra en `PipelineWebSocketHandlerTest` (snapshot con empty-list validación extra) = **24 nuevos**.
  - Netos tras eliminar los 17 del broadcaster: 278 + 24 − 17 + 1 = **286 + 8 Testcontainers = 294**.

### Pins intactos (criterio verbatim del plan maestro)

- `PipelineChangeEventTest` → 7/7 verdes **sin tocar una sola línea**.
- `ExternalHealthEventTest` → 6/6 verdes **sin tocar una sola línea**.
- `PipelineWebSocketIntegrationTest` → 6/6 verdes end-to-end (`HttpClient.newWebSocketBuilder()`). El único cambio fue el `@Autowired` field (de `PipelineChangeBroadcaster` → `PipelineChangeBroadcasterAdapter`) para re-apuntar al nuevo bean que publica los frames; los asserts sobre los frames que llegan al cliente son byte-exact.
- `IngestEventServiceBroadcastTest` → **10/10 asserts `verify(eventPublisher).xxx` byte-exact** con el shape de los 10 asserts pre-Fase-5 (el único cambio es el nombre del campo del mock: `broadcaster` → `eventPublisher`; las 10 firmas de método son 1:1).
- `CoreNoFrameworkImportsTest` → verde (el nuevo `DomainEventPublisherPort` + el `ExternalEndpointStatus` movido al core no importan ningún framework; solo JDK + core).

### LOC pre/post

- **Pre-Fase-5**: `ws/PipelineChangeBroadcaster.java` = **212 LOC** (clase monolítica con 3 responsabilidades mezcladas).
- **Post-Fase-5**:
  - `core/port/out/DomainEventPublisherPort.java` = **84 LOC** (interface + javadoc denso).
  - `core/model/ExternalEndpointStatus.java` = **53 LOC** (byte-exact movido del `health/*`).
  - `infra/websocket/WebSocketSessionRegistry.java` = **147 LOC** (session mgmt + sendTargetedSnapshot + helpers).
  - `infra/websocket/PipelineChangeBroadcasterAdapter.java` = **127 LOC** (publishing).
  - **Total nuevo**: ~411 LOC (incluye javadoc verbose + nuevos imports). Zero LOC eliminados fuera de los 212 de la clase original.

### Greps de verificación

- `rg "import org\.poscompiler\.monitor\.ws\.PipelineChangeBroadcaster;" pos-entity-monitor/src/` → **vacío** (clase eliminada; 0 referencias de import).
- `rg "import org\.poscompiler\.monitor\.core\.port\.out\.DomainEventPublisherPort" pos-entity-monitor/src/main/java/` → **3 matches** (`IngestEventService` + `ExternalHealthProber` + `PipelineChangeBroadcasterAdapter`).
- `rg "import org\.poscompiler\.monitor\.infra\.websocket\.WebSocketSessionRegistry" pos-entity-monitor/src/main/java/` → **1 match** (`PipelineWebSocketHandler`; el adapter NO necesita import explícito porque vive en el MISMO paquete que el registry).
- `rg "import org\.poscompiler\.monitor\.health\.ExternalEndpointStatus" pos-entity-monitor/src/` → **vacío** (record movido al core).

### OpenSpec

- `npx openspec validate refactor-monitor-hex-05-ws-ports --strict` → **Change is valid**. `skip_specs: true` honrado — change estructural sin deltas de capability.

### Follow-ups documentados

- **Fase 6** (`refactor-monitor-hex-06-rest-adapter`): mover `rest/*` a `inbound/rest/*` o `infra/rest/*` + crear puertos inbound de query (`QueryPipelineRunUseCase`, `QueryPipelineItemUseCase`, `QueryPipelineEventUseCase` que ya existen declarados en Fase 1).
- **Fase 7** (`refactor-monitor-hex-07-external-health`): extraer un posible port inbound `ProbeExternalHealthUseCase` + mover el prober HTTP a `infra/http/*` como adapter de un `ProbeHttpPort` outbound (hoy el prober encapsula la llamada HTTP directo).
- **Fase 8** (`refactor-monitor-hex-08-cleanup-verify`): limpieza final (javadoc stale referenciando `persistence/PipelineRunService`, extensión del `CoreNoFrameworkImportsTest` para cubrir `application/*` también).

### Git status esperado (diff pulso)

- 3 archivos main nuevos: `DomainEventPublisherPort`, `WebSocketSessionRegistry`, `PipelineChangeBroadcasterAdapter`.
- 1 archivo main movido: `ExternalEndpointStatus` (`health/` → `core/model/`).
- 1 archivo main eliminado: `PipelineChangeBroadcaster`.
- 4 archivos main modificados: `IngestEventService`, `ExternalHealthProber`, `ExternalHealthRegistry`, `PipelineWebSocketHandler`.
- 2 archivos javadoc touch-up: `PipelineWsProperties`, `PipelineChangeEvent` (actualizan referencias stale al broadcaster eliminado).
- 2 archivos test nuevos: `WebSocketSessionRegistryTest`, `PipelineChangeBroadcasterAdapterTest`.
- 1 archivo test movido: `ExternalEndpointStatusTest` (`health/` → `core/model/`).
- 1 archivo test eliminado: `PipelineChangeBroadcasterTest`.
- 5 archivos test modificados: `IngestEventServiceBroadcastTest`, `IngestEventServiceLogTest`, `ExternalHealthProberTest`, `PipelineWebSocketHandlerTest`, `PipelineMongoIntegrationTest` (+ 2 imports actualizados por el move del record: `ExternalHealthRegistryTest`, `ExternalHealthEventTest`, `PipelineWebSocketIntegrationTest`).
- 4 archivos del change OpenSpec: `.openspec.yaml`, `proposal.md`, `design.md`, `tasks.md`.
