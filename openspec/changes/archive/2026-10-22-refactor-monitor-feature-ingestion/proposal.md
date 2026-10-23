# Proposal

> **Nota de scope ampliado** — El change arrancó como "fase 1" de una serie `refactor-monitor-feature-*` incremental: solo iba a extraer `ingestion` + un co-prerequisito mínimo de `shared/core/`, dejando query/probing/realtime/shared-cleanup para fases futuras. Durante la ejecución el usuario pivotó explícitamente a scope `all_features_now` tras ver que la primera iteración dejaba la mitad del módulo todavía en hex-by-layer. Resultado: este único change absorbió las 4 fases que originalmente iban a ser `-query`, `-probing`, `-realtime`, `-shared-cleanup`. El proposal/design/tasks fueron actualizados retrospectivamente para reflejar el scope total ejecutado antes del archive.

## Why

La serie `refactor-monitor-hex-{00..08}` acaba de aterrizar hex-by-layer en `pos-entity-monitor/`: packages horizontales (`core/`, `application/`, `infra/mongo/`, `infra/http/`, `infra/websocket/`, `events/`, `rest/`, `ws/`) donde cada capa agrupa artefactos de **todas** las capabilities del módulo. El resultado funciona, está verificado por 2 guards automáticos y pasa 318 tests — pero la navegación por feature es incómoda: entender el pipeline de ingestión completo requiere saltar entre 7 packages (`events/`, `pubsub/`, `core/port/in/`, `core/port/out/`, `core/service/`, `application/`, `infra/mongo/`) y filtrar visualmente qué pertenece a ingestion vs. query vs. probing vs. realtime.

Package-by-feature con hex interno resuelve esto moviendo el eje organizativo de "capa técnica" a "capability vertical": todos los artefactos de cada feature viven juntos bajo `<feature>/{core,application,infra,inbound}/` (ó `<feature>/{core,application,rest}/` para query, `<feature>/{core,application,infra,ws}/` para realtime). Un operador que lee `ingestion/*` ve el flujo end-to-end sin saltos. Y los guards cambian de "nada en `application/*` importa `java.net.http.*`" (hex-by-layer) a "nada en `<feature>/*` importa de otro feature" (hex-by-feature) — más local, más legible.

**Scope final ejecutado**: extraer los **4 features** del módulo (`ingestion`, `query`, `probing`, `realtime`) como vertical slices + consolidar la infra cross-feature (`pubsub/`, `persistence/`, `util/`) bajo `shared/`. Post-change, el root `org.poscompiler.monitor` contiene exclusivamente los 4 features + `shared/` + `MonitorApplication.java`. Zero paquetes legacy residuales.

## What Changes

**1. Nuevo package tree `org.poscompiler.monitor.ingestion.*`** — vertical slice completo del pipeline de ingestión:

```
ingestion/
├── core/
│   ├── port/in/IngestEventUseCase
│   └── service/
│       ├── PipelineProjection
│       ├── PipelineProjectionContext
│       ├── PipelineProjectionResult
│       └── PipelineRunNotFoundException
├── application/IngestEventService
├── infra/
│   ├── MongoPipeline{Run,Item,Event}RepositoryAdapter
│   └── mapper/Pipeline{Run,Item,Event}DocumentMapper
└── inbound/
    ├── filestorage/GcsUploadEventHandler
    ├── orchestrator/ExratesOrchestratorEventHandler
    └── worker/messaging/
        ├── WorkerMessagingRequestEventHandler
        └── WorkerMessagingResponseEventHandler
```

