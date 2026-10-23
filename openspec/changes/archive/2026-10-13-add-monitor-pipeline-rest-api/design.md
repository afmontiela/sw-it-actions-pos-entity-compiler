# Design

## Context

El `pos-entity-monitor` ya persiste todo el pipeline en Mongo (3 colecciones camelCase: `pipelineEvents`, `pipelineRuns`, `pipelineItems`) desde el change recién archivado `2026-10-13-add-monitor-pipeline-mongo-persistence`. Hoy la única forma de inspeccionar esos datos es `mongosh`, lo cual bloquea el próximo paso natural: un dashboard web que pinte la trazabilidad end-to-end de cada archivo ingerido (upload → orchestator → N parses → N responses). Este change añade **la capa HTTP read-only** que ese dashboard consumirá.

El servicio ya corre Spring Boot 4.1 en el puerto `8081`, ya expone `GET /actuator/health` desde `spring-boot-starter-actuator`, y ya tiene `spring-boot-starter-web` como dependencia transitiva (lo arrastra el actuator). También ya existen los repositorios `PipelineEventRepository`, `PipelineRunRepository`, `PipelineItemRepository` (Spring Data Mongo) que los writers usan, con los `@Document` beans mapeados a cada colección. Reutilizamos todo eso: el change es puramente aditivo (`src/main/java/org/poscompiler/monitor/rest/*`) y cero dependencias nuevas.

## Goals

- **Un endpoint por recurso lógico** del frontend (lista de runs, detalle de run, items de un run, detalle de item, eventos crudos filtrables), con shape JSON consumible directamente sin post-procesamiento.
- **Separación DTO ↔ `@Document`** desde el día 1 para que cambios internos a Mongo no filtren al contrato HTTP (ni rompan el frontend ni expongan campos no intencionales).
- **Paginación con cap duro** para evitar OOM del servidor y timeouts del browser cuando `pipelineEvents` crezca a millones de documentos.
- **CORS deshabilitado por default, configurable por env var** para soportar frontends en orígenes distintos sin tocar código (dev local vs prod detrás de reverse-proxy).
- **Zero deps nuevas, zero cambios al runtime existente** (listeners de Pub/Sub, persistencia Mongo, actuator). El change es aditivo puro.

## Non-Goals

- **Autenticación / autorización** en el servicio (se difiere a un follow-up explícito; la decisión está documentada en "Decision 1").
- **Endpoints de escritura** (DELETE para purgar runs viejos, PATCH para re-trigger, POST para forzar transición STALLED → COMPLETED). Este change es read-only; cualquier mutación va en un change separado.
- **Agregaciones estadísticas** (`GET /api/pipeline/stats` con rollups por día/entity/status). Cae en el marker 11.3 (`add-monitor-pipeline-metrics`) del change anterior.
- **WebSocket / Server-Sent Events** para push al frontend. Polling cada N segundos es suficiente para v1 y mantiene la implementación trivial.
- **Versionado explícito del path (`/api/v1/...`)**. Es una API interna de un servicio operativo; se añade versión sólo cuando aparezca una v2 incompatible.
- **OpenAPI / Swagger spec file autogenerado**. Es útil pero añadir `springdoc-openapi` requiere validar la disponibilidad en el Artifactory corporativo (histórico de bloqueos: ver `AGENTS.md`). Se difiere; si el frontend lo pide, es un follow-up barato.

## Decisions

### Decision 1 — Endpoints abiertos (sin autenticación), delegada a infra

**Elegido**: Los endpoints `/api/pipeline/**` responden sin exigir ningún header de credenciales, consistente con el `GET /actuator/health` existente. NO introducimos `spring-boot-starter-security` ni cualquier capa de auth en el código.

**Alternativas consideradas**:
- **Basic Auth con `MONITOR_API_USER` + `MONITOR_API_PASSWORD`**: patrón que ya existe en `entity-compiler` (`API_AUTH`). Rechazado para v1 porque: (a) añade `spring-boot-starter-security` + 2 env vars nuevas + manejo de secretos sin aportar seguridad real (una password compartida en un `.env` no es un modelo de identidad); (b) obliga al frontend a manejar credenciales desde el día 1 cuando aún no existe; (c) crea trabajo que será rehecho si en el futuro se migra a OIDC / corp SSO.
- **API Key por header `X-API-Key`**: más simple que Basic. Rechazado por el mismo (a) + (b) + agrega la ilusión de seguridad sin ser auditable (una key compartida es equivalente a abierto una vez filtrada).

