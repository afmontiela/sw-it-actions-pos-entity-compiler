# Design

## Context

Al terminar Fase 6, el pipeline de escritura (`application.IngestEventService` + 4 puertos out) y el de lectura (3 use cases + `PageOf<T>`) ya viven detrás de la frontera hex. La **única** parte del monitor que todavía mezcla capas es el framework de external-health probing, que vive en `org.poscompiler.monitor.health.*` (5 archivos) con la siguiente estructura:

- `ExternalHealthProber` (205 LOC) — `@Component @ConditionalOnProperty("monitor.ws.enabled")`. Hace **todo**: `@PostConstruct` agenda via `TaskScheduler`, probing real con `HttpClient.send(...)`, bootstrap vs transición, dedupe UP↔DOWN, rate-limit D10 de logs, publishing via `DomainEventPublisherPort`.
- `ExternalHealthRegistry` (105 LOC) — `@Component`. State puro: `ConcurrentHashMap<name, ExternalEndpointStatus>` + `register(name)` + `update(name, probed, now) → boolean transitioned` + `snapshot()` + `get(name) → Optional`.
- `ExternalHealthProperties` (~97 LOC) — `@ConfigurationProperties("monitor.external-health")`. POJO con `endpoints: Map<String, EndpointConfig>` + `schedulerPoolSize`.
- `ExternalHealthAutoConfiguration` (~55 LOC) — declara `@Bean TaskScheduler externalHealthScheduler` + `@EnableConfigurationProperties`.
- `ExternalHealthProbingDisabledLogger` (~30 LOC) — `@Component @ConditionalOnProperty(havingValue="false")`. Mirror del prober: loguea `"External health probing DISABLED (MONITOR_WS_ENABLED=false)"` al arranque cuando el flag está off.

Dos consumidores externos del Registry:
1. El propio `ExternalHealthProber` — para `register`, `update`, `get`.
2. El `ws.PipelineWebSocketHandler` — para `snapshot()` al handshake del topic `external-health` (vía `ObjectProvider<ExternalHealthRegistry>` por si no está configurado).

Fase 5 ya adaptó el prober para que publique via `core.port.out.DomainEventPublisherPort.externalHealthChanged(ExternalEndpointStatus)` (no via la clase `PipelineChangeBroadcaster` concreta como era antes). Pero el prober sigue teniendo las 5 responsabilidades mezcladas en una clase; el objetivo de esta fase es separar **orquestación** (`application/`) de **infra HTTP** (`infra/http/`) + mover todo lo que todavía vive en `health/` a su capa final.

## Goals

- Dejar `core/*`, `application/*`, `infra/http/*` + `infra/mongo/*` + `infra/pubsub/*` + `infra/websocket/*` como las únicas capas que contienen production code.
- Eliminar el package `org.poscompiler.monitor.health.*` completamente.
- Separar la **decisión** de qué cuenta como UP/DOWN (dominio) de la **ejecución** de la request HTTP (infra).
- Preservar los **36 tests existentes** (23 del prober + 13 del registry) byte-exact en behavior; mover los files + ajustar imports.
- Preservar **todos los logs**, broadcasts, scheduling, timings, bootstrap, dedupe, rate-limit — nada observable cambia.
- Preparar el terreno para que Fase 8 amplíe `CoreNoFrameworkImportsTest` → `application/*` sin que haya ningún import de `java.net.http.*` en application/.

## Non-Goals

- Reemplazar `ThreadPoolTaskScheduler` por un planificador reactivo o cronable externo.
- Introducir reload en runtime de los endpoints (sigue siendo restart-only, D9 del change original).
- Coordinar probing entre múltiples instancias del monitor (sigue siendo single-instance, R7 del change original).
- Añadir métricas de probing (Micrometer, Prometheus) — fuera de scope.
- Agregar un nuevo endpoint externo o cambiar la semántica de UP/DOWN.
- Tocar `MonitorApplicationTests` o `PipelineWebSocketIntegrationTest` (los cubren el servicio + adapter sin cambio de behavior).

## Decisions

### D1 — Split: service + port out + adapter de infra

**Problema**: `ExternalHealthProber` hoy mezcla 5 responsabilidades (scheduling, probing I/O, classify, update registry, publish). ¿Cuánto granular dividir?

