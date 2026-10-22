# Proposal

## Why

Las Fases 1-5 extrajeron la escritura del pipeline (`application.IngestEventService` consumiendo puertos del core); la Fase 6 cierra la lectura. Hoy los 3 controllers REST (`PipelineRunsController`, `PipelineItemsController`, `PipelineEventsController`) todavía:

- **Inyectan directamente `MongoTemplate`** (`import org.springframework.data.mongodb.core.MongoTemplate`) y construyen la query dinámica con `Criteria.where(...)` en línea (16+ cláusulas distribuidas entre 2 endpoints).
- **Inyectan los repositorios legacy** `persistence.PipelineRunRepository` / `.PipelineItemRepository` / `.PipelineEventRepository` para los `findById`.
- **Usan los mappers REST que mapean desde `persistence.model.PipelineRun/Item/Event`** (los `@Document` legacy mutables), no desde los records `core.model.*` que Fase 3-4 ya producen.
- **Parsean y validan los filtros HTTP → enums de domain** inline en el controller (p.ej. `PipelineRun.Status.valueOf(raw.toUpperCase())`).
- **Validan la invariante "al menos un filtro"** del endpoint `/events` inline, mezclando lógica HTTP (traducir `400`) con lógica de dominio (el core también debería rechazar ese caso).

Esto deja al REST acoplado a infra Mongo + al `@Document` legacy, violando el principio hexagonal "application + REST adapters dependen solo de puertos del core". Y bloquea Fase 8, que quiere ampliar `CoreNoFrameworkImportsTest` para cubrir `application/*` y eventualmente `rest/*`.

El plan maestro §7 Fase 6 ("Queries REST tipadas") pide exactamente este reruteo:

- Introducir `QueryPipelineRunUseCase`, `QueryPipelineItemUseCase`, `QueryPipelineEventUseCase` con parámetros tipados.
- Mover la construcción de `Criteria`/`Query` dinámica de los controllers a los adapters Mongo correspondientes (reusando los `MongoPipelineXxxRepositoryAdapter` de Fase 3, o un query adapter específico).
- Controllers quedan como traductores HTTP → caso de uso → DTO.

Los 3 use case ports ya existen declarados en Fase 1 (`core/port/in/QueryPipelineRunUseCase.java` + sus hermanos) con **firmas mínimas** (solo `findById`). Fase 6 los extiende con la API de listado paginado y crea los services que los implementan en `application/`.

Criterio de aceptación del plan maestro (verbatim): *"`PipelineRunsControllerTest`, `PipelineEventsControllerTest`, `PipelineItemsControllerTest`, `PipelineMappersTest` pasan sin cambiar el shape de ninguna respuesta HTTP (incluyendo `PageResponse` y `ErrorResponse`)."*

## What Changes

**Extensión de los 3 use case ports inbound** (ya existentes en `core/port/in/`):

- `QueryPipelineRunUseCase` — añade:
  ```
  Optional<PipelineRun> findById(String correlationId);  // ya existe
  PageOf<PipelineRun> list(RunListCriteria criteria);
  PageOf<PipelineItem> listItemsOfRun(String correlationId, ItemListCriteria criteria);
  ```

  (El `listItemsOfRun` vive en el `RunUseCase` y no en `ItemUseCase` porque es un "endpoint de items **de este run**" — la validación "existe el run" es parte de la invariante del endpoint `/runs/{cid}/items`.)

- `QueryPipelineItemUseCase` — se queda con `Optional<PipelineItem> findById(String fileName)` únicamente (el listado por fileName es responsabilidad del endpoint anidado del run).

- `QueryPipelineEventUseCase` — añade:
  ```
  Optional<PipelineEvent> findById(String id);  // ya existe
  PageOf<PipelineEvent> list(EventListCriteria criteria);
  ```

**3 criteria records nuevos en `core/port/in/`** (campos nullable, enums tipados del core, decisiones D1+D2 del user):