**Trade-offs**:
- (+) Zero complejidad adicional. El change termina sin ninguna dependencia nueva.
- (+) Consistente con `/actuator/health` — el modelo mental es "el monitor es un servicio operativo que vive detrás de la VPN/reverse-proxy; infra provee el perímetro".
- (−) No hay auditoría a nivel aplicación (quién consulta qué). Para v1 esto es aceptable; para prod serio con compliance se añadirá en un follow-up `add-monitor-api-auth` con la decisión del modelo (Basic vs OIDC vs mTLS) basada en lo que el stack corporativo soporte en ese momento.
- (−) Si por error el servicio queda expuesto en Internet, cualquiera puede leer los pipelines. Mitigado documentando explícitamente en `AGENTS.md` que **el deployment DEBE restringir acceso a nivel red** (VPN/firewall/reverse-proxy con allowlist de IPs). Es la misma asunción que ya aplica al actuator hoy.

**Qué requiere este trade-off para no ser una regresión**: la nota en `AGENTS.md` tiene que ser clara ("endpoints abiertos POR DISEÑO; añadir auth en producción es responsabilidad de la capa de infra, no del binario"). Si en el futuro se añade auth, el change que lo haga debe actualizar también esa sección para evitar que el agente la contradiga.

### Decision 2 — Paginación offset/limit con envelope, no cursor-based

**Elegido**: `GET /api/pipeline/{resource}?page=N&pageSize=M` devolviendo `{items, totalCount, page, pageSize}`. Default `pageSize=50`, cap duro `pageSize=200` (configurable por env). `totalCount` refleja el conteo con los filtros aplicados.

**Alternativas consideradas**:
- **Cursor-based** con `?after=<lastId>&limit=M`: estándar en APIs de alto tráfico (GitHub, Stripe). Rechazado porque (a) este es un dashboard operativo, no una API pública; (b) el frontend necesita renderizar paginadores "1 / 2 / 3 / ... / 42" que requieren `totalCount`, lo cual cursor hace trivial de olvidar; (c) los volúmenes esperados (miles de runs, decenas de miles de items) son pequeños — un `count()` + `skip/limit` sobre un índice es sub-100ms sin problemas.
- **Sin paginación** (devolver todo): rechazado — `pipelineEvents` crece sin cota; un dump completo es un self-DoS.
- **Default `pageSize=100`** o similar: 50 es un sweet spot común para dashboards (3-4 pantallas de scroll) y mantiene la respuesta cómoda por debajo de ~50KB por página incluso con payloads XML grandes en `events`.

**Trade-offs**:
- (+) Simplicidad: `page=N&pageSize=M` es trivial para cualquier frontend.
- (+) `totalCount` permite al frontend renderizar un paginador real con conteo exacto.
- (+) Cap duro + env override protege al servidor sin impedir operaciones excepcionales (p.ej. un ingeniero exportando 1000 docs con `MONITOR_API_MAX_PAGE_SIZE=1000`).
- (−) `count()` es O(matching docs) en Mongo; para colecciones grandes esto se degrada. Mitigación: los filtros van sobre campos indexados (`correlationId`, `status`, `lastEventAt`), así que `count()` se resuelve por el índice.
- (−) Deep pagination (`page=99999`) es cara en Mongo (`skip(N*M)` escanea los N*M docs saltados). Para v1 no es problema (nadie va a paginar a profundidad en un dashboard); si se vuelve problema se añade cursor-based en un follow-up o se limita `page` al rango útil.

### Decision 3 — DTOs explícitos, nunca devolver `@Document` directo

**Elegido**: Cada endpoint retorna una clase DTO Java separada (`PipelineRunResponse`, `PipelineItemResponse`, `PipelineEventResponse`, `PageResponse<T>`). Los mappers son funciones estáticas (`PipelineRunMapper.toResponse(PipelineRun)`), sin framework (no MapStruct, no reflection).

**Alternativas consideradas**:
- **Devolver `@Document` directamente** con anotaciones Jackson para serialización: cero boilerplate inicial. Rechazado porque (a) un campo nuevo añadido al `@Document` se expone automáticamente al HTTP sin que el autor lo note — es una fuente clásica de fugas (p.ej. "añadí `secretToken` al modelo para debugging interno y se publicó por API"); (b) el shape JSON queda acoplado al mapping Mongo (ObjectId se serializa como `{$oid:"..."}` por default del driver, timestamps según el `Jackson2ObjectMapperBuilder` configurado); (c) refactors internos (renombres de campos, cambios de tipo) rompen el contrato HTTP silenciosamente.
- **Jackson `@JsonView`** para exponer subsets del `@Document`: menos boilerplate que DTOs separados pero aún deja la posibilidad de que un campo "sin view" aparezca si alguien olvida la anotación. Rechazado por el mismo motivo (a) + añade complejidad conceptual sin eliminar la clase separada en la práctica.
- **MapStruct** para generar mappers: elimina el boilerplate del mapping manual, pero requiere añadir una dependencia + annotation processor + verificar disponibilidad en Artifactory corporativo. Rechazado por ahora (son 3 mappers triviales); si crecen a 10+ se evalúa migrar.

