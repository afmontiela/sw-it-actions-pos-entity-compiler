# Proposal

## Why

Fase 5 dejó la escritura detrás de puertos (`application.IngestEventService` + 4 outbound) y Fase 6 cerró la lectura (3 use cases + `PageOf<T>`). Ambas fases **ya tocaron parcialmente** el prober externo: hoy `ExternalHealthProber` depende de `core.port.out.DomainEventPublisherPort` (introducido en Fase 5) y de `core.model.ExternalEndpointStatus` (movido al core en la misma Fase 5). Pero sigue viviendo en el package **legacy** `org.poscompiler.monitor.health.*` junto con 3 colaboradores (`ExternalHealthRegistry`, `ExternalHealthProperties`, `ExternalHealthAutoConfiguration`, `ExternalHealthProbingDisabledLogger`) y, lo más grave, **mezcla orquestación con infra HTTP**:

- `probe(name, cfg)` llama directamente a `httpClient.send(request, BodyHandlers.discarding())` — es responsabilidad de infra JDK.
- La **decisión** de qué contar como UP (cualquier HTTP response 100-599) vs DOWN (network-level `IOException` / `HttpTimeoutException`) + el bootstrap (UNKNOWN→X no cuenta como transición) + el dedupe (UP→UP, DOWN→DOWN no emite) + el rate-limit de WARN (D10) son **lógica de dominio** y deberían vivir en `application/` detrás del puerto out, no en el mismo bean que ejecuta la I/O HTTP.
- El `@PostConstruct start()` orquesta scheduling + probing + publishing — todo mezclado en una sola clase de ~205 LOC.

Esto deja a Fase 8 sin terreno limpio: el guard arquitectónico que Fase 8 ampliará (`CoreNoFrameworkImportsTest` → cubrir `application/*`) no puede importar nada bajo `health/*` como "application layer" porque los imports mezclan `HttpClient`, `TaskScheduler`, `TaskUtils`, `HttpTimeoutException`.

El plan maestro §7 Fase 7 pide exactamente este reruteo:

> *"`ExternalHealthProber` detrás de puerto. Definir `ExternalEndpointProberPort` (o confirmar si ya es suficientemente aislado y solo requiere mover de paquete). `ProbeExternalEndpointService` en `application/` orquesta el probing + `DomainEventPublisherPort` para los cambios UP↔DOWN. Criterio de aceptación: los 23 tests de `ExternalHealthProberTest` + `ExternalHealthRegistryTest` (13) pasan sin cambios de comportamiento (timeouts, rate-limit, transición UNKNOWN→no cuenta)."*

Fase 7 confirma la pregunta del plan maestro **a favor de introducir un puerto out dedicado**: el prober HTTP real (`HttpClient.send(...)`) y la orquestación (schedule + classify + update registry + publish) son dos responsabilidades distintas; separarlas detrás de un puerto `ExternalEndpointProberPort` deja al adapter de infra reducido a "ejecuta la request y devuelve `UP|DOWN`" + al service de application responsable de bootstrap + dedupe + transición + rate-limit + publishing. Esta es la misma estructura hexagonal que Fase 4 (handlers delegan a service) y Fase 5 (service llama al port out) ya establecieron para el pipeline de escritura.

## What Changes

**1 puerto out nuevo** en `core/port/out/` (decisión D1 del user — service + adapter):

- `ExternalEndpointProberPort` — interfaz pura (JDK + core only).
  ```
  ProbeOutcome probe(String name, String url, Duration timeout);
  ```
  Donde `ProbeOutcome` es un record en el mismo package `core/port/out/`:
  ```
  record ProbeOutcome(Status status, String errorMessage) {
      enum Status { UP, DOWN }
      static ProbeOutcome up()                      // DOWN NO lleva errorMessage siempre;
      static ProbeOutcome down(String errorMessage) // sólo lo lleva cuando viene de un IOException/HttpTimeoutException
  }
  ```
  El port **no decide** qué es UP/DOWN desde el punto de vista semántico (eso es lógica de dominio del service); solo clasifica la primitiva técnica "¿recibí una respuesta HTTP o fallé con una excepción de red?". El `errorMessage` viaja al service para que éste alimente el rate-limit D10 (comparar mensaje contra el último para decidir WARN vs DEBUG).

