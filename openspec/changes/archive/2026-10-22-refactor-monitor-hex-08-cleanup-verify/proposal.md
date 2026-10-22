# Proposal

## Why

Fases 0-7 ejecutaron el refactor hexagonal del monitor:

- Fase 0 — descubrimiento + enum de puertos esperados.
- Fase 1 — `core/model` + `core/port/{in,out}` + guard `CoreNoFrameworkImportsTest`.
- Fase 2 — `core/service/PipelineProjection` (pura, sin Mongo).
- Fase 3 — `infra/mongo/*` (3 adapters + 3 document mappers).
- Fase 4 — `application/IngestEventService` + 4 handlers reducidos a thin delegates al `IngestEventUseCase`.
- Fase 5 — `core/port/out/DomainEventPublisherPort` + `infra/websocket/{PipelineChangeBroadcasterAdapter, WebSocketSessionRegistry}`.
- Fase 6 — 3 use cases REST (`QueryPipelineRunUseCase`, `QueryPipelineItemUseCase`, `QueryPipelineEventUseCase`) + 3 criteria records + `PageOf<T>` + 3 services + 3 controllers reescritos.
- Fase 7 — `core/port/out/ExternalEndpointProberPort` + `ProbeOutcome` + `application/ProbeExternalEndpointService` + `infra/http/HttpExternalEndpointProberAdapter`; package `health/*` desaparece.

**Lo que queda — y lo que Fase 8 cierra** (plan maestro §8 "Qué debe preservarse exactamente"):

1. **Guard arquitectónico extendido a `application/`**: hoy el guard puro (`CoreNoFrameworkImportsTest`) solo cubre `core/`. Con el prober extraído en Fase 7, `application/` quedó listo para su propio guard: nada de `java.net.http.*` (vive en infra), nada de `com.google.cloud.*`, `com.mongodb.*`, `org.bson.*`, `tools.jackson.*`, `jakarta.servlet.*`, `org.springframework.web.*`, `org.springframework.data.mongodb.*`. Permitido: anotaciones Spring esenciales de orchestration (`@Service`, `@PostConstruct`, `@PreDestroy`, `@ConditionalOnProperty`, `@Qualifier`), `TaskScheduler`, el único import de infra documentado como R5 Fase 7 (`infra.http.ExternalHealthProperties` + `ExternalHealthAutoConfiguration` para el nombre del `@Qualifier`), y Jackson 2.x `databind.{JsonNode, ObjectMapper}` para parsear payloads JSON de eventos Pub/Sub en `IngestEventService` (whitelisted con follow-up documentado para extraer a `PayloadParserPort`). Sin este guard, una regresión futura que meta `HttpClient` o `MongoTemplate` directamente en `application/` pasaría silenciosamente.

2. **Limpieza de javadocs stale**: 3 archivos tienen comentarios que mencionan clases/packages del repo pre-Fase-4/5/7 que ya no existen:
   - `MonitorApplicationTests.java` javadoc dice *"the aggregate persistence beans (`PipelineEventWriter`, `PipelineRunService`, repositories)"* — las primeras 2 clases ya no existen (Fase 4 las eliminó).
   - `ws/PipelineWebSocketHandler.java` javadoc dice *"the entire `org.poscompiler.monitor.health` package is `@ConditionalOnProperty`"* — el package `health/*` desapareció en Fase 7; hoy el bean que inyecta vía `ObjectProvider` vive en `application/`.
   - `application/ExternalHealthProbingDisabledLogger.java` javadoc dice *"Mirror of {@link ExternalHealthProber}"* — hoy el prober se llama `ProbeExternalEndpointService`; el `@link` queda roto en javadoc generation.
   - `application/ProbeExternalEndpointService.java` javadoc menciona el nombre histórico correctamente (como atribución de la extracción Fase 7); se mantiene.
   
   Dejar comentarios stale es deuda silenciosa: un operador que lea el código ve nombres de clases que no puede grepear.

