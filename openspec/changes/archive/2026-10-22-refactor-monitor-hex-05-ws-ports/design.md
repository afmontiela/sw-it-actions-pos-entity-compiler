# Design

## Contexto

Tras Fase 4, el flujo de ingesta termina en:

```
application/IngestEventService
    → (constructor) PipelineChangeBroadcaster  ← CLASE CONCRETA DE INFRA
        → runCreated/runUpdated/itemUpdated → session.sendMessage(TextMessage)
```

Y el flujo de health probing hoy es:

```
health/ExternalHealthProber
    → (constructor) PipelineChangeBroadcaster  ← CLASE CONCRETA DE INFRA
        → externalHealthChanged(ExternalEndpointStatus) → fan-out al topic external-health

ws/PipelineWebSocketHandler
    → (constructor) PipelineChangeBroadcaster
        → register / unregister / removeSession / sendExternalHealthSnapshot
```

El `PipelineChangeBroadcaster` concreto mezcla:

1. **Session registry** (`ConcurrentHashMap<String, Set<WebSocketSession>>` + `register`/`unregister`/`removeSession`/`sessionCount`). Lo usa el handler.
2. **Domain publishing** (`runCreated` / `runUpdated` / `itemUpdated` / `externalHealthChanged`). Lo usan el service + el prober.
3. **Targeted snapshot** (`sendExternalHealthSnapshot(session, list)`). Lo usa el handler para el caso del subscribe al topic `external-health`.

Fase 5 extrae **(2)** detrás de un puerto outbound del core — así `application/` + `health/` dejan de depender de la clase concreta — y separa **(1) + (3)** en una clase dedicada en `infra/websocket/` que el handler consume directamente (no es un evento de dominio: es "necesito gestionar sesiones" + "necesito mandar un frame específico a esta sesión").

Flujo post-Fase-5:

```
application/IngestEventService
    → (constructor) core.port.out.DomainEventPublisherPort   ← PUERTO DEL CORE
        [bean implementado por infra.websocket.PipelineChangeBroadcasterAdapter]
            → infra.websocket.WebSocketSessionRegistry.sessionsOf(topic)
                → session.sendMessage(TextMessage)

health/ExternalHealthProber
    → (constructor) core.port.out.DomainEventPublisherPort   ← PUERTO DEL CORE

ws/PipelineWebSocketHandler
    → (constructor) infra.websocket.WebSocketSessionRegistry   ← CLASE INFRA DEDICADA
        → register / unregister / removeSession / sendTargetedSnapshot(session, payload, type)
```

Zero cambios en los wire-formats JSON, zero cambios en el flujo ACK/NACK, zero cambios en la secuencia write-then-notify.

---

## Decisiones

### D1. `DomainEventPublisherPort` tiene 4 métodos fine-grained

**Alternativas** (confirmadas con el usuario):
- (A) **Fine-grained**: 4 métodos planos (`runCreated`, `runUpdated`, `itemUpdated`, `externalHealthChanged`). **Elegida.**
- (B) Polimórfico: `publish(DomainEvent)` con sealed interface y 4 record subtipos.
- (C) 2 puertos separados: uno para events de pipeline (runs/items), otro para external-health.

**Razonamiento**:
- (A) es migración 1:1 desde el broadcaster actual. Los 10 asserts `verify(broadcaster).runCreated(...)` del `IngestEventServiceBroadcastTest` siguen byte-exact cambiando solo el tipo del mock. Mismo para los 23 asserts del `ExternalHealthProberTest`.
- (B) rompe esos asserts (habría que escribir `verify(publisher).publish(argThat(e -> e instanceof RunCreatedEvent && ...))`), oculta el nombre del método en el stack trace y añade 4 records nuevos solo para mantener la polimorfía. Para 4 operaciones estables en 2+ años (zero cambios desde la introducción del broadcaster en `add-monitor-realtime-websocket`), el polimorfismo es overkill — "ni ahora ni en el próximo año haremos un 5to método".
- (C) separa semánticamente pero introduce 2 puertos con lógica fan-out duplicada en 2 adapters. Los eventos de external-health son conceptualmente de "dominio del monitor" (algo cambió en el estado observable del pipeline), así que caben perfectamente en un solo puerto.

