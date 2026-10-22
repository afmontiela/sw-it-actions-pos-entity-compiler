# Design

## Context

Fases 0-7 extrajeron el core hex del monitor:

- **Core puro** (`core/model/*`, `core/port/{in,out}/*`, `core/service/*`): 11 records de modelo, 7 use cases + criteria, 6 outbound ports, 1 proyector + sus auxiliares + 1 excepción.
- **Application** (`application/*`): 5 services + 2 side-effect beans (registry + disabled logger).
- **Infra** segmentada por tecnología: `infra/mongo/*` (adapters + mappers), `infra/http/*` (autoconfig + adapter + properties), `infra/websocket/*` (adapter + session registry).
- **Entry points**: `events/*` (Pub/Sub handlers = thin delegates), `rest/*` (controllers + CORS + global handler + 4 DTOs + 3 mappers), `ws/*` (handler + config + interceptor + wire-format records + 2 disabled logger beans).
- **Infra genérica** no tocada: `pubsub/*` (framework), `persistence/*` (`@Document` legacy + 3 Spring Data repos + `MongoIndexInitializer`), `util/*` (timestamp normalization).

Lo único que verifica automáticamente la frontera hex es `CoreNoFrameworkImportsTest` (JDK puro, sin ArchUnit — ver design D6 del change de Fase 1), que falla si cualquier archivo bajo `core/` importa Spring/Mongo/GCP/Jackson/WS/Servlet. **No hay guard equivalente para `application/`**: hoy un commit que introduzca `java.net.http.HttpClient` directamente en `IngestEventService` o `MongoTemplate` directamente en `QueryPipelineRunService` pasaría silenciosamente (los tests siguen verdes porque los mocks del test lo tolerarían, pero la frontera hex se rompe).

Además, durante las fases se acumularon 3 javadocs stale que mencionan clases/packages ya eliminados (`PipelineEventWriter`, `PipelineRunService`, `health/ExternalHealthProber`, `PipelineChangeBroadcaster` concreto). Son deuda silenciosa: el `@link` roto de `ExternalHealthProbingDisabledLogger` incluso rompería la generación de javadoc si en el futuro se habilita.

Finalmente, `AGENTS.md` describe la estructura pre-refactor en su sección "Architecture (pos-entity-monitor)" — un agente que lea el doc hoy y busque `PipelineRunService.apply` no lo encontrará (vive distribuido entre `PipelineProjection.process` + `IngestEventService` + los 3 Mongo adapters).

## Goals

- Añadir el guard arquitectónico de `application/*` análogo al de `core/`, con whitelist explícita de los imports permitidos.
- Limpiar los 3 javadocs stale identificados en Fases 4/5/7.
- Actualizar la sección "Architecture (pos-entity-monitor)" de `AGENTS.md` para reflejar la estructura hex real.
- Verificar activamente los invariantes del plan maestro §8 (greps explícitos del `tasks.md`).
- Correr la suite completa y confirmar 0 regresiones.

## Non-Goals

- Mover `persistence/*` a `infra/mongo/*` (D2 del user — rechazado como out-of-scope; es wire-de-Mongo interno).
- Mover `pubsub/*` → `infra/pubsub/*` o `events/*` → `infra/pubsub/handlers/*` (D3 del user — rechazado; cambio puramente cosmético que afectaría ~20 archivos + 5 tests + AGENTS.md).
- Split de `util/*` (D4 del user — rechazado; dejado tal cual).
- Pasada completa a AGENTS.md tocando "Persistencia Mongo", "REST API", "WebSocket", "External health probing" (D5 del user — solo "Architecture").
- Introducir métricas (Micrometer, Prometheus), auth, nuevos endpoints, nuevos use cases, nuevos adapters, nuevos env vars.
- Refactor del guard `CoreNoFrameworkImportsTest` (sigue como está — JDK puro con regex).
- Eliminar `persistence/*` legacy o convertir los adapters Mongo a driver nativo.

## Decisions

### D1 — Guard de `application/*` como clase de test separada

**Problema**: ¿Extiendo `CoreNoFrameworkImportsTest` para cubrir también `application/` o creo una clase separada?