- `RunListCriteria(PipelineRunStatus status, String entity, Instant from, Instant to, int page, int pageSize)`.
- `ItemListCriteria(PipelineItemStatus status, int page, int pageSize)` — el `correlationId` NO vive aquí (es argumento separado del método, es la identidad del run padre).
- `EventListCriteria(String correlationId, String listener, PipelineStage stage, Instant from, Instant to, int page, int pageSize)` — con **invariante** validada en el compact constructor: al menos uno de `correlationId`, `listener`, `stage` debe ser no-null/no-blank, si no lanza `IllegalArgumentException`. Esto duplica la validación del controller (defensa en profundidad: el controller devuelve 400 antes de llegar al port, el port también la rechaza como invariante del contrato).

**1 record nuevo en `core/port/in/`** (decisión D3 del user — core puro, zero anotaciones de framework):

- `PageOf<T>(List<T> items, long totalCount, int page, int pageSize)` — tipo paginado puro core, análogo a `rest.dto.PageResponse` pero sin ninguna dependencia de REST ni de Jackson. El REST layer lo traduce 1:1 a `PageResponse<DTO>` vía el mapper.

**Extensión de los 3 outbound ports** en `core/port/out/` (ya existentes de Fase 3):

- `PipelineRunRepositoryPort` — añade:
  ```
  Optional<PipelineRun> findById(String correlationId);  // ya existe
  PageOf<PipelineRun> findRuns(RunListCriteria criteria);
  ```

- `PipelineItemRepositoryPort` — añade:
  ```
  Optional<PipelineItem> findById(String fileName);  // ya existe
  PageOf<PipelineItem> findItemsByRun(String correlationId, ItemListCriteria criteria);
  ```

- `PipelineEventRepositoryPort` — añade:
  ```
  Optional<PipelineEvent> findById(String id);  // ya existe
  PageOf<PipelineEvent> findEvents(EventListCriteria criteria);
  ```

Los puertos out reciben los criteria **del core** (no DTOs del REST), devuelven el core model (no `@Document`). Esta es la frontera correcta.

**3 services nuevos en `application/`** que implementan los use cases:

- `application/QueryPipelineRunService` — `@Service implements QueryPipelineRunUseCase`. Delega `findById` + `list` + `listItemsOfRun` al puerto out correspondiente. Para `listItemsOfRun`, hace **primero** `runPort.findById(cid)` y lanza una excepción tipada del core `PipelineRunNotFoundException` si está vacío (es una invariante del dominio: no se piden items de un run inexistente).
- `application/QueryPipelineItemService` — `@Service implements QueryPipelineItemUseCase`. Delega `findById` al port.
- `application/QueryPipelineEventService` — `@Service implements QueryPipelineEventUseCase`. Delega `findById` + `list`. Zero validación propia (el `EventListCriteria` ya se auto-valida en su compact constructor).

**2 excepciones de dominio nuevas en `core/`** (puras, sin framework):

- `core/service/PipelineRunNotFoundException(String correlationId) extends RuntimeException` — lanza el service cuando el run padre no existe en `listItemsOfRun`. El REST la traduce a `PipelineNotFoundException.forRun(cid)` → `404`.

  (No se necesitan excepciones nuevas para "run/item/event no encontrado" en `findById`: el use case devuelve `Optional.empty()` y el controller sigue traduciendo a `404` con `PipelineNotFoundException`.)

**Nuevas firmas en los 3 adapters Mongo** (`infra/mongo/MongoPipelineXxxRepositoryAdapter`) que implementan los métodos de query extendidos — mueven **byte-exact** la construcción de `Criteria`/`Query` desde los controllers:

- `MongoPipelineRunRepositoryAdapter.findRuns(criteria)` — construye el `Query` con los 4 filtros opcionales (`status`, `entity`, `from`/`to` sobre `lastEventAt`), aplica paginación + sort `lastEventAt DESC`, devuelve `PageOf<PipelineRun>` (traduciendo `List<PipelineRun @Document>` → `List<PipelineRun core>` vía el mapper existente).
- `MongoPipelineItemRepositoryAdapter.findItemsByRun(correlationId, criteria)` — construye el `Query` con `correlationId.is(X)` + filtro opcional `status`, sort `fileName ASC`.
- `MongoPipelineEventRepositoryAdapter.findEvents(criteria)` — construye el `Query` con los 5 filtros opcionales (`correlationId`, `listener`, `stage`, `from`/`to` sobre `publishTime`), sort `publishTime ASC`.

**3 mappers REST reescritos** en `rest/mapper/`:

- `PipelineRunMapper` — ahora mapea desde `core.model.PipelineRun` (record inmutable) a `PipelineRunResponse` (byte-exact el DTO actual). Elimina el import de `persistence.model.*`.
- `PipelineItemMapper` — ídem.
- `PipelineEventMapper` — ídem.

El shape de los 3 DTOs (`PipelineRunResponse`, `PipelineItemResponse`, `PipelineEventResponse`) **no cambia** — son records con fields fijos y los mappers rellenan desde la fuente que corresponda. Las conversiones hex ↔ `ObjectId` ya están resueltas en los adapters (el core trabaja con `String` 24-char hex).

**3 controllers reescritos** en `rest/`:

- `PipelineRunsController` — inyecta `QueryPipelineRunUseCase` + `PipelineRestProperties`. Zero `MongoTemplate`, zero `Criteria`, zero import de `persistence.*`. Los 3 endpoints (`GET /runs`, `GET /runs/{cid}`, `GET /runs/{cid}/items`) traducen HTTP → criteria tipado → use case → DTO.

  Parseo de los enums de String → `PipelineRunStatus` / `PipelineItemStatus` se queda **en el controller** (donde falla fast con 400 vía `IllegalArgumentException`), para preservar byte-exact los mensajes de error actuales ("Invalid run status: '...'. Expected one of: ...").

- `PipelineItemsController` — inyecta `QueryPipelineItemUseCase`. Un solo endpoint `GET /items/{fileName:.+}` que traduce a `useCase.findById(fileName)`.

- `PipelineEventsController` — inyecta `QueryPipelineEventUseCase`. Dos endpoints:
  - `GET /events/{eventId}` — valida hex con `ObjectId.isValid(...)` (controller preserva byte-exact el mensaje de error "Invalid eventId: ..."), llama `useCase.findById(hex)`, traduce `Optional.empty()` → `404`.
  - `GET /events` — valida "al menos un filtro" (controller preserva byte-exact el mensaje "At least one filter is required: correlationId, listener, or stage"), construye el `EventListCriteria`, llama `useCase.list(criteria)`.

**`PageOf<T>` → `PageResponse<T>` en el REST** (mapper inline o helper estático):

- `PageResponse.of(pageOf.items().stream().map(mapper).toList(), pageOf.totalCount(), pageOf.page(), pageOf.pageSize())` — una línea por endpoint listado. Como `PageOf` y `PageResponse` tienen shapes paralelos (ambos tienen `items`, `totalCount`, `page`, `pageSize`), la conversión es trivial.

**Tests reescritos**:

- `PipelineRunsControllerTest` — ya no stubea `MongoTemplate` + `PipelineRunRepository` + `PipelineItemRepository`. Stubea `QueryPipelineRunUseCase` (vía `@Autowired` + `@Primary` bean mock en el `StubbedCollaboratorsConfig`). Los 9 tests actuales se preservan byte-exact en los asserts (shape del JSON de respuesta), solo cambia el `when(...)...thenReturn(...)` del setup (ahora stubea `useCase.list(any())` + `.findById(cid)` + `.listItemsOfRun(cid, any())` en vez de `mongoTemplate.find(...)` + `repository.findById(...)`).
- `PipelineEventsControllerTest` (6 tests) — ídem con `QueryPipelineEventUseCase`.
- `PipelineItemsControllerTest` (4 tests) — ídem con `QueryPipelineItemUseCase`.
- `PipelineMappersTest` — reescrito para que use los mappers nuevos (`core.model → DTO`). Los 5 tests preservan el shape del DTO byte-exact; solo cambian los objects de entrada de `persistence.model.PipelineRun` → `core.model.PipelineRun` (record constructor).
- `PipelineRestTestSupport.StubbedCollaboratorsConfig` — se simplifica: en lugar de stubear 3 repos + `MongoTemplate` + `MongoConverter`, stubea los 3 use case ports (3 mocks, zero cableado adicional porque los services ya no necesitan Mongo directo en el REST). Los tests siguen excluyendo las 3 autoconfigs de Mongo (`MongoAutoConfiguration` + `DataMongoAutoConfiguration` + `DataMongoRepositoriesAutoConfiguration`).

