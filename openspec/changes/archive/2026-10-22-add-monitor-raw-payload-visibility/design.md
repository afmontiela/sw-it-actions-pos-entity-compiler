# Design

## Context

Ver `proposal.md` — Why y Qué cambia.

Estado actual relevante (código ya en main):

- `pipelineEvents` (append-only) ya persiste `payloadRaw` íntegro por mensaje, dedupeado por `(listener, messageId)` en `PipelineEventWriter`. El `_id` es `ObjectId` autogenerado por Mongo.
- `PipelineRunService.apply(event)` enruta por `event.getStage()`. Tres de las 4 ramas (`applyOrchestrator`, `applyParserOutput`, `applyMessagingResponse`) hacen upserts no triviales; `applyGcsUpload` es log-only y delega al orchestrator la construcción del run (join por `source.gcsMessageId`).
- `PipelineEventRepository extends MongoRepository<PipelineEvent, ObjectId>` → `findById(ObjectId)` ya existe gratis; no hace falta añadir métodos custom.
- `PipelineEventResponse.id` ya expone el hex de 24 chars via `PipelineEventMapper.toResponse(...)` (shape ya probado en los tests existentes de `/api/pipeline/events`).
- La UI ya tiene un `apiSlice` RTK Query con `getRun`, `getRunItems`, `getItemByFileName`, `getEvents` (listado filtrado). Falta sólo `getEventById`.
- Los tests MVC-style del monitor usan `PipelineRestTestSupport.StubbedCollaboratorsConfig` que excluye las 3 auto-configs de Mongo + mockea `MongoTemplate` + los 3 repositorios (patrón bien establecido en `PipelineRunsControllerTest`, `PipelineItemsControllerTest`, `PipelineEventsControllerTest`).

Constrains desde `AGENTS.md`:

- Reglas de `$setOnInsert` vs `$inc`/`$push` sobre el mismo path: Mongo rechaza con error 40. El patrón ya establecido es setear el eventId por `$set` cuando se setea el objeto padre entero (`parsed`, `source`) o por `$setOnInsert` cuando el documento aún no existe. Nada nuevo aquí.
- Prefix `spring.mongodb.uri` (no `spring.data.mongodb.uri`) para la URI; no aplica directamente pero vale no romper.
- Tailwind v4: todo el theming en `src/index.css` via `@theme`; nunca hardcodear hex. Aplica al nuevo `EventDetail.tsx` + `CodeBlock.tsx`.
- Path variables con punto en el URL (`.xml`) necesitan `{var:.+}` en el backend; para `/events/{eventId}` el valor es un ObjectId hex de 24 chars (sin punto), así que no aplica el gotcha.
- `GlobalExceptionHandler` del monitor está scoped a `basePackages = "org.poscompiler.monitor.rest"` — si el `eventId` mal formado se mapea a `IllegalArgumentException`, el handler ya lo traduce a 400. Si se usa `MethodArgumentTypeMismatchException` también está cubierto. Nada que extender.

## Goals / Non-Goals

**Goals:**

- Hacer el `payloadRaw` de los 4 stages accesible desde la UI con 1 clic desde `/runs/:cid` o `/items/:fileName`.
- Sin duplicar bytes del payload: Mongo guarda el payload en `pipelineEvents` una sola vez; los pointers son `ObjectId` de 12 bytes.
- Idempotente ante reentregas de Pub/Sub — gracias a la dedup del writer, el pointer es determinístico (el 2º intento ve el mismo `pipelineEvents._id`).
- Retro-compatible: documentos legacy sobreviven sin cambios; la UI maneja `null` sin crashear.
- Sin dependencias nuevas en Maven. En Node, cero dependencias nuevas si se usa pretty-print nativo (ver decisión en §Decisiones).

**Non-Goals:**

- NO se añade autenticación al nuevo endpoint `GET /api/pipeline/events/{eventId}` — consistente con la decisión arquitectónica de que `/api/pipeline/**` es abierto (perímetro cubierto por infra). Si en el futuro se añade auth, aplicará uniformemente a los 6 endpoints de pipeline.
- NO se añade syntax highlighting avanzado (Shiki, Prism) en esta fase. Un `<pre>` monospace con pretty-print de JSON/XML es suficiente para el MVP.
- NO se backfillean los pointers en documentos pre-cambio. Un script ad-hoc de backfill (join por `correlationId` + `stage` + `fileName`/`messageId` → setear el pointer faltante) se puede correr como follow-up, pero NO es parte de este scope.
- NO se cambia el shape del `pipelineEvents` (ya tiene `payloadRaw`). Sólo los documentos de `pipelineRuns` y `pipelineItems` ganan campos nullable.
- NO se arregla el latent bug de que `source.size` / `source.md5Hash` quedan `null` cuando el upload llega DESPUÉS del orchestrator (ver Open Questions). Si se decide arreglar junto, se incorpora al scope.