**Consecuencia**:
- `core/port/out/DomainEventPublisherPort.java` queda con las 4 firmas 1:1 con el broadcaster actual.
- Los nombres de método se preservan verbatim (`runCreated`, `runUpdated`, `itemUpdated`, `externalHealthChanged`). Ningún `verify(...)` en los tests de call sites necesita cambios textuales.
- El puerto no sabe nada de topics. El adapter mapea método → topic (hoy inline en el broadcaster: `runCreated/runUpdated` → `TOPIC_RUNS`, `itemUpdated` → `TOPIC_ITEMS`, `externalHealthChanged` → `TOPIC_EXTERNAL_HEALTH`).
- Añadir una 5ª operación en el futuro = añadir 1 método a la interface + 1 override en el adapter + 1 constante de topic si es un topic nuevo. Zero refactor global.

### D2. `ExternalEndpointStatus` se mueve a `core/model/`

**Alternativas** (confirmadas con el usuario):
- (A) **Mover `health/ExternalEndpointStatus` → `core/model/ExternalEndpointStatus`**. **Elegida.**
- (B) Nuevo record `core/model/ExternalEndpointStatusChanged` + mantener `health/ExternalEndpointStatus` + mapear 1:1 en el adapter.
- (C) Diferir: no tocar el record en Fase 5; `externalHealthChanged` NO entra al puerto todavía; `ExternalHealthProber` sigue dependiendo del broadcaster concreto hasta Fase 7.

**Razonamiento**:
- (A) es la opción con menos indirección. El record ya es puro JDK (`String name, Status status, Instant lastCheckedAt, Instant changedAt` + `enum Status { UP, DOWN, UNKNOWN }`), zero deps de framework ni infra. Mover al core es un `git mv` + rename package + fix de imports en consumidores.
- (B) añade una traducción 1:1 trivial en el adapter que no aporta: los dos records tendrían exactamente los mismos campos y los mismos nombres. Es el patrón que SÍ aplicó Fase 3 con `PipelineEvent` ↔ `persistence.model.PipelineEvent` (porque ahí el `@Document` arrastraba anotaciones Mongo + `ObjectId` que no caben en el core). Aquí no hay nada infra adherido al record.
- (C) deja la fase incompleta: el prober seguiría dependiendo del broadcaster concreto, y entonces no podríamos añadir el guard "application/* no importa infra" sin trampa. El plan maestro §Fase 5 explícitamente lista el broadcaster COMPLETO como lo que se extrae; dividir no da ganancia.

**Consecuencia**:
- Nuevo archivo: `core/model/ExternalEndpointStatus.java` (byte-exact copy del current). Guard `CoreNoFrameworkImportsTest` sigue verde porque el record importa solo JDK.
- Eliminado: `health/ExternalEndpointStatus.java`.
- Consumidores que ajustan import: `ExternalHealthRegistry` (lo usa en `register`/`update`/`get`/`snapshot`), `ExternalHealthProber` (lo recibe de `registry.get(name)`), `PipelineChangeBroadcaster` → nuevo adapter (lo recibe en `externalHealthChanged`), `PipelineWebSocketHandler` (lo recibe de `registry.snapshot()` para el payload del snapshot), `ExternalHealthChangedEvent.from(status)` (factory wire-format), `ExternalHealthSnapshotEvent.of(statuses)` (factory wire-format). Son ~6 archivos main + ~4 archivos test ajustando el import; el tipo + API siguen idénticos.
- El record `Status` interno (`UP/DOWN/UNKNOWN`) se preserva. Fue útil que ya estuviese nested como enum interno: viaja con el record al core sin cambio.

### D3. Eliminar completo `PipelineChangeBroadcaster` + split en 2 clases

**Alternativas** (confirmadas con el usuario):
- (A) **Eliminar completo + 2 clases nuevas** (`PipelineChangeBroadcasterAdapter` publicador + `WebSocketSessionRegistry` gestor). **Elegida.**
- (B) Mantener 1 sola clase renombrada que implementa el puerto Y gestiona sesiones.
- (C) Dejar `PipelineChangeBroadcaster` como `@Deprecated` facade que delega a las 2 clases nuevas.