**Decisión**: **3 piezas** — `ProbeExternalEndpointService` (application), `ExternalEndpointProberPort` (core out), `HttpExternalEndpointProberAdapter` (infra). El puerto expone un solo método `probe(name, url, timeout) → ProbeOutcome`; el adapter sólo ejecuta la request HTTP y clasifica la primitiva técnica (hubo respuesta HTTP vs excepción de red); el service hace todo lo demás.

**Alternativas descartadas**:

- "Mover `ExternalHealthProber` tal cual a `application/` sin dividirlo" — mantiene la mezcla capas (HttpClient en application/) y no permite que Fase 8 amplíe `CoreNoFrameworkImportsTest` a `application/*`. Rechazado.
- "Service + 2 adapters (HttpProber + SchedulerAdapter)" — overkill. El `TaskScheduler` ya es un bean de Spring estándar inyectable; no hay valor en envolverlo detrás de un port propio. Rechazado.

**Trade-offs**:

- (+) Capas limpias: core sabe de `ProbeOutcome`; application sabe de bootstrap + dedupe + publishing; infra sabe de `HttpClient`.
- (+) Adapter 100 LOC testeable con `HttpServer` real (2 escenarios cubren URL válida + port-closed).
- (+) Service 180 LOC testeable con `TestExternalEndpointProberPort` canned (23 escenarios byte-exact reemplazan los `HttpServer` del test actual).
- (−) 3 beans vs 1 bean. Levemente más indirección en el stack trace al debuggear.
- (−) Fase 7 toca 7 archivos (3 nuevos + 4 movidos + 1 eliminado) vs la alternativa "mover tal cual" (1 archivo movido). Más churn, pero el churn está contenido en el package `health/*` que desaparece de todos modos.

### D2 — Registry en `application/`, no en `core/port/out/`

**Problema**: `ExternalHealthRegistry` tiene state in-memory. ¿Vive en core detrás de un port (`ExternalHealthRegistryPort`) o en `application/` como state puro?

**Decisión**: **`application/ExternalHealthRegistry`**, sin port. Es un `@Component` thread-safe. Service + WS handler lo consumen por el mismo bean.

**Alternativas descartadas**:

- "`core/port/out/ExternalHealthRegistryPort` + `application/InMemoryExternalHealthRegistry`" — más indirección sin uso inmediato. Hoy no hay un segundo registry (Redis, GCP MemoryStore, etc.) planeado. Si en el futuro aparece, se añade el port en ese momento (es refactor local). Rechazado.
- "Dejar `ExternalHealthRegistry` en `health/` como componente shared" — mantiene el package legacy con 1 solo archivo. Peor que mover. Rechazado.

**Trade-offs**:

- (+) Zero overhead de interface indirecta para un singleton in-memory.
- (+) El consumidor WS (`PipelineWebSocketHandler`) sigue inyectando la clase concreta via `ObjectProvider` — mismo patrón de hoy.
- (−) `application/` deja de ser 100% "services + ports"; tiene también state. Es una concesión aceptable porque el registry no tiene lógica de negocio, es un cache.
- (−) Si Fase 8 extiende el guard arquitectónico a `application/*` para prohibir dependencias de framework, hay que whitelistear `@Component` + `@PostConstruct` (ya están permitidos — se usan en `IngestEventService`).

### D3 — WS handler: mismo patrón, nuevo import

**Problema**: `ws/PipelineWebSocketHandler` hoy inyecta `ObjectProvider<ExternalHealthRegistry>` desde `health/`. Tras mover el registry a `application/`, ¿cambia el patrón de acceso?

**Decisión**: **Mismo patrón** (`ObjectProvider<ExternalHealthRegistry>`), sólo cambia el import (`health.*` → `application.*`). Zero cambio de behavior en el handler. 1 línea modificada.

**Alternativas descartadas**:

- "Nuevo use case `QuerySnapshotUseCase` + service `QueryExternalHealthService`" — overkill para un solo call site + un read de un `ConcurrentHashMap`. El snapshot es sincronísimo (`copyOnWrite(snapshot)`) y no tiene lógica de dominio. Rechazado.
- "WS handler inyecta directamente `ExternalHealthRegistryPort`" — sólo coherente si D2 hubiera sido `core_port_out`. No aplica. Rechazado.

**Trade-offs**:

- (+) Diff mínimo en `ws/` (1 línea).
- (+) El handler sigue sin saber de services ni ports — solo del state.
- (−) El handler mantiene una referencia directa a un bean de `application/`, lo cual es raro para una capa WS que debería hablar con el core. Es aceptable porque el snapshot es un state-read puro; si en el futuro aparece lógica más compleja (filtrar endpoints por rol, por ejemplo) se promueve a un use case en ese momento.