**Decisión**: **Clase separada** — `ApplicationFrameworkWhitelistTest.java` bajo `test/application/`. Ambas comparten estructura (walk + regex + enumerar violaciones + sanity check) pero las whitelists son distintas: core prohibe TODO framework; application permite anotaciones de orchestration + `TaskScheduler` + el único import de infra autorizado.

**Alternativas descartadas**:

- "Extender `CoreNoFrameworkImportsTest` con un segundo roote" — mezcla responsabilidades. Si el guard de core falla, el de application también falla con el mismo mensaje; difícil de diagnosticar. Rechazado.
- "Un solo test parametrizado con `[core, application]`" — mismo problema; peor para legibilidad.

**Trade-offs**:

- (+) Mensaje de fallo claro ("application guard failed" vs "core guard failed").
- (+) Whitelists versionadas independientemente — core es estricto por diseño, application tiene excepciones documentadas.
- (−) Duplicación menor de la lógica de walk + regex. Aceptable (~30 LOC compartidas).

### D2 — Whitelist de imports permitidos en `application/*`

**Problema**: ¿Qué imports del ecosistema Spring/jakarta puede usar `application/*` legítimamente?

**Decisión**: **Lista estrecha**, documentada en el javadoc del guard:

- **Permitido** (stereotypes y lifecycle de orchestration):
  - `org.springframework.stereotype.{Service, Component}` — para registrar beans.
  - `org.springframework.beans.factory.annotation.{Qualifier, Autowired}` — para inyección cualificada.
  - `org.springframework.boot.autoconfigure.condition.ConditionalOnProperty` — para el flag `monitor.ws.enabled`.
  - `org.springframework.context.annotation.Primary` — nunca usado hoy, pero sí permitido para tests.
  - `org.springframework.scheduling.TaskScheduler` + sub-paquetes (NO `scheduling.annotation.Scheduled` — ese sería smell "¿por qué el service lo invoca directamente?").
  - `jakarta.annotation.{PostConstruct, PreDestroy}` — lifecycle hooks.
  - `org.slf4j.*` — logging.

- **Permitido con justificación** (R5 Fase 7, único import de infra autorizado):
  - `org.poscompiler.monitor.infra.http.ExternalHealthProperties` — properties del probing (`@ConfigurationProperties` lives en infra para no contaminar core con anotaciones de framework).
  - `org.poscompiler.monitor.infra.http.ExternalHealthAutoConfiguration` — constante `SCHEDULER_BEAN_NAME` para el `@Qualifier` del service.

- **Permitido con justificación** (parseo pasivo de payloads de eventos):
  - `com.fasterxml.jackson.databind.{JsonNode, ObjectMapper}` — `IngestEventService` parsea payloads JSON crudos (GCS notifications, orchestrator commands, worker-messaging responses) para extraer campos como `size`, `md5Hash`, `filePath`, `acceptedCount` antes de pasar la información al `PipelineProjection` del core. Es un read-only parse (nunca se serializa), y mover la responsabilidad a un `PayloadParserPort` dedicado sería un refactor que crea 1 port + 1 adapter + 1 implementación de ~100 LOC solo para extraer `node.get("size").asLong()` — scope creep sin ganancia observable (follow-up documentado). Jackson sigue PROHIBIDO en `core/*` por `CoreNoFrameworkImportsTest`.

- **Prohibido**:
  - `java.net.http.*` (I/O HTTP → infra/http).
  - `com.google.*` (GCP SDK + Spring Cloud GCP → infra/pubsub).
  - `com.mongodb.*` + `org.bson.*` + `org.springframework.data.mongodb.*` (driver + Spring Data → infra/mongo).
  - `tools.jackson.*` (serialización HTTP → ws/, rest/).
  - `jakarta.servlet.*` (web → rest/).
  - `org.springframework.web.*` (web MVC + WebSocket → rest/, ws/).

**Alternativas descartadas**:

- "Prohibir también los stereotypes Spring" — el service no puede ser `@Service` ⇒ no se registra como bean ⇒ no funciona. Rechazado.
- "Prohibir `com.fasterxml.jackson.*` como en core" — el parseo del payload JSON de los eventos Pub/Sub (campos como `size`, `md5Hash`, `acceptedCount`) ya vive en `IngestEventService` desde Fase 4. Moverlo a un `PayloadParserPort` + adapter dedicado sería un refactor de ~100 LOC solo para `node.get("x").asLong()`. Rechazado por scope — se añade al whitelist con justificación explícita y queda documentado como follow-up.

**Trade-offs**:

- (+) Prohíbe explícitamente los imports que delatarían una regresión de capa.
- (+) El import de `infra.http.ExternalHealthProperties` queda documentado como la única excepción — un futuro refactor que elimine esta dependencia (p.ej. convirtiendo properties en record puro + converter) puede remover el whitelist entry.
- (−) Lista cerrada: si un nuevo caso legítimo aparece (p.ej. `Caffeine` cache), hay que extender el whitelist. Aceptable — es un gate que fuerza la discusión.

### D3 — Sanity check: ≥4 archivos escaneados

**Problema**: Si alguien borra el package `application/` por accidente, `Files.walk` devuelve 0 files, el regex no encuentra violaciones, el test pasa falsamente.

**Decisión**: Igual que `CoreNoFrameworkImportsTest`, **asserts `javaFiles.size() >= 4`**. Hoy hay 7 archivos (`IngestEventService`, `ProbeExternalEndpointService`, `QueryPipelineRunService`, `QueryPipelineItemService`, `QueryPipelineEventService`, `ExternalHealthRegistry`, `ExternalHealthProbingDisabledLogger`) + futuros services. Usar `4` como piso deja holgura para futuros deletes legítimos (ej. si un service se consolida en otro) sin bajar del nivel que indica el package aún tiene sentido.

**Alternativa descartada**: "`>= 7` (el conteo exacto hoy)" — frágil. Cualquier reorganización que mueva un service a otro package rompe el guard. Rechazado.

### D4 — Mantener `CoreNoFrameworkImportsTest` como está

**Problema**: ¿Aprovecho Fase 8 para refactorizar el core guard?

**Decisión**: **No**. El guard de core funciona, está probado end-to-end (ver javadoc "Robustness... was validated end-to-end by temporarily introducing a forbidden import"), y comparte estructura con el nuevo guard de application. Refactorizar los dos a un helper común sería ganar 20 LOC a cambio de un refactor adicional de un test que ya está estable. Rechazado por scope.

### D5 — Javadocs: solo editar donde el stale rompe algo

**Problema**: ¿Audito TODOS los javadocs del repo para menciones stale, o solo arreglo los que identifiqué?

**Decisión**: **Solo los 3 identificados** (`MonitorApplicationTests`, `PipelineWebSocketHandler`, `ExternalHealthProbingDisabledLogger`). Son los que:
- Mencionan nombres de clases eliminadas (`PipelineEventWriter`, `PipelineRunService`).
- Mencionan packages desaparecidos (`org.poscompiler.monitor.health`).
- Tienen `@link` que rompe la generación de javadoc (`{@link ExternalHealthProber}`).

Otros javadocs del repo pueden mencionar comportamientos de forma general sin romperse. Un audit exhaustivo (p.ej. "¿algún javadoc menciona el nombre `PipelineRunService`?") es trabajo de post-serie.

**Alternativa descartada**: "Audit exhaustivo con grep + revisar cada match manualmente". Rechazado por scope — es exactamente el tipo de scope creep que el plan maestro §9 identifica como riesgo.

### D6 — AGENTS.md: solo sección Architecture

**Problema**: ¿Reescribo AGENTS.md completa a la nueva estructura o solo la sección más vista?

**Decisión**: **Solo "Architecture (pos-entity-monitor)"**. Las otras 4 secciones ("Persistencia Mongo", "REST API", "WebSocket", "External health") describen behavior observable:

- Shape de respuestas HTTP + env vars + flags = no cambió.
- Semántica UP/DOWN/UNKNOWN del probing = no cambió.
- Pub/Sub ACK/NACK + retry policy = no cambió.
- Shape de documentos Mongo + colecciones + índices = no cambió.