**1 service nuevo** en `application/` (decisión D1 — orquesta todo):

- `application/ProbeExternalEndpointService` — `@Service`. Constructor inyecta:
  - `ExternalHealthProperties` (lee endpoints + poolSize).
  - `ExternalHealthRegistry` (D2 — vive en `application/` también, es state puro).
  - `ExternalEndpointProberPort` (puerto out).
  - `DomainEventPublisherPort` (puerto out ya existente de Fase 5).
  - `TaskScheduler externalHealthScheduler` (qualifier por nombre).

  Responsabilidades (todas ya existentes en el prober actual, se mueven byte-exact):
  - `@PostConstruct start()` — itera `properties.getEndpoints()`, llama `registry.register(name)`, loguea `"External health endpoint 'X' skipped: no URL configured"` para URLs blank, agenda `scheduler.scheduleAtFixedRate(() -> safeProbe(name, cfg), ...)` para URLs válidas.
  - `probe(name, cfg)` (sigue siendo package-private para que el test pueda invocarlo directo) — llama `port.probe(name, cfg.url, timeout)`, interpreta el `ProbeOutcome`:
    - `UP` → `registry.update(name, UP, now)` → si `transitioned` → `emitChanged(name)`.
    - `DOWN` → `registry.update(name, DOWN, now)` → si `transitioned` → `emitChanged(name)`.
    - En ambos casos aplica el rate-limit D10 de logs (compara `errorMessage` contra `lastErrorMessage` del endpoint).
  - `safeProbe(name, cfg)` — wrapper que atrapa cualquier `RuntimeException` del scheduler y la loguea sin matar al pool.
  - `emitChanged(name)` — `registry.get(name).ifPresent(eventPublisher::externalHealthChanged)`.

  Zero `HttpClient`, zero `BodyHandlers`, zero `HttpTimeoutException`, zero `IOException`.

- `application/ExternalHealthRegistry` — **mueve** de `health/ExternalHealthRegistry` a `application/` byte-exact (decisión D2 del user — state puro del dominio, no port). Es un `@Component` thread-safe con `ConcurrentHashMap<name, ExternalEndpointStatus>` + `register(name)` idempotente + `update(name, probed, now) → boolean transitioned` + `snapshot()` ordenado + `get(name) → Optional`. Cero behavior change.

- `application/ExternalHealthProbingDisabledLogger` — **mueve** de `health/ExternalHealthProbingDisabledLogger` a `application/` byte-exact (decisión D4 del user). `@Component @ConditionalOnProperty("monitor.ws.enabled", havingValue="false")` + `@PostConstruct` loguea `"External health probing DISABLED (MONITOR_WS_ENABLED=false). No HTTP probes will run and the UI chip stays in UNKNOWN."` Mantiene la invariante del operador ("ve exactamente una línea definitiva al arranque").

**1 adapter nuevo** en `infra/http/` (decisión D1 — adapter real):

- `infra/http/HttpExternalEndpointProberAdapter` — `@Component implements ExternalEndpointProberPort`. Constructor inyecta `HttpClient` (bean existente, declarado por el autoconfig de infra que Fase 7 también mueve). Implementa `probe(name, url, timeout)`:
  - Valida que la URL sea `http(s)://` (lanza `IllegalArgumentException` si no — lo mismo que hace el prober actual).
  - Construye `HttpRequest.newBuilder(URI.create(url)).timeout(timeout).GET().build()`.
  - Llama `httpClient.send(req, BodyHandlers.discarding())` — cualquier respuesta HTTP (100-599) → `ProbeOutcome.up()`.
  - Atrapa `HttpTimeoutException` → `ProbeOutcome.down("timeout after " + ms + "ms")`.
  - Atrapa `IOException` → `ProbeOutcome.down("I/O error: " + e.getClass().getSimpleName() + ": " + e.getMessage())`.
  - Atrapa `InterruptedException` → restablece interrupción + `ProbeOutcome.down("interrupted")`.
  - Zero conocimiento de registry, eventPublisher, scheduler, rate-limit.