### D4 — `ExternalHealthProbingDisabledLogger` también en `application/`

**Problema**: El logger es el **mirror** del prober — se activa cuando el prober NO lo hace. ¿Vive en la misma capa que el service de application o se queda en infra?

**Decisión**: **`application/ExternalHealthProbingDisabledLogger`**. Mantiene nombre + behavior byte-exact. Es un `@Component @ConditionalOnProperty("monitor.ws.enabled", havingValue="false")` con `@PostConstruct` que loguea una línea.

**Alternativas descartadas**:

- "Dejarlo en `health/`" — rompe el goal de eliminar completamente el package.
- "Mover a `infra/http/`" — raro porque el logger no depende de `HttpClient`, `TaskScheduler`, ni infra alguna.

**Trade-offs**:

- (+) `application/` contiene **todo** el stack de probing cuando el flag está true O cuando está false (una sola capa a mirar).
- (−) Un bean puramente "logging del flag" vive al lado de `IngestEventService` + `ProbeExternalEndpointService`, lo cual es asimétrico (uno es orchestrator, otro es side-effect). Aceptable — ya hay patterns similares en Spring (`StartupInfoLogger`).

### D5 — Autoconfig en `infra/http/`

**Problema**: `ExternalHealthAutoConfiguration` declara 2 beans (`TaskScheduler` + `@EnableConfigurationProperties`). ¿Vive junto con el service en `application/` o se mueve a infra?

**Decisión**: **`infra/http/ExternalHealthAutoConfiguration`**. El `ThreadPoolTaskScheduler` es un detalle de infra JVM (poolSize, threadNamePrefix, daemon, shutdown behavior). Lo mismo el `HttpClient` nuevo (`externalHealthHttpClient`).

**Alternativas descartadas**:

- "Mover a `application/`" — pierde la separación. Un `@Bean ThreadPoolTaskScheduler` es infraestructura (configuración del pool, hilos, shutdown). Rechazado.
- "Dejarlo en `health/`" — rompe el goal.

**Trade-offs**:

- (+) `infra/http/` contiene todo lo que infra necesita para proveer el stack HTTP: autoconfig + adapter + properties.
- (+) El service en `application/` recibe el `TaskScheduler` + el port + el registry por constructor — no se preocupa de cómo se construye el scheduler.
- (−) `ExternalHealthProperties` también se mueve a `infra/http/` para que el autoconfig lo pueda referenciar en `@EnableConfigurationProperties(ExternalHealthProperties.class)` sin crear un ciclo de deps. Esto significa que el service de application importa `infra.http.ExternalHealthProperties` para leer `endpoints` + `schedulerPoolSize`. Es una concesión; alternativa sería mover el record a `core/` como "domain config", pero `@ConfigurationProperties` + setters mutables + relaxed binding son concerns de framework, no de dominio.

### D6 — `ProbeOutcome` lleva `errorMessage`, no la excepción

**Problema**: El port devuelve `ProbeOutcome` al service. ¿Qué información se transporta cuando el probe falla?

**Decisión**: **Un `String errorMessage`**, no la excepción. El adapter clasifica la excepción (`HttpTimeoutException`, `IOException`, `InterruptedException`) y produce un mensaje humano-legible:

- `"timeout after 300ms"` para `HttpTimeoutException`.
- `"I/O error: ConnectException: Connection refused"` para `IOException`.
- `"interrupted"` para `InterruptedException`.

El service usa el `errorMessage` para el rate-limit D10 (compara contra `lastErrorMessage` del endpoint para decidir WARN vs DEBUG).

**Alternativas descartadas**:

- "`ProbeOutcome` lleva `Throwable cause`" — expone la jerarquía de excepciones JDK al dominio. Rechazado por acoplamiento.
- "`ProbeOutcome` lleva un `enum ErrorKind` + `String detail`" — overkill. El service no diferencia por tipo de error, solo compara el mensaje contra el último.

**Trade-offs**:

- (+) Core 100% libre de dependencias de `java.net.http.*`.
- (+) El mensaje es exactamente el que terminaría en el log — un solo lugar que lo compone.
- (−) El service no puede re-clasificar el error (ej. "esto es un cert rotation" vs "esto es un DNS resolver"). Aceptable; hoy tampoco lo hace.

### D7 — Preservar los 23 tests del prober byte-exact vía `TestExternalEndpointProberPort`