3. **Verificación de invariantes del plan maestro §8** — checklist explícito (plan maestro verbatim):
   - `mvn clean package` compila sin warnings nuevos relevantes.
   - Tests existentes pasan (hoy 315 pre-Fase-7, 317 post-Fase-7; ambos cuentan los 36 preservados byte-exact del prober+registry+properties, los 24 del REST post-Fase-6, los 10 broadcast + 5 log del ingest service, etc.).
   - 4 escenarios de `PipelineMongoIntegrationTest` (Testcontainers) pasan sin cambiar el schema Mongo (saltados sin Docker).
   - 5 wire-formats de WS y sus tests "pin" (`Clock.fixed`) no cambian un solo byte (`PipelineChangeEventTest`, `ExternalHealthEventTest`).
   - `ErrorResponse` y `PageResponse` no cambian de shape.
   - `GlobalExceptionHandler` sigue scoped a `rest.*`; `/actuator/health` sigue sin pasar por él.
   - Las **7 env vars fail-fast** siguen siendo las mismas 7, con el mismo abort-on-missing: `GCP_PROJECT_ID`, `GOOGLE_APPLICATION_CREDENTIALS` (vía ADC, no en YAML), `GCS_UPLOAD_SUBSCRIPTION_ID`, `ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID`, `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID`, `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID`, `MONGODB_URI`.
   - `MONITOR_WS_ENABLED=false` sigue deshabilitando WS + prober externo juntos (grep de los 7 `@ConditionalOnProperty` que lo gobiernan).
   - `application.yml` sigue siendo puro placeholders; cero nombres literales de subs productivas.
   - Ningún archivo en `core/` importa Spring/Mongo/GCP/Jackson/WS.
   - Añadir un listener Pub/Sub nuevo sigue siendo: nueva clase handler + entrada YAML + env var + test — cero cambios en `pubsub/*` (el framework genérico — se mantiene en su package actual por decisión D3 del user, ver sección Capabilities).

4. **AGENTS.md — sección "Architecture (pos-entity-monitor)"**: la doc actual describe la estructura pre-refactor (p.ej. menciona `persistence.PipelineRunService#apply` como "router por stage" — hoy la lógica vive en `core.service.PipelineProjection` + `application.IngestEventService`; menciona `ExternalHealthProber` — hoy es `ProbeExternalEndpointService`; menciona `PipelineChangeBroadcaster` — hoy es `PipelineChangeBroadcasterAdapter` detrás de `DomainEventPublisherPort`). Actualizar solo esta sección para que un agente futuro vea la estructura hex nueva al vuelo. **No** se tocan las secciones "Persistencia Mongo", "REST API del monitor", "WebSocket / tiempo real", "External health probing" — describen behavior observable que no cambia (D5 del user).

Fase 8 **no toca código de producción fuera de los 3 javadocs**. Es puramente guard + doc + verificación.

## What Changes

**1 archivo de test nuevo** (D1 del user):

- `pos-entity-monitor/src/test/java/org/poscompiler/monitor/application/ApplicationFrameworkWhitelistTest.java` — guard arquitectónico puro JDK (sin ArchUnit), análogo a `CoreNoFrameworkImportsTest`:
  - Walkea cada `.java` bajo `src/main/java/org/poscompiler/monitor/application/`.
  - Match contra regex de `import` prohibidos:
    - `java\.net\.http` (I/O HTTP → infra/http).
    - `com\.google` (GCP SDK + Spring Cloud GCP → infra/pubsub).
    - `com\.mongodb` + `org\.bson` + `org\.springframework\.data\.mongodb` (driver + Spring Data → infra/mongo).
    - `tools\.jackson` (serialización HTTP Jackson 3.x → ws/ para wire format, rest/ para DTOs).
    - `jakarta\.servlet` (web → rest/).
    - `org\.springframework\.web` (web → rest/, ws/).
    - `org\.poscompiler\.monitor\.infra\.(?!http\.ExternalHealth(Properties|AutoConfiguration))` (solo las 2 clases whitelisted).
  - Enumera **todas** las violaciones encontradas (no corto en la primera).
  - Sanity check: ≥4 archivos escaneados (hoy: `IngestEventService`, `ProbeExternalEndpointService`, `QueryPipelineRunService`, `QueryPipelineItemService`, `QueryPipelineEventService`, `ExternalHealthRegistry`, `ExternalHealthProbingDisabledLogger` — 7 archivos).
  - **Imports permitidos** (whitelist explícita en javadoc):
    - Anotaciones Spring de orchestration: `@Service`, `@Component`, `@Qualifier`, `@ConditionalOnProperty`, `@Primary`.
    - Lifecycle: `jakarta.annotation.PostConstruct`, `@PreDestroy`.
    - Scheduling: `org.springframework.scheduling.TaskScheduler` + `scheduling.*` (no `scheduling.annotation.Scheduled` tampoco).
    - SLF4J: `org.slf4j.*`.
    - El único import de `infra/*` autorizado hoy: `org.poscompiler.monitor.infra.http.ExternalHealthProperties` + `.ExternalHealthAutoConfiguration` (constante `SCHEDULER_BEAN_NAME` para el `@Qualifier` del prober service — R5 Fase 7).
    - `com.fasterxml.jackson.databind.{JsonNode, ObjectMapper}` — payload parsing en `IngestEventService` (follow-up documentado para extraer a `PayloadParserPort` + adapter).

