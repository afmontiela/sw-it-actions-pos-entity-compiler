# Propuesta de refactor: arquitectura hexagonal para `pos-entity-monitor`

> Documento de entrada para `/openspec propose`. Contiene el problema, los goals,
> las decisiones no-negociables, y un plan de fases ejecutable por un agente LLM.
> Basado en el snapshot de contexto al 2026-10-15 (post-archive de
> `add-monitor-estate-manager-healthcheck`).

---

## 1. Resumen ejecutivo

`pos-entity-monitor` es un servicio Spring Boot 4.1 que observa pasivamente un
pipeline de ingesta (GCS → Orchestrator → Parser → Messaging → Enactor) vía 4
suscripciones de Pub/Sub, persiste en 3 colecciones Mongo, y expone REST +
WebSocket read-only para un dashboard. El dominio (reglas de transición de
estado, dedupe, políticas de reordering) está hoy mezclado con infraestructura
(Mongo, Pub/Sub, parsing XML/JSON, WebSocket) en una god class de ~443 LOC
(`PipelineRunService`) y en handlers casi duplicados.

**Objetivo del refactor**: extraer un núcleo de dominio puro (`core/`), sin
dependencias de framework, detrás de puertos tipados, con adaptadores por
tecnología. **Sin cambiar ningún contrato observable** (REST, WS, schema Mongo)
y **sin romper ningún test existente**.

Este NO es un refactor de "reescribir desde cero". Es extracción incremental
sobre código que ya funciona en producción.

---

## 2. Alcance

**Dentro de alcance**: únicamente `pos-entity-monitor/` dentro del monorepo.

**Fuera de alcance**: `entity-compiler/`, `pos-entity-monitor-ui/`, cualquier
cambio en el sistema productivo que `pos-entity-monitor` observa (SAP,
orchestrator, parser, Enactor). Este refactor es puramente interno al servicio
de monitoreo.

**No se abordan en esta propuesta** (quedan como follow-ups explícitos, no
deuda oculta):
- Fan-out multi-instancia del `PipelineChangeBroadcaster` (hoy in-memory,
  single-instance, best-effort — se preserva tal cual).
- Autenticación en REST/WS (hoy sin auth por diseño).
- Cualquier cambio en los 4 topics/subscriptions de Pub/Sub que consume.

---

## 3. Invariantes no-negociables (si el refactor las rompe, es una regresión)

Estas son las 7 decisiones ya fijadas en el proyecto. El agente debe tratarlas
como criterios de aceptación, no como sugerencias:

1. **Framework Pub/Sub genérico (`pubsub/*`) ≠ handlers concretos
   (`events/<fuente>/*`)**. Añadir un listener nuevo nunca debe requerir tocar
   `pubsub/*`.
2. **ACK = retorno normal, NACK = excepción**. Política de reintentos vive
   server-side en Pub/Sub. Nunca retry en código.
3. **`PipelineChangeBroadcaster` sigue siendo single-instance, in-memory,
   best-effort**. No introducir un broker.
4. **Sin autenticación** en REST ni en el handshake WS.
5. **Contratos de salida congelados**: los 3 shapes de error REST
   (`{error, message, path}`), `PageResponse` (`{items, totalCount, page,
   pageSize}`), los 5 wire-formats de WebSocket (`run.created`, `run.updated`,
   `item.updated`, `external-health.snapshot`, `external-health.changed`,
   incluyendo `@JsonInclude(NON_NULL)` y el orden estable de keys), y el schema
   de las 3 colecciones Mongo (`pipelineEvents`, `pipelineRuns`,
   `pipelineItems`, con sus nombres de campo en camelCase). **Ninguno de estos
   cambia.**
6. **`MONITOR_WS_ENABLED=false` sigue deshabilitando WS Y el prober externo**
   juntos (coupling intencional).
7. **Tolerancia a reordering + idempotencia por `(listener, messageId)`** se
   preserva exactamente como está especificada en la sección 5 del contexto
   (dedupe, `$setOnInsert` vs `$inc`, joins tardíos de `orchestrator` sin
   `upload` previo, items en `PARSED_PENDING`).