**Problema**: `ExternalHealthProberTest` tiene 23 escenarios que hoy usan `HttpServer` local real para servir `200/404/500/timeout/port-closed`. Tras el split, el service ya no tiene `HttpClient` — ¿cómo preservar los asserts byte-exact?

**Decisión**: **Reemplazar `HttpServer` + `HttpClient` real por un stub manual `TestExternalEndpointProberPort`** que implementa el puerto out y devuelve `ProbeOutcome` canned. Cada escenario que antes servía:

- `GET /ok` → 200 ⇒ `TestPort.whenCalled(any).return(ProbeOutcome.up())`
- `GET /slow` → sleep 5s con timeout 300ms ⇒ `TestPort.whenCalled(any).return(ProbeOutcome.down("timeout after 300ms"))`
- Port cerrado ⇒ `TestPort.whenCalled(any).return(ProbeOutcome.down("I/O error: ConnectException: Connection refused"))`

El `TaskScheduler` sigue siendo `mock(TaskScheduler.class)` que el test invoca manualmente — hoy ya es así.

El `eventPublisher` sigue siendo `mock(DomainEventPublisherPort.class)` + `verify(publisher).externalHealthChanged(statusWithName("estate-manager"))`.

El `ListAppender<ILoggingEvent>` ahora escucha a `ProbeExternalEndpointService` en vez de `ExternalHealthProber`. Los mensajes de log preservan **byte-exact** las strings:

- `"External health endpoint 'X' probing http://... every 30000ms (timeout 5000ms)"`
- `"External health endpoint 'X' UP (took Yms)"`
- `"External health endpoint 'X' DOWN: timeout after Yms"`
- `"External health endpoint 'X' recovered"`
- `"External health endpoint 'X' skipped: no URL configured"`

Alternativa descartada: "mantener `HttpServer` real en los 23 tests del service" — mezcla capas (el test del service de application dependería de infra HTTP). El shape correcto es: tests del service con stub del port, tests del adapter con `HttpServer` real.

**Trade-offs**:

- (+) 23 asserts preservados byte-exact (shape del log + verifications del eventPublisher + state del registry).
- (+) Test del service corre más rápido (sin bind al HttpServer).
- (+) 2 nuevos tests para el adapter (`HttpExternalEndpointProberAdapterTest`) cubren la frontera real.
- (−) El trabajo es "verbose": cada test del service tiene que preparar el stub del port antes del `probe()`. Pero el helper `TestExternalEndpointProberPort` que se añade al top del test lo centraliza (es un `Map<URL, ProbeOutcome>` o un `BiFunction<name, url, ProbeOutcome>`).

### D8 — El `HttpClient` compartido se declara en el autoconfig

**Problema**: Hoy el prober crea su propio `HttpClient` internamente (`HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()`). ¿El adapter nuevo hace lo mismo o lo recibe inyectado?

**Decisión**: **Un `@Bean HttpClient externalHealthHttpClient()` en `infra/http/ExternalHealthAutoConfiguration`**. El adapter lo inyecta por constructor con `@Qualifier("externalHealthHttpClient")`. Mismo tuning (connectTimeout 5s). Guarded por el mismo flag `monitor.ws.enabled`.

**Alternativas descartadas**:

- "Adapter crea su propio `HttpClient`" — igual al código actual; preserva behavior pero sigue siendo oscuro para el operador (no hay un bean inspeccionable).
- "Reutilizar el `HttpClient` global del compiler" — no existe en este módulo + no queremos acoplar los dos módulos.

**Trade-offs**:

- (+) Un bean inspeccionable + testeable (el `MonitorApplicationTests` lo recibe por constructor sin esfuerzo extra).
- (+) El adapter es trivialmente stubeable (`new HttpExternalEndpointProberAdapter(httpClient)`).
- (−) Un `@Bean` adicional. Zero costo en producción.

### D9 — `safeProbe` wrapper se preserva byte-exact

**Problema**: Hoy el prober envuelve `probe()` en un `safeProbe()` que atrapa `RuntimeException` y la loguea sin matar al scheduler. Esta semántica es crítica — un error transitorio no debe detener probing. ¿Se mueve byte-exact al service?

**Decisión**: **Sí, byte-exact**. `ProbeExternalEndpointService.safeProbe(name, cfg)` tiene el mismo `try/catch (RuntimeException e) { log.error(...); }` que hoy. El scheduler agenda `safeProbe`, no `probe`.

**Trade-offs**:

- (+) Preserva behavior.
- (+) Rate-limit D10 sigue intacto (lo gestiona el service dentro de `probe`).

### D10 — Nombre del service: `ProbeExternalEndpointService`

**Problema**: ¿Cómo se llama el nuevo service?

**Decisión**: **`ProbeExternalEndpointService`**. Verbo primero (coincide con el convention del plan maestro, que lo propone así literalmente). Alternativa `ExternalEndpointProbingService` fue descartada porque el verbo pierde fuerza y suena a estado ("probing" = gerundio) en vez de acción.

El port se llama `ExternalEndpointProberPort` (sustantivo + Port) — ya hay convention en el proyecto (`PipelineRunRepositoryPort`, `DomainEventPublisherPort`).

El adapter se llama `HttpExternalEndpointProberAdapter` — prefijo tecnológico ("Http") + nombre del port + sufijo "Adapter". Convention de Fase 3 (`MongoPipelineRunRepositoryAdapter`, `MongoPipelineItemRepositoryAdapter`) y Fase 5 (`PipelineChangeBroadcasterAdapter`).

## Risks

### R1 — Un test que falla silenciosamente tras el rename

**Riesgo**: Mover 3 clases de test (`ExternalHealthRegistryTest`, `ExternalHealthProberTest` → `ProbeExternalEndpointServiceTest`, `ExternalHealthPropertiesTest`) implica cambiar imports + package. Si una línea queda stale (ej. `@BeforeEach setUp()` que todavía apunta a `new ExternalHealthProber(...)`), surefire la ejecuta pero el escenario cambia sin que lo notemos.

**Mitigación**:
- Después del move, correr `mvn -pl pos-entity-monitor -am test '-Dtest=ExternalHealthRegistryTest,ProbeExternalEndpointServiceTest,ExternalHealthPropertiesTest,HttpExternalEndpointProberAdapterTest'` y validar que los conteos coincidan (13 + 23 + 6 + 2 = 44 tests ejecutados).
- Grep `rg "ExternalHealthProber[^T]" pos-entity-monitor/src/test/java/` tras el move — debe retornar **cero matches** (el único Prober preservado en nombre es el adapter `HttpExternalEndpointProberAdapterTest`).

### R2 — Pin de los logs de rate-limit D10

**Riesgo**: El rate-limit D10 compara `errorMessage` contra `lastErrorMessage` por endpoint. Si el mensaje que compone el adapter difiere mínimamente del que componía el prober (ej. "I/O error: ConnectException" vs "ConnectException I/O"), el dedupe de logs se rompe en silencio y veremos un flood de WARN en producción.

**Mitigación**:
- El adapter compone el mensaje con el formato exacto del prober actual (verificado leyendo el método `probe(name, cfg)` del prober en `main` antes del cambio).
- Los 23 tests del service preservan los asserts de log byte-exact (`"timeout after 300ms"`, `"I/O error: ConnectException: Connection refused"`, etc.).
- Grep post-cambio: `rg "I/O error:|timeout after" pos-entity-monitor/src/test/java/application/ProbeExternalEndpointServiceTest.java` debe matchear ≥5 líneas.

### R3 — El flag `monitor.ws.enabled=false` activa el `DisabledLogger` + desactiva el resto

**Riesgo**: Tras el split, 4 beans tienen `@ConditionalOnProperty("monitor.ws.enabled", havingValue="true", matchIfMissing=true)`: `ProbeExternalEndpointService`, `HttpExternalEndpointProberAdapter`, `ExternalHealthAutoConfiguration`, `ExternalHealthRegistry`. Y 1 bean tiene `@ConditionalOnProperty(havingValue="false")`: `ExternalHealthProbingDisabledLogger`. Si alguno de los 4 primeros se cuela sin `@ConditionalOnProperty`, el flag `false` deja de deshabilitar todo el stack y el log del `DisabledLogger` miente.

**Mitigación**:
- `ExternalHealthRegistry` **no** lleva `@ConditionalOnProperty` — es un `@Component` siempre activo. El WS handler lo inyecta via `ObjectProvider` y maneja el caso en que no haya endpoints registrados (snapshot vacío). Mismo comportamiento que hoy. Esto es intencional: el registry hoy ya se instancia incluso con flag false (el bug sería que el service llene state).
- `HttpExternalEndpointProberAdapter` sí lleva `@ConditionalOnProperty` → sin él, el bean adapter no se crea y el service tampoco puede ser inyectado.
- `ExternalHealthAutoConfiguration` sí lleva `@ConditionalOnProperty` (mantiene lo de hoy).
- Grep post-cambio: `rg "ConditionalOnProperty" pos-entity-monitor/src/main/java/org/poscompiler/monitor/{application,infra/http}/` debe mostrar los conditionals en: service, adapter, autoconfig, disabled logger. 4 archivos.