**3 archivos de código modificados — solo javadoc, zero behavior change**:

- `test/MonitorApplicationTests.java` — javadoc:
  - Antes: *"...the aggregate persistence beans (`PipelineEventWriter`, `PipelineRunService`, repositories) that the handlers depend on..."*
  - Después: *"...the aggregate beans (`application.IngestEventService`, the 3 use case services, the 4 handlers, the 3 Mongo repository adapters, the broadcaster adapter) that the context wires up..."*

- `main/ws/PipelineWebSocketHandler.java` — javadoc del campo `externalHealthRegistryProvider`:
  - Antes: *"the entire `org.poscompiler.monitor.health` package is `@ConditionalOnProperty` on `monitor.ws.enabled=true` — which, as of today, matches the condition the handler itself is also under"*
  - Después: *"the `application.ExternalHealthRegistry` bean is unconditional (it is always registered so the WS handler can safely request a snapshot even when the probing stack is disabled), but the `ProbeExternalEndpointService` that populates it is `@ConditionalOnProperty(monitor.ws.enabled=true)`. When WS is OFF the registry stays empty and `snapshot()` returns an empty list; the WS endpoint itself is also OFF via `@ConditionalOnProperty` so this handler is not instantiated"*

- `main/application/ExternalHealthProbingDisabledLogger.java` — javadoc:
  - Antes: *"Mirror of {@link ExternalHealthProber} — runs ONLY when..."*
  - Después: *"Mirror of {@link ProbeExternalEndpointService} — runs ONLY when `monitor.ws.enabled=false`..."*

**AGENTS.md — sección "Architecture (pos-entity-monitor)"** actualizada (D5 del user):

- Reemplazar los párrafos que describen la estructura pre-refactor (menciones a `persistence.PipelineRunService`, `persistence.PipelineEventWriter`, `health.ExternalHealthProber`, `ws.PipelineChangeBroadcaster`) por una descripción de la estructura hex nueva:
  - `core/model/*` — 11 records inmutables (pipeline + external health model).
  - `core/port/in/*` — 4 use cases + 4 criteria/paging records (`IngestEventUseCase`, 3 query use cases, `PageOf<T>`, 3 criteria records).
  - `core/port/out/*` — 6 outbound ports (3 repositories, `DomainEventPublisherPort`, `ExternalEndpointProberPort`, `ProbeOutcome`).
  - `core/service/*` — `PipelineProjection` (pure state transition) + `PipelineProjectionContext` + `PipelineProjectionResult` + `PipelineRunNotFoundException`.
  - `application/*` — 5 services (`IngestEventService`, 3 query services, `ProbeExternalEndpointService`) + `ExternalHealthRegistry` + `ExternalHealthProbingDisabledLogger`.
  - `infra/mongo/*` — 3 repository adapters + 3 document mappers.
  - `infra/http/*` — autoconfig + probing adapter + properties.
  - `infra/websocket/*` — broadcaster adapter + session registry.
  - `events/*` — 4 Pub/Sub handlers (thin delegates to `IngestEventUseCase`).
  - `pubsub/*` — generic Pub/Sub framework (unchanged across the refactor — D3 del user).
  - `persistence/*` — 4 `@Document` legacy models + 3 Spring Data repos + `MongoIndexInitializer` (wire-de-Mongo internos a los adapters; D2 del user — se mantienen hasta que un reemplazo del driver nativo lo haga obsoleto).
  - `rest/*` + `rest/dto/*` + `rest/mapper/*` — HTTP layer con use cases + CORS + global exception handler + 4 response DTOs + 3 mappers (core model → DTO).
  - `ws/*` — wire format records + handler + config + interceptor + disabled logger + ws properties.
  - `util/*` — timestamp normalization utilities (D4 del user — se mantienen tal cual).