---

## 4. Principio de diseño rector

> El dominio (`core/`) no debe tener **ningún** import de Spring, Mongo, GCP,
> Jackson, HTTP ni WebSocket. Si una clase en `core/` necesita cualquiera de
> esos, es una señal de que algo no se extrajo bien.

Consecuencia directa de un hallazgo hecho durante el diseño de este sistema de
monitoreo: **no se puede confiar en el nombre de una clase handler, ni en el
nombre de un topic/subscription, para clasificar de qué tipo es un evento**
(se observó en producción el mismo handler consumiendo payloads de dos formas
distintas por una subscription mal apuntada). La clasificación de stage/tipo
de evento debe inferirse de la **forma del payload**, y esa lógica debe vivir
en el dominio — nunca en un adapter — precisamente para que un problema de
configuración de infraestructura no contamine las reglas de negocio.

---

## 5. Estructura de paquetes objetivo

```
org.poscompiler.monitor
├── MonitorApplication.java
│
├── core/                                    ← DOMINIO PURO (cero Spring/Mongo/GCP/Jackson/WS)
│   ├── model/
│   │   ├── PipelineStage.java               (igual que hoy, sin anotaciones de framework)
│   │   ├── PipelineRun.java                 (entidad de dominio, no @Document)
│   │   ├── PipelineItem.java
│   │   ├── PipelineEvent.java
│   │   ├── IncomingMessage.java             (reemplaza el uso directo de PubSubIncomingMessage en dominio)
│   │   └── Transition.java / UpsertSpec.java (resultado tipado de una proyección, ver 7.5 del contexto)
│   ├── service/
│   │   ├── PipelineProjection.java          (switch(stage) puro: decide updates, SIN tocar Mongo)
│   │   ├── StageClassifier.java             (si aplica — ver nota 6.4)
│   │   └── TimestampNormalizer.java         (ya está limpio hoy — mover tal cual)
│   └── port/
│       ├── in/
│       │   ├── IngestEventUseCase.java
│       │   ├── QueryPipelineRunUseCase.java
│       │   ├── QueryPipelineItemUseCase.java
│       │   ├── QueryPipelineEventUseCase.java
│       │   └── ProbeExternalEndpointUseCase.java
│       └── out/
│           ├── PipelineEventRepositoryPort.java
│           ├── PipelineRunRepositoryPort.java
│           ├── PipelineItemRepositoryPort.java
│           ├── DomainEventPublisherPort.java   (reemplaza el uso directo del broadcaster desde dominio)
│           └── ExternalEndpointProberPort.java
│
├── application/                             ← CASOS DE USO (orquestan core + puertos; aún sin Spring en la lógica, @Service para wiring)
│   ├── IngestEventService.java              (implementa IngestEventUseCase)
│   ├── QueryPipelineService.java            (implementa los 3 Query*UseCase)
│   └── ProbeExternalEndpointService.java
│
├── infra/                                   ← ADAPTADORES POR TECNOLOGÍA
│   ├── pubsub/                              (framework genérico — SIN CAMBIOS, ver 6.1)
│   │   ├── PubSubIncomingMessage.java
│   │   ├── PubSubMessageHandler.java
│   │   ├── PubSubListenersProperties.java
│   │   ├── PubSubListenerRegistrar.java
│   │   └── PubSubAutoConfiguration.java
│   ├── pubsub/events/                       (handlers concretos, ahora delgados)
│   │   ├── filestorage/GcsUploadEventHandler.java
│   │   ├── orchestrator/ExratesOrchestratorEventHandler.java
│   │   └── worker/messaging/
│   │       ├── WorkerMessagingRequestEventHandler.java
│   │       └── WorkerMessagingResponseEventHandler.java
│   ├── mongo/
│   │   ├── document/
│   │   │   ├── PipelineEventDocument.java   (@Document, antes PipelineEvent)
│   │   │   ├── PipelineRunDocument.java
│   │   │   └── PipelineItemDocument.java
│   │   ├── mapper/
│   │   │   ├── PipelineEventDocumentMapper.java  (core ↔ document)
│   │   │   ├── PipelineRunDocumentMapper.java
│   │   │   └── PipelineItemDocumentMapper.java
│   │   ├── MongoPipelineEventRepositoryAdapter.java  (implementa PipelineEventRepositoryPort)
│   │   ├── MongoPipelineRunRepositoryAdapter.java
│   │   ├── MongoPipelineItemRepositoryAdapter.java
│   │   └── MongoIndexInitializer.java       (SIN CAMBIOS funcionales)
│   ├── http/
│   │   ├── ExternalHealthProber.java        (implementa ExternalEndpointProberPort)
│   │   ├── ExternalHealthRegistry.java
│   │   ├── ExternalEndpointStatus.java
│   │   └── ExternalHealthAutoConfiguration.java
│   └── websocket/
│       ├── PipelineWebSocketConfig.java
│       ├── PipelineWebSocketHandler.java
│       ├── PipelineWebSocketOriginInterceptor.java
│       ├── PipelineChangeBroadcasterAdapter.java  (implementa DomainEventPublisherPort; antes PipelineChangeBroadcaster)
│       ├── WebSocketSessionRegistry.java    (nuevo — separa "registro de sesiones" del "puerto de dominio", ver 7.3 del contexto)
│       ├── PipelineChangeEvent.java
│       ├── ExternalHealthChangedEvent.java
│       └── ExternalHealthSnapshotEvent.java
│
├── inbound/
│   └── rest/
│       ├── PipelineRunsController.java      (ahora llama a QueryPipelineRunUseCase, no a repos directo)
│       ├── PipelineItemsController.java
│       ├── PipelineEventsController.java
│       ├── PipelineRestProperties.java
│       ├── PipelineRestConfig.java
│       ├── PipelineCorsConfig.java
│       ├── GlobalExceptionHandler.java      (SIN CAMBIOS — basePackages sigue scoped)
│       ├── PipelineNotFoundException.java
│       ├── ErrorResponse.java
│       ├── dto/*                            (SIN CAMBIOS de shape)
│       └── mapper/*                         (ahora mapea core model → dto, no document → dto)
│
└── util/
    ├── TimestampsProperties.java
    └── TimestampsAutoConfiguration.java
```