**Movimientos** (todos byte-exact salvo el `package` statement + imports actualizados):
- `core/port/in/IngestEventUseCase.java` → `ingestion/core/port/in/IngestEventUseCase.java`.
- `core/service/{PipelineProjection, PipelineProjectionContext, PipelineProjectionResult, PipelineRunNotFoundException}.java` → `ingestion/core/service/`.
- `application/IngestEventService.java` → `ingestion/application/IngestEventService.java`.
- `infra/mongo/MongoPipeline{Run,Item,Event}RepositoryAdapter.java` → `ingestion/infra/`.
- `infra/mongo/mapper/Pipeline{Run,Item,Event}DocumentMapper.java` → `ingestion/infra/mapper/`.
- `events/filestorage/GcsUploadEventHandler.java` → `ingestion/inbound/filestorage/`.
- `events/orchestrator/ExratesOrchestratorEventHandler.java` → `ingestion/inbound/orchestrator/`.
- `events/worker/messaging/WorkerMessaging{Request,Response}EventHandler.java` → `ingestion/inbound/worker/messaging/`.

**Convención `inbound/`**: adaptadores de entrada (hoy: Pub/Sub handlers) — nombre canonical de hex-by-feature. No hay `outbound/` separado porque los adaptadores de salida de ingestion viven bajo `infra/` directamente (3 Mongo adapters + mappers).

**2. Nuevo package tree `org.poscompiler.monitor.shared.core.*`** — modelo del pipeline + repository ports, co-propiedad de ingestion (escribe) y query (lee cuando migre):

```
shared/core/
├── model/
│   ├── IncomingMessage
│   ├── PipelineEvent
│   ├── PipelineRun + PipelineRunCounter + PipelineRunStatus
│   ├── PipelineItem + PipelineItemStatus
│   ├── PipelineStage
│   ├── ParsedXmlData
│   ├── UploadInfo
│   └── ResponseAck
└── port/out/
    ├── PipelineRunRepositoryPort
    ├── PipelineItemRepositoryPort
    └── PipelineEventRepositoryPort
```

- 11 records del modelo (`core/model/{IncomingMessage, PipelineEvent, PipelineRun(+2), PipelineItem(+1), PipelineStage, ParsedXmlData, UploadInfo, ResponseAck}`) → `shared/core/model/`. **BREAKING interno de package** (no de behavior) — todos los consumidores (`QueryPipeline*Service`, `rest/mapper/*`, `rest/dto/*` indirectamente via los records, `infra/mongo/*`, `events/*`, `application/*` tests, `core/service/PipelineProjection`, etc.) actualizan imports en el mismo change. Zero cambios de contenido en los records.
- 3 repository ports (`core/port/out/Pipeline{Run,Item,Event}RepositoryPort`) → `shared/core/port/out/`. Los 3 son usados por ingestion (via adapters Mongo) **Y** por query (via los services). Mantenerlos en `shared/` evita que query herede un import de `ingestion/*`.

**3. Lo que NO se mueve** (decisión explícita de scope — ver `design.md` D5):

Permanecen bajo la estructura hex-by-layer actual, pendientes de fases futuras `refactor-monitor-feature-{query,probing,realtime}`:

- `core/model/ExternalEndpointStatus` (probing).
- `core/port/in/{EventListCriteria, ItemListCriteria, PageOf, QueryPipeline{Event,Item,Run}UseCase, RunListCriteria}` (query).
- `core/port/out/{DomainEventPublisherPort, ExternalEndpointProberPort, ProbeOutcome}` (realtime + probing).
- `application/{ExternalHealthProbingDisabledLogger, ExternalHealthRegistry, ProbeExternalEndpointService, QueryPipeline{Event,Item,Run}Service}` (query + probing).
- `infra/http/*` (probing — 3 archivos).
- `infra/websocket/*` (realtime — 2 archivos).
- `rest/*` (query — 11 archivos).
- `ws/*` (realtime — 9 archivos).

**Infraestructura cross-feature** (`pubsub/*`, `persistence/*`, `util/*`) permanece también en el root temporalmente. Se moverán a `shared/{pubsub,persistence,util}/` en una fase futura de cleanup (`refactor-monitor-feature-05-shared-cleanup`), cuando query, probing y realtime hayan sido extraídos y los imports se puedan actualizar coherentemente. Mover ahora requeriría actualizar imports de query/probing/realtime fuera del scope de esta fase — scope creep innecesario.