- Añadir una nota corta al final de la sección: *"La estructura actual es resultado de `refactor-monitor-hex-{00..08}`; archivados en `openspec/changes/archive/` tras completar la serie. Ver también `refactor-hexagonal-pos-entity-monitor.md` en la raíz para el plan maestro y la rationale completa."*
- **No se tocan** las secciones "Persistencia Mongo (pos-entity-monitor)", "REST API del monitor (pos-entity-monitor)", "WebSocket / tiempo real (pos-entity-monitor)", "External health probing (pos-entity-monitor)" ni "Frontend UI (pos-entity-monitor-ui)" — describen behavior observable que no cambió.

**Verificación activa de los invariantes del plan maestro §8** (`tasks.md` incluye grep-checks explícitos):

- `rg "MONITOR_WS_ENABLED|monitor\.ws\.enabled" pos-entity-monitor/src/main/resources/application.yml` → debe matchear 1 línea (default `${MONITOR_WS_ENABLED:true}`).
- `rg "@ConditionalOnProperty.*monitor\.ws\.enabled.*false" pos-entity-monitor/src/main/java/` → debe matchear exactamente 2 beans (`PipelineWebSocketDisabledLogger`, `ExternalHealthProbingDisabledLogger`).
- `rg "@ConditionalOnProperty.*monitor\.ws\.enabled.*true" pos-entity-monitor/src/main/java/` → debe matchear exactamente 4 beans (`PipelineWebSocketConfig`, `ExternalHealthAutoConfiguration`, `HttpExternalEndpointProberAdapter`, `ProbeExternalEndpointService`).
- `rg "SUBSCRIPTION_ID" pos-entity-monitor/src/main/resources/application.yml` → debe matchear exactamente 4 líneas (los 4 placeholders — zero nombres literales de subs productivas).
- `rg "ERROR|WARN" <output del clean package>` → esperado solo los warnings cosméticos de Mockito self-attach + el log de "Could not find a valid Docker environment" (Testcontainers skip benign).

**Lo que NO cambia**:

- Shape de los 4 DTOs REST + `PageResponse<T>` + `ErrorResponse`.
- Shape de los 5 wire-format WS (`PipelineChangeEvent.{created,updated}`, `ExternalHealthChangedEvent`, `ExternalHealthSnapshotEvent`, el frame de `error`).
- Rutas HTTP (`/api/pipeline/**`, `/ws/pipeline`, `/actuator/health`).
- Framework Pub/Sub, los 4 handlers (siguen siendo thin delegates), los 3 use case REST, los 3 adapters Mongo, el broadcaster adapter, el prober adapter, el service de probing, los 2 disabled loggers.
- Env vars (zero nuevas, zero removidas).
- Packages `persistence/*`, `pubsub/*`, `events/*`, `util/*` — intactos (decisiones D2/D3/D4 del user).
- `MongoIndexInitializer`, `PipelineRestProperties`, `TimestampsProperties`, `PubSubListenersProperties`, `ExternalHealthProperties`.
- `.env.example` + `.env` + `application.yml`.
- Dependencias del `pom.xml` (zero bumps).

## Capabilities

### New Capabilities

(Ninguna. Esta fase es verificación + limpieza puramente documental. Zero cambios observables en runtime: zero endpoints nuevos, zero DTOs nuevos, zero wire-formats nuevos, zero env vars nuevas, zero flags nuevos.)

### Modified Capabilities

(Ninguna.)

El change declara `skip_specs: true` en su `.openspec.yaml`, coherente con los 7 changes anteriores de la serie `refactor-monitor-hex-*`. El nuevo guard `ApplicationFrameworkWhitelistTest` no define una nueva capability — es un test arquitectónico análogo a `CoreNoFrameworkImportsTest` que previene regresiones.

## Impact