**Lo que NO cambia**:

- Shape de los 3 DTOs REST (`PipelineRunResponse`, `PipelineItemResponse`, `PipelineEventResponse`) y de `PageResponse<T>` + `ErrorResponse` — pin de los invariantes 5.
- Rutas HTTP (`/api/pipeline/runs`, `/api/pipeline/runs/{cid}`, `/api/pipeline/runs/{cid}/items`, `/api/pipeline/items/{fileName}`, `/api/pipeline/events`, `/api/pipeline/events/{id}`).
- Mensajes de error HTTP (`"Invalid run status: ..."`, `"Invalid stage: ..."`, `"Invalid eventId: ..."`, `"At least one filter is required: ..."`) — byte-exact.
- CORS (`PipelineCorsConfig`) + `GlobalExceptionHandler` (scoped a `rest.*`).
- Los `@Document` legacy `persistence.model.PipelineRun/Item/Event` **siguen existiendo** — los adapters de Fase 3 los usan como representación wire-de-Mongo. Fase 8 decide si eliminarlos (y hacer que el adapter mapee directo contra el driver nativo) o mantenerlos.
- Los 3 repositorios legacy `persistence.PipelineRunRepository` / `.PipelineItemRepository` / `.PipelineEventRepository` **siguen existiendo** — los adapters los usan para `findById`. Fase 8 decide si eliminarlos.
- `MongoIndexInitializer` — no se toca.
- Framework Pub/Sub, los 4 handlers, `IngestEventService`, los 3 ports out de escritura — zero cambios.
- Tests que no son REST (handlers, service de ingest, projection, broadcaster, prober, registry, wire-format WS) — zero toque.

## Capabilities

### New Capabilities

(Ninguna. Esta fase es refactor estructural: extiende 3 puertos ya existentes del core, crea 3 services que delegan al port out, y re-cablea 3 controllers para que consuman el port in en vez de MongoTemplate directo. Zero cambios observables: mismos URIs, mismos filtros, mismos shapes de respuesta, mismos mensajes de error, mismos códigos HTTP, misma paginación, mismo sort, mismo clamp de pageSize.)

### Modified Capabilities

(Ninguna.)

El change declara `skip_specs: true` en su `.openspec.yaml`, coherente con los 5 changes anteriores de la serie `refactor-monitor-hex-*`. El guard arquitectónico `CoreNoFrameworkImportsTest` sigue verde: los 3 nuevos criteria + `PageOf<T>` + los 3 services nuevos usan solo JDK + core; los services usan `@Service` de Spring (vive en `application/`, no en `core/`, así que no cuenta — Fase 8 extiende el guard a `application/*` como follow-up).

## Impact