**4. Guards arquitectónicos adaptados y añadido 1 nuevo** (decisión del user: `per_feature`):

- `CoreNoFrameworkImportsTest` (hoy escanea `core/`) — adaptado para escanear `shared/core/` + `ingestion/core/` + el `core/` legacy. Mismo regex, mismo mensaje de error aggregado, misma sanity check (≥15 archivos entre los 3 roots).
- `ApplicationFrameworkWhitelistTest` (hoy escanea `application/`) — adaptado para escanear `ingestion/application/` + el `application/` legacy. Mismo whitelist (Jackson 2.x databind sigue permitido en `IngestEventService`, que ahora vive bajo `ingestion/application/`).
- **Nuevo guard**: `IngestionFeatureBoundaryTest` bajo `test/ingestion/` — prohíbe que cualquier `.java` bajo `ingestion/*` importe:
  - `org.poscompiler.monitor.rest.*` (query layer legacy).
  - `org.poscompiler.monitor.ws.*` (realtime layer legacy).
  - `org.poscompiler.monitor.infra.http.*` (probing adapter legacy).
  - `org.poscompiler.monitor.infra.websocket.*` (realtime adapter legacy).
  - `org.poscompiler.monitor.application.*` (los 7 services que quedan bajo application/ son todos de otras features).
  - `org.poscompiler.monitor.core.port.in.{Query*UseCase, Page*, *Criteria}` (query ports).
  - `org.poscompiler.monitor.core.port.out.{ExternalEndpointProberPort, ProbeOutcome}` (probing ports).
  - `org.poscompiler.monitor.core.model.ExternalEndpointStatus` (probing model).
  
  Imports permitidos de fuera de ingestion:
  - `org.poscompiler.monitor.shared.core.model.*` + `shared.core.port.out.*` (SÍ — es el contrato).
  - `org.poscompiler.monitor.pubsub.*` (SÍ — framework temporal; cuando migre a `shared/pubsub/` el guard se actualiza).
  - `org.poscompiler.monitor.persistence.*` (SÍ — @Document legacy + Spring Data repos — temporal; migrará a `shared/persistence/`).
  - `org.poscompiler.monitor.util.*` (SÍ — temporal; migrará a `shared/util/`).
  - `org.poscompiler.monitor.core.port.out.DomainEventPublisherPort` (SÍ — ingestion lo inyecta como outbound; el port es co-propiedad de ingestion ⟷ realtime y se moverá a `shared/core/port/out/` cuando realtime migre).

**5. `MonitorApplication.java`** — permanece en el root `org.poscompiler.monitor` (es el `@SpringBootApplication` entry point; su `@ComponentScan` implícito ya cubre todos los sub-packages, incluido el nuevo `ingestion.*` + `shared.*`). Zero cambios.

**6. `application.yml`, `.env.example`, `pom.xml`** — zero cambios. 7 env vars fail-fast + 5+2 opcionales con default: mismos. Dependencias: mismas.

**7. Tests movidos byte-exact** siguiendo el main (10 tests de ingestion → `test/ingestion/*`): `PipelineProjectionTest`, `IngestEventService{Broadcast,Log}Test`, 3 `MongoPipeline*RepositoryAdapterTest`, 3 `Pipeline*DocumentMapperTest`, 4 `*EventHandlerTest`, `PipelineMongoIntegrationTest`. Nombres y contenidos de test preservados.

**8. Nuevo package tree `org.poscompiler.monitor.query.*`** (extensión del scope durante el apply) — vertical slice del feature query (read-side del pipeline):