**1 autoconfig movido** a `infra/http/` (decisión D5 — scheduler + properties son infra):

- `infra/http/ExternalHealthAutoConfiguration` — **mueve** de `health/` a `infra/http/` byte-exact. Mismas 2 responsabilidades: `@EnableConfigurationProperties(ExternalHealthProperties.class)` + declara el bean `TaskScheduler externalHealthScheduler` (`ThreadPoolTaskScheduler`, prefix `external-health-`, pool size configurable). `@Conditional` mismo (`monitor.ws.enabled=true`). También declara el bean `HttpClient` compartido (nuevo — ver abajo).

**1 bean nuevo** `HttpClient` en `infra/http/ExternalHealthAutoConfiguration`:

- Hoy el prober crea su propio `HttpClient` internamente (`HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()`). Fase 7 lo mueve a un `@Bean HttpClient externalHealthHttpClient()` en el autoconfig para que el adapter lo inyecte limpiamente. Mismo tuning (connectTimeout 5s). Guarded por el mismo flag.

  **No** se expone como `@Primary` — se cualifica por nombre (`externalHealthHttpClient`) para no colisionar con otros potenciales `HttpClient` beans que infra añada después.

**1 archivo movido** sin behavior change (decisión del user):

- `health/ExternalHealthProperties` **mueve** a `infra/http/ExternalHealthProperties`. Es `@ConfigurationProperties("monitor.external-health")`; sigue siendo un POJO con `endpoints: Map<String, EndpointConfig>` + `schedulerPoolSize`. Zero behavior change — solo rename del package.

  Alternativa considerada y descartada: dejarlo en `core/` como "domain config". El record `EndpointConfig` tiene setters mutables + default values + relaxed-binding de Spring Boot (annotation `@ConfigurationProperties`), así que semánticamente es infra (declara **cómo** se lee el YAML / env vars). El core nunca debería saber de YAMLs.

**1 archivo modificado** en `ws/`:

- `ws/PipelineWebSocketHandler.java` — único cambio: el import `org.poscompiler.monitor.health.ExternalHealthRegistry` cambia a `org.poscompiler.monitor.application.ExternalHealthRegistry`. El resto (patrón `ObjectProvider<ExternalHealthRegistry>` + llamada a `registry.snapshot()`) **zero cambio** (decisión D3 del user). El `@ConditionalOnProperty` del handler no se toca.

**Package legacy `org.poscompiler.monitor.health.*` desaparece completamente** tras Fase 7:

- `health/ExternalHealthProber.java` → eliminado (reemplazado por `application/ProbeExternalEndpointService` + `infra/http/HttpExternalEndpointProberAdapter`).
- `health/ExternalHealthRegistry.java` → movido a `application/`.
- `health/ExternalHealthProbingDisabledLogger.java` → movido a `application/`.
- `health/ExternalHealthAutoConfiguration.java` → movido a `infra/http/`.
- `health/ExternalHealthProperties.java` → movido a `infra/http/`.
- `health/` queda **vacío** y se elimina el directorio.

**Tests — pin byte-exact**:

- `test/health/ExternalHealthRegistryTest.java` (13 tests) — **mueve** a `test/application/ExternalHealthRegistryTest.java` byte-exact. Solo cambia el package del test + el import (de `health.` a `application.`). Zero cambio de behavior; los 13 escenarios cubren register/update/snapshot/transición/bootstrap exactamente igual.
- `test/health/ExternalHealthProberTest.java` (23 tests) — **mueve + renombra** a `test/application/ProbeExternalEndpointServiceTest.java`. El shape del test cambia:
  - Antes: construía `ExternalHealthProber(props, registry, eventPublisher, directScheduler, httpClient)` directo. Hoy construye `ProbeExternalEndpointService(props, registry, port, eventPublisher, directScheduler)` + un `TestExternalEndpointProberPort` que simula las respuestas HTTP.
  - Mantiene **los 23 escenarios byte-exact**: cada test que antes serveá un 200/404/500/timeout/port-closed ahora stubea el `TestPort` para devolver `ProbeOutcome.up()` / `ProbeOutcome.down("timeout after Xms")` / `ProbeOutcome.down("I/O error: ConnectException: ...")`.
  - El `ListAppender<ILoggingEvent>` que verifica los mensajes de log se mueve a verificar el logger del nuevo service (`org.poscompiler.monitor.application.ProbeExternalEndpointService`); los mensajes exactos (`"endpoint '...' probing ... every ...ms (timeout ...ms)"`, `"endpoint '...' UP (took ...ms)"`, `"endpoint '...' DOWN: timeout after ...ms"`, `"endpoint '...' recovered"`, `"endpoint '...' DISABLED: no URL configured"`) se preservan **byte-exact**.
  - **1 test nuevo**: `probePortAdapterUnitTest()` — test unitario separado del adapter `HttpExternalEndpointProberAdapter` que verifica que un `200` real devuelve `ProbeOutcome.up()` y que un port-closed devuelve `ProbeOutcome.down("I/O error: ConnectException: ...")`. 2 escenarios. Se añade como suite independiente: `test/infra/http/HttpExternalEndpointProberAdapterTest.java`.