- **Código afectado en `src/main/java/`**:
  - **9 archivos nuevos**:
    - `core/port/in/PageOf.java` (~45 LOC) — record paginado puro core.
    - `core/port/in/RunListCriteria.java` (~45 LOC) — record con 6 campos nullable + 2 int (page, pageSize).
    - `core/port/in/ItemListCriteria.java` (~35 LOC) — record con 3 campos.
    - `core/port/in/EventListCriteria.java` (~65 LOC) — record con 7 campos + compact constructor que valida la invariante "al menos uno".
    - `core/service/PipelineRunNotFoundException.java` (~25 LOC) — excepción tipada.
    - `application/QueryPipelineRunService.java` (~85 LOC).
    - `application/QueryPipelineItemService.java` (~40 LOC).
    - `application/QueryPipelineEventService.java` (~45 LOC).
    - `rest/mapper/PipelineRunCoreMapper.java` + `PipelineItemCoreMapper.java` + `PipelineEventCoreMapper.java` — en realidad **los 3 mappers existentes se reescriben** (ver abajo), no se crean 3 nuevos.
  - **6 archivos modificados**:
    - `core/port/in/QueryPipelineRunUseCase.java` — extendido con `list(...)` + `listItemsOfRun(...)` (3 métodos).
    - `core/port/in/QueryPipelineItemUseCase.java` — zero cambios (solo `findById`).
    - `core/port/in/QueryPipelineEventUseCase.java` — extendido con `list(...)` (2 métodos).
    - `core/port/out/PipelineRunRepositoryPort.java` — extendido con `findRuns(criteria)`.
    - `core/port/out/PipelineItemRepositoryPort.java` — extendido con `findItemsByRun(cid, criteria)`.
    - `core/port/out/PipelineEventRepositoryPort.java` — extendido con `findEvents(criteria)`.
    - `infra/mongo/MongoPipelineRunRepositoryAdapter.java` — implementa `findRuns`.
    - `infra/mongo/MongoPipelineItemRepositoryAdapter.java` — implementa `findItemsByRun`.
    - `infra/mongo/MongoPipelineEventRepositoryAdapter.java` — implementa `findEvents`.
    - `rest/mapper/PipelineRunMapper.java` — fuente cambia de `persistence.model.PipelineRun` a `core.model.PipelineRun` (record). Shape del DTO devuelto zero cambio.
    - `rest/mapper/PipelineItemMapper.java` — ídem.
    - `rest/mapper/PipelineEventMapper.java` — ídem.
    - `rest/PipelineRunsController.java` — reescrito, ~60% del contenido.
    - `rest/PipelineItemsController.java` — reescrito, ~20 LOC.
    - `rest/PipelineEventsController.java` — reescrito, ~55 LOC.
  - **LOC neto estimado**: ~+350 nuevo (criteria + PageOf + services + excepción) − ~70 eliminado (query building en controllers) = **+280 LOC**. El incremento refleja mayor granularidad + javadoc denso en los nuevos records, no complejidad adicional.

- **Código afectado en `src/test/java/`**:
  - **3 archivos de test nuevos opcionales** (criterios de aceptación):
    - `test/core/port/in/EventListCriteriaTest.java` (~8 tests, invariante "al menos uno" + validación de pageSize mínimo).
    - `test/core/port/in/PageOfTest.java` (~5 tests, record contract).
    - `test/application/QueryPipelineRunServiceTest.java` (~10 tests, delegación al port + lanza `PipelineRunNotFoundException`).
  - **4 archivos modificados**:
    - `test/rest/PipelineRunsControllerTest.java` (9 tests) — reescritura del setup (mocks ahora de `QueryPipelineRunUseCase`), asserts byte-exact.
    - `test/rest/PipelineItemsControllerTest.java` (4 tests).
    - `test/rest/PipelineEventsControllerTest.java` (6 tests).
    - `test/rest/PipelineMappersTest.java` (5 tests) — fuente ahora `core.model.*` records.
    - `test/rest/PipelineRestTestSupport.java` — `StubbedCollaboratorsConfig` simplificado (mockea los 3 use case ports en vez de los repos + MongoTemplate; se mantiene el `MongoTemplate @Primary` mock como fallback para evitar que el autoconfig de GridFS falle, aunque la mayoría de tests ya no lo invoquen).
  - **Total**: 294 tests pre-Fase-6 → **~297-305 post-Fase-6** (los 24 del REST se preservan + 3 nuevas suites opcionales suman ~23 escenarios).