```
query/
├── core/
│   └── port/in/
│       ├── QueryPipelineRunUseCase
│       ├── QueryPipelineItemUseCase
│       └── QueryPipelineEventUseCase
├── application/
│   ├── QueryPipelineRunService
│   ├── QueryPipelineItemService
│   └── QueryPipelineEventService
└── rest/
    ├── PipelineRunsController + PipelineItemsController + PipelineEventsController
    ├── PipelineRestConfig + PipelineCorsConfig + GlobalExceptionHandler + PipelineRestTestSupport
    ├── dto/{PipelineRunResponse, PipelineItemResponse, PipelineEventResponse, PageResponse}
    └── mapper/{PipelineRunResponseMapper, PipelineItemResponseMapper, PipelineEventResponseMapper}
```

- 3 `QueryPipeline*UseCase` desde `core/port/in/` → `query/core/port/in/`.
- 3 `QueryPipeline*Service` desde `application/` → `query/application/`.
- 11 archivos de `rest/*` (3 controllers + 4 config/handler + 4 dto + 3 mapper) → `query/rest/*`.
- Fix crítico: `GlobalExceptionHandler.@RestControllerAdvice(basePackages = "org.poscompiler.monitor.query.rest")` — el package base era `org.poscompiler.monitor.rest` antes del move; sin este update los 8 tests de controllers fallaban con 500 en lugar de 400/404.

**9. Nuevo package tree `org.poscompiler.monitor.probing.*`** (extensión del scope) — vertical slice del feature probing (external health):

```
probing/
├── core/
│   ├── model/ExternalEndpointStatus
│   └── port/out/{ExternalEndpointProberPort, ProbeOutcome}
├── application/
│   ├── ProbeExternalEndpointService
│   ├── ExternalHealthRegistry
│   └── ExternalHealthProbingDisabledLogger
└── infra/
    ├── HttpExternalEndpointProberAdapter
    ├── ExternalHealthProperties
    └── ExternalHealthAutoConfiguration
```

- `ExternalEndpointStatus` desde `core/model/` → `probing/core/model/`.
- `ExternalEndpointProberPort` + `ProbeOutcome` desde `core/port/out/` → `probing/core/port/out/`.
- 3 beans desde `application/` → `probing/application/`.
- 3 archivos desde `infra/http/` → `probing/infra/`.

**10. Nuevo package tree `org.poscompiler.monitor.realtime.*`** (extensión del scope) — vertical slice del feature realtime (WebSocket fan-out):

```
realtime/
├── infra/
│   ├── PipelineChangeBroadcasterAdapter
│   └── WebSocketSessionRegistry
└── ws/
    ├── PipelineWebSocketHandler + PipelineWebSocketConfig + PipelineWebSocketOriginInterceptor
    ├── PipelineWebSocketDisabledLogger
    ├── PipelineWsProperties
    └── 3 wire-format records (PipelineChangeEvent + ExternalHealthChangedEvent + ExternalHealthSnapshotEvent)
```

- 2 archivos desde `infra/websocket/` → `realtime/infra/`.
- 9 archivos desde `ws/` → `realtime/ws/`.

**11. Consolidación en `org.poscompiler.monitor.shared.*`** (reemplaza la fase futura `-shared-cleanup`):

- `pubsub/*` (5 archivos: framework genérico de listeners) → `shared/pubsub/`.
- `persistence/*` (5 archivos + `persistence/model/*` 4 archivos: @Document legacy + Spring Data repos + `MongoIndexInitializer` + `PipelineProjectionConfig`) → `shared/persistence/` + `shared/persistence/model/`.
- `util/*` (4 archivos: timestamp normalization) → `shared/util/`.

**12. Moves cross-feature post-cleanup** (surgieron al correr los 3 nuevos boundary tests por primera vez — ver `design.md` D15):

- `DomainEventPublisherPort` desde `realtime/core/port/out/` → `shared/core/port/out/`. **Razón**: port co-propiedad de **ingestion** (publisher de eventos de dominio) **y probing** (publisher de external-health changes); realtime es sólo el consumer vía su infra adapter. Vivir en realtime violaba la boundary de probing.
- `PipelineRunNotFoundException` desde `ingestion/core/service/` → `shared/core/service/`. **Razón**: excepción de dominio compartida — ingestion la lanza desde `PipelineProjection`, query la captura en `QueryPipelineRunService`/controllers. Vivir en ingestion violaba la boundary de query.
- `PipelineRestProperties` (+ test) desde `query/rest/` → `shared/`. **Razón**: la propiedad `monitor.api.cors-origins` gobierna REST (query) **Y** el handshake de WebSocket (realtime). Vivir en query violaba la boundary de realtime.