## Decisions

### Decisión 1 — Pointers (ObjectId) en vez de denormalizar el payload

**Elegido**: añadir `uploadEventId`, `orchestratorEventId` en `source`; `parsed.eventId`; `responses[*].eventId`.

**Rationale**:
- El payload crudo ya existe íntegro en `pipelineEvents` (dedupeado por `(listener, messageId)`). Duplicarlo sería ≥ 2× el storage sin ganancia funcional.
- Un `ObjectId` de 12 bytes añade < 50 B por documento run/item → impacto despreciable (`pipelineRuns` tiene 1 run por upload; `pipelineItems` 1 doc por XML; incluso con 1M docs son < 50 MB extra).
- `findById(ObjectId)` es el query más barato que Mongo puede hacer: índice `_id` + hit O(1). Para la UI que resuelve 1 event-por-click, es 1 round-trip de latencia mínima.
- Alternativa denormalizada (`parsed.rawXml`, `responses[*].rawBody`, `source.rawNotification`): ahorraría 1 round-trip por clic pero duplicaría bytes, forzaría tratar la consistencia con reentregas (`$setOnInsert` sobre el payload para no sobrescribir si ya está), y mantendría 2 copias del mismo string en Mongo. Rechazada.
- Alternativa "sin cambio de esquema" (la UI resuelve el crudo con un query filtrado a `/api/pipeline/events?correlationId=X&stage=Y&fileName=Z`): funciona pero (a) requiere que el stage/fileName sean suficientes para desambiguar — para `WORKER_MESSAGING_RESPONSE` con N responses legítimas distintas no lo es, (b) hace 1 round-trip pesado (query filtrado + paginación) donde un `findById` basta. Rechazada.

### Decisión 2 — `GET /api/pipeline/events/{eventId}` en el controller existente

**Elegido**: añadir el método en `PipelineEventsController` (donde ya vive el listado filtrado).

**Rationale**:
- La capability es "ver eventos crudos"; un detalle es natural en el mismo controller. Separar sería crear fricción artificial.
- Ya hay un comentario en el controller: `// retained for future equality lookups by messageId / listener` — así que la expectativa de que el controller crece con lookups puntuales ya estaba.
- Mismo tratamiento de errores (`GlobalExceptionHandler` → 400/404) sin reconfigurar scopes.

**Alternativa considerada**: nuevo `PipelineEventDetailController`. Rechazada — fragmenta el ownership del tópico `/api/pipeline/events/**`.

### Decisión 3 — Validación del `eventId` como `ObjectId` en el controller (no en el repo)

**Elegido**: usar `@PathVariable String eventId`, validar con `ObjectId.isValid(eventId)` → si no, `throw new IllegalArgumentException("Invalid eventId: '" + eventId + "'. Expected a 24-character hex string.")`. Si válido, parsear a `ObjectId` y hacer `repository.findById(oid)`.

**Rationale**:
- `GlobalExceptionHandler` ya mapea `IllegalArgumentException` → 400 con `{error:"BAD_REQUEST", message, path}`. Reusar.
- Alternativa: declarar `@PathVariable ObjectId eventId` y dejar que Spring convierta. Rechazada porque un converter custom tendría que traducir el fallo de parsing a 400 con el mismo mensaje; añade boilerplate sin beneficio.
- `ObjectId.isValid(String)` es un método estático de `org.bson.types.ObjectId` — cero dependencias nuevas.

### Decisión 4 — Writers: `$set` sobre el blob padre vs `$set` sobre el path puntual

**Elegido**: setear el `eventId` como campo del POJO Java (`parsed.setEventId(...)`, `source.setUploadEventId(...)`, `response.setEventId(...)`) y dejar que el `$set("parsed", parsed)` / `$set("source", source)` / `$push("responses", response)` ya existentes lo persistan sin cambios al update builder.