### R4 — El bean `HttpClient` nuevo colisiona

**Riesgo**: Introducimos `@Bean HttpClient externalHealthHttpClient()`. Si el autoconfig del `starter-web` o cualquier otro introduce otro `HttpClient`, el autowiring por tipo puede fallar.

**Mitigación**:
- El bean lleva nombre explícito (`externalHealthHttpClient`) + el adapter lo inyecta con `@Qualifier("externalHealthHttpClient")`.
- No se marca `@Primary`.
- `MonitorApplicationTests` corre con el bean activo (flag `true` por default). Si colisiona, el context load falla en el test de contexto.

### R5 — `ExternalHealthProperties` se mueve a infra pero el service de application lo importa

**Riesgo**: `application/ProbeExternalEndpointService` importa `infra/http/ExternalHealthProperties` para leer `endpoints` + `schedulerPoolSize`. Esto viola el principio "application no debe depender de infra".

**Mitigación**:
- Decisión consciente — ver D5. `@ConfigurationProperties` + setters mutables + relaxed binding son concerns de framework; moverlo a core sería peor (core quedaría contaminado con `@ConfigurationProperties`).
- Fase 8 **puede** elegir re-visitar esto: alternativa es un `ExternalHealthConfig` record puro en core (sin anotaciones) + un converter en infra que lo instancia desde el `@ConfigurationProperties`. Hoy no vale la pena el extra copy/convert.
- Si el guard `CoreNoFrameworkImportsTest` se amplía a application en Fase 8, hay que whitelistear este import específico o aplicar el patrón de convert.

### R6 — Reorderings de `@PostConstruct`

**Riesgo**: Hoy el `@PostConstruct start()` del prober corre después de que Spring termina de wire-ar todos los beans. Tras el split, el service llama al port + registry + scheduler, los cuales deben estar listos antes de `start()`.

**Mitigación**:
- Todos los deps son inyectados por constructor — Spring garantiza el orden.
- `@PostConstruct` corre después del constructor; el scheduler ya está `initialize()`-ado por el autoconfig.
- El `MonitorApplicationTests` arranca el contexto completo y falla fast si el orden no es correcto.

### R7 — El test de integración WS que verifica snapshot

**Riesgo**: `PipelineWebSocketIntegrationTest` tiene 2 escenarios para `external-health` (snapshot al subscribe + fan-out de `.changed`). Si el `ObjectProvider<ExternalHealthRegistry>` del handler no apunta al nuevo `application/ExternalHealthRegistry`, el snapshot queda vacío.

**Mitigación**:
- El import cambia de `health.ExternalHealthRegistry` a `application.ExternalHealthRegistry`. Mismo tipo, mismo bean, mismo patrón `ObjectProvider`.
- El test de integración instancia el contexto Spring real; si el bean no se crea, el test falla con `ObjectProvider.getIfAvailable() == null`.
- Verificar manualmente: `rg "ObjectProvider<ExternalHealthRegistry>" pos-entity-monitor/src/main/java/` debe matchear 1 línea en `PipelineWebSocketHandler` apuntando al nuevo package.

## Follow-ups

- **Fase 8**: `CoreNoFrameworkImportsTest` → extender a `application/*`. Decidir si whitelistear `infra.http.ExternalHealthProperties` o aplicar el patrón convert (`core.config.ExternalHealthConfig` record puro + converter en infra).
- **Fase 8**: Eliminar el `@Document` `persistence.model.PipelineRun/Item/Event` + los 3 repos Spring Data (quedarían como "wire-de-Mongo" interno a los adapters; se puede mapear directo contra el driver nativo). Decidir si se mantiene por simplicidad.
- **Post-serie**: Añadir métricas de probing (Micrometer gauge por endpoint, counter de transiciones). Fuera de scope de la refactor.
- **Post-serie**: Multi-instancia — elegir pod líder o coordinar via Redis Pub/Sub. R7 del change original `add-monitor-estate-manager-healthcheck`.
- **Post-serie**: Reload en runtime de la lista de endpoints — hoy requiere restart (D9). Fuera de scope de la refactor.
