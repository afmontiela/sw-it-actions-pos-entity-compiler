# Tasks

## 1. Preparación

- [x] 1.1 Confirmar que `refactor-monitor-hex-07-health-port` está archivado (es el prerequisito inmediato).
- [x] 1.2 Confirmar que la rama de trabajo arranca de la base de Fase 7 con suite verde (317 tests / 0 fail / 8 skipped).
- [x] 1.3 Grep sanity — verificar el estado real de imports en `application/*`:
  - `rg "import java\.net\.http" pos-entity-monitor/src/main/java/org/poscompiler/monitor/application/` → esperado 0 matches.
  - `rg "import com\.(mongodb|google)" pos-entity-monitor/src/main/java/org/poscompiler/monitor/application/` → esperado 0 matches.
  - `rg "import com\.fasterxml\.jackson" pos-entity-monitor/src/main/java/org/poscompiler/monitor/application/` → esperado SOLO `JsonNode` + `ObjectMapper` en `IngestEventService` (whitelisted — ver D2 del design).
  - `rg "import org\.springframework\.(web|data\.mongodb)" pos-entity-monitor/src/main/java/org/poscompiler/monitor/application/` → esperado 0 matches.
  - `rg "import tools\.jackson" pos-entity-monitor/src/main/java/org/poscompiler/monitor/application/` → esperado 0 matches.
  - `rg "import jakarta\.servlet" pos-entity-monitor/src/main/java/org/poscompiler/monitor/application/` → esperado 0 matches.
  - `rg "import org\.poscompiler\.monitor\.infra\." pos-entity-monitor/src/main/java/org/poscompiler/monitor/application/` → esperado SOLO matches de `infra.http.ExternalHealthProperties` y `infra.http.ExternalHealthAutoConfiguration`.
- [x] 1.4 Confirmar que `openspec validate refactor-monitor-hex-08-cleanup-verify --strict` ya pasa (sin tasks completadas aún).

## 2. Grupo 1 — Guard arquitectónico: `ApplicationFrameworkWhitelistTest`

- [x] 2.1 Crear `pos-entity-monitor/src/test/java/org/poscompiler/monitor/application/ApplicationFrameworkWhitelistTest.java`.
- [x] 2.2 Estructura (JDK puro, sin ArchUnit — análogo a `CoreNoFrameworkImportsTest`):
  - `APPLICATION_ROOT = Paths.get("src/main/java/org/poscompiler/monitor/application")`.
  - `Files.walk(APPLICATION_ROOT).filter(p -> p.toString().endsWith(".java"))`.
  - Por cada archivo: `Files.lines(p, UTF_8).filter(l -> l.startsWith("import"))`.
  - Regex de patrones **prohibidos**:
    - `^import java\.net\.http\.` → "HTTP I/O belongs to infra/http".
    - `^import com\.google\.` → "GCP SDK belongs to infra/pubsub".
    - `^import (com\.mongodb|org\.bson|org\.springframework\.data\.mongodb)\.` → "Mongo belongs to infra/mongo".
    - `^import tools\.jackson\.` → "Jackson 3.x (Spring Boot 4.1 HTTP stack) belongs to ws/ or rest/".
    - `^import jakarta\.servlet\.` → "Servlet belongs to rest/".
    - `^import org\.springframework\.web\.` → "Web layer belongs to rest/ or ws/".
    - `^import org\.poscompiler\.monitor\.infra\.(?!http\.ExternalHealth(Properties|AutoConfiguration))` → "Only `infra.http.ExternalHealth{Properties,AutoConfiguration}` are whitelisted (see D2 of Fase 8 design, R5 of Fase 7 design)".
  - **Nota explícita**: `com.fasterxml.jackson.databind.{JsonNode, ObjectMapper}` SON permitidos (whitelisted por D2 — payload parsing en `IngestEventService`). Verificar que estos imports no entran en el regex `tools\.jackson\.` ni en ningún otro prohibido.
  - Acumular violaciones en una lista `List<String>` (file + line + import + razón).
  - Al final: `assertThat(violations).as("Found forbidden framework imports in application/").isEmpty()`.
