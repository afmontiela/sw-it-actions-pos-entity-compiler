# Design

## Context

Fases 0-8 de la serie `refactor-monitor-hex-*` dejaron `pos-entity-monitor/` con hex-by-layer limpio y verificado:

- **Core puro** (`core/model/*`, `core/port/{in,out}/*`, `core/service/*`): 11 records de modelo, 7 use cases + criteria, 6 outbound ports, 1 proyector + sus auxiliares + 1 excepción.
- **Application** (`application/*`): 5 services + 2 side-effect beans (registry + disabled logger).
- **Infra** segmentada por tecnología: `infra/mongo/*` (adapters + mappers), `infra/http/*` (autoconfig + adapter + properties), `infra/websocket/*` (adapter + session registry).
- **Entry points**: `events/*` (Pub/Sub handlers = thin delegates), `rest/*` (controllers + CORS + global handler + 4 DTOs + 3 mappers), `ws/*` (handler + config + interceptor + wire-format records + 2 disabled logger beans).
- **Infra genérica** no tocada: `pubsub/*` (framework), `persistence/*` (`@Document` legacy + 3 Spring Data repos + `MongoIndexInitializer`), `util/*` (timestamp normalization).

Verificado por 2 guards automáticos (`CoreNoFrameworkImportsTest` + `ApplicationFrameworkWhitelistTest`) y 318 tests passing.

**Problema que esta fase atiende**: entender el pipeline de ingestión end-to-end requiere saltar entre 7 packages horizontales (`events/*`, `pubsub/*`, `core/port/in/`, `core/port/out/`, `core/service/`, `application/`, `infra/mongo/*`) y filtrar visualmente los artefactos de otras capabilities. Package-by-feature con hex interno mueve el eje organizativo de "capa técnica" a "capability vertical" — todos los artefactos de ingestion viven juntos bajo `ingestion/*`, con sus propias capas internas (`core/`, `application/`, `infra/`, `inbound/`).

Esta es la **primera** de una serie incremental `refactor-monitor-feature-*`. Scope **inicial**: `ingestion` + co-prerequisito mínimo (`shared/core/*` para el modelo + repository ports usados también por query). Resto quedaría hex-by-layer temporalmente para fases futuras `-query`, `-probing`, `-realtime`, `-shared-cleanup`.

### Pivote de scope durante el apply

Tras completar la extracción inicial de `ingestion`, el usuario revisó la estructura y detectó que seguía viendo "exactamente lo mismo" — porque los 3 features restantes (query, probing, realtime) seguían bajo hex-by-layer, mezclados en los packages horizontales legacy. El usuario pivotó explícitamente a scope `all_features_now` + `naming: keep_current`: extraer AHORA los 3 features restantes + mover `pubsub/persistence/util` a `shared/`, consolidando en este mismo change las 4 fases que originalmente iban a ser separadas.

Las decisiones adicionales que resultaron de este pivote están documentadas abajo como D11-D15. Las decisiones D1-D10 del scope inicial siguen válidas y se aplicaron tal cual al vertical de ingestion.

## Goals