---

## 6. Notas de diseño por hotspot (mapea 1:1 a la sección 7 del contexto)

### 6.1 `pubsub/*` (framework genérico) — NO TOCAR
Mover de paquete (`pubsub` → `infra/pubsub`) está permitido; cambiar su
comportamiento, su API pública, o su independencia de los handlers concretos,
no. Es el invariante #1. El agente debe tratar esta carpeta como "mover sin
modificar lógica".

### 6.2 Handlers de `events/` → adapters delgados
Objetivo: cada handler queda como

```java
@Component("workerMessagingRequestEventHandler")
public class WorkerMessagingRequestEventHandler implements PubSubMessageHandler {
    private final IngestEventUseCase ingestEventUseCase;

    @Override
    public void handle(PubSubIncomingMessage message) {
        ingestEventUseCase.ingest(toIncomingMessage(message), PipelineStage.WORKER_MESSAGING_REQUEST);
    }
}
```

La secuencia fija "log + append + apply + broadcast" que hoy vive implícita
entre `PubSubListenerRegistrar.dispatch` y cada handler se centraliza en
`IngestEventService` (application layer).

### 6.3 `PipelineRunService` (god class, ~443 LOC) → se parte en 4
- `PipelineProjection` (core, puro): dado `(estado actual leído por el puerto,
  evento entrante)`, devuelve un `Transition`/`UpsertSpec` tipado. Sin
  `MongoTemplate`, sin `ObjectMapper`, sin llamadas al broadcaster.
- Parsing técnico (XML del parser-worker, JSON del orchestrator) se extrae a
  helpers de `infra/` (o a un parser de dominio que reciba `String` y devuelva
  un value object — a decidir en fase 2, ver abajo) — NO pertenece al core si
  requiere librerías de parsing con dependencias de infra; si se puede hacer
  con JDK puro (`DocumentBuilderFactory` ya es JDK), puede quedar en core como
  utilidad pura.