**Trade-offs**:
- (+) El contrato HTTP es explícito y controlable: añadir un campo al `@Document` no lo expone hasta que alguien lo añada también al DTO + mapper.
- (+) Los mappers son el lugar natural para la normalización ISO-8601 UTC y el `ObjectId → hex string`.
- (+) Zero deps nuevas.
- (−) Boilerplate: cada campo del response se escribe dos veces (en el DTO y en el mapper). Es trabajo manual pero localizado y testeable sin framework.
- (−) Si el `@Document` crece a 20+ campos y la mayoría se exponen 1:1, el boilerplate puede sentirse. Si llega ese punto, re-evaluar MapStruct en un follow-up.

### Decision 4 — Exponer `pipelineEvents` por API, pero exigiendo al menos un filtro

**Elegido**: `GET /api/pipeline/events` existe pero rechaza requests sin al menos uno de `correlationId`, `listener`, `stage` con `HTTP 400`.

**Alternativas consideradas**:
- **No exponer `pipelineEvents` por REST** (dejarla sólo accesible por `mongosh`): rechazado porque la UI de trazabilidad del frontend quiere mostrar la línea de tiempo "crudo" de cada run cuando algo sale mal, y "pide a un ingeniero que te mande el output de mongosh" rompe el flujo.
- **Exponer sin filtros requeridos** (como `/runs` y `/items`): rechazado porque `pipelineEvents` es append-only sin TTL por default y crecerá linealmente con el tráfico (potencialmente millones de docs/mes). Un `GET /api/pipeline/events?page=0&pageSize=200` sin filtros ejecuta un `find().skip(0).limit(200).sort({_id:-1})` que es correcto pero muy fácilmente abusable (el frontend podría pedirlo sin querer en un refresh accidental).

**Trade-offs**:
- (+) Protege contra queries accidentales expensive-pero-permitidas en una colección que crecerá sin cota.
- (+) El filtro requerido alinea con cómo el frontend realmente la va a usar (siempre vas a eventos "de este run" o "de este listener recientes").
- (−) Un ingeniero que quiere explorar "los últimos N eventos de todos" tiene que hacerlo por `mongosh`. Aceptable — ese caso de uso es raro y el bypass está disponible.

### Decision 5 — Capa REST vive en el mismo módulo `pos-entity-monitor`, no en uno nuevo

**Elegido**: Nuevos paquetes bajo `pos-entity-monitor/src/main/java/org/poscompiler/monitor/rest/`. Mismo JAR, mismo puerto `8081`, mismo lifecycle, misma config.

**Alternativas consideradas**:
- **Nuevo módulo `pos-entity-monitor-api`**: separaría la escritura (listeners + persistencia) de la lectura (REST). Rechazado porque: (a) duplicaría el wiring de Mongo (dos `MongoClient`, dos pools de conexiones a Atlas) sin beneficio operativo; (b) obligaría a sincronizar el `.env` entre dos procesos; (c) añade un deployment más sin que exista un driver real de hacerlo (volumen, aislamiento de fallos, scaling independiente — ninguno aplica a v1).
- **Nuevo módulo para el frontend + API combinados**: fuera de scope — el frontend es un follow-up todavía no diseñado y puede vivir en su propio repo (React/TS típicamente). Mantener el monitor como "backend + API" y el frontend como consumidor externo mantiene las capas limpias.

**Trade-offs**:
- (+) Zero config nueva, zero deployment nuevo. El JAR del monitor empieza a servir `/api/pipeline/**` el día que se despliega.
- (+) Reuso directo de los repositorios Spring Data existentes.
- (−) El monitor empieza a tener dos responsabilidades (consumir Pub/Sub + servir HTTP). Aceptable porque son operacionalmente coherentes (ambas sobre la misma data).
- (−) Si en el futuro los volúmenes de REST superan los de ingest y queremos escalar la lectura separadamente, hay que extraer. Es un refactor localizado (mover paquetes `rest/` a un módulo nuevo) y no requiere decisiones arquitectónicas pendientes — se puede hacer cuando aparezca el driver.

### Decision 6 — CORS por env var `MONITOR_API_CORS_ORIGINS` (lista coma-separada), default off