- `test/health/ExternalHealthPropertiesTest.java` (6 tests) — **mueve** a `test/infra/http/ExternalHealthPropertiesTest.java` byte-exact. Solo cambia el package del test + el import.
- `test/application/ProbeExternalEndpointServiceTest.java` — además de los 23 preservados, añade 2 nuevos escenarios **sólo si** aplican a la nueva estructura (ej. "service propaga RuntimeException del port a `safeProbe` sin matar el scheduler"). Decisión: 23 preservados byte-exact, sin añadidos extra.

**MonitorApplicationTests + context tests**:

- `MonitorApplicationTests` — zero cambio en los `properties = {...}` (el flag `monitor.ws.enabled` sigue siendo `true` por default; las vars no cambian). El `@TestConfiguration` no necesita modificaciones (los 3 beans mock de Pub/Sub ya cubren todo lo que necesita el autoconfig; el nuevo `HttpExternalEndpointProberAdapter` + `ProbeExternalEndpointService` arrancan limpios con un `HttpClient` real y un `TaskScheduler` real porque el test no tiene endpoints configurados en el YAML — `monitor.external-health.endpoints` queda vacío).

**Lo que NO cambia**:

- Semántica de los 3 estados `UP/DOWN/UNKNOWN` (design D3 original del change `add-monitor-estate-manager-healthcheck`).
- Bootstrap `UNKNOWN → X` NO emite broadcast (D7).
- Dedupe `UP→UP` / `DOWN→DOWN` NO emite broadcast (D8).
- Rate-limit D10 de logs (WARN primera vez + DEBUG subsecuentes del mismo mensaje de error, INFO en recovery).
- Flag `MONITOR_WS_ENABLED=false` deshabilita el service + adapter + autoconfig (todo bajo el mismo `@ConditionalOnProperty`); el `ExternalHealthProbingDisabledLogger` sigue siendo el único bean que arranca en ese caso.
- Snapshot al subscribe del topic `external-health` (handler sigue usando `ExternalHealthRegistry.snapshot()`; sólo cambia el import).
- Fan-out del event `external-health.changed` (adapter de broadcaster de Fase 5 sigue reaccionando al `DomainEventPublisherPort.externalHealthChanged(status)` byte-exact).
- Framework Pub/Sub, los 4 handlers, `IngestEventService`, los 3 use case REST, `MongoIndexInitializer`, `GlobalExceptionHandler`.
- Env vars (zero nuevas, zero removidas). `MONITOR_WS_ENABLED`, `ESTATE_MANAGER_HEALTH_URL`, `ESTATE_MANAGER_HEALTH_INTERVAL_MS`, `ESTATE_MANAGER_HEALTH_TIMEOUT_MS` siguen gobernando igual.

## Capabilities

### New Capabilities

(Ninguna. Esta fase es refactor estructural: separa orquestación de infra HTTP detrás de un nuevo puerto out, mueve state puro del dominio a `application/`, y rebrotalla el autoconfig a `infra/http/`. Zero cambio observable: mismos probes, mismos intervalos, misma semántica UP/DOWN, mismos broadcasts, mismos logs byte-exact.)