- Persistencia: se mueve a `MongoPipelineRunRepositoryAdapter` /
  `MongoPipelineItemRepositoryAdapter`, que traducen `UpsertSpec` → `Query`/
  `Update` de Mongo. Aquí vive el fix del Mongo error 40 (`$setOnInsert` vs
  `$inc`/`$push` no pueden compartir path) — es detalle de adapter, no de
  dominio.
- Notificación: `IngestEventService` llama a `DomainEventPublisherPort`
  después de que el repositorio confirma el write (preserva write-then-notify,
  invariante operacional #4 de la sección 5 del contexto).

### 6.4 `StageClassifier` — evaluar si aplica
El documento de contexto no menciona que `pos-entity-monitor` tenga hoy el
problema de "un handler, dos shapes de payload" — ese hallazgo viene de la
exploración previa del sistema productivo que este monitor observa, no
necesariamente del propio código del monitor. **El agente debe verificar en
el código real si `PipelineRunService.apply` ya asume con seguridad el stage
que le llega (porque cada handler concreto ya lo fija explícitamente al
invocar `runService.apply`), en cuyo caso `StageClassifier` NO es necesario
como componente nuevo** — el stage ya es confiable porque lo determina el
bean handler, no el contenido del payload. Incluir esta verificación como
tarea explícita en la Fase 1 antes de diseñar nada extra.

### 6.5 `PipelineChangeBroadcaster` → separar en dos roles
- `DomainEventPublisherPort` (puerto, en `core/port/out`): lo que el dominio
  necesita decir ("un run fue creado/actualizado").
- `WebSocketSessionRegistry` (detalle de adapter, en `infra/websocket`):
  gestión de sesiones WS suscritas por topic.
- `PipelineChangeBroadcasterAdapter` implementa el puerto usando el registry.

### 6.6 Controllers REST con `Criteria` en línea
Introducir `PipelineRunQueryPort` (y equivalentes para items/events) con
parámetros tipados en `core/port/in` o como parte de los `Query*UseCase`. El
adapter Mongo arma los `Criteria`/`Query` dinámicos que hoy están en el
controller. El controller pasa a ser un traductor HTTP↔caso de uso, sin saber
nada de Mongo.

### 6.7 Patrón "upsert idempotente" duplicado
`UpsertSpec` como tipo de dominio (ver 6.3) que ambos
`PipelineEventRepositoryPort`/adapter y los nuevos adapters de Run/Item
consumen, en vez de que cada uno construya `Query`+`Update` a mano con lógica
repetida de `$setOnInsert`.

### 6.8 `TimestampNormalizer`
Ya está limpio (sin imports de Spring salvo `@Component`). Se mueve a
`core/service/` quitando esa única anotación (mover el `@Component` al
`@Bean` de configuración correspondiente, o envolverlo).

---

## 7. Plan de fases

Cada fase debe dejar el build verde (`mvn -pl pos-entity-monitor -am clean
package`) y los 174 tests pasando (o actualizados preservando intención) antes
de pasar a la siguiente. No se avanza de fase con tests rotos.

### Fase 0 — Preparación (sin cambios de código)
- Confirmar en código si `StageClassifier` es necesario (ver 6.4).
- Confirmar la lista exhaustiva de **todos** los puntos donde algo fuera de
  `rest/` o `ws/` importa directamente una clase `@Document` (para dimensionar
  el blast radius del mapper core↔document).
- Generar un inventario de los 174 tests actuales categorizados por capa
  (dominio / persistencia / REST / WS / health) para usarlo como checklist de
  regresión por fase.

**Salida esperada**: un documento corto de hallazgos, sin tocar `src/main`.

### Fase 1 — Extraer `core/model` y `core/port` (sin mover lógica todavía)
- Crear los paquetes `core/model`, `core/port/in`, `core/port/out` con las
  interfaces y value objects, **sin implementación todavía**.
- Los tipos de dominio (`PipelineRun`, `PipelineItem`, `PipelineEvent`,
  `PipelineStage`) se definen como clases/records puros, separados de los
  `@Document` de Mongo (que se renombran a `*Document` y quedan en
  `infra/mongo/document`).
- Añadir mappers `core ↔ document` vacíos/esqueleto.
- El código productivo **sigue funcionando exactamente igual** — en esta fase
  solo se agregan tipos nuevos sin cablear nada, es puramente aditivo.

**Criterio de aceptación**: compila, 174 tests pasan sin modificación (porque
nada que usen cambió todavía).

### Fase 2 — Extraer `PipelineProjection` desde `PipelineRunService`
- Mover la lógica de `switch(stage)` + reglas de transición a
  `core/service/PipelineProjection`, operando sobre los tipos de dominio de
  Fase 1 y devolviendo `UpsertSpec`/`Transition`, sin llamar a Mongo ni al
  broadcaster.
- `PipelineRunService` pasa a ser un adapter delgado que llama a
  `PipelineProjection`, traduce el resultado a `Query`/`Update` de Mongo, y
  llama al broadcaster — como paso intermedio antes de partirlo del todo en
  Fase 4.
- Escribir tests nuevos de `PipelineProjection` **sin Spring context** (sin
  mocks de `MongoTemplate` ni del broadcaster) cubriendo los mismos escenarios
  que hoy cubre `PipelineMongoIntegrationTest` + `PipelineRunServiceBroadcastTest`
  a nivel de reglas de negocio puras.

**Criterio de aceptación**: los 4 escenarios de `PipelineMongoIntegrationTest`
(happy path, reordering, dedup response, dedup event) siguen pasando sin
modificación en su aserción final (pueden requerir ajuste de setup si cambia
el punto de entrada).

### Fase 3 — Puertos de persistencia + adapters Mongo
- Definir `PipelineEventRepositoryPort`, `PipelineRunRepositoryPort`,
  `PipelineItemRepositoryPort` en `core/port/out`.
- Implementarlos en `infra/mongo/Mongo*RepositoryAdapter`, que internamente
  usan los `MongoRepository`/`MongoTemplate` existentes + los mappers
  core↔document de Fase 1.
- `PipelineEventWriter` se adapta a este puerto o se fusiona en el adapter,
  preservando el dedupe idempotente por `(listener, messageId)`.

**Criterio de aceptación**: `PipelineMongoIntegrationTest` (Testcontainers)
sigue pasando contra los nuevos adapters sin cambiar el schema Mongo
persistido (verificar con una inspección manual de los documentos insertados,
no solo con los asserts existentes).

### Fase 4 — Casos de uso (`application/`) + handlers delgados
- Crear `IngestEventService` implementando `IngestEventUseCase`: orquesta
  `PipelineProjection` (Fase 2) + los 3 repository ports (Fase 3) +
  `DomainEventPublisherPort` (aún no creado — ver Fase 5; en esta fase puede
  seguir apuntando temporalmente al broadcaster actual).
- Reescribir los 4 handlers de `events/` para que sean one-liners que llaman a
  `IngestEventUseCase.ingest(...)`.
- Eliminar `PipelineRunService` como god class (su lógica ya quedó distribuida
  en Fases 2-4).

**Criterio de aceptación**: los 4 test suites de handlers concretos (que
verifican la secuencia `append → apply` con Mockito `InOrder`) se actualizan
para verificar la invocación a `IngestEventUseCase` en su lugar, preservando
la intención (secuencia correcta, ACK/NACK correcto).

### Fase 5 — Separar `DomainEventPublisherPort` de `WebSocketSessionRegistry`
- Crear el puerto en `core/port/out`.
- Crear `WebSocketSessionRegistry` en `infra/websocket` (gestión de sesiones
  por topic, extraído de `PipelineChangeBroadcaster`).
- `PipelineChangeBroadcasterAdapter` implementa el puerto usando el registry.
- `ExternalHealthProber` y `PipelineWebSocketHandler.handleSubscribe` pasan a
  depender del puerto (o del registry, según corresponda a si es "notificar
  cambio de dominio" o "necesito la sesión para mandar un snapshot" — el
  snapshot al subscribe es un caso particular a resolver con cuidado, no es
  un evento de dominio nuevo).

**Criterio de aceptación**: `PipelineChangeBroadcasterTest`,
`PipelineWebSocketHandlerTest`, `PipelineWebSocketIntegrationTest` pasan sin
cambiar los wire-formats verificados (`PipelineChangeEventTest`,
`ExternalHealthEventTest` con `Clock.fixed` — estos tests de "pin" de formato
NO deben requerir ningún cambio, son la prueba de que el contrato no se movió).

### Fase 6 — Queries REST tipadas
- Introducir `QueryPipelineRunUseCase`, `QueryPipelineItemUseCase`,
  `QueryPipelineEventUseCase` con parámetros tipados.
- Mover la construcción de `Criteria`/`Query` dinámica de los controllers a
  los adapters Mongo correspondientes (reusando los repository adapters de
  Fase 3 o un query adapter específico).
- Controllers quedan como traductores HTTP → caso de uso → DTO, usando los
  mappers existentes en `rest/mapper` (ahora mapeando desde el modelo de core,
  no desde el `@Document`).

**Criterio de aceptación**: `PipelineRunsControllerTest`,
`PipelineEventsControllerTest`, `PipelineItemsControllerTest`,
`PipelineMappersTest` pasan sin cambiar el shape de ninguna respuesta HTTP
(incluyendo `PageResponse` y `ErrorResponse`).

### Fase 7 — `ExternalHealthProber` detrás de puerto
- Definir `ExternalEndpointProberPort` (o confirmar si ya es
  suficientemente aislado y solo requiere mover de paquete).
- `ProbeExternalEndpointService` en `application/` orquesta el probing +
  `DomainEventPublisherPort` para los cambios UP↔DOWN.

**Criterio de aceptación**: los 23 tests de `ExternalHealthProberTest` +
`ExternalHealthRegistryTest` (13) pasan sin cambios de comportamiento
(timeouts, rate-limit, transición UNKNOWN→no cuenta).

### Fase 8 — Limpieza final y verificación de invariantes
- Verificar que ningún archivo bajo `core/` importa `org.springframework.*`
  (salvo, si aplica, anotaciones estrictamente necesarias a discutir — el
  ideal es cero), `com.google.cloud.*`, `com.mongodb.*`,
  `org.springframework.data.mongodb.*`, `com.fasterxml.jackson.*`, ni
  `javax.websocket`/`org.springframework.web.socket.*`.
- Verificar `MonitorApplicationTests` sigue arrancando con la misma
  configuración de exclusiones (`GcpPubSubAutoConfiguration`,
  `GcpContextAutoConfiguration` excluidos; Mongo auto-config activo;
  `monitor.persistence.initialize-indexes=false`).
- Verificar las 7 env vars fail-fast y las 5 opcionales con default no
  cambiaron de nombre ni de comportamiento.
- Correr la suite completa (174 tests + los 4 de Testcontainers si hay
  Docker disponible) y confirmar 0 regresiones.
- Actualizar `AGENTS.md` (sección "Architecture (pos-entity-monitor)") para
  reflejar la nueva estructura de paquetes, preservando el resto del
  documento.

---

## 8. Qué debe preservarse exactamente (checklist de salida, no de proceso)

- [ ] `mvn -pl pos-entity-monitor -am clean package` compila sin warnings
      nuevos relevantes.
- [ ] 174 tests existentes pasan (actualizados en estructura si cambia el
      punto de entrada, pero preservando qué verifican).
- [ ] Los 4 escenarios de `PipelineMongoIntegrationTest` (Testcontainers)
      pasan sin cambiar el schema Mongo persistido.
- [ ] Los 5 wire-formats de WS y sus tests de "pin" (`Clock.fixed`) no
      cambian un solo byte de output.
- [ ] `ErrorResponse` y `PageResponse` no cambian de shape.
- [ ] `GlobalExceptionHandler` sigue scoped a `rest.*`, `/actuator/health`
      sigue sin pasar por él.
- [ ] Las 7 env vars fail-fast siguen siendo las mismas 7, con el mismo
      comportamiento de abort-on-missing.
- [ ] `MONITOR_WS_ENABLED=false` sigue deshabilitando WS + prober externo
      juntos.
- [ ] `application.yml` sigue siendo puro placeholders, sin nombres literales
      de subs productivas.
- [ ] Ningún archivo en `core/` importa Spring/Mongo/GCP/Jackson/WS.
- [ ] Añadir un listener Pub/Sub nuevo sigue siendo: nueva clase handler +
      entrada YAML + env var + test — cero cambios en `infra/pubsub`
      (el framework genérico).

---

## 9. Riesgos y mitigaciones

| Riesgo | Mitigación |
|---|---|
| El refactor de `PipelineRunService` introduce una regresión sutil en el reordering (response antes que request, orchestrator sin upload) | Fase 2 exige tests de `PipelineProjection` que cubran explícitamente esos 2 escenarios antes de tocar el adapter Mongo |
| Cambiar el nombre de un campo al mover `@Document` → modelo de dominio + mapper, y que el mapper lo traduzca mal | Mappers escritos con tests dedicados que verifiquen round-trip (`document → core → document` produce el mismo documento) antes de integrarlos en el flujo real |
| `TestRestTemplate`/`@AutoConfigureMockMvc` no funcionan en este Artifactory — cualquier test REST nuevo debe usar `RANDOM_PORT` + JDK `HttpClient`, igual que los existentes | Documentarlo explícitamente en las instrucciones de cada fase que toque `rest/` o `ws/` (ya incluido en este plan) |
| El agente intenta "mejorar" algo no pedido (p. ej. añadir auth, cambiar shape de un endpoint) | Este documento lista invariantes como criterios de aceptación — cualquier PR/cambio que los toque debe rechazarse explícitamente como fuera de alcance |
| Context budget: el refactor completo (8 fases) es grande para una sola sesión de agente | Cada fase está escrita para ser un `openspec change` independiente, con su propio proposal/design/tasks — ver sección 10 |

---

## 10. Cómo trocear esto en OpenSpec

Sugerencia de granularidad para `/openspec propose`, uno por fase (no todo de
una vez):

```
openspec/changes/
  refactor-monitor-hex-00-prep/
  refactor-monitor-hex-01-core-model-ports/
  refactor-monitor-hex-02-projection/
  refactor-monitor-hex-03-mongo-adapters/
  refactor-monitor-hex-04-use-cases-handlers/
  refactor-monitor-hex-05-ws-ports/
  refactor-monitor-hex-06-rest-queries/
  refactor-monitor-hex-07-health-port/
  refactor-monitor-hex-08-cleanup-verify/
```

Cada `change` debe incluir, como mínimo:
- `proposal.md`: qué se mueve/extrae en esa fase específica (copiar la sección
  correspondiente de este documento).
- `design.md`: decisiones de esa fase (p. ej., en la fase 2, el shape exacto
  de `UpsertSpec`/`Transition`).
- `tasks.md`: checklist accionable, incluyendo "actualizar tests X, Y, Z" de
  forma explícita por nombre de archivo (usar la sección 9 del documento de
  contexto original como fuente de verdad de qué test cubre qué).

Este orden de fases es también el orden de dependencia: no se puede hacer la
Fase 4 sin la 2 y la 3, no se puede hacer la 6 sin la 3, etc. Fases 5 y 7 son
independientes entre sí y podrían pararalelizarse si el equipo lo prefiere,
pero ambas dependen de que la Fase 1 (puertos base) ya exista.

---

## 11. Referencias (para el agente, si necesita profundidad)

- `AGENTS.md` raíz del repo — fuente autoritativa de decisiones vigentes,
  secciones "Architecture (pos-entity-monitor)", "Persistencia Mongo", "REST
  API del monitor", "WebSocket / tiempo real", "External health probing",
  "Gotchas".
- `openspec/specs/pos-entity-monitor/spec.md` — 28 requirements vigentes.
- `openspec/changes/archive/*` — 4 cambios previos archivados, para entender
  el "por qué" de cada capa actual.
- `pos-entity-monitor/src/main/resources/application.yml`.