**Elegido**: Se lee la env var al arranque; si está vacía o ausente, NO se añaden headers CORS (comportamiento idéntico al actuator hoy). Si está poblada, se registra un `CorsRegistration` sobre `/api/pipeline/**` que acepta exactamente esos orígenes para los métodos `GET, OPTIONS` y los headers `Content-Type`. **No tocar `/actuator/**`**.

**Alternativas consideradas**:
- **CORS permisivo `*` por default**: rechazado — expone el servicio a cualquier origen y es un hábito peligroso de dejar en producción "porque funciona en dev".
- **CORS siempre deshabilitado**: rechazado — bloquea el caso de uso principal (frontend en origen distinto). Obligar a configurar un reverse-proxy sólo para habilitar el dashboard es fricción innecesaria.
- **Lista hardcoded en `application.yml`**: rechazado — los orígenes productivos y de staging varían por entorno, forzaría builds distintos o profiles complicados.

**Trade-offs**:
- (+) Default seguro (CORS off) + override explícito por env es un patrón conservativo y familiar.
- (+) Vacío = off deja el yml con `${MONITOR_API_CORS_ORIGINS:}` sin forzar fallo-fast cuando no se configura.
- (−) Coma-separado no soporta patterns tipo `*.example.com`. Si surge el caso se migra a wildcard parsing en un follow-up (hoy es trivial, YAGNI).

## Risks

| Riesgo | Mitigación |
|---|---|
| **Deep-pagination lento** sobre `pipelineEvents` cuando crezca a millones de docs (`skip(N*M)` es O(N*M) en Mongo) | Documentado como non-goal para v1; monitoreo del p95 de latencia por endpoint en el follow-up `add-monitor-pipeline-metrics`; si pega, migrar `/events` a cursor-based (change puntual). |
| **`count()` lento** en `/runs?from=...&to=...` sin índice adecuado | Reusar los índices ya creados por el `MongoIndexInitializer` (`{status:1, lastEventAt:1}` cubre el filtro más común). Si aparece un filtro nuevo que no esté cubierto, añadir índice en el mismo change que lo introduzca. |
| **Fugas de campos sensibles** al añadir un campo al `@Document` sin querer exponerlo | Decision 3 (DTOs separados) elimina el riesgo estructural. Añadir en el checklist de review de PR: "¿añadiste campo al `@Document`? ¿quieres que salga en el DTO?". |
| **Un run con `payloadRaw` enorme** (XMLs de MBs) satura la respuesta de `/api/pipeline/events` | Cap duro de `pageSize=200` + headers de content-length visibles al cliente. Documentado — si se vuelve problema, añadir `?summary=true` que omite `payloadRaw`. |
| **Timestamp con `skewMs > 60000`** (zona upstream mal configurada) se expone al frontend como fecha "válida" aunque sea sospechosa | El DTO incluye `publishTime`, `utc` y `skewMs` cuando aplica, para que el frontend pueda renderizar un badge "⚠ zona sospechosa" si quiere. |
| **CORS mal configurado en prod** (frontend en dominio distinto no documentado al momento del deploy) | El 404-del-browser debido a CORS es fácilmente diagnosticable (DevTools). Documentar en `AGENTS.md` cómo setear `MONITOR_API_CORS_ORIGINS` y un check manual con `curl -I -H "Origin: ..." -X OPTIONS`. |

## Migration

No aplica — change puramente aditivo:
- Cero cambios de shape a las 3 colecciones Mongo.
- Cero cambios al código de listeners / persistencia.
- Cero cambios al contrato de `/actuator/health`.
- Cero changes de deployment (mismo JAR, mismo puerto).
- Los nuevos env vars (`MONITOR_API_CORS_ORIGINS`, `MONITOR_API_MAX_PAGE_SIZE`, `MONITOR_API_DEFAULT_PAGE_SIZE`) son **opcionales con defaults**; un deployment existente arranca sin tocar nada y simplemente expone los nuevos endpoints con CORS off y paginación default.

## Open Questions

Ninguna que bloquee el apply. Dos que vale la pena validar durante / después del smoke:

1. **¿El cap `pageSize=200` default es suficiente para el caso de carga histórico-máximo del dashboard?** Si el frontend quiere pintar "últimos 500 runs" en una vista, se puede subir por env o se replantea el default. Decidible una vez tengamos un wireframe.
2. **¿`totalCount` degrada perceptiblemente el latency de `/events` con filtros?** Si sí, se puede devolver `totalCount: -1` o `totalCount: null` para "unknown" y que el frontend muestre "más de N" en vez de un paginador exacto. Decidible con benchmarking post-smoke en prod.