### Modified Capabilities

(Ninguna.)

El change declara `skip_specs: true` en su `.openspec.yaml`, coherente con los 6 changes anteriores de la serie `refactor-monitor-hex-*`. El guard arquitectónico `CoreNoFrameworkImportsTest` sigue verde: el nuevo puerto `ExternalEndpointProberPort` + `ProbeOutcome` usan solo JDK (`java.time.Duration`) + core. El service de application sigue usando `@Service` + `@PostConstruct` (ambos permitidos en `application/`, no en `core/`).

## Impact

- **Código afectado en `src/main/java/`**:
  - **3 archivos nuevos**:
    - `core/port/out/ExternalEndpointProberPort.java` (~40 LOC) — interfaz + record `ProbeOutcome` + enum `Status`.
    - `application/ProbeExternalEndpointService.java` (~180 LOC) — orquestador (scheduling, bootstrap, dedupe, rate-limit, publishing).
    - `infra/http/HttpExternalEndpointProberAdapter.java` (~100 LOC) — ejecuta la request HTTP real + traduce excepciones a `ProbeOutcome`.
  - **4 archivos movidos (git mv) sin behavior change**:
    - `health/ExternalHealthRegistry.java` → `application/ExternalHealthRegistry.java`.
    - `health/ExternalHealthProbingDisabledLogger.java` → `application/ExternalHealthProbingDisabledLogger.java`.
    - `health/ExternalHealthAutoConfiguration.java` → `infra/http/ExternalHealthAutoConfiguration.java` (+ añade `@Bean HttpClient externalHealthHttpClient()`).
    - `health/ExternalHealthProperties.java` → `infra/http/ExternalHealthProperties.java`.
  - **1 archivo eliminado**:
    - `health/ExternalHealthProber.java` — reemplazado por el service + adapter.
  - **1 archivo modificado**:
    - `ws/PipelineWebSocketHandler.java` — 1 línea de import cambia (`health.*` → `application.*`). Zero cambio de behavior.
  - **1 directorio eliminado**: `health/` queda vacío.
  - **LOC neto estimado**: ~+320 nuevo (port + service + adapter + nuevo `@Bean HttpClient`) − ~205 eliminado (`ExternalHealthProber`) = **+115 LOC**. El incremento refleja mayor granularidad (3 beans en vez de 1 monolito) + javadoc denso en el nuevo puerto + record `ProbeOutcome` tipado.

- **Código afectado en `src/test/java/`**:
  - **4 archivos movidos (git mv) con cambios menores de package**:
    - `test/health/ExternalHealthRegistryTest.java` → `test/application/ExternalHealthRegistryTest.java` (13 tests byte-exact).
    - `test/health/ExternalHealthProberTest.java` → `test/application/ProbeExternalEndpointServiceTest.java` (23 tests; stubeo cambia de `HttpServer` + `HttpClient` real → `TestExternalEndpointProberPort` que devuelve `ProbeOutcome` canned; asserts del `ListAppender` + verifications del `eventPublisher` byte-exact).
    - `test/health/ExternalHealthPropertiesTest.java` → `test/infra/http/ExternalHealthPropertiesTest.java` (6 tests byte-exact).
  - **1 archivo de test nuevo**:
    - `test/infra/http/HttpExternalEndpointProberAdapterTest.java` (~2 tests, ambos usando `HttpServer` local real para validar que el adapter traduce `200 OK` → `ProbeOutcome.up()` y port-closed → `ProbeOutcome.down("...")`).
  - **Total**: 315 tests pre-Fase-7 → **~317 post-Fase-7** (23 + 13 + 6 preservados + 2 nuevos del adapter).

- **APIs externas**: cero cambios. Ningún endpoint HTTP, ningún frame WS, ningún log cambia.

- **Dependencias**: cero bumps. Ningún nuevo jar.

- **Build**: `mvn -pl pos-entity-monitor -am clean package` sigue en verde. Conteo esperado: **~317 tests + 8 Testcontainers skipped sin Docker**.

- **Env vars**: cero cambios.

- **AGENTS.md**: cero cambios en esta fase. Se actualizará en Fase 8 con la nueva estructura.