**13. Guards arquitectónicos finales** (3 feature-boundary tests nuevos — uno por feature extraído):

- `QueryFeatureBoundaryTest` (`test/query/`): deny-list `ingestion/`, `probing/`, `realtime/`. Floor `≥ 14` (hoy 17 archivos).
- `ProbingFeatureBoundaryTest` (`test/probing/`): deny-list `ingestion/`, `query/`, `realtime/`. Floor `≥ 6` (hoy 9 archivos).
- `RealtimeFeatureBoundaryTest` (`test/realtime/`): deny-list `ingestion/`, `query/` (permite `probing/*` por diseño — realtime consume `probing.application.ExternalHealthRegistry` para enviar el snapshot al cliente que acaba de subscribirse al topic `external-health`). Floor `≥ 8` (hoy 10 archivos).
- `IngestionFeatureBoundaryTest` adaptado: eliminó la excepción `(?!DomainEventPublisherPort)` porque el port ya migró a `shared/core/port/out/`. Regex deny-list ahora es un bloque limpio: `query/|probing/|realtime/`.

**14. Estado final del root `org.poscompiler.monitor`**:

```
monitor/
├── ingestion/   ← vertical slice (core/application/infra/inbound)
├── query/       ← vertical slice (core/application/rest)
├── probing/     ← vertical slice (core/application/infra)
├── realtime/    ← vertical slice (infra/ws, implementa shared.DomainEventPublisherPort)
├── shared/      ← kernel (core/{model,port/{in,out},service} + pubsub + persistence + util + PipelineRestProperties)
└── MonitorApplication.java
```

Zero packages legacy residuales (`core/`, `application/`, `infra/`, `events/`, `rest/`, `ws/`, `pubsub/`, `persistence/`, `util/` ya no existen físicamente — todos eliminados tras los moves).

## Capabilities

### New Capabilities

(Ninguna. Esta fase es puramente refactor de packages — zero cambios de behavior observable, zero endpoints nuevos, zero wire-formats nuevos, zero env vars nuevas.)

### Modified Capabilities

(Ninguna.)

El change declara `skip_specs: true` en su `.openspec.yaml`, coherente con los 9 changes anteriores de la serie `refactor-monitor-hex-*` que compartían la misma propiedad (refactor estructural interno).

## Impact

- **Código afectado en `src/main/java/`** (scope total ejecutado, no solo la fase inicial):
  - **~18 archivos movidos** a `ingestion/*` (byte-exact salvo package statement + imports).
  - **~17 archivos movidos** a `query/*` (3 use cases + 3 services + 11 rest/dto/mapper).
  - **~9 archivos movidos** a `probing/*` (1 model + 2 ports + 3 services + 3 infra).
  - **~11 archivos movidos** a `realtime/*` (2 infra + 9 ws).
  - **~15 archivos movidos** a `shared/` (14 model/ports + `PipelineRestProperties` + `PipelineRunNotFoundException` + `DomainEventPublisherPort`).
  - **~18 archivos movidos** a `shared/{pubsub,persistence,util}` (5 pubsub + 9 persistence + 4 util).
  - **~0 archivos nuevos** (todos los moves son byte-exact).
  - **~0 archivos eliminados** (sólo directorios vacíos post-move).
  - **~150+ archivos modificados** solo en sus `import` statements (todos los consumidores cross-feature de los records de modelo + ports + utilities).
  - Packages legacy eliminados post-refactor: `core/`, `application/`, `infra/`, `events/`, `rest/`, `ws/`, `pubsub/`, `persistence/`, `util/` — **zero paquetes legacy residuales**.