- [x] 2.3 Sanity check: `assertThat(javaFiles).as("Application scan should find at least 4 files").hasSizeGreaterThanOrEqualTo(4)` (D3 — hoy hay 7).
- [x] 2.4 Javadoc del test:
  - Explicar la intención (guard de la frontera hex para `application/*`).
  - Documentar los imports **permitidos** (whitelist explícita de D2):
    - `org.springframework.stereotype.{Service, Component}`.
    - `org.springframework.beans.factory.annotation.{Qualifier, Autowired}`.
    - `org.springframework.boot.autoconfigure.condition.ConditionalOnProperty`.
    - `org.springframework.context.annotation.Primary`.
    - `org.springframework.scheduling.TaskScheduler` + sub-paquetes (NO `scheduling.annotation.Scheduled`).
    - `jakarta.annotation.{PostConstruct, PreDestroy}`.
    - `org.slf4j.*`.
    - `org.poscompiler.monitor.infra.http.ExternalHealthProperties` + `.ExternalHealthAutoConfiguration` (R5 Fase 7).
    - `com.fasterxml.jackson.databind.{JsonNode, ObjectMapper}` (payload parsing en `IngestEventService` — Fase 4 design; follow-up documentado para extraer a `PayloadParserPort`).
  - Nota de robustez: "Validated end-to-end during Fase 8 by temporarily introducing `import java.net.http.HttpClient` in `IngestEventService` and confirming the guard fails with a clear violation message".
- [x] 2.5 Correr solo este test: `& "C:\Program Files\JetBrains\IntelliJ IDEA 2026.1\plugins\maven\lib\maven3\bin\mvn.cmd" -pl pos-entity-monitor -am test '"-Dtest=ApplicationFrameworkWhitelistTest"'` → esperado 1 test / 0 fail.
- [x] 2.6 Validación de robustez: temporalmente añadir `import java.net.http.HttpClient;` a `IngestEventService`, correr el test, confirmar que falla con mensaje legible (nombre del archivo + nombre del import + razón). Revertir el edit.

## 3. Grupo 2 — Javadocs stale: 3 edits in-place

- [x] 3.1 `MonitorApplicationTests.java` — localizar el javadoc de la clase que menciona `PipelineEventWriter` y `PipelineRunService`. Reemplazar por un texto que mencione los aggregates post-refactor (`IngestEventService`, 3 query services, 4 handlers, 3 Mongo adapters, broadcaster adapter). Zero cambios al código.
- [x] 3.2 `ws/PipelineWebSocketHandler.java` — localizar el javadoc del campo `externalHealthRegistryProvider` que menciona *"the entire `org.poscompiler.monitor.health` package"*. Reemplazar por un texto que explique:
  - `application.ExternalHealthRegistry` es incondicional (siempre registrado — el WS handler puede pedir snapshot aunque el probing esté off).
  - `ProbeExternalEndpointService` es `@ConditionalOnProperty(monitor.ws.enabled=true)`.
  - Cuando WS=OFF: registry vacío, snapshot `[]`, pero el handler mismo ni se instancia por su propio `@ConditionalOnProperty`.
- [x] 3.3 `application/ExternalHealthProbingDisabledLogger.java` — localizar `{@link ExternalHealthProber}` en el javadoc. Reemplazar por `{@link ProbeExternalEndpointService}`. Confirmar que el `@link` resuelve (misma package → sin fully-qualified name necesario).
- [x] 3.4 Grep sanity post-edits:
  - `rg "PipelineEventWriter|PipelineRunService" pos-entity-monitor/src/main/java/ pos-entity-monitor/src/test/java/` → esperado 0 matches.
  - `rg "org\.poscompiler\.monitor\.health" pos-entity-monitor/src/` → esperado 0 matches.
  - `rg "ExternalHealthProber" pos-entity-monitor/src/` → esperado SOLO matches en comentarios que lo mencionen como "renombrado desde" (ej. javadoc de `ProbeExternalEndpointService` que atribuye la extracción Fase 7). Si aparece como `@link` o nombre de clase viva, falló el edit.
- [x] 3.5 Compilar: `& "C:\Program Files\JetBrains\IntelliJ IDEA 2026.1\plugins\maven\lib\maven3\bin\mvn.cmd" -pl pos-entity-monitor -am compile`.
- [x] 3.6 Correr los tests afectados (verifica zero behavior change):
  - `& "C:\Program Files\JetBrains\IntelliJ IDEA 2026.1\plugins\maven\lib\maven3\bin\mvn.cmd" -pl pos-entity-monitor -am test '"-Dtest=MonitorApplicationTests,PipelineWebSocketHandlerTest"'` → esperado todas verdes.