**Razonamiento**:
- (A) es coherente con lo que Fase 4 hizo con `PipelineRunService` + `PipelineEventWriter`: zero shims, zero facades. Si falla la fase, el rollback es `git revert` del change entero, no un flip de flag.
- (B) perpetúa el mix de responsabilidades que la Fase 5 busca separar. Es como "ya que estamos moviéndonos, movámonos a medias".
- (C) añade código muerto (el facade) hasta que alguien se acuerde de borrarlo en Fase 8. Mismo problema que Fase 3 tuvo con `PipelineEventWriter` deprecated — y Fase 4 tuvo que gastarlos en limpiar.

**Consecuencia**:
- `git rm pos-entity-monitor/src/main/java/org/poscompiler/monitor/ws/PipelineChangeBroadcaster.java`.
- 2 clases nuevas bajo `infra/websocket/`:
  - **`WebSocketSessionRegistry`** — `@Component`. Dueño del `ConcurrentHashMap<String, Set<WebSocketSession>>`. API: `register`, `unregister`, `removeSession`, `sessionCount`, `sessionsOf(topic)` (vista no mutable para el adapter), `sendTargetedSnapshot(session, payload, type)`. Depende solo de `PipelineWsProperties` + `JsonMapper` propio para serializar el targeted snapshot. Thread-safe por diseño (ya era thread-safe en el broadcaster original).
  - **`PipelineChangeBroadcasterAdapter`** — `@Component` + `implements core.port.out.DomainEventPublisherPort`. Depende del `WebSocketSessionRegistry` + `PipelineWsProperties` + `JsonMapper` propio. Cada método del puerto construye el event record, serializa a `TextMessage` y hace fan-out iterando `registry.sessionsOf(topic)` con mismo manejo de IOException + session-closed que el broadcaster actual.

### D4. El `sendTargetedSnapshot` vive en el registry, no en el adapter ni en el handler

**Alternativas**:
- (A) **Método público `sendTargetedSnapshot(session, payload, type)` en `WebSocketSessionRegistry`**. El handler lo invoca directamente con el payload que el `ExternalHealthRegistry` le dio. **Elegida.**
- (B) Método en el adapter: `adapter.sendExternalHealthSnapshot(session, endpoints)`. El handler sigue conociendo el adapter (mala idea — mezcla la "publicación de dominio" con el caso one-shot que es puro infra).
- (C) El handler serializa el frame él mismo y usa `session.sendMessage(TextMessage)` directo. Elimina la dependencia pero duplica la lógica de I/O-error-handling + session-closed.

**Razonamiento**:
- El snapshot NO es un evento de dominio (el core no sabe nada de "una sesión acaba de suscribirse al topic X"), así que NO cabe en el puerto. Pero sí requiere las primitivas de serialización + envío + manejo de errores que ya tiene el registry por el fan-out normal — reutilizarlas es correcto.
- La firma `sendTargetedSnapshot(session, Object payload, String type)` es genérica: el payload es cualquier object (hoy `ExternalHealthSnapshotEvent`, mañana cualquier otro frame one-shot). El `type` es el string del wire-format (`"external-health.snapshot"`) usado para logging de errores — mismo patrón que el broadcaster actual.
- Pros vs (B): el handler NO depende del puerto ni del adapter. El handler trabaja solo con el `WebSocketSessionRegistry` (gestión + envío targeted) y con el `ExternalHealthRegistry` (payload source), que es la separación conceptual natural.
- Pros vs (C): zero duplicación de I/O handling. El registry es el único punto que trata con `WebSocketSession.sendMessage` + `IOException` + `IllegalStateException` + `session.isOpen()`.

**Consecuencia**:
- `PipelineWebSocketHandler.handleSubscribe` queda:
  ```java
  sessionRegistry.register(session, topic);
  if (TOPIC_EXTERNAL_HEALTH.equals(topic)) {
      ExternalHealthRegistry registry = externalHealthRegistryProvider.getIfAvailable();
      List<ExternalEndpointStatus> endpoints = registry != null ? registry.snapshot() : List.of();
      sessionRegistry.sendTargetedSnapshot(session, 
              ExternalHealthSnapshotEvent.of(endpoints), 
              ExternalHealthSnapshotEvent.TYPE);
  }
  ```
- Si en el futuro aparece un segundo topic con snapshot on-subscribe (p.ej. "runs" iniciales), es la misma primitiva reusada.

### D5. `IngestEventService` cambia solo el tipo del campo, no las llamadas

**Firma final del `IngestEventService` tras Fase 5**:

```java
@Service
public class IngestEventService implements IngestEventUseCase {

    public IngestEventService(
            PipelineEventRepositoryPort eventRepositoryPort,
            PipelineRunRepositoryPort runRepositoryPort,
            PipelineItemRepositoryPort itemRepositoryPort,
            DomainEventPublisherPort eventPublisher,   // ← ÚNICO cambio: era PipelineChangeBroadcaster
            PipelineProjection projection) { ... }

    // 4 applyXxx package-private — zero cambio en la lógica interna
}
```

Call sites internos:
- `broadcaster.runCreated(correlationId)` → `eventPublisher.runCreated(correlationId)`
- `broadcaster.runUpdated(correlationId)` → `eventPublisher.runUpdated(correlationId)`
- `broadcaster.itemUpdated(fileName, correlationId)` → `eventPublisher.itemUpdated(fileName, correlationId)`

Rename del campo + 3 ocurrencias dentro del cuerpo. Zero cambio en los 10 `verify(...)` del `IngestEventServiceBroadcastTest` — solo el `mock(PipelineChangeBroadcaster.class)` del setup pasa a `mock(DomainEventPublisherPort.class)`.

### D6. `ExternalHealthProber` cambia solo el tipo del campo + 1 fix de import

**Firma final**:

```java
@Component
@ConditionalOnProperty(name = "monitor.ws.enabled", havingValue = "true", matchIfMissing = true)
public class ExternalHealthProber {

    public ExternalHealthProber(
            ExternalHealthProperties properties,
            ExternalHealthRegistry registry,
            DomainEventPublisherPort eventPublisher,   // ← ÚNICO cambio
            @Qualifier(...) TaskScheduler scheduler) { ... }

    void probe(...) {
        // ...
        if (transitioned) {
            registry.get(name).ifPresent(eventPublisher::externalHealthChanged);
        }
    }
}
```

El `registry.get(name)` ahora devuelve `Optional<core.model.ExternalEndpointStatus>` (en vez del tipo infra). Como el import cambia también, el `::externalHealthChanged` sigue siendo type-safe.

### D7. `WebSocketSessionRegistry` + `PipelineChangeBroadcasterAdapter` ambos leen `MONITOR_WS_ENABLED`

**Alternativa**:
- (A) Solo el adapter lee el flag + short-circuit (el registry acumula sesiones aunque esté disabled; no hace daño porque nadie las iterará).
- (B) **Ambos leen el flag.** El registry también short-circuit en `sendTargetedSnapshot`. **Elegida.**

**Razonamiento**:
- (B) preserva byte-exact el comportamiento pre-Fase-5: el broadcaster actual lee el flag en TODAS las operaciones (incluyendo `sendExternalHealthSnapshot`). Si solo el adapter lo lee, con flag=false el `register` del handler sigue aceptando sesiones + el `sendTargetedSnapshot` las contestaría — divergencia observable (el snapshot llegaría al cliente aunque el resto del canal esté muerto, lo cual confunde al operador).
- Ambas clases reciben `PipelineWsProperties` en el constructor. Es boilerplate aceptable (1 línea cada una).
- `register`/`unregister`/`removeSession` siguen trabajando aunque el flag esté en false, igual que el broadcaster actual — razón: así una transición runtime false → true (que hoy requiere restart, pero el design lo deja bien definido) no deja el registry en estado inconsistente.

### D8. Los dos nuevos tests `WebSocketSessionRegistryTest` + `PipelineChangeBroadcasterAdapterTest` cubren el total de los 17 escenarios del broadcaster test actual

Mapeo:

| Escenario pre-Fase-5 | Clase post-Fase-5 |
|---|---|
| `runUpdatedFansOutToAllRunsSubscribers` | `AdapterTest` |
| `itemUpdatedIsNotDeliveredToRunsOnlySubscribers` | `AdapterTest` |
| `runCreatedUsesCorrectType` | `AdapterTest` |
| `externalHealthChangedFansOutToExternalHealthSubscribers` | `AdapterTest` |
| `disabledBroadcasterShortCircuitsAllPublishMethods` | `AdapterTest` |
| `closedSessionIsRemovedOnBroadcast` | `AdapterTest` (lo detecta en fan-out) |
| `ioExceptionOnSendRemovesSessionFromAllTopics` | `AdapterTest` |
| `sessionCountReflectsRegistrations` | `RegistryTest` |
| `removeSessionClearsAllTopics` | `RegistryTest` |
| `registerIsIdempotent` | `RegistryTest` |
| `unregisterIsIdempotent` | `RegistryTest` |
| `sendExternalHealthSnapshotWhenEnabled` | `RegistryTest` (como `sendTargetedSnapshot...`) |
| `sendExternalHealthSnapshotNoOpWhenDisabled` | `RegistryTest` |
| `sendExternalHealthSnapshotNoOpWhenSessionClosed` | `RegistryTest` |
| `sendExternalHealthSnapshotIoErrorRemovesSession` | `RegistryTest` |
| ... (los que falten) | distribución natural por responsabilidad |