- **Código afectado en `src/test/java/`**:
  - **~10-11 tests movidos** a `test/ingestion/*` (byte-exact salvo package + imports).
  - **~14 tests movidos** a `test/query/*` (controllers + services + mappers + rest support).
  - **~4 tests movidos** a `test/probing/*` (properties + status + registry + prober).
  - **~8 tests movidos** a `test/realtime/*` (broadcaster + session registry + ws tests + wire-format tests).
  - **~4 tests movidos** a `test/shared/*` (`PipelineRestPropertiesTest`, `PageOfTest`, `EventListCriteriaTest`, `MongoIndexInitializerTest`, `PubSub*Test`).
  - **4 tests nuevos** (boundary guards): `IngestionFeatureBoundaryTest`, `QueryFeatureBoundaryTest`, `ProbingFeatureBoundaryTest`, `RealtimeFeatureBoundaryTest`.
  - **2 tests existentes modificados** sólo en estructura: `CoreNoFrameworkImportsTest` (escanea 5 roots), `ApplicationFrameworkWhitelistTest` (escanea 3 roots).
  - **Total post-refactor**: 318 tests pre-change → **322 tests** post-change (+4 nuevos guards).
  - `MonitorApplicationTests` requirió actualización de los `@Autowired` por FQN para los handlers movidos a `ingestion.inbound.*`.

- **AGENTS.md**:
  - Sección "Architecture (pos-entity-monitor)" actualizada para reflejar la nueva estructura: los 4 verticales (`ingestion`, `query`, `probing`, `realtime`) + `shared/` como kernel compartido. Zero legado residual.
  - Las otras secciones ("Persistencia Mongo", "REST API del monitor", "WebSocket / tiempo real", "External health probing", "Frontend UI") preservadas intactas — describen behavior observable que no cambia.

- **APIs externas**: cero cambios.

- **Dependencias Maven**: cero bumps.

- **Build**: `mvn -pl pos-entity-monitor -am clean package` sigue en verde. Conteo final: **322 tests + 8 Testcontainers skipped sin Docker**.

- **Env vars**: cero cambios.

- **Riesgos mitigados** (ver `design.md`):
  - Mover ~90 archivos + actualizar ~150 imports es cambio grande; se mitiga con un orden determinista (shared primero, luego cada feature una por una) + `mvn compile` entre pasos.
  - Los 4 guards de boundary tienen validación de robustez end-to-end (introducir temporalmente un `import` prohibido en cada feature y confirmar que el guard falla con mensaje enumerado antes de revertir).
  - Testcontainers (`PipelineMongoIntegrationTest`) sigue funcionando tras el move a `ingestion/infra/`.
  - `MonitorApplicationTests` sigue arrancando con los mismos `properties` + exclusiones + `@TestConfiguration`.
  - Fix crítico detectado y corregido durante el apply: `GlobalExceptionHandler.@RestControllerAdvice(basePackages = ...)` tuvo que actualizarse de `"org.poscompiler.monitor.rest"` a `"org.poscompiler.monitor.query.rest"` tras el move — sin eso, 8 tests de controllers fallaban con 500 en lugar de 400/404 porque el advice ya no matcheaba los controllers movidos.

## Verificación

Pins reales post-apply (incluye el scope ampliado):