Un agente que lea "Persistencia Mongo" y use los nombres de colecciones/campos para escribir código nuevo, lo que lee es correcto. Lo que SÍ cambió (p.ej. "la lógica de router por stage vive hoy en `PipelineProjection`, no en `PipelineRunService.apply`") solo importa si el agente va a MODIFICAR el proyector — y para eso leerá la sección Architecture actualizada.

**Alternativa descartada**: "Pasada completa a todas las secciones" — ~500 líneas de doc tocadas. Scope creep + riesgo de romper la fluencia del doc existente. Rechazado por D5 del user.

### D7 — Verificación activa en el `tasks.md`

**Problema**: ¿Los invariantes del plan maestro §8 se verifican con tests o solo con greps manuales?

**Decisión**: **Greps explícitos en el `tasks.md`** + 1 nuevo test (`ApplicationFrameworkWhitelistTest`). Los invariantes son:

- Capa (`core/` + `application/` no importan framework) → **tests** (`CoreNoFrameworkImportsTest` + `ApplicationFrameworkWhitelistTest`).
- Flag coupling (`MONITOR_WS_ENABLED=false` apaga 7 beans) → **grep** (contar `@ConditionalOnProperty` matches).
- YAML limpio (puro placeholders) → **grep** (buscar `SUBSCRIPTION_ID` y confirmar que son `${...}`).
- Shape de wire formats + DTOs no cambia → **tests existentes** (`PipelineChangeEventTest`, `ExternalHealthEventTest`, `PipelineMappersTest`).
- Env vars fail-fast → **test existente** (`MonitorApplicationTests` + behavior documentado en AGENTS.md).

Los greps viven en el `tasks.md` como pasos ejecutables; se corren una vez durante el apply y se registran los resultados en la sección Verificación del `proposal.md`.

**Alternativa descartada**: "Crear tests para cada invariante del plan maestro §8" — overkill. Un test que verifique que `application.yml` no contiene strings literales de subs productivas requiere parsear YAML + mapping; para 11 invariantes de verificación, el guard arquitectónico cubre los 2 más críticos y los greps de 10 segundos cubren el resto.

## Risks

### R1 — El guard de `application/*` falla en el primer run

**Riesgo**: Hoy ya hay 7 archivos en `application/`. Si cualquiera de ellos importa algo prohibido (ej. un `com.google.*` olvidado), el guard falla al correrlo por primera vez.

**Mitigación**:

- Antes de añadir el test, grep manual confirmó: 
  - `rg "import java\.net\.http" application/` → 0 matches (verificado en Fase 7).
  - `rg "import com\.(mongodb|google|fasterxml)" application/` → 0 matches (verificado en Fase 1 + reafirmado por `CoreNoFrameworkImportsTest`).
  - `rg "import org\.springframework\.(web|data\.mongodb)" application/` → 0 matches.
- El único import de `infra/*` es `ExternalHealthProperties` + `ExternalHealthAutoConfiguration`, ambos explícitamente permitidos por la whitelist (D2).
- Si el guard sorprende con un fallo, se arregla el import antes de marcar el task completo.

### R2 — Un javadoc edit se come caracteres por mi error de StrReplace

**Riesgo**: Los 3 edits de javadoc son in-place con `StrReplace`; si el patrón `old_string` no es único o incluye caracteres de escape mal, el edit puede fallar silenciosamente o modificar código no intencionado.

**Mitigación**:

- Cada `StrReplace` usa un fragmento largo de javadoc (≥2 líneas de contexto) como `old_string` para garantizar unicidad.
- Después del edit, lectura del archivo completo + grep del nuevo texto + `mvn compile` del módulo.
- Zero behavior change esperado: `mvn test` del `MonitorApplicationTests` + `PipelineWebSocketHandlerTest` + el nuevo guard sigue en verde.

### R3 — El import de `infra.http.ExternalHealthAutoConfiguration` en `application/`

**Riesgo**: `ProbeExternalEndpointService` importa `infra.http.ExternalHealthAutoConfiguration.SCHEDULER_BEAN_NAME` para el `@Qualifier` del `TaskScheduler`. Esto rompería un guard "application no importa infra" si lo redactáramos ciegamente.