Zero regresión de cobertura. Los nuevos tests pueden añadir micro-escenarios (p.ej. `sessionsOf(topic)` devuelve vista no mutable), pero el pin del comportamiento histórico se mantiene.

---

## Alternativas globales descartadas

### A1. Introducir también un `WebSocketSessionProviderPort` del core

El puerto que necesita saber "qué sesiones hay suscritas a cada topic" es responsabilidad del infra, no del core. Si el core expone un port de "dame las sesiones", está exponiendo detalles de WebSocket (`WebSocketSession`) que son puro Spring. El `DomainEventPublisherPort` abstrae la publicación en términos de dominio (correlationId, fileName, status) y el adapter decide cómo lo entrega (hoy WS, mañana podría ser Kafka). Un segundo port de session enumeration no cabe.

### A2. Mover también `PipelineWsProperties` al core

`PipelineWsProperties` es un `@ConfigurationProperties("monitor.ws")` que vive naturalmente en infra (Spring auto-config). El core no necesita el flag — el adapter lo lee y actúa (short-circuit). Mover el record al core obligaría a añadir `@ConfigurationProperties` al core, violando el guard. Descartada por diseño.

### A3. Un solo bean que implemente ambos roles (adapter + registry) con 2 interfaces

Técnicamente posible: `MonolithicBroadcaster implements DomainEventPublisherPort, SessionRegistry`. Pros: 1 solo bean. Contras: perpetúa el mix de responsabilidades que la fase busca separar; viola SRP; en tests hay que crear 2 mocks del mismo bean (uno por rol). Descartada.

### A4. El `PipelineWebSocketHandler` sigue depending del `DomainEventPublisherPort` para "publicarse a sí mismo" el snapshot

El snapshot NO ES un evento de dominio: no es "algo cambió", es "yo me acabo de subscribir, mándame el estado actual". Confundir estas dos cosas rompe la semántica del puerto. Descartada; el snapshot vive en el registry.

---

## Riesgos y mitigaciones

### R1. El wire-format del broadcaster cambia por accidente al mover la serialización al adapter

**Riesgo**: `PipelineChangeBroadcasterAdapter.serialize(event)` usa un `JsonMapper` propio igual que el broadcaster actual. Si por error se usa una configuración distinta (p.ej. `defaultView(...)`, `nullsAsEmpty(...)`), los frames JSON cambian y el UI o algún consumidor externo lo nota.

**Mitigación**:
- Los **5 wire-format tests existentes** (`PipelineChangeEventTest`, `ExternalHealthEventTest`) hacen pin al JSON exacto con `Clock.fixed` y comparación de strings byte-exact. Fallan loudly si la serialización cambia.
- El `PipelineWebSocketIntegrationTest` end-to-end hace handshake real + verifica que los frames que llegan al cliente son los esperados — detecta cualquier regresión en la ruta completa.
- La construcción del `JsonMapper` se copia verbatim desde el broadcaster actual (`JsonMapper.builder().build()`), sin añadir modules ni features.

### R2. `IngestEventService` queda sin inyectar el nuevo port y Spring falla al arranque

**Riesgo**: Spring debe resolver el bean `DomainEventPublisherPort` del único candidato `PipelineChangeBroadcasterAdapter`. Si hay ambigüedad (p.ej. porque alguien crea otro `@Component` que implementa el puerto), el arranque falla con `NoUniqueBeanDefinitionException`.

**Mitigación**:
- Solo 1 implementación del puerto (`@Component` por default). No se añade `@Primary` ni `@Qualifier` — es innecesario con un solo bean.
- `MonitorApplicationTests` ejercita el arranque del contexto con mocks del Pub/Sub stack; cualquier fallo de wiring se detecta allí (fail-fast en el test suite).