## 4. Grupo 3 — AGENTS.md: sección "Architecture (pos-entity-monitor)"

- [x] 4.1 Localizar el inicio de la sección en `AGENTS.md` (header `## Architecture (pos-entity-monitor)`).
- [x] 4.2 Localizar el inicio de la siguiente sección (`## Persistencia Mongo (pos-entity-monitor)`).
- [x] 4.3 Reemplazar el bloque intermedio con la nueva descripción de la estructura hex (ver proposal.md § "What Changes" → bullet "AGENTS.md"):
  - **Core puro** (`core/model/*`, `core/port/{in,out}/*`, `core/service/*`): 11 records de modelo + 7 use cases + 6 outbound ports + proyector + auxiliares.
  - **Application** (`application/*`): 5 services (ingest + 3 queries + prober) + registry + disabled logger.
  - **Infra** segmentada: `infra/mongo/*` (3 adapters + 3 mappers), `infra/http/*` (autoconfig + adapter + properties), `infra/websocket/*` (broadcaster adapter + session registry).
  - **Entry points**: `events/*`, `rest/*` + `rest/dto/*` + `rest/mapper/*`, `ws/*`.
  - **Infra genérica no tocada**: `pubsub/*` (framework), `persistence/*` (`@Document` legacy + Spring Data repos + `MongoIndexInitializer`), `util/*`.
  - Nota final: *"Estructura resultado de `refactor-monitor-hex-{00..08}`; archivados en `openspec/changes/archive/`. Ver `refactor-hexagonal-pos-entity-monitor.md` en la raíz para el plan maestro."*
- [x] 4.4 **NO tocar** las secciones "Persistencia Mongo", "REST API del monitor", "WebSocket / tiempo real", "External health probing", "Frontend UI (pos-entity-monitor-ui)" (D5 del user — se preservan intactas).
- [x] 4.5 Grep sanity post-edit:
  - `rg "## Architecture .pos-entity-monitor." AGENTS.md` → debe matchear 1 línea.
  - `rg "## Persistencia Mongo .pos-entity-monitor." AGENTS.md` → debe matchear 1 línea.
  - `rg "PipelineRunService#apply|persistence\.PipelineRunService|persistence\.PipelineEventWriter|health\.ExternalHealthProber|ws\.PipelineChangeBroadcaster" AGENTS.md` → después del edit, 0 matches en la sección Architecture (otras secciones pueden mencionarlos — se preservan intactas; el audit exhaustivo es follow-up post-serie, D5).
- [x] 4.6 Lectura visual del resultado: confirmar que la sección Architecture fluye coherente con la sección Persistencia Mongo siguiente (no se dejó texto huérfano ni se duplicó un header).

## 5. Grupo 4 — Verificación activa de invariantes del plan maestro §8

- [x] 5.1 **Flag coupling** — `MONITOR_WS_ENABLED=false` apaga WS + prober externo:
  - `rg -l "@ConditionalOnProperty.*monitor\.ws\.enabled.*false" pos-entity-monitor/src/main/java/` → esperado **exactamente 2 archivos**: `ws/PipelineWebSocketDisabledLogger.java`, `application/ExternalHealthProbingDisabledLogger.java`.
  - `rg -l "@ConditionalOnProperty.*monitor\.ws\.enabled" pos-entity-monitor/src/main/java/` → esperado **exactamente 6 archivos** (2 "false" + 4 "true").
  - Los 4 "true": `ws/PipelineWebSocketConfig.java`, `infra/http/ExternalHealthAutoConfiguration.java`, `infra/http/HttpExternalEndpointProberAdapter.java`, `application/ProbeExternalEndpointService.java`.
  - Si el conteo no matchea, revisar manualmente ANTES de modificar el `tasks.md`.
- [x] 5.2 **YAML puro placeholders**:
  - `rg "SUBSCRIPTION_ID" pos-entity-monitor/src/main/resources/application.yml` → esperado **exactamente 4 líneas** (los 4 placeholders `${...}`).
  - `rg "subscription-id:" pos-entity-monitor/src/main/resources/application.yml` → esperado **exactamente 4 líneas**, todas con el valor `${..._SUBSCRIPTION_ID}` (nunca un nombre literal productivo).
  - `rg -v "^\s*(#|$|.*:\s*\$\{|.*:\s*(true|false|null|\d))" pos-entity-monitor/src/main/resources/application.yml | rg -v "^\s*\w+:\s*$"` → listar líneas con valores NO-placeholder (comentarios y keys están excluidos). Esperado: solo defaults técnicos (`strategy`, `enabled`, valores Spring boilerplate), nunca nombres literales de recursos externos.