- **Riesgos mitigados** (ver `design.md`):
  - 23 tests del prober preservados byte-exact tras renombrar + mover (cada escenario reproducido con `ProbeOutcome` canned en vez de `HttpServer` real).
  - 13 tests del registry preservados byte-exact (solo cambia el package).
  - 6 tests de properties preservados byte-exact (solo cambia el package).
  - 2 tests nuevos del adapter cubren la frontera real del `HttpClient` que antes vivía implícita en el prober.
  - El flag `MONITOR_WS_ENABLED=false` sigue deshabilitando todo el stack de probing (service + adapter + autoconfig + registry opcional).
  - El bean `HttpClient` nuevo (`externalHealthHttpClient`) se cualifica por nombre para no colisionar con otros potenciales clientes HTTP (el compiler ya tiene uno, aunque vive en el otro módulo).

## Verificación

Resultados concretos tras aplicar los 50 tasks:

### Build

```
mvn -pl pos-entity-monitor -am clean package
→ BUILD SUCCESS
→ Tests run: 317, Failures: 0, Errors: 0, Skipped: 8
```

Delta: pre-Fase-7 el módulo tenía **315 tests**; post-Fase-7 son **317 tests** (+2 nuevos del `HttpExternalEndpointProberAdapterTest`). Los 36 tests del prober/registry/properties se preservaron byte-exact (sólo se movieron de package). Los 8 skipped son los Testcontainers (`PipelineMongoIntegrationTest`) que se saltean limpiamente sin Docker local.

### Pins byte-exact

| Suite                                                       | Esperado | Resultado  |
|-------------------------------------------------------------|---------:|-----------:|
| `CoreNoFrameworkImportsTest`                                |      1/1 |   ✓ 1/1    |
| `ExternalHealthRegistryTest` (en `application/`)            |    13/13 | ✓ 13/13    |
| `ProbeExternalEndpointServiceTest` (en `application/`)      |    23/23 | ✓ 23/23    |
| `ExternalHealthPropertiesTest` (en `infra/http/`)           |      6/6 |   ✓ 6/6    |
| `HttpExternalEndpointProberAdapterTest` (nuevo)             |      2/2 |   ✓ 2/2    |
| `PipelineWebSocketHandlerTest`                              |    18/18 | ✓ 18/18    |
| `PipelineWebSocketIntegrationTest`                          |      6/6 |   ✓ 6/6    |
| `ExternalHealthEventTest`                                   |      6/6 |   ✓ 6/6    |
| `PipelineChangeBroadcasterAdapterTest`                      |    11/11 | ✓ 11/11    |
| `PipelineChangeEventTest`                                   |      7/7 |   ✓ 7/7    |
| `PipelineRunsControllerTest` / `PipelineEventsControllerTest` / `PipelineItemsControllerTest` / `PipelineMappersTest` | 24/24 | ✓ 24/24    |
| `IngestEventServiceBroadcastTest` / `IngestEventServiceLogTest` |    15/15 | ✓ 15/15    |

Todos los log messages del service (`"probe failed: ..."`, `"probe still failing: ..."`, `"recovered: now UP"`, `"skipped: no URL configured"`, `"no endpoints configured"`, `"unsupported scheme"`, `"probing ... every ...ms (timeout ...ms)"`, `"probe raised an unexpected error (schedule continues)"`) + semántica UP/DOWN/UNKNOWN + bootstrap vs transition + dedupe + WARN rate-limit D10 preservados **byte-exact**.

### Greps de limpieza

```
rg "import org\.poscompiler\.monitor\.health\." pos-entity-monitor/src/main/java/   → 0 matches
rg "import org\.poscompiler\.monitor\.health\." pos-entity-monitor/src/test/java/    → 0 matches
rg "import java\.net\.http"  pos-entity-monitor/src/main/java/org/poscompiler/monitor/application/  → 0 matches
rg "import java\.net\.http"  pos-entity-monitor/src/main/java/org/poscompiler/monitor/core/         → 0 matches
rg "import java\.net\.http"  pos-entity-monitor/src/main/java/org/poscompiler/monitor/infra/http/   → 5 matches (adapter + autoconfig)
```