- **APIs externas**: cero cambios. URIs, filtros, respuestas JSON, mensajes de error, códigos HTTP, paginación, clamp — todo preservado byte-exact.

- **Dependencias**: cero bumps. Ningún nuevo jar.

- **Build**: `mvn -pl pos-entity-monitor -am clean package` sigue en verde. Conteo esperado: **~297-305 tests + 8 Testcontainers skipped sin Docker**.

- **Env vars**: cero cambios. `monitor.api.default-page-size` + `.max-page-size` siguen gobernando igual (los consume `PipelineRestProperties`, que ahora se inyecta en los controllers Y potencialmente en los services — queda por decidir en el design D4).

- **AGENTS.md**: cero cambios en esta fase. Se actualizará en Fase 8 con la nueva estructura.

- **Riesgos mitigados** (ver `design.md`):
  - Pin de todos los mensajes de error HTTP + shape de respuestas en los 24 tests del REST.
  - La invariante "al menos un filtro" se duplica (controller + compact constructor del `EventListCriteria`), así que un bug en una capa no se traga la otra.
  - La promoción conditional `DISPATCHED → IN_PROGRESS` del adapter de escritura NO se toca (es ruta de ingest, no de query).

## Verificación

Resultados concretos tras aplicar los 50 tasks:

### Build

```
mvn -pl pos-entity-monitor -am clean package
→ BUILD SUCCESS
→ Tests run: 315, Failures: 0, Errors: 0, Skipped: 8
```

Delta: pre-Fase-6 el módulo tenía **294 tests**; post-Fase-6 son **315 tests** (+21 nuevos — los 3 suites opcionales del core: `PageOfTest` 6, `EventListCriteriaTest` 8, `QueryPipelineRunServiceTest` 7). Los 8 skipped son los Testcontainers (`PipelineMongoIntegrationTest`) que se saltean limpiamente sin Docker local.

### Pins byte-exact

| Suite                                   | Esperado | Resultado  |
|-----------------------------------------|---------:|-----------:|
| `CoreNoFrameworkImportsTest`            |      1/1 |   ✓ 1/1    |
| `PipelineRunsControllerTest`            |      9/9 |   ✓ 9/9    |
| `PipelineItemsControllerTest`           |      4/4 |   ✓ 4/4    |
| `PipelineEventsControllerTest`          |      6/6 |   ✓ 6/6    |
| `PipelineMappersTest`                   |      5/5 |   ✓ 5/5    |
| `PipelineChangeEventTest`               |      7/7 |   ✓ 7/7    |
| `ExternalHealthEventTest`               |      6/6 |   ✓ 6/6    |
| `PipelineWebSocketIntegrationTest`      |      6/6 |   ✓ 6/6    |
| `IngestEventServiceBroadcastTest`       |    10/10 | ✓ 10/10    |
| `IngestEventServiceLogTest`             |      5/5 |   ✓ 5/5    |
| `QueryPipelineRunServiceTest` (nuevo)   |      7/7 |   ✓ 7/7    |
| `EventListCriteriaTest` (nuevo)         |      8/8 |   ✓ 8/8    |
| `PageOfTest` (nuevo)                    |      6/6 |   ✓ 6/6    |

Todos los asserts de JSON (shape de `PipelineRunResponse`, `PipelineItemResponse`, `PipelineEventResponse`, `PageResponse<T>`, `ErrorResponse`) + mensajes de error 400/404 preservados **byte-exact**.

### Greps de limpieza

```
rg "import.*MongoTemplate"     pos-entity-monitor/src/main/java/org/poscompiler/monitor/rest/  → 0 matches
rg "import.*persistence\."     pos-entity-monitor/src/main/java/org/poscompiler/monitor/rest/  → 0 matches
rg "Criteria\.where"           pos-entity-monitor/src/main/java/org/poscompiler/monitor/rest/  → 0 matches
rg "import.*mongodb.*Criteria" pos-entity-monitor/src/main/java/org/poscompiler/monitor/rest/  → 0 matches
```