- [x] 5.3 **Env vars fail-fast** (las 7 definidas en el plan maestro + AGENTS.md):
  - `rg "\$\{(GCP_PROJECT_ID|GCS_UPLOAD_SUBSCRIPTION_ID|ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID|WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID|WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID|MONGODB_URI)" pos-entity-monitor/src/main/resources/application.yml` → esperado **exactamente 6 matches**, uno por cada env var (la 7ª — `GOOGLE_APPLICATION_CREDENTIALS` — es consumida por el GCP ADC autoconfig, no aparece en YAML).
  - Confirmar manualmente que ninguna de las 6 tiene default (sin `:valor` después del nombre).
- [x] 5.4 **Env vars opcionales con default** (las 5 documentadas + MONITOR_WS_ENABLED):
  - `rg "\$\{(MONITOR_API_CORS_ORIGINS|MONITOR_WS_ENABLED|ESTATE_MANAGER_HEALTH_URL|ESTATE_MANAGER_HEALTH_INTERVAL_MS|ESTATE_MANAGER_HEALTH_TIMEOUT_MS):" pos-entity-monitor/src/main/resources/application.yml` → esperado **exactamente 5 matches** (todas con default inline).
  - `rg "\$\{(MONITOR_API_MAX_PAGE_SIZE|MONITOR_API_DEFAULT_PAGE_SIZE):" pos-entity-monitor/src/main/resources/application.yml` → esperado 2 matches (si están definidas; si no, confirmar que el default vive en properties class).
- [x] 5.5 **Core guard**: `& "C:\Program Files\JetBrains\IntelliJ IDEA 2026.1\plugins\maven\lib\maven3\bin\mvn.cmd" -pl pos-entity-monitor -am test '"-Dtest=CoreNoFrameworkImportsTest"'` → esperado 1/1 passed.
- [x] 5.6 **Application guard**: `& "C:\Program Files\JetBrains\IntelliJ IDEA 2026.1\plugins\maven\lib\maven3\bin\mvn.cmd" -pl pos-entity-monitor -am test '"-Dtest=ApplicationFrameworkWhitelistTest"'` → esperado 1/1 passed.

## 6. Grupo 5 — Suite completa + openspec validate

- [x] 6.1 `& "C:\Program Files\JetBrains\IntelliJ IDEA 2026.1\plugins\maven\lib\maven3\bin\mvn.cmd" -pl pos-entity-monitor -am clean package` → esperado **BUILD SUCCESS, 318 tests, 0 failures, 8 skipped** (los 4 de `PipelineMongoIntegrationTest` × 2 scenarios WS saltados sin Docker).
- [x] 6.2 Grep del output del package: solo WARNs esperados (Mockito self-attach + Testcontainers "Could not find a valid Docker environment"). Zero WARNs o ERRORs nuevos.
- [x] 6.3 `cd openspec; npx openspec validate refactor-monitor-hex-08-cleanup-verify --strict` → esperado "valid".
- [x] 6.4 Rellenar la sección "Verificación" del `proposal.md` con los pins reales (conteos de tests + conteos de greps).

## 7. Confirmación final

- [x] 7.1 Confirmar que ningún archivo bajo `core/` o `application/` importa framework prohibido (los 2 guards passed).
- [x] 7.2 Confirmar que los 3 javadocs stale están arreglados.
- [x] 7.3 Confirmar que AGENTS.md sección Architecture refleja la estructura hex.
- [x] 7.4 Confirmar que `MonitorApplicationTests` sigue arrancando con la misma config de exclusiones (sin cambios en `properties = {...}`).
- [x] 7.5 Confirmar que las 7 env vars fail-fast + las 5 opcionales con default están igual.
- [x] 7.6 Confirmar que `MONITOR_WS_ENABLED=false` sigue deshabilitando WS + prober (6 `@ConditionalOnProperty` matches: 4 "true" + 2 "false").
- [x] 7.7 Confirmar que `application.yml` sigue puro placeholders (0 nombres literales de subs productivas).
- [x] 7.8 Confirmar que `openspec list` muestra el change y validate pasa.
- [x] 7.9 Marcar la fase 8 como completada → listo para archivado tras aprobación del user.
