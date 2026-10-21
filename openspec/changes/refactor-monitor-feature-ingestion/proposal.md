# Proposal

## Why

La serie `refactor-monitor-hex-{00..08}` acaba de aterrizar hex-by-layer en `pos-entity-monitor/`: packages horizontales (`core/`, `application/`, `infra/mongo/`, `infra/http/`, `infra/websocket/`, `events/`, `rest/`, `ws/`) donde cada capa agrupa artefactos de **todas** las capabilities del módulo. El resultado funciona, está verificado por 2 guards automáticos y pasa 318 tests — pero la navegación por feature es incómoda: entender el pipeline de ingestión completo requiere saltar entre 7 packages (`events/`, `pubsub/`, `core/port/in/`, `core/port/out/`, `core/service/`, `application/`, `infra/mongo/`) y filtrar visualmente qué pertenece a ingestion vs. query vs. probing vs. realtime.

Package-by-feature con hex interno resuelve esto moviendo el eje organizativo de "capa técnica" a "capability vertical": todos los artefactos de ingestion viven juntos bajo `ingestion/{core,application,infra,inbound}/`. Un operador que lee `ingestion/*` ve el flujo end-to-end sin saltos. Y los guards cambian de "nada en `application/*` importa `java.net.http.*`" (hex-by-layer) a "nada en `ingestion/*` importa `query/*` ni `probing/*` ni `realtime/*`" (hex-by-feature) — más local, más legible.

Esta es la **primera fase** de una nueva serie `refactor-monitor-feature-*` que convierte el módulo entero a hex-by-feature. Scope de ESTA fase: extraer `ingestion` como vertical slice completo. Las otras 3 capabilities (`query`, `probing`, `realtime`) permanecen bajo la estructura hex-by-layer actual, pendientes de fases futuras.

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

## Capabilities

### New Capabilities

(Ninguna. Esta fase es puramente refactor de packages — zero cambios de behavior observable, zero endpoints nuevos, zero wire-formats nuevos, zero env vars nuevas.)

### Modified Capabilities

(Ninguna.)

El change declara `skip_specs: true` en su `.openspec.yaml`, coherente con los 9 changes anteriores de la serie `refactor-monitor-hex-*` que compartían la misma propiedad (refactor estructural interno).

## Impact

- **Código afectado en `src/main/java/`**:
  - **~18 archivos movidos** a `ingestion/*` (byte-exact salvo package statement + imports).
  - **~14 archivos movidos** a `shared/core/*` (11 model + 3 ports; byte-exact salvo package statement).
  - **~0 archivos nuevos**.
  - **~0 archivos eliminados**.
  - **~60+ archivos modificados** solo en sus `import` statements (todos los consumidores de los records de modelo + ports: controllers REST, mappers REST, services query, service probing, broadcaster adapter, broadcasters tests, etc.).
  - Packages legacy que quedan vacíos post-refactor: `core/service/` (eliminable), `infra/mongo/` + `infra/mongo/mapper/` (eliminable), `events/` + sub-packages (eliminable).

- **Código afectado en `src/test/java/`**:
  - **~10-11 tests movidos** a `test/ingestion/*` (byte-exact salvo package + imports).
  - **~0 tests nuevos**… excepto **`IngestionFeatureBoundaryTest.java`** (nuevo guard; ~130 LOC con javadoc extenso).
  - **2 tests existentes modificados** solo en estructura (adaptación de root para que escanee 2-3 directorios en vez de 1): `CoreNoFrameworkImportsTest`, `ApplicationFrameworkWhitelistTest`.
  - **Total post-refactor**: 318 tests pre-change → **319 tests** post-change (+1 nuevo guard).
  - **Tests restantes que necesitan actualización de imports** (los que leen records del modelo o invocan ports de repo): `QueryPipelineRunServiceTest`, `PipelineRestTestSupport`, 3 `*ControllerTest`, `PipelineMappersTest`, `PipelineChangeBroadcasterAdapterTest`, varios WS tests.

- **AGENTS.md**:
  - Sección "Architecture (pos-entity-monitor)" actualizada para reflejar la nueva estructura: lista los packages `ingestion/*` + `shared/*` como verticales + el bloque legacy hex-by-layer "pendiente de migrar" (query + probing + realtime + infra temporal: `pubsub/`, `persistence/`, `util/`).
  - Las otras secciones ("Persistencia Mongo", "REST API del monitor", "WebSocket / tiempo real", "External health probing", "Frontend UI") preservadas intactas — describen behavior observable que no cambia.
  - Nota explícita en Gotchas: "El refactor hex-by-feature es incremental; mientras no se complete, ingestion/* convive con el bloque legacy. Para añadir un listener de Pub/Sub de ingestion: nueva clase bajo `ingestion/inbound/<fuente>/*`. Para una nueva feature todavía-no-extraída: usar el patrón hex-by-layer actual bajo `application/`, `infra/<tech>/`, etc."