El único match residual de `MongoTemplate` en `rest/` es un comentario de javadoc en `PipelineRunsController` que dice literalmente "zero MongoTemplate" — intencional, documenta la propia refactor.

### Distribución correcta de criteria

```
rg "import.*RunListCriteria" pos-entity-monitor/src/main/java/
→ 4 archivos (adapter + controller + service + port out)
+ 1 archivo same-package (QueryPipelineRunUseCase)
= 5 consumidores + 1 definición
```

Las responsabilidades hex quedan limpias:
- **Core** (`core/port/in/`): definición de criteria + `PageOf<T>`, use case interface.
- **Core** (`core/port/out/`): declaración `findRuns/findItemsByRun/findEvents`.
- **Application** (`application/`): service que implementa use case + delega al port out.
- **Infra** (`infra/mongo/`): construcción de `Criteria`/`Query` dinámico.
- **REST** (`rest/`): HTTP → criteria → use case → DTO (zero Mongo, zero `persistence.*`).

### OpenSpec

```
npx openspec validate refactor-monitor-hex-06-rest-queries --strict
→ Change 'refactor-monitor-hex-06-rest-queries' is valid
→ skip_specs: zero deltas accepted (correcto para refactor estructural)
```

### LOC netos

| Categoría                       | Cambio    | Detalle                                                                                             |
|---------------------------------|----------:|-----------------------------------------------------------------------------------------------------|
| Archivos nuevos (core + app)    |     +~340 | 5 archivos core (`PageOf`, 3 criteria, 1 excepción) + 3 services application                        |
| Puertos extendidos              |      +~70 | 2 use cases + 3 ports out con nuevos métodos + javadoc denso                                        |
| Adapters Mongo extendidos       |     +~110 | 3 `findRuns/findItemsByRun/findEvents` con query building                                           |
| Controllers reescritos          |     -~15  | Query building eliminado; wiring reducido; parseo movido a helpers del controller                   |
| Mappers REST reescritos         |       ±0  | Mismo tamaño; cambia el tipo de entrada                                                             |
| Tests nuevos (opcional)         |     +~360 | 3 suites (PageOfTest, EventListCriteriaTest, QueryPipelineRunServiceTest)                           |
| Tests REST reescritos           |      +~70 | Stubs de `useCase` reemplazan los de `MongoTemplate` + repos; sample constructors cambian a records |

**LOC neto estimado: ~+935**. El incremento refleja mayor granularidad hex + javadoc exhaustivo + nuevas suites de cobertura, no complejidad adicional de runtime.

### Qué NO se tocó (confirmación)

- Shape de `PipelineRunResponse` / `PipelineItemResponse` / `PipelineEventResponse` / `PageResponse<T>` / `ErrorResponse` — pin de los 24 asserts del REST.
- Rutas HTTP (`/api/pipeline/runs`, `/api/pipeline/runs/{cid}`, `/api/pipeline/runs/{cid}/items`, `/api/pipeline/items/{fileName}`, `/api/pipeline/events`, `/api/pipeline/events/{id}`).
- Mensajes de error (`"Invalid run status: ..."`, `"Invalid stage: ..."`, `"Invalid eventId: ..."`, `"At least one filter is required: ..."`, `"Pipeline run not found: ..."`) — byte-exact.
- Framework Pub/Sub, los 4 handlers, `IngestEventService`, broadcaster/registry WS, external-health prober.
- `@Document` legacy `persistence.model.PipelineRun/Item/Event` + los 3 repositorios Spring Data — siguen vigentes como wire-de-Mongo para los adapters. Fase 8 decide si eliminarlos.
- `MongoIndexInitializer`, `PipelineRestProperties`, `GlobalExceptionHandler`, `PipelineCorsConfig`, `JacksonTimeConfig`.
- Env vars (zero nuevas, zero removidas), dependencias del pom.xml (zero bumps).