- Extraer `ingestion` como vertical slice completo con capas internas `core/`, `application/`, `infra/`, `inbound/`.
- Crear `shared/core/model/*` + `shared/core/port/out/*` para el modelo del pipeline + repository ports que son co-propiedad de ingestion ↔ query (hoy query lee lo que ingestion escribe).
- Adaptar los 2 guards arquitectónicos existentes para escanear las nuevas rutas.
- Introducir 1 guard nuevo `IngestionFeatureBoundaryTest` que fuerza que ingestion/* no importe de query/probing/realtime (las features todavía no extraídas).
- Zero cambios de behavior observable: 319 tests passing (318 pre-change + 1 nuevo guard), mismos endpoints, mismos wire-formats, mismas env vars, mismas dependencias.
- Actualizar la sección "Architecture (pos-entity-monitor)" de `AGENTS.md` para reflejar la estructura nueva + marcar explícitamente lo "pendiente de migrar" (query, probing, realtime, pubsub/, persistence/, util/).

## Non-Goals

- Mover `pubsub/*`, `persistence/*`, `util/*` a `shared/*` ahora (D5 — out of scope; se difiere a fase cleanup posterior cuando query/probing/realtime hayan sido extraídos y los imports se puedan actualizar coherentemente).
- Extraer `query` como feature (fase futura `refactor-monitor-feature-query`).
- Extraer `probing` como feature (fase futura `refactor-monitor-feature-probing`).
- Extraer `realtime` como feature (fase futura `refactor-monitor-feature-realtime`).
- Reorganizar `rest/*` o `ws/*` (hoy packages horizontales — se moverán a `query/*` / `realtime/*` en sus fases respectivas).
- Split a múltiples módulos Maven (user confirmó: "solo refactoring en pos-entity-monitor", single module).
- Introducir ArchUnit o similar (guards siguen puro JDK, consistente con el stack actual).
- Cambios en `MonitorApplication.java` (sigue en root; el `@ComponentScan` implícito ya cubre todos los sub-packages).
- Cambios en `application.yml`, `.env.example`, `pom.xml`.

## Decisions

### D1 — Naming "flat" del vertical: `org.poscompiler.monitor.ingestion.*`

**Problema**: ¿Nombro el vertical con prefix (`features.ingestion.*`, `modules.ingestion.*`) o plano (`ingestion.*`)?

**Decisión** (user: `flat` en la pregunta de naming): **plano**. `org.poscompiler.monitor.ingestion.{core,application,infra,inbound}`. Preserva longitud razonable de los FQN, consistente con cómo hoy ya se nombran los sub-packages (`core.service`, `infra.mongo`, `events.filestorage` — sin prefix "layers").

**Trade-offs**:
- (+) Imports más cortos: `import org.poscompiler.monitor.ingestion.application.IngestEventService;` vs. `import org.poscompiler.monitor.features.ingestion.application.IngestEventService;`.
- (+) El nombre del package YA ES la feature — no hay doble marker.
- (−) En un repo con 20+ features podría volverse ambiguo si no se mantiene disciplina en no crear top-level packages que choquen con nombres de features. Para 5 features (ingestion, query, probing, realtime, shared) es tolerable.

### D2 — Sub-package `inbound/` para los Pub/Sub handlers

**Problema**: Los 4 handlers de Pub/Sub son adaptadores de entrada de ingestion. ¿`ingestion/events/*`, `ingestion/inbound/*`, o `ingestion/inbound/pubsub/*`?

**Decisión**: **`ingestion/inbound/*`** (preservando los sub-sub-packages `filestorage/`, `orchestrator/`, `worker/messaging/` por fuente del evento).

- Es el nombre canonical de hex-by-feature para adaptadores de entrada.
- Deja espacio para futuros adaptadores inbound no-Pub/Sub (p.ej. HTTP webhook, archivo CSV, scheduled job) sin cambiar la estructura.
- No necesita `outbound/` separado porque los adaptadores de salida (3 Mongo adapters + mappers) viven bajo `infra/` directamente — el patrón en hex-by-feature suele usar `infra/` como el bucket de los adaptadores outbound + wire-de-datos técnico (DocumentMappers), reservando `inbound/` para el input side de la hexágono.

**Alternativas descartadas**:
- `ingestion/events/*` (alineado con el nombre actual) — pero "events" es ambiguo: ¿eventos de dominio, eventos externos, eventos Pub/Sub? El término `inbound` deja explícito que son adaptadores de entrada.
- `ingestion/adapters/inbound/*` (muy largo) — rechazado por verbosidad.
- `ingestion/pubsub/*` (acoplado a la tecnología) — rechazado por mezclar nivel de abstracción con tecnología.

### D3 — `shared/core/*` co-prerequisito mínimo

**Problema**: Si extraigo `ingestion` como feature, el modelo del pipeline (`PipelineRun`, `PipelineItem`, `PipelineEvent`, `PipelineStage`) es escrito por ingestion pero leído por `query`. Donde vive?

**Decisión**: **`shared/core/model/*`** + **`shared/core/port/out/*`** co-prerequisitos **mínimos** creados en este mismo change.

**Opciones consideradas**:

- **A (purista)**: Duplicar el modelo entre `ingestion/core/model/` y `query/core/model/`, con mappers si se requiere. Rechazado — duplicación sin ganancia (hoy query LEE lo que ingestion escribe, el shape es exactamente el mismo).
- **B (shared-model)**: Modelo compartido vive en `shared/core/model/*`, cada feature lo lee/escribe. **ELEGIDA**.
- **C (ingestion-owns-model)**: Ingestion es dueño del modelo; query importa de `ingestion/core/model/*`. Rechazado — rompe el aislamiento de ingestion (query depende de ingestion ⇒ ingestion no puede evolucionar independiente).

**Mínimo necesario en `shared/` para esta fase**:

- 11 records del modelo bajo `shared/core/model/`.
- 3 `*RepositoryPort` interfaces bajo `shared/core/port/out/` (los 3 son usados por ingestion vía adapters Mongo **Y** por query/realtime vía los services actuales — mover ahora evita re-mover después).

**Lo que NO va a `shared/` en esta fase** (D5 abajo):

- `pubsub/*`, `persistence/*`, `util/*` → se dejan en el root temporalmente (migración en fase cleanup posterior).
- `DomainEventPublisherPort` → se queda en `core/port/out/` legacy temporalmente (es co-propiedad de ingestion ⟷ realtime; se moverá a `shared/core/port/out/` cuando realtime migre).
- `ExternalEndpointProberPort` + `ProbeOutcome` + `ExternalEndpointStatus` → se quedan en `core/*` legacy (son propiedad de probing — migrarán a `probing/core/*` en su fase).
- Query ports: `QueryPipeline*UseCase`, `*Criteria`, `PageOf` → se quedan en `core/port/in/` legacy (son propiedad de query — migrarán a `query/core/port/in/*`).

### D4 — Co-propiedad de `DomainEventPublisherPort`

**Problema**: Ingestion inyecta `DomainEventPublisherPort` como outbound (publica eventos de dominio al broadcaster). Realtime implementa el port (adapter que fan-out a WS). Es co-propiedad ingestion ⟷ realtime. ¿Dónde vive hoy?

**Decisión**: **Se queda en `core/port/out/`** (legacy) en esta fase, y se cita explícitamente en el whitelist del guard `IngestionFeatureBoundaryTest` como import permitido.

**Razonamiento**:

- Realtime todavía no está extraído como feature. Mover `DomainEventPublisherPort` a `shared/core/port/out/` ahora implicaría también actualizar `infra/websocket/PipelineChangeBroadcasterAdapter` (quien lo implementa) y todos los tests que lo usan.
- Scope de ESTA fase es `ingestion` + co-prerequisito mínimo del modelo del pipeline — mover el port de dominio-events requiere también mover el adaptador, que es realtime, out of scope.
- En la fase `refactor-monitor-feature-realtime` el port se moverá a `shared/core/port/out/` junto con el adapter que se moverá a `realtime/infra/`.

**Trade-off**: Durante esta fase, `ingestion/application/IngestEventService` importa `org.poscompiler.monitor.core.port.out.DomainEventPublisherPort` (ubicación legacy) en vez de `org.poscompiler.monitor.shared.core.port.out.DomainEventPublisherPort` (ubicación final). Es temporal y documentado.

### D5 — `pubsub/`, `persistence/`, `util/` se quedan en el root temporalmente

**Problema**: `ingestion/*` consume de `pubsub/*` (framework), `persistence/*` (@Document legacy + Spring Data repos usados por los Mongo adapters) y `util/*` (TimestampNormalizer). ¿Movemos a `shared/*` ahora?

**Decisión**: **NO los movemos en esta fase**. Permanecen en:

- `org.poscompiler.monitor.pubsub.*`
- `org.poscompiler.monitor.persistence.*`
- `org.poscompiler.monitor.util.*`

Documentado en el proposal: "se moverán a `shared/{pubsub,persistence,util}/` en una fase futura de cleanup".

**Razonamiento**:

- Query (los 3 `QueryPipeline*Service` + 3 controllers) consume de `persistence/*` (los @Document legacy via adapters Mongo — indirectamente via los repository ports) y de `util/*` (ninguno, en realidad — query no normaliza timestamps). Probing no consume de ninguno. Realtime consume de `pubsub/*` indirectamente (via el autoconfig).
- Mover ahora `pubsub/*` → `shared/pubsub/*` requiere actualizar imports en query/probing/realtime tests y los auto-configs — fuera de scope.
- Mover ahora `persistence/*` → `shared/persistence/*` requiere actualizar imports en los Mongo adapters (ya se moverán, está bien), pero también en `MongoIndexInitializerTest` y en el `@TestConfiguration` de los REST controller tests — más churn fuera de scope.
- Mover ahora `util/*` → `shared/util/*` requiere actualizar imports en `IngestEventService` (ingestion) y en los tests de timestamps — pero no en query/probing/realtime. En teoría solo requeriría tocar ingestion + los 2-3 tests que `util/*` tiene. Factible pero no incluido en esta fase para mantener scope limpio.

**Scope creep risk**: si en algún momento durante el apply nos vemos moviendo también estos 3 packages, es señal de reabrir el proposal o diferirlo a una fase posterior.

### D6 — Guards: adaptar los 2 existentes + añadir 1 nuevo

**Problema**: El guard de core (hoy `CoreNoFrameworkImportsTest`) escanea solo `core/`. Tras el refactor, "core" vive distribuido en `shared/core/` + `ingestion/core/` + residuos legacy en `core/`. Igual para `ApplicationFrameworkWhitelistTest` → `ingestion/application/` + legacy `application/`.

**Decisión**:

- **Adaptar `CoreNoFrameworkImportsTest`**: escanea `shared/core/` + `ingestion/core/` + `core/` (legacy residual con `ExternalEndpointStatus`, los query ports, `DomainEventPublisherPort`, `ExternalEndpointProberPort`, `ProbeOutcome`). Mismo regex forbidden, mismo mensaje aggregado, misma sanity (ahora ≥16 archivos entre los 3 roots).
- **Adaptar `ApplicationFrameworkWhitelistTest`**: escanea `ingestion/application/` + `application/` (legacy residual con los 3 query services + ProbeExternalEndpointService + ExternalHealthRegistry + ExternalHealthProbingDisabledLogger). Mismo whitelist (Jackson 2.x permitido en `IngestEventService` que ahora vive en `ingestion/application/`).
- **Nuevo guard `IngestionFeatureBoundaryTest`** bajo `test/ingestion/`: enforce que `ingestion/*` NO importe de `rest/*`, `ws/*`, `infra/http/*`, `infra/websocket/*`, `application/*` (legacy), `core/port/in/*Query*|*Criteria|PageOf`, `core/port/out/{ExternalEndpointProberPort, ProbeOutcome}`, `core/model/ExternalEndpointStatus`.
  
  Permitidos de fuera de ingestion (whitelist explícita en javadoc):
  - `org.poscompiler.monitor.shared.core.model.*` — el modelo compartido.
  - `org.poscompiler.monitor.shared.core.port.out.{Pipeline{Run,Item,Event}RepositoryPort}` — los 3 repository ports.
  - `org.poscompiler.monitor.pubsub.*` — framework (temporal).
  - `org.poscompiler.monitor.persistence.*` — @Document legacy + repos (temporal; usado por los Mongo adapters de ingestion).
  - `org.poscompiler.monitor.util.*` — TimestampNormalizer (temporal).
  - `org.poscompiler.monitor.core.port.out.DomainEventPublisherPort` — temporal (co-propiedad ingestion↔realtime; se moverá a `shared/` en la fase realtime).
  
  Validación de robustez: introducir temporalmente `import org.poscompiler.monitor.rest.PipelineRunsController;` en `ingestion/application/IngestEventService.java` y confirmar que el guard falla con mensaje enumerado antes de revertir.

**Alternativas descartadas**:

- **Un solo guard "monolítico"** que combine las 3 responsabilidades — rechazado; cada guard tiene scope diferente (core-noframework, application-whitelist, ingestion-boundary) y mensaje de error distinto. Separados son más legibles.
- **ArchUnit** — rechazado; introduce dependency nueva y los guards actuales (JDK puro + regex) funcionan bien y están probados end-to-end.

### D7 — Package `ingestion.infra` (sin sub-package `mongo/`)

**Problema**: Hoy los 3 adapters viven bajo `infra/mongo/` + 3 mappers bajo `infra/mongo/mapper/`. En el nuevo mundo, ¿`ingestion/infra/mongo/` o `ingestion/infra/` directo?

**Decisión**: **`ingestion/infra/` directo** para los 3 adapters, **`ingestion/infra/mapper/` para los 3 mappers**. Zero sub-package `mongo/`.

**Razonamiento**:

- Ingestion solo tiene UN tipo de outbound hoy: Mongo. No hay HTTP outbound, no hay otro Pub/Sub outbound, no hay cache, nada. Introducir `infra/mongo/` cuando no hay nada que diferenciar es acoplamiento prematuro.
- Si en el futuro ingestion gana otro outbound (p.ej. un Redis cache, un fire-and-forget HTTP call), se introduce `infra/mongo/*` y `infra/redis/*` en ese momento. Hoy no se justifica.
- El nombre `mapper/` para los document mappers se preserva (es un patrón reconocible en Mongo-ville).

**Trade-off**: Si en una fase futura ingestion gana outbound HTTP, hay que renombrar `ingestion/infra/MongoPipeline*RepositoryAdapter.java` → `ingestion/infra/mongo/MongoPipeline*RepositoryAdapter.java`. Movimiento de archivos; manejable.

### D8 — Byte-exact movimiento + import-only updates

**Problema**: ¿Cómo garantizo que mover 32 archivos + actualizar ~60 imports de consumidores no introduce regresión?

**Decisión**:

- **Todos los archivos movidos son byte-exact** salvo:
  - Línea 1 del package statement (updated al nuevo FQN).
  - Imports del propio archivo que apunten a sibling classes del mismo feature o a shared.
  
  Nada más cambia en los archivos movidos: ni field names, ni method signatures, ni JavaDoc content (salvo que se refiera a sibling classes por import — ya cubierto en el bullet anterior).

- **Consumidores externos** (los ~60 archivos que importan de `core/model/*` y `core/port/out/*Pipeline*RepositoryPort`): se tocan **SOLO sus `import` statements**. Zero cambios de signature, zero cambios de behavior.

- **Verificación**: tras CADA grupo (ingestion-core, ingestion-application, ingestion-infra, ingestion-inbound, shared-core, consumidores externos), correr `mvn compile` + `mvn test '-Dtest=<suite>'` para captar errores de import tempranamente.

### D9 — Orden del apply: shared primero, luego ingestion, luego imports de consumidores

**Problema**: Si muevo `ingestion/application/IngestEventService.java` primero, inmediatamente rompe la compilación (import a `core.model.*` que ya no existe allí si yo moví primero shared, o compila OK si no he movido shared pero entonces el consumidor interno de IngestEventService que apunta a `core.service.PipelineProjection` queda roto hasta que termine el grupo). Orden importa.

**Decisión** (orden determinista del apply):

1. **Preparación**: Grep inventory confirma los 32 archivos a mover y los ~60 consumidores. Comparar vs. lo documentado aquí; si hay diferencias, actualizar design antes de proceder.
2. **Grupo 1 — `shared/core/model/*`**: mover los 11 records del modelo. `mvn compile` → **ESPERADO FALLAR** (todos los consumidores de `core.model.*` ya no compilan). Lista de errores debe matchear ~XX archivos a actualizar.
3. **Grupo 2 — actualizar imports de todos los consumidores de `core/model/*`** (controllers REST, mappers REST, services query, service probing, broadcaster adapter, broadcaster tests, PipelineProjection, IngestEventService que todavía está en `application/`, los 4 handlers que todavía están en `events/*`, los 3 adapters Mongo que todavía están en `infra/mongo/*`, los 3 mappers Mongo que todavía están en `infra/mongo/mapper/*`, tests). `mvn compile` → **ESPERADO SUCCESS**. `mvn test` → **ESPERADO SUCCESS** (zero regresión).
4. **Grupo 3 — `shared/core/port/out/Pipeline*RepositoryPort`**: mover los 3 ports. `mvn compile` → esperado fallar en consumidores que importaban `core.port.out.*Pipeline*`. Actualizar: IngestEventService + 3 QueryPipeline*Service + 3 Mongo adapters + sus tests. `mvn compile + test` → verde.
5. **Grupo 4 — `ingestion/core/port/in/IngestEventUseCase` + `ingestion/core/service/*`**: mover 5 archivos. Actualizar consumidores (IngestEventService + los 4 handlers + PipelineProjectionTest). `mvn compile + test` → verde.
6. **Grupo 5 — `ingestion/application/IngestEventService`**: mover 1 archivo + sus 2 tests. Actualizar los 4 handlers (apuntan a `IngestEventUseCase` que ya está movido) + `ApplicationFrameworkWhitelistTest` (adaptar para escanear 2 roots). `mvn compile + test` → verde.
7. **Grupo 6 — `ingestion/infra/*`**: mover 3 adapters + 3 mappers + 6 tests. Actualizar `PipelineProjectionConfig` (si tiene bindings explícitos) + `PipelineMongoIntegrationTest`. `mvn compile + test` → verde.
8. **Grupo 7 — `ingestion/inbound/*`**: mover 4 handlers + 4 tests. `mvn compile + test` → verde.
9. **Grupo 8 — adaptar guards existentes**: `CoreNoFrameworkImportsTest` escanea 3 roots (`shared/core/`, `ingestion/core/`, `core/`); `ApplicationFrameworkWhitelistTest` escanea 2 roots (`ingestion/application/`, `application/`). `mvn test '-Dtest=CoreNoFrameworkImportsTest,ApplicationFrameworkWhitelistTest'` → verde.
10. **Grupo 9 — nuevo guard `IngestionFeatureBoundaryTest`**: crear, correr aislado, validar robustez (introducir temporalmente `import org.poscompiler.monitor.rest.PipelineRunsController;` en `IngestEventService`, correr guard → debe fallar con enum). Revertir el import temporal.
11. **Grupo 10 — AGENTS.md**: actualizar sección "Architecture (pos-entity-monitor)".
12. **Grupo 11 — verificación final**: `mvn clean package` (319 tests / 0 fail / 8 skipped) + `openspec validate --strict`.

### D10 — Eliminar packages legacy que quedan vacíos

**Problema**: Tras el refactor, varios packages quedan vacíos: `core/service/`, `infra/mongo/`, `infra/mongo/mapper/`, `events/`, `events/filestorage/`, `events/orchestrator/`, `events/worker/`, `events/worker/messaging/`. ¿Eliminar o preservar?

**Decisión**: **Eliminar** los packages que queden vacíos post-refactor. Son directorios físicos sin `.java` files, no aportan valor y confunden navegación.

- `core/service/` → eliminar.
- `infra/mongo/mapper/` + `infra/mongo/` → eliminar.
- `events/filestorage/`, `events/orchestrator/`, `events/worker/messaging/`, `events/worker/`, `events/` → eliminar.

Packages que **permanecen** porque todavía tienen contenido (al final del scope inicial — ver D11-D15 que luego los vacían completos):
- `core/model/` (contiene `ExternalEndpointStatus` — probing feature pendiente).
- `core/port/in/` (contiene 7 query ports + criteria + PageOf).
- `core/port/out/` (contiene `DomainEventPublisherPort`, `ExternalEndpointProberPort`, `ProbeOutcome`).
- `application/` (contiene 3 QueryPipeline*Service + 3 probing beans).
- `infra/http/` (probing).
- `infra/websocket/` (realtime).
- `rest/*`, `ws/*`, `pubsub/*`, `persistence/*`, `util/*` (todos sin tocar).

### D11 — Extracción del feature `query` (post-pivote)

**Problema**: Tras el pivote `all_features_now`, hay que extraer query como vertical slice.

**Decisión**: Nuevo package tree `org.poscompiler.monitor.query.{core,application,rest}`:
- 3 `QueryPipeline*UseCase` desde `core/port/in/` → `query/core/port/in/`.
- 3 `QueryPipeline*Service` desde `application/` → `query/application/`.
- 11 archivos desde `rest/*` (3 controllers + `PipelineRestConfig` + `PipelineCorsConfig` + `GlobalExceptionHandler` + `PipelineRestTestSupport` + 4 dto + 3 mapper) → `query/rest/*`.
- `PipelineRestProperties` inicialmente movida a `query/rest/` pero luego ascendida a `shared/` (ver D15.3).

**Sub-package `rest/` (no `inbound/`)**: Aunque la convención hex-by-feature canonical para adaptadores de entrada es `inbound/`, se mantuvo `rest/` por 2 razones: (1) `rest/` ya es un nombre reconocible en Spring + ecosistema REST que el equipo asocia inmediatamente con "controllers HTTP"; (2) a diferencia de `ingestion/inbound/` donde hay 4 fuentes distintas de eventos (filestorage, orchestrator, worker-messaging-request, worker-messaging-response), en query sólo hay UN estilo de entrada (HTTP REST), así que el sub-package más específico es más legible.

**Fix crítico detectado durante el apply**: `GlobalExceptionHandler.@RestControllerAdvice(basePackages = ...)` apuntaba a `"org.poscompiler.monitor.rest"` (ubicación legacy). Tras mover a `query/rest/`, el advice ya no matcheaba y 8 tests de controllers fallaban con 500 en lugar de 400/404 (porque las excepciones ya no se traducían al shape REST esperado). Fix: actualizar a `basePackages = "org.poscompiler.monitor.query.rest"`. Documentado en gotcha de AGENTS.md.

**Fix adicional**: 6 static imports a `PipelineRestTestSupport` en tests no fueron cubiertos por el primer regex de bulk-update (el regex buscaba `import X;` pero los static imports son `import static X.Y;`). Se añadió como pattern separado.

### D12 — Extracción del feature `probing` (post-pivote)

**Problema**: Extraer probing como vertical slice.

**Decisión**: Nuevo package tree `org.poscompiler.monitor.probing.{core,application,infra}`:
- `ExternalEndpointStatus` desde `core/model/` → `probing/core/model/`.
- `ExternalEndpointProberPort` + `ProbeOutcome` desde `core/port/out/` → `probing/core/port/out/`.
- `ProbeExternalEndpointService` + `ExternalHealthRegistry` + `ExternalHealthProbingDisabledLogger` desde `application/` → `probing/application/`.
- `HttpExternalEndpointProberAdapter` + `ExternalHealthProperties` + `ExternalHealthAutoConfiguration` desde `infra/http/` → `probing/infra/`.

**Sub-package `infra/` (no `infra/http/`)**: Aplicando la misma lógica de D7 (ingestion sin `infra/mongo/`): probing hoy sólo tiene UN tipo de outbound (HTTP), no se justifica un sub-package de tecnología. Si en el futuro gana otro outbound (métricas Prometheus, por ejemplo), se introduce `infra/http/` + `infra/metrics/` en ese momento.

### D13 — Extracción del feature `realtime` (post-pivote)

**Problema**: Extraer realtime como vertical slice.

**Decisión**: Nuevo package tree `org.poscompiler.monitor.realtime.{infra,ws}` (sin `core/` ni `application/` propios — el core es compartido vía `shared/core/port/out/DomainEventPublisherPort` que realtime implementa):
- 2 archivos desde `infra/websocket/` (`PipelineChangeBroadcasterAdapter` + `WebSocketSessionRegistry`) → `realtime/infra/`.
- 9 archivos desde `ws/` (handler + config + interceptor + disabled logger + properties + 3 wire-format records + 1 pipeline-change event) → `realtime/ws/`.

**Sub-package `ws/` (no `inbound/`)**: Mismo razonamiento de D11 — `ws/` es nombre reconocible, y realtime tiene UN estilo de entrada (WebSocket raw, sin SockJS/STOMP), así que el sub-package más específico es más legible que un `inbound/` genérico.

**Realtime es consumer, no publisher**: El vertical no publica eventos de dominio — sólo los consume via `PipelineChangeBroadcasterAdapter implements DomainEventPublisherPort` y los fan-out a sesiones WS. Por eso no necesita `core/service/` ni `application/*Service.java` propios. El flujo lógico es `shared.DomainEventPublisherPort → realtime.infra.PipelineChangeBroadcasterAdapter → realtime.ws.sesiones`.

### D14 — Consolidación `shared/` (reemplaza fase `-shared-cleanup`)

**Problema**: Tras extraer los 4 features, `pubsub/*`, `persistence/*`, `util/*` quedan huérfanos en el root — son infra cross-feature usada por ingestion (via sus adapters Mongo + handlers) + query (via los repos legacy) + probing (via timestamp util en algunos escenarios).

**Decisión**: Mover los 3 trees a `shared/` en este mismo change:
- `pubsub/*` (5 archivos: `PubSubMessageHandler`, `PubSubIncomingMessage`, `PubSubListenersProperties`, `PubSubListenerRegistrar`, `PubSubAutoConfiguration`) → `shared/pubsub/`.
- `persistence/*` + `persistence/model/*` (9 archivos: 4 `@Document`, 3 Spring Data repos, `MongoIndexInitializer`, `PipelineProjectionConfig`) → `shared/persistence/` + `shared/persistence/model/`.
- `util/*` (4 archivos: `TimestampNormalizer`, `NormalizedTimestamp`, `TimestampsProperties`, `TimestampsAutoConfiguration`) → `shared/util/`.

**Razonamiento del timing**: El scope inicial (D5) difería este move a una fase futura `-shared-cleanup` porque mover ahora requeriría actualizar imports en query/probing/realtime tests y los auto-configs — fuera del scope `ingestion only`. Pero bajo scope `all_features_now`, esos imports se actualizan de todas formas (porque ya se están tocando esos features), así que mover `pubsub/persistence/util` en el mismo pase elimina churn redundante y deja el root limpio en una sola iteración.

### D15 — Moves cross-feature detectados por los boundary guards

**Problema**: Al correr los 3 nuevos boundary guards por primera vez (query/probing/realtime), surgieron 3 violaciones legítimas. Cada una indica que un artefacto estaba mal ubicado — no es un bug del guard sino un hallazgo de arquitectura.

**Decisión**: Mover los 3 artefactos a `shared/`:

#### 15.1 — `DomainEventPublisherPort`: `realtime/core/port/out/` → `shared/core/port/out/`

**Violación**: `probing.application.ProbeExternalEndpointService:12 -> import realtime.core.port.out.DomainEventPublisherPort`.

**Diagnóstico**: El port tiene **2 publishers** y **1 consumer**:
- Publishers: `ingestion.application.IngestEventService` (emite `run.created`/`run.updated`/`item.updated` cuando Mongo confirma writes); `probing.application.ProbeExternalEndpointService` (emite `external-health.changed` cuando un endpoint externo transita UP↔DOWN).
- Consumer: `realtime.infra.PipelineChangeBroadcasterAdapter implements DomainEventPublisherPort` (fan-out a sesiones WS).

Vivir en `realtime/core/port/out/` violaba la boundary de probing (probing no debe importar de realtime). Vivir en `shared/core/port/out/` refleja la realidad: es un contrato cross-feature que realtime **implementa** pero que no es exclusivo de realtime.

**Trade-off resuelto**: La co-propiedad temporal documentada en D4 (ingestion ↔ realtime) se amplió a tri-ownership (ingestion + probing + realtime) y la ubicación final en `shared/` lo refleja.

#### 15.2 — `PipelineRunNotFoundException`: `ingestion/core/service/` → `shared/core/service/`

**Violación**: 3 archivos en `query/*` importaban `ingestion.core.service.PipelineRunNotFoundException`:
- `query.application.QueryPipelineRunService:13`
- `query.core.port.in.QueryPipelineRunUseCase:10`
- `query.rest.PipelineRunsController:12`

**Diagnóstico**: La excepción se lanza desde `ingestion.core.service.PipelineProjection` cuando una proyección busca un run por `correlationId` y no lo encuentra — pero también la captura `query` cuando el controller `/api/pipeline/runs/{cid}` busca un run inexistente (el controller delega al servicio, el servicio busca via el repository port, no la encuentra, lanza la excepción, y `GlobalExceptionHandler` la traduce a HTTP 404).

Es una **excepción de dominio compartida**, no exclusiva de ingestion. Vivir en `ingestion/core/service/` violaba la boundary de query.

#### 15.3 — `PipelineRestProperties`: `query/rest/` → `shared/`

**Violación**: 2 archivos en `realtime/ws/` importaban `query.rest.PipelineRestProperties`:
- `realtime.ws.PipelineWebSocketConfig:5`
- `realtime.ws.PipelineWebSocketOriginInterceptor:6`

**Diagnóstico**: La propiedad `monitor.api.cors-origins` gobierna 2 cosas simultáneamente:
- CORS allow-list de los endpoints REST (query) para `/api/pipeline/**`.
- Validación de `Origin` del handshake WebSocket (realtime) para `/ws/pipeline`.

Esto se decidió deliberadamente en el change `add-monitor-realtime-websocket` (design D6 de ese change) para que una sola env var `MONITOR_API_CORS_ORIGINS` configure ambos — no tiene sentido forzar al operador a mantener 2 listas sincronizadas. Por lo tanto, las properties son **config shared**, no exclusiva de query. Vivir en `query/rest/` violaba la boundary de realtime.

**Trade-off**: El nombre `PipelineRestProperties` queda ligeramente desalineado (ya no sólo gobierna REST), pero renombrarlo a algo como `MonitorApiProperties` requeriría tocar el `@ConfigurationProperties("monitor.api")` + todos los imports + el `.env.example` + la documentación. Se dejó el nombre por minimizar churn; la mejora cosmética se difiere a un follow-up opcional.

**Patrón común a los 3 hallazgos**: cada violación detectada por un boundary guard reveló un acoplamiento cross-feature que habría pasado desapercibido en una revisión manual. Los 3 moves fueron a `shared/*` (ninguno fue inter-feature), confirmando que `shared/` es el bucket correcto para contratos cross-cutting.

## Risks

### R1 — ~60 imports a actualizar: fácil olvidar uno

**Riesgo**: El refactor toca ~60 archivos solo en sus `import` statements. Olvidar actualizar uno rompe la compilación — detectable, pero molesto si se descubre tarde.

**Mitigación**:
- Después de CADA grupo del apply (`shared/core/model/*`, `shared/core/port/out/*`, `ingestion/*`), ejecutar `mvn compile`. Si falla, enumerar los errores y resolverlos antes del siguiente grupo.
- Grep sanity: tras el apply, `rg "import org\.poscompiler\.monitor\.core\.model\." pos-entity-monitor/src/` debe devolver imports SOLO a `shared.core.model.*` (los records ya movidos) y a `core.model.ExternalEndpointStatus` (único residuo legacy). Cualquier otro match es una regresión.

### R2 — Tests pueden importar via wildcards

**Riesgo**: Algún test puede importar con `import org.poscompiler.monitor.core.model.*;` (wildcard) — difícil de rastrear si se mueve un record y queda el wildcard apuntando al package antiguo (que ahora solo tiene `ExternalEndpointStatus`).

**Mitigación**:
- Grep sanity: `rg "import org\.poscompiler\.monitor\.core\.model\.\*" pos-entity-monitor/src/` → debería devolver 0 matches (hoy el repo ya evita wildcards). Si aparece alguno, convertirlo a imports específicos antes de mover.

### R3 — `MonitorApplicationTests` falla porque `@TestConfiguration` apunta a FQN viejo

**Riesgo**: `MonitorApplicationTests.java` tiene un `@TestConfiguration` con `@Primary @Bean PubSubSubscriberTemplate` + `@Autowired` de los 4 handlers. Si los handlers se mueven a `ingestion.inbound.*` sin actualizar los imports del test, el context falla al arranque con "No qualifying bean of type".

**Mitigación**:
- `MonitorApplicationTests.java` está en el grupo de archivos consumidores que se actualizan en los grupos 2 y 7.
- Después del grupo 7, correr `mvn test '-Dtest=MonitorApplicationTests'` explícitamente antes de proceder.

### R4 — Testcontainers (`PipelineMongoIntegrationTest`) rompe por package rename

**Riesgo**: `PipelineMongoIntegrationTest.java` cablea `MongoTemplate` + consume el flujo end-to-end del pipeline. Si los 3 Mongo adapters se mueven y el test no actualiza sus imports a `ingestion/infra/*`, el test no compila.

**Mitigación**:
- `PipelineMongoIntegrationTest` está en el grupo de tests que se mueven junto con los adapters (grupo 6). Zero riesgo de olvidarlo.
- Si no hay Docker local, el test se saltea (`@Testcontainers(disabledWithoutDocker = true)`) y no cuenta en el pin. Si hay Docker, debe pasar 4/4.

### R5 — `PipelineProjectionConfig` tiene bindings explícitos de los Mongo adapters

**Riesgo**: `persistence/PipelineProjectionConfig.java` puede tener `@Bean` explícitos de los `MongoPipeline*RepositoryAdapter`. Si los adapters se mueven y la config no actualiza sus imports, el context falla.

**Mitigación**:
- Antes del grupo 6, leer `PipelineProjectionConfig.java` y confirmar su contenido. Si tiene imports a los adapters, incluirlos en la lista de "consumidores a actualizar" del grupo 6.
- `MonitorApplicationTests` catches this at compile+boot time; cualquier regresión se detecta inmediato.

### R6 — El guard `IngestionFeatureBoundaryTest` tiene falsos positivos iniciales

**Riesgo**: Al añadir el guard, puede fallar al primer run porque algún archivo recién movido todavía importa de la ubicación legacy (p.ej. `core/model/*` en vez de `shared/core/model/*`), o porque algún import permitido no está en el whitelist.

**Mitigación**:
- El guard se añade en el grupo 9, DESPUÉS de que ingestion esté completamente migrado y todos los imports actualizados.
- La whitelist del guard está explícita en su javadoc + regex (ver D6). Si un import legítimo falla, revisar el whitelist antes de modificar el código.
- Validación de robustez end-to-end (introducir y revertir `import rest.*`) se corre al final del grupo 9.

### R7 — AGENTS.md: scope creep al reescribir la sección Architecture

**Riesgo**: La sección "Architecture (pos-entity-monitor)" fue reescrita en Fase 8 con la estructura hex-by-layer. Reescribirla ahora para hex-by-feature parcial (`ingestion/*` + `shared/core/*` + "resto hex-by-layer temporal") puede confundir si no se mantiene la claridad del "en qué estado estamos vs. hacia dónde vamos".

**Mitigación**:
- El edit explícitamente marca cada bloque como:
  - **Ya migrado a feature-vertical**: `ingestion/*`, `shared/core/*`.
  - **Pendiente de migrar (hex-by-layer legacy)**: `core/model/ExternalEndpointStatus`, los query ports/services, `application/*` (lo que queda), `infra/http/*`, `infra/websocket/*`, `rest/*`, `ws/*`, `pubsub/*`, `persistence/*`, `util/*`.
- Añadir una nota al final: *"Serie `refactor-monitor-feature-*` en progreso. Fases 1/N completadas. Fases pendientes: `-query`, `-probing`, `-realtime`, `-shared-cleanup` (mover pubsub/persistence/util a shared/)."*.
- Zero cambios a las otras 4 secciones de AGENTS.md (Persistencia Mongo, REST API, WebSocket, External health, Frontend UI).

## Follow-ups

Las 4 fases que originalmente iban a ser separadas (`-query`, `-probing`, `-realtime`, `-shared-cleanup`) **fueron absorbidas por este mismo change** tras el pivote de scope documentado arriba. Todas completadas. Follow-ups restantes:

- **Opcional**: renombrar `shared.PipelineRestProperties` → `shared.MonitorApiProperties` (D15.3 — el nombre `*RestProperties` ya no refleja que también gobierna el handshake WS). Requiere actualizar el `@ConfigurationProperties("monitor.api")` + ~5 imports + 1 línea en `.env.example`. Pure cosmético.
- **Opcional**: evaluar introducir `AbstractFeatureBoundaryTest` compartido entre los 4 guards de feature (DRY del regex-walker). Hoy la duplicación es tolerable (4 guards × ~130 LOC); si crece el número de features, consolidar.
- **Opcional**: evaluar split a módulos Maven separados (`ingestion-module`, `query-module`, etc.) si se materializa necesidad de deploy independiente. Hoy single-module es suficiente.
- **Opcional**: validación de robustez para los 3 nuevos boundary guards (query/probing/realtime). Ya está hecho para `IngestionFeatureBoundaryTest` (tasks 9.5); los otros 3 están probados implícitamente porque efectivamente detectaron 3 violaciones legítimas (D15.1-3) y las reportaron con enum, pero sería bueno automatizar o documentar manualmente la validación de robustez de cada uno.