- **APIs externas**: cero cambios.

- **Dependencias Maven**: cero bumps.

- **Build**: `mvn -pl pos-entity-monitor -am clean package` sigue en verde. Conteo esperado: **319 tests + 8 Testcontainers skipped sin Docker**.

- **Env vars**: cero cambios.

- **Riesgos mitigados** (ver `design.md`):
  - Mover 32 archivos + actualizar ~60 imports es cambio grande; se mitiga con un orden determinista (shared primero, luego ingestion, luego imports de consumidores) + `mvn compile` entre pasos.
  - El guard `IngestionFeatureBoundaryTest` tiene validación de robustez end-to-end (introducir temporalmente `import org.poscompiler.monitor.rest.PipelineRunsController` en `IngestEventService` y confirmar que falla con mensaje enumerado antes de revertir).
  - Testcontainers (`PipelineMongoIntegrationTest`) sigue funcionando con el nuevo package; validado via `mvn test` end-to-end.
  - `MonitorApplicationTests` sigue arrancando con los mismos `properties` + exclusiones + `@TestConfiguration` — zero cambios al test de contexto.

## Verificación

Pins reales post-apply:

| Check                                                                | Esperado  | Resultado |
|----------------------------------------------------------------------|----------:|----------:|
| `mvn -pl pos-entity-monitor -am clean package`                       | BUILD SUCCESS | ✓ BUILD SUCCESS + fat JAR `pos-entity-monitor-0.1.0-SNAPSHOT.jar` generado |
| Conteo total                                                         | 319 tests, 0 fail, 8 skipped | ✓ **319 / 0 / 8** |
| `CoreNoFrameworkImportsTest` (adaptado, escanea 3 roots: `shared/core/` + `ingestion/core/` + `core/` legacy, floor `≥16`) | 1/1 | ✓ 1/1 |
| `ApplicationFrameworkWhitelistTest` (adaptado, escanea 2 roots: `ingestion/application/` + `application/` legacy, floor `≥4`) | 1/1 | ✓ 1/1 |
| `IngestionFeatureBoundaryTest` (nuevo, floor `≥14`) | 1/1 | ✓ 1/1 |
| `MonitorApplicationTests`                                            | 2/2       | ✓ 2/2 |
| `PipelineMongoIntegrationTest` (si Docker, Testcontainers)           | 4/4       | ⏭ 4/4 skipped (no Docker local — comportamiento esperado del `disabledWithoutDocker=true`) |
| Validación de robustez del guard (import temporal `rest.PipelineRunsController` en `IngestEventService`) | FALLA con enum | ✓ FALLÓ con `IngestEventService.java:13 -> import org.poscompiler.monitor.rest.PipelineRunsController;` (import revertido tras validar) |
| `openspec validate refactor-monitor-feature-ingestion --strict`      | valid     | ✓ `Change 'refactor-monitor-feature-ingestion' is valid` |
| Greps sanity (0 imports residuales a paths legacy ya migrados: `core.model.*` ingestion types, `core.port.out.Pipeline*`, `core.port.in.IngestEventUseCase`, `core.service.*`, `application.IngestEventService`, `infra.mongo`, `events.*`) | 0 matches cada uno | ✓ 0/0/0/0/0/0/0 |
| Legacy dirs eliminados: `core/service/`, `infra/mongo/`, `events/` | removidos | ✓ los 3 eliminados |

### Hallazgo arquitectónico adicional (sub-fase 9.6)

Al correr `IngestionFeatureBoundaryTest` por primera vez surgieron 6 violaciones legítimas en los 3 Mongo adapters por imports a `core.port.in.{PageOf, RunListCriteria, ItemListCriteria, EventListCriteria}`. **Diagnóstico**: los `*RepositoryPort` del `shared/core/port/out/` declaran `findX(Criteria): PageOf<X>` para la lectura paginada que el feature query consume — es decir, estos 4 tipos son contratos **shared cross-feature**, no exclusivos de query. **Fix**: movidos a `shared/core/port/in/` (ver tasks 9.6.1-9.6.5). Resultado colateral: los 3 `QueryPipelineXUseCase` legacy ahora requieren imports explícitos a estos 4 tipos (antes eran "sin FQN" por vivir en el mismo package). Verificado: 319 tests siguen verdes post-ajuste.