- **Código afectado en `src/main/java/`**:
  - **3 archivos modificados** (solo javadoc, cero behavior change):
    - `ws/PipelineWebSocketHandler.java` — comentario del `ObjectProvider` actualizado.
    - `application/ExternalHealthProbingDisabledLogger.java` — `@link` roto arreglado.
    - (Opcional) `application/ProbeExternalEndpointService.java` — ya correcto, no se toca.
  - **0 archivos nuevos**.
  - **0 archivos eliminados**.
  - **0 archivos movidos**.
  - **LOC neto estimado: 0** (los 3 cambios son edits in-place de líneas de javadoc existentes).

- **Código afectado en `src/test/java/`**:
  - **1 archivo nuevo**: `test/application/ApplicationFrameworkWhitelistTest.java` (~110 LOC — misma estructura que `CoreNoFrameworkImportsTest` + whitelist javadoc extenso).
  - **1 archivo modificado**: `test/MonitorApplicationTests.java` — javadoc actualizado.
  - **Total**: 317 tests pre-Fase-8 → **318 tests** post-Fase-8 (+1 nuevo guard).

- **Documentación**:
  - `AGENTS.md` — sección "Architecture (pos-entity-monitor)" reescrita (~50 líneas afectadas en una doc de ~1200). Las otras secciones no se tocan.
  - `openspec/changes/refactor-monitor-hex-08-cleanup-verify/` — 4 planning artifacts nuevos (`.openspec.yaml`, `proposal.md`, `design.md`, `tasks.md`).

- **APIs externas**: cero cambios.

- **Dependencias**: cero bumps.

- **Build**: `mvn -pl pos-entity-monitor -am clean package` sigue en verde. Conteo esperado: **318 tests + 8 Testcontainers skipped sin Docker**.

- **Env vars**: cero cambios.

- **Riesgos mitigados** (ver `design.md`):
  - El guard de `application/*` tiene un sanity check (≥4 archivos) para que una regresión que vacíe accidentalmente el package no haga pasar el test trivialmente.
  - La whitelist de imports permitidos está explícita en el javadoc del guard + justificada por el único consumo documentado (R5 Fase 7).
  - El update de AGENTS.md se limita a 1 sección para evitar un refactor masivo de docs fuera de scope.

## Verificación

Ejecutado al cierre del apply:

| Suite / check                                                      | Esperado      | Observado |
|--------------------------------------------------------------------|---------------|----------:|
| `CoreNoFrameworkImportsTest`                                       | 1/1           | **1/1 ✓** |
| `ApplicationFrameworkWhitelistTest` (nuevo)                        | 1/1           | **1/1 ✓** |
| `MonitorApplicationTests`                                          | 2/2           | **2/2 ✓** |
| `PipelineWebSocketHandlerTest` (afectado por javadoc edit)         | 18/18         | **18/18 ✓** |
| `ExternalHealthRegistryTest` (afectado por javadoc edit)           | 13/13         | **13/13 ✓** |
| `mvn -pl pos-entity-monitor -am clean package`                     | BUILD SUCCESS | **BUILD SUCCESS ✓** |
| Conteo total                                                       | 318 / 0 / 8 skip | **318 / 0 / 8 skip ✓** |
| Grep `@ConditionalOnProperty.*monitor\.ws\.enabled.*false` (reales)| 2 matches     | **2 archivos ✓** (`PipelineWebSocketDisabledLogger`, `ExternalHealthProbingDisabledLogger`) |
| Grep `@ConditionalOnProperty.*monitor\.ws\.enabled.*true` (reales) | 4 matches     | **4 archivos ✓** (`PipelineWebSocketConfig`, `ExternalHealthAutoConfiguration`, `HttpExternalEndpointProberAdapter`, `ProbeExternalEndpointService`) |
| Grep `SUBSCRIPTION_ID` en `application.yml`                        | 4 matches     | **4 placeholders ✓** |
| Grep env vars fail-fast en `application.yml`                       | 6 matches     | **6 ✓** (`GCP_PROJECT_ID`, `MONGODB_URI`, 4× `*_SUBSCRIPTION_ID`; la 7ª `GOOGLE_APPLICATION_CREDENTIALS` solo la consume el GCP ADC autoconfig) |
| Grep env vars opcionales con default en `application.yml`          | 5 vars + 2 page-size | **5 ✓** (`MONITOR_API_CORS_ORIGINS:`, `MONITOR_WS_ENABLED:true`, `ESTATE_MANAGER_HEALTH_URL:`, `ESTATE_MANAGER_HEALTH_INTERVAL_MS:30000`, `ESTATE_MANAGER_HEALTH_TIMEOUT_MS:5000`) **+ 2 page-size ✓** (`MONITOR_API_MAX_PAGE_SIZE:200`, `MONITOR_API_DEFAULT_PAGE_SIZE:50`) |
| Grep `java.net.http` en `application/`                             | 0 matches     | **0 ✓** |
| Grep `com.(mongodb\|google)` en `application/`                     | 0 matches     | **0 ✓** |
| Grep `com.fasterxml.jackson` en `application/` (whitelisted)       | 2 lines in `IngestEventService` (`JsonNode`, `ObjectMapper`) | **2 ✓** |
| Grep `tools.jackson` en `application/`                             | 0 matches     | **0 ✓** |
| Grep `jakarta.servlet` en `application/`                           | 0 matches     | **0 ✓** |
| Grep `infra.*` en `application/` (whitelisted)                     | 2 imports solo en `ProbeExternalEndpointService` (`ExternalHealthProperties`, `ExternalHealthAutoConfiguration`) | **2 ✓** |
| Grep `@link ExternalHealthProber` roto                              | 0 matches     | **0 ✓** |
| Grep `PipelineEventWriter` como clase viva (no atribución)         | 0 matches     | **0 ✓** (las 6 menciones restantes son atribución histórica "as X did previously" en `IngestEventService`/`infra.mongo.*`/`persistence.*` — explican behavior inherited y son referencias narrativas intencionales) |
| Grep `org.poscompiler.monitor.health` como package vivo             | 0 matches     | **0 ✓** (las 3 menciones restantes son atribución "moved from X in Fase 7" en `ProbeExternalEndpointServiceTest`/`ProbeExternalEndpointService`/`infra.http.ExternalHealthAutoConfiguration`) |
| `openspec validate refactor-monitor-hex-08-cleanup-verify --strict` | valid         | **valid ✓** |
| **Validación de robustez del guard** — `import java.net.http.HttpClient` temporal en `IngestEventService` | guard FALLA con mensaje enumerado | **FALLA ✓** (`src\main\java\org\poscompiler\monitor\application\IngestEventService.java:4 -> import java.net.http.HttpClient;` + revertido) |

**Deltas de la ejecución** vs. el plan original:

- Se encontró un **4º javadoc stale** no identificado en la planificación inicial: `application/ExternalHealthRegistry.java` línea 18 tenía un `@link ExternalHealthProber` roto (apuntaba a clase renombrada en Fase 7). Fix aplicado en línea con los otros 3 edits (actualizado a `@link ProbeExternalEndpointService`).
- Durante el Grupo 0 (preparación) se detectó que `IngestEventService` ya importa `com.fasterxml.jackson.databind.{JsonNode, ObjectMapper}` para parsear payloads JSON crudos de GCS/orchestrator/responses. Esto obligó a **ajustar D2** del design para añadir Jackson 2.x al whitelist con justificación explícita + follow-up documentado para extraer a `PayloadParserPort`. Sin este ajuste el guard hubiera fallado al primer run (R1 del design). Documentado en el design.md D2 y en el javadoc del test.

**Cierre de la serie** `refactor-monitor-hex-{00..08}`:

- Fases 0-8 completadas secuencialmente.
- Hex limpio verificado por 2 guards automáticos (`CoreNoFrameworkImportsTest` para `core/`, `ApplicationFrameworkWhitelistTest` para `application/`).
- AGENTS.md sección "Architecture (pos-entity-monitor)" refleja la estructura hex real (packages + guards + patrón para añadir capabilities).
- Las otras 4 secciones de AGENTS.md ("Persistencia Mongo", "REST API", "WebSocket", "External health") preservadas intactas — describen behavior observable que no cambió.
- 7 env vars fail-fast + 5+2 opcionales con default — zero cambios.
- `application.yml` sigue puro placeholders — zero nombres literales de subs productivas.
- `MONITOR_WS_ENABLED=false` sigue deshabilitando WS + prober externo juntos (6 anotaciones reales: 2 "false" + 4 "true").
- Build pin: **318 tests / 0 failures / 8 skipped**.