| Check                                                                | Esperado  | Resultado |
|----------------------------------------------------------------------|----------:|----------:|
| `mvn -pl pos-entity-monitor -am clean package`                       | BUILD SUCCESS | ✓ BUILD SUCCESS + fat JAR `pos-entity-monitor-0.1.0-SNAPSHOT.jar` generado |
| Conteo total                                                         | 322 tests, 0 fail, 8 skipped | ✓ **322 / 0 / 8** |
| `CoreNoFrameworkImportsTest` (adaptado, escanea 5 roots: `shared/core/` + `ingestion/core/` + `query/core/` + `probing/core/` + `realtime/core/`, floor `≥16`) | 1/1 | ✓ 1/1 |
| `ApplicationFrameworkWhitelistTest` (adaptado, escanea 3 roots: `ingestion/application/` + `query/application/` + `probing/application/`, floor `≥4`) | 1/1 | ✓ 1/1 |
| `IngestionFeatureBoundaryTest` (floor `≥14`, regex limpio sin excepciones) | 1/1 | ✓ 1/1 |
| `QueryFeatureBoundaryTest` (nuevo, deny `ingestion/|probing/|realtime/`, floor `≥14`) | 1/1 | ✓ 1/1 |
| `ProbingFeatureBoundaryTest` (nuevo, deny `ingestion/|query/|realtime/`, floor `≥6`) | 1/1 | ✓ 1/1 |
| `RealtimeFeatureBoundaryTest` (nuevo, deny `ingestion/|query/`, permite `probing/*` por diseño, floor `≥8`) | 1/1 | ✓ 1/1 |
| `MonitorApplicationTests`                                            | 2/2       | ✓ 2/2 |
| `PipelineMongoIntegrationTest` (si Docker, Testcontainers)           | 4/4       | ⏭ 4/4 skipped (no Docker local — comportamiento esperado del `disabledWithoutDocker=true`) |
| Validación de robustez del guard de ingestion (import temporal `rest.PipelineRunsController` en `IngestEventService`) | FALLA con enum | ✓ FALLÓ con `IngestEventService.java:13 -> import ...` (revertido tras validar) |
| `openspec validate refactor-monitor-feature-ingestion --strict`      | valid     | ✓ `Change 'refactor-monitor-feature-ingestion' is valid` |
| Estado final del root `org.poscompiler.monitor` | solo 4 features + shared + MonitorApplication.java | ✓ `ingestion/`, `query/`, `probing/`, `realtime/`, `shared/`, `MonitorApplication.java` — zero legacy residual |

### Hallazgos arquitectónicos emergentes durante el apply

**9.6 — `*ListCriteria` + `PageOf` son contratos shared cross-feature**. Al correr `IngestionFeatureBoundaryTest` por primera vez surgieron 6 violaciones en los Mongo adapters por imports a `core.port.in.{PageOf, RunListCriteria, ItemListCriteria, EventListCriteria}`. Diagnóstico: los `*RepositoryPort` declaran `findX(Criteria): PageOf<X>` — contratos shared, no exclusivos de query. Fix: movidos a `shared/core/port/in/`.

**15.1 — `DomainEventPublisherPort` es co-propiedad de 3 features**. Al correr `ProbingFeatureBoundaryTest` surgió violación en `probing.application.ProbeExternalEndpointService` que importaba `realtime.core.port.out.DomainEventPublisherPort`. Diagnóstico: el port tiene **2 publishers** (ingestion para pipeline events + probing para external-health changes) y **1 consumer** (realtime vía su infra adapter) — es un contrato shared, no exclusivo de realtime. Fix: movido a `shared/core/port/out/`.

**15.2 — `PipelineRunNotFoundException` es excepción de dominio compartida**. Al correr `QueryFeatureBoundaryTest` surgieron 3 violaciones en `query/*` que importaban `ingestion.core.service.PipelineRunNotFoundException`. Diagnóstico: ingestion la lanza desde `PipelineProjection`, query la captura en controllers — es excepción de dominio shared. Fix: movida a `shared/core/service/`.

**15.3 — `PipelineRestProperties` gobierna REST + WS handshake**. Al correr `RealtimeFeatureBoundaryTest` surgieron 2 violaciones en `realtime/ws/` que importaban `query.rest.PipelineRestProperties`. Diagnóstico: la propiedad `monitor.api.cors-origins` gobierna tanto REST (query) como el handshake de WebSocket (realtime) — es config shared. Fix: movida a `shared/` (y su test también).

Cada hallazgo validó el valor de los boundary guards: detectaron acoplamientos cross-feature que habrían pasado desapercibidos en una revisión manual del PR.