**Mitigación**:

- La whitelist (D2) **permite explícitamente** este import, con comentario que apunta a R5 del design de Fase 7.
- El guard tiene 2 modos de prohibición: regex sobre patrones externos (Spring/Mongo/etc) + regex sobre `infra.*` **con excepción documentada**. El regex del guard será `import org\.poscompiler\.monitor\.infra\.(?!http\.ExternalHealth)` (negative lookahead) para permitir las 2 clases autorizadas y rechazar el resto.
- Si en el futuro un segundo import de infra se vuelve necesario, hay que:
  1. Documentar la razón en el design/tasks del change que lo introduce.
  2. Extender la whitelist en el guard (y en su javadoc).
  3. El reviewer ve que el guard cambió y pregunta por qué.

### R4 — Un AGENTS.md edit rompe la fluencia del doc

**Riesgo**: Reescribir ~50 líneas de "Architecture (pos-entity-monitor)" sin romper el resto de la sección (que tiene enlaces internos a "Persistencia Mongo", "REST API", etc.) requiere cuidado.

**Mitigación**:

- Edit en bloque: localizar el inicio de la sección Architecture + el inicio de la siguiente sección ("Persistencia Mongo") + reemplazar todo lo intermedio con el bloque nuevo.
- Preservar los sub-encabezados que las otras secciones referencian (si los hay).
- Después del edit, lectura del resultado + grep de "Persistencia Mongo" y "REST API" para confirmar que las anclas siguen funcionando.

### R5 — Los greps de verificación cuentan de más por matches en comentarios

**Riesgo**: Un `rg "@ConditionalOnProperty.*monitor\.ws\.enabled.*false"` puede matchear un comentario javadoc que CITA el conditional, no el conditional real. Esto inflaría el conteo esperado.

**Mitigación**:

- Los javadocs limpiados en D5 **ya no mencionan** el conditional (son edits de D5 que corrigen esa deuda).
- El grep incluye `@ConditionalOnProperty` como anchor (no solo el string del flag) — matches en comentarios serían anotaciones falsas (muy raras).
- Si un grep devuelve N+1 matches en vez de N, revisar manualmente ANTES de modificar el conteo esperado en el `tasks.md`.

## Follow-ups

- **Fase 8+ (opcional)**: convertir `infra.http.ExternalHealthProperties` a un record puro en core (`core.config.ExternalHealthConfig`) + converter en infra. Elimina el único import de infra en `application/*` y permite endurecer el guard a "application NO importa infra".
- **Fase 8+ (opcional)**: extraer el parseo JSON de `IngestEventService` a un `core.port.out.PayloadParserPort` + `infra.json.JacksonPayloadParserAdapter`. Elimina el whitelist de Jackson en `application/*` y permite prohibirlo tajantemente. Hoy diferido como scope creep (D2 descartada 2 — ~100 LOC solo para `node.get("x").asLong()`).
- **Fase 8+ (opcional)**: cuando el `persistence/*` legacy se elimine (si/cuando se mueva a driver nativo), extender el guard a `rest/*` y `ws/*` también (hoy toleran imports de `org.bson.types.ObjectId` para validación hex).
- **Post-serie**: audit exhaustivo de javadocs stale (grep de los nombres eliminados `PipelineEventWriter`, `PipelineRunService`, `ExternalHealthProber`, `PipelineChangeBroadcaster` concreto, `ExternalEndpointStatus` del package viejo). Fuera de scope de Fase 8.
- **Post-serie**: considerar introducir ArchUnit si el stack de guards manuales se vuelve inmantenible. Hoy con 2 guards (core + application) + 3 greps es manejable.
- **Post-serie**: `AGENTS.md` pasada completa — reescribir las secciones "Persistencia Mongo", "REST API", "WebSocket", "External health" con los nombres de clases post-refactor. Scope de 1 sesión dedicada.
- **Post-serie (si/cuando aparezca una segunda instancia del monitor)**: coordinar fan-out WS y probing externo entre instancias (R7 de los changes `add-monitor-realtime-websocket` + `add-monitor-estate-manager-healthcheck`).