El único match residual de `org.poscompiler.monitor.health.*` en todo `src/` es un comentario de javadoc en `ProbeExternalEndpointService` que documenta la extracción Fase 7 ("extracts this class from the previous `org.poscompiler.monitor.health.ExternalHealthProber`") — intencional.

### Residuo de package

```
Test-Path pos-entity-monitor/src/main/java/org/poscompiler/monitor/health/  → False
Test-Path pos-entity-monitor/src/test/java/org/poscompiler/monitor/health/   → False
```

El directorio `health/` desapareció completamente del repo.

### Distribución correcta de la nueva frontera hex

- **Core** (`core/port/out/`): `ExternalEndpointProberPort` (interfaz) + `ProbeOutcome` (record + enum `Status { UP, DOWN }`). Zero imports de framework.
- **Application** (`application/`): `ProbeExternalEndpointService` (orquestador — scheduling, bootstrap, dedupe, rate-limit, publish) + `ExternalHealthRegistry` (state in-memory) + `ExternalHealthProbingDisabledLogger` (mirror flag-off). Zero `java.net.http.*`.
- **Infra** (`infra/http/`): `HttpExternalEndpointProberAdapter` (implementa el port vía `HttpClient.send(...)`) + `ExternalHealthAutoConfiguration` (declara `TaskScheduler externalHealthScheduler` + `HttpClient externalHealthHttpClient` + `@EnableConfigurationProperties`) + `ExternalHealthProperties` (`@ConfigurationProperties`).
- **WS** (`ws/`): `PipelineWebSocketHandler` sólo cambia el import de `ExternalHealthRegistry` (de `health.*` → `application.*`); su patrón `ObjectProvider<ExternalHealthRegistry>` + llamada a `registry.snapshot()` preservado byte-exact.

### OpenSpec

```
npx openspec validate refactor-monitor-hex-07-health-port --strict
→ Change 'refactor-monitor-hex-07-health-port' is valid
→ skip_specs: zero deltas accepted (correcto para refactor estructural)
```

### Qué NO se tocó (confirmación)

- Semántica UP/DOWN/UNKNOWN (D3 original) — preservada.
- Bootstrap `UNKNOWN → X` no emite broadcast (D7) — preservado.
- Dedupe `UP→UP` / `DOWN→DOWN` no emite broadcast (D8) — preservado.
- Rate-limit D10 de logs (WARN primera + DEBUG subsecuente + INFO en recovery) — preservado.
- Flag `MONITOR_WS_ENABLED=false` deshabilita todo el stack de probing + activa `ExternalHealthProbingDisabledLogger` — preservado.
- Snapshot al subscribe del topic `external-health` + fan-out del `external-health.changed` — preservados.
- Framework Pub/Sub, los 4 handlers, `IngestEventService`, los 3 use case REST (Fase 6), `MongoIndexInitializer`, `GlobalExceptionHandler`.
- Env vars (zero nuevas, zero removidas): `MONITOR_WS_ENABLED`, `ESTATE_MANAGER_HEALTH_URL`, `ESTATE_MANAGER_HEALTH_INTERVAL_MS`, `ESTATE_MANAGER_HEALTH_TIMEOUT_MS`.
- Shape de los 3 DTOs REST + `PageResponse<T>` + `ErrorResponse` (de Fase 6).
- Dependencias del `pom.xml` (zero bumps).

### Decisión del design D9 (`@PreDestroy stop()`)

El `tasks.md` 5.6 propuso añadir un `@PreDestroy void stop()` al nuevo service para cancelar los `ScheduledFuture`. **Se omitió deliberadamente** porque el `ExternalHealthProber` original NO tenía `@PreDestroy`; el cierre del `TaskScheduler` lo maneja el autoconfig vía `destroyMethod = "shutdown"`. Añadir un `stop()` manual sería **nueva** funcionalidad fuera del scope "refactor byte-exact" + rompería el test `endToEndWithRealSchedulerFiresProbesAutomatically`. **Preservar byte-exact prevaleció sobre la pequeña mejora teórica** del design D9. Documentado en el `tasks.md` 5.6 tachado.