**Rationale**:
- Para `parsed` y `source`: el código actual ya hace `.set("parsed", parsed)` y `.set("source", source)` — el blob se escribe entero. Agregar el campo al POJO basta.
- Para `responses[*]`: el `.push("responses", response)` también serializa el POJO entero, incluyendo el nuevo `eventId`.
- Idempotencia: el `event.getId()` que recibimos es el `ObjectId` persistido por el writer (que dedupea por `(listener, messageId)`). Reentregas devuelven el mismo id, así que `$set` escribe el mismo valor — no hay drift.
- Alternativa: añadir `.setOnInsert("source.uploadEventId", id)` como path separado. Rechazada por ser menos uniforme con el patrón ya establecido.

### Decisión 5 — Caso `applyGcsUpload` (reordering: upload llega después del orchestrator)

**Elegido**: en `applyGcsUpload`, además del log, hacer un `updateFirst(where("source.gcsMessageId").is(event.messageId).and("source.uploadEventId").is(null), new Update().set("source.uploadEventId", event.getId()))`. Si no matchea (el orchestrator aún no llegó), es no-op; si matchea, backfillea el pointer.

**Rationale**:
- Sin esto, un upload que llega después del orchestrator deja `uploadEventId == null` para siempre, aunque el run exista.
- El predicado `source.uploadEventId == null` evita sobrescribir en reentregas (y en el 99% feliz path donde el orchestrator ya lo seteó via `findByStageAndMessageId`).
- Scope mínimo: NO extiendo a backfill de `size`/`md5Hash`/`uploadedAt` en este change (es un bug relacionado pero preexistente, ver Open Question).

**Alternativa considerada**: dejar `applyGcsUpload` como log-only y aceptar que uploads tardíos no backfillean el pointer. Rechazada porque introduciría asimetría con `orchestratorEventId` (que siempre se setea) y confundiría a operadores leyendo la UI ("¿por qué el botón de upload está deshabilitado si el run llegó a COMPLETED?").

### Decisión 6 — UI: nueva ruta `/events/:eventId` separada del listado existente `/events`

**Elegido**: nueva ruta estática en `src/app/routes.tsx` dentro del `<AppShell>`. Componente `EventDetail.tsx` bajo `src/features/events/`.

**Rationale**:
- Alinea con el patrón ya establecido (`/runs/:correlationId` separada de `/`; `/items/:fileName+` separada de `/runs/:cid/items`).
- Deep-link compartible y bookmarkable.
- Alternativa: side-drawer/modal sobre el `RunDetail`/`ItemDetail`. Rechazada por (a) no permite deep-link, (b) la cantidad de contenido (metadata + viewer + 2 botones + breadcrumbs) ya pide una página completa.

### Decisión 7 — Pretty-print condicional sin dependencias nuevas

**Elegido**: implementar helpers simples en `src/utils/prettyPrint.ts`:
- JSON: `try { return JSON.stringify(JSON.parse(raw), null, 2); } catch { return raw; }`
- XML: pretty-printer custom (~40 líneas) que inserta newlines y 2-space indent, basado en tokenización por `<...>`. O librería `vkbeautify` sólo si el custom se demuestra frágil con los XMLs reales — se decide en implementación.
- Texto plano: devolver el string verbatim.
- Fallback cuando el pretty-print falla: devolver el string verbatim.

**Rationale**:
- Cero deps nuevas. Vite build-size no crece.
- El XML del parser es simple (sin CDATA grande, sin comentarios): un pretty-printer naïve funciona. Si en producción aparece un XML que lo rompe, se añade `vkbeautify` como follow-up (0.6 KB gzip) sin cambiar el contrato.
- Alternativa: Shiki o `prism-react-renderer` para syntax highlighting. Rechazadas por añadir > 100 KB al bundle para un MVP que sólo necesita indent.

### Decisión 8 — RTK Query: `getEventById` sin polling

**Elegido**: nuevo endpoint `getEventById(eventId): PipelineEventResponse` en `apiSlice` SIN `pollingInterval`.

**Rationale**:
- El `payloadRaw` de un evento es inmutable (append-only + dedupe). Una vez persistido, nunca cambia. Polling sería desperdicio de red.
- `refetchOnFocus` / `refetchOnReconnect` siguen cableados por `setupListeners` del store — basta para re-cargar si la pestaña vuelve del background.
- Alternativa: aplicar el polling default. Rechazada por los motivos de arriba.

### Decisión 9 — CTAs deshabilitados vs ocultos cuando `eventId == null`

**Elegido**: siempre renderizar el CTA (botón o link); deshabilitar + tooltip cuando el pointer es `null`.