### R3. `ExternalHealthRegistry.snapshot()` cambia de tipo de retorno y rompe consumidores no capturados

**Riesgo**: El record se mueve al core, el registry devuelve `List<core.model.ExternalEndpointStatus>` en vez del tipo infra. Si algún consumidor no se ajusta (p.ej. un test oculto en un paquete sin cobertura directa), el compile falla.

**Mitigación**:
- `javac` fallará fast en el `mvn compile`. No es un fallo silente.
- Los consumidores conocidos son 4 archivos main + 4 archivos test. El cambio es solo el `import` + 0 tratamiento (los métodos `.name()`, `.status()`, etc. del record son byte-exact).
- Grep de verificación en el task 7: `rg "org.poscompiler.monitor.health.ExternalEndpointStatus" pos-entity-monitor/src/` debe devolver vacío después del move.

### R4. El `WebSocketSessionRegistry` y el adapter usan 2 instancias distintas de `JsonMapper`

**Riesgo**: Si se usan 2 `JsonMapper` separados y uno se configura distinto del otro, el frame del snapshot y el frame del broadcast tendrían formatos inconsistentes.

**Mitigación**:
- Ambas clases usan `JsonMapper.builder().build()` sin configuración adicional (default). Serialización determinística.
- Los tests de wire-format (`PipelineChangeEventTest`, `ExternalHealthEventTest`) cubren los 2 lados: `.changed` (broadcast) y `.snapshot` (targeted). Un drift entre los 2 lo detectan.
- Follow-up opcional (Fase 8): extraer el `JsonMapper` a un `@Bean` compartido en `infra/websocket/WebSocketJsonMapperConfig`. No se hace ahora para minimizar cambios.

### R5. Al eliminar el broadcaster, los javadoc en otros archivos con `{@link PipelineChangeBroadcaster}` dejan de resolver

**Riesgo**: Fase 4 ya introdujo este patrón con `{@link PipelineRunService}` / `{@link PipelineEventWriter}` — Fase 5 lo repite con `{@link PipelineChangeBroadcaster}`. En compile Java puro no rompe (los `{@link}` son javadoc), pero una pipeline futura de `mvn javadoc:javadoc` con `-Xdoclint` lo marcaría.

**Mitigación**:
- Documentado en Fase 8 (`refactor-monitor-hex-08-cleanup-verify`) como parte del cleanup final de referencias javadoc obsoletas.
- Los archivos esperados con `{@link PipelineChangeBroadcaster}` que quedarán como stale: `health/ExternalHealthProber` javadoc, `ws/PipelineWsProperties` javadoc, probablemente alguno más. El grep del task 7 lo cuantifica.

---

## Follow-ups documentados

### Fase 6 (`refactor-monitor-hex-06-rest-queries`)

- Introducir 3 inbound ports `QueryPipelineRunUseCase` / `QueryPipelineItemUseCase` / `QueryPipelineEventUseCase` ya declarados en Fase 1.
- Mover la construcción dinámica de `Criteria`/`Query` de los controllers a los adapters.
- Zero overlap con Fase 5.

### Fase 7 (`refactor-monitor-hex-07-health-port`)

- Confirmar si `ExternalHealthProber` requiere su propio `ExternalEndpointProberPort` o si Fase 5 ya lo dejó suficientemente aislado.
- `ProbeExternalEndpointService` en `application/` orquestaría el probing + usaría el `DomainEventPublisherPort` (reutilizándolo de Fase 5).

### Fase 8 (`refactor-monitor-hex-08-cleanup-verify`)

- Añadir guard arquitectónico: ningún archivo bajo `application/*` importa `com.google.cloud.*`, `com.mongodb.*`, `org.springframework.data.*`, `org.springframework.web.socket.*`.
- Limpiar las referencias stale a `{@link PipelineChangeBroadcaster}` / `{@link PipelineRunService}` / `{@link PipelineEventWriter}` en bloques javadoc.
- Opcional: extraer `JsonMapper` compartido para el websocket a un `@Bean` común (R4).
- Actualizar `AGENTS.md` con el nuevo port + 2 clases infra + nueva ubicación del `ExternalEndpointStatus`.