**Rationale**:
- Mantiene el layout estable (no "salta" cuando llega el evento tarde).
- Comunica explícitamente al operador que la vista existe y por qué no se puede abrir todavía.
- Alternativa: no renderizar hasta que el pointer esté presente. Rechazada por crear flakiness visual durante el polling.

## Risks / Trade-offs

- **Riesgo**: migración incompleta — documentos pre-cambio tienen todos los nuevos pointers en `null`. Los operadores verán CTAs deshabilitados en runs/items históricos.
  → **Mitigación**: tooltip explicativo ("evento aún no recibido" / "evento legacy sin pointer") + nota en el `README.md`/`AGENTS.md` del módulo. Opcional: script de backfill `backfill-event-pointers.js` como follow-up.

- **Riesgo**: el `payloadRaw` del `WORKER_MESSAGING_REQUEST` puede ser un XML grande (ej. varios KB). Devolverlo en un endpoint sin paginación podría pegarle a la red en cold-starts móviles.
  → **Mitigación**: en la práctica los XMLs del parser son < 10 KB (1 item por XML, campos cortos). Si en el futuro aparece una entidad con XMLs muy grandes, se puede añadir `?maxPayloadBytes=N` al endpoint y truncar con un indicador — no en este scope.

- **Riesgo**: pretty-printer XML naïve rompe con XMLs que tienen CDATA, comentarios o whitespace significativo.
  → **Mitigación**: fallback a texto plano en cualquier excepción + log console. Se detecta rápido en QA; si pasa, se cambia a `vkbeautify`.

- **Trade-off**: añadir `eventId` a los DTOs hace crecer la respuesta de `/runs/{cid}` (+ 2 campos de 24 chars) y `/items/{fileName}` (+ 1 campo en `parsed` + 1 campo por response). Para un item con 10 responses son 240 bytes extra — despreciable para la UI, pero vale notar que el shape cambió.
  → **Mitigación**: documentado en el requirement del spec; los clients antiguos ignoran los campos extra (JSON forward-compat).

- **Trade-off** (idempotencia): si por alguna razón se cambia el `_id` de un evento (p.ej. re-insert manual tras una restauración), el pointer apunta a un `ObjectId` que ya no existe → 404 al abrir el deep-link.
  → **Mitigación**: la UI muestra `<NotFound />` con mensaje "Evento no encontrado"; no se corrompe el run/item. Caso borde operacional, no automático.

## Migration Plan

1. Deploy backend (writers + REST endpoint + DTOs). Documentos nuevos arrancan con los pointers. Documentos legacy siguen con `null` — endpoints los devuelven con `null` sin tocarlos.
2. Deploy UI (nueva ruta + CTAs). Los CTAs deshabilitados aparecen inmediatamente en runs/items legacy; los habilitados aparecen a medida que lleguen eventos nuevos.
3. (Opcional, follow-up fuera de este change): script `backfill-event-pointers` que recorre `pipelineRuns` + `pipelineItems` sin pointer y hace el join contra `pipelineEvents` por `(correlationId, stage)` o `(fileName, stage)` según corresponda, usando el `pipelineEvents._id` encontrado.

**Rollback**: revertir ambos deploys. Los `eventId` escritos en Mongo quedan como campos huérfanos (no estorban — Mongo tolera campos no mapeados en el POJO). Un re-deploy posterior los recoge sin pérdida.

## Open Questions

- **Backfill de `source.size` / `source.md5Hash` para uploads tardíos**: el `applyGcsUpload` propuesto backfillea sólo `source.uploadEventId`. ¿Extender el `updateFirst` para también parsear el JSON del upload y backfillear `size`/`md5Hash` (fixing el latent bug documentado en `AGENTS.md`)? Impacto: + 10 líneas en `applyGcsUpload` + 1-2 scenarios de test. Si se difiere, mantiene este change estrictamente scoped a "ver crudo" y la UI muestra `size: —` en runs con upload tardío (comportamiento idéntico a hoy). **Default propuesto**: diferir — este change ya cubre el síntoma principal (ver payload crudo), el bug de `size`/`md5Hash` es ortogonal.
- **Script de backfill**: ¿se incluye como tarea opcional en `tasks.md` o como follow-up aparte? **Default propuesto**: follow-up aparte — mantiene el change enfocado en la capability nueva, el backfill es operacional y puede correrse en cualquier momento después del deploy.
