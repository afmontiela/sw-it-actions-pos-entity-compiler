# Proposal

## Why

La UI del monitor hoy sólo expone los campos ya proyectados por el backend (`parsed.data` del XML, `source.bucket/objectId/size/md5Hash`, `responses[*].acceptedCount`). El **payload crudo** de los 4 stages (notificación JSON de GCS, comando del orchestrator, XML emitido por el worker-parser, respuesta de la API) ya se persiste íntegro en `pipelineEvents.payloadRaw`, pero no está vinculado al run/item desde el que lógicamente pertenece — para verlo hay que ir a `/events?correlationId=...`, filtrar manualmente por stage y abrir el campo `payloadRaw` embebido en una fila de tabla. Para operaciones de negocio y debugging durante incidentes ("¿qué XML exactamente le mandamos al API? ¿qué respondió?"), esa fricción es inaceptable.

## What Changes

- **Mongo**: añadir pointers de back-reference por evento (no se duplican bytes del payload):
  - `pipelineRuns.source.uploadEventId: ObjectId` — apunta al `pipelineEvents._id` del `GCS_UPLOAD` que originó este run (equivalente lógico al `source.gcsMessageId` ya existente, pero resoluble con `findById` sin query filtrada).
  - `pipelineRuns.source.orchestratorEventId: ObjectId` — apunta al `pipelineEvents._id` del `ORCHESTRATOR` que disparó el worker-parser.
  - `pipelineItems.parsed.eventId: ObjectId` — apunta al `pipelineEvents._id` del `WORKER_MESSAGING_REQUEST` cuyo payload es el XML de este item.
  - `pipelineItems.responses[*].eventId: ObjectId` — apunta al `pipelineEvents._id` del `WORKER_MESSAGING_RESPONSE` que dio esa respuesta.
- **REST** (`pos-entity-monitor`):
  - Nuevo endpoint `GET /api/pipeline/events/{eventId}` — devuelve un único `PipelineEventResponse` por `ObjectId` (hex 24-char). `404` si no existe, `400` si el id no es un ObjectId válido. Habilita deep-linking desde la UI al payload crudo de un stage específico sin filtros.
  - `PipelineRunResponse.source` SHALL incluir `uploadEventId` y `orchestratorEventId` como strings hex (nullable; `null` cuando el evento todavía no llegó o pertenece a documentos pre-migración).
  - `PipelineItemResponse.Parsed` SHALL incluir `eventId` (nullable). `PipelineItemResponse.Response` SHALL incluir `eventId` (nullable). Mismo criterio: strings hex, `null` para datos legacy.
- **Writers backend** (`PipelineRunService`): seedear los nuevos pointers via `$setOnInsert` (consistente con el patrón ya establecido para los otros campos de `source` / `parsed`). Reentregas Pub/Sub no sobrescriben el pointer existente — gracias al dedupe por `(listener, messageId)` del `PipelineEventWriter`, el `ObjectId` que vemos la 2ª vez es el mismo que la 1ª.
- **UI** (`pos-entity-monitor-ui`):
  - Nueva ruta `/events/:eventId` — pantalla de detalle de evento con viewer de payload crudo (pretty-print condicional: `application/json`, XML, texto plano) + metadatos (`listener`, `stage`, `messageId`, `publishTime`, `attributes`, `correlationId`, `fileName`), botón "copiar" y botón "descargar como archivo". Breadcrumbs al run / item padre cuando `correlationId` / `fileName` están presentes.
  - **RunDetail (`/runs/:correlationId`)**: nuevos CTAs "Ver payload de GCS" y "Ver comando del orchestrator" en los cards de Source y Timestamps respectivamente, enlazando a `/events/{uploadEventId}` y `/events/{orchestratorEventId}` cuando el pointer está presente. Si el pointer es `null` (evento no llegado o documento legacy), el CTA se renderiza deshabilitado con tooltip "evento aún no recibido".
  - **ItemDetail (`/items/:fileName`)**: nuevo CTA "Ver XML crudo" en el card "XML parseado" enlazando a `/events/{parsed.eventId}`. Cada fila de "Responses" gana un enlace "Ver response cruda" a `/events/{response.eventId}` con el mismo fallback deshabilitado.
  - `apiSlice` (RTK Query): nuevo endpoint `getEventById(eventId)` y tipo `PipelineEventResponse` ya alineado al DTO del backend (ya existente en `src/api/types.ts`, sólo se consume en una nueva ruta).

## Capabilities

### New Capabilities

Ninguna. La capacidad "ver payload crudo" es una extensión incremental de los dos specs existentes, no una capability nueva — vive sobre el mismo contrato de documentos Mongo / endpoints REST / rutas UI.

### Modified Capabilities

- `pos-entity-monitor`: se añaden requirements para (a) los nuevos pointers en los schemas `pipelineRuns` y `pipelineItems`, (b) el nuevo endpoint `GET /api/pipeline/events/{eventId}`, (c) la extensión de los DTOs `PipelineRunResponse` / `PipelineItemResponse` con los campos `eventId`.
- `pos-entity-monitor-ui`: se añaden requirements para (a) la nueva ruta `/events/:eventId` con viewer de payload, (b) los nuevos CTAs de deep-link desde RunDetail y ItemDetail hacia la nueva ruta, con fallback deshabilitado cuando el pointer es `null`.

## Impact

- **Mongo**: cambios aditivos a 2 colecciones (`pipelineRuns`, `pipelineItems`). Sin migración forzosa — los documentos pre-cambio simplemente tienen `null` en los nuevos campos; la UI maneja el `null` con el CTA deshabilitado + tooltip. Un backfill opcional (join por `correlationId` + `stage` + `fileName`/`messageId`) se puede correr después como script ad-hoc; **NO** se incluye en este change.
- **Backend** (`pos-entity-monitor`):
  - `PipelineRun.Source` (clase anidada en `persistence/model/PipelineRun.java`): 2 nuevos campos `ObjectId` + getters/setters.
  - `PipelineItem.Parsed` y `PipelineItem.Response` (clases anidadas en `persistence/model/PipelineItem.java`): 1 nuevo campo `ObjectId` por clase + getters/setters.
  - `PipelineRunService`: 4 ramas afectadas (`applyGcsUpload`, `applyOrchestrator`, `applyWorkerMessagingRequest`, `applyWorkerMessagingResponse`) — cada una ya recibe el `PipelineEvent` persistido vía `PipelineEventWriter.append`, basta añadir `$setOnInsert("source.uploadEventId", event.getId())` / análogo para los otros.
  - `PipelineEventRepository`: ya tiene `findById(ObjectId)` por `MongoRepository<PipelineEvent, ObjectId>`; cero cambios.
  - Nuevo `GET /api/pipeline/events/{eventId}` en un controller (nuevo método en `PipelineEventsController` o nuevo controller — se decide en design). Valida que `eventId` sea un `ObjectId` válido (24 hex) o lanza `IllegalArgumentException` → `400`.
  - DTOs: `PipelineRunResponse.Source` + `PipelineItemResponse.Parsed` + `PipelineItemResponse.Response` ganan 1 campo `String eventId` cada uno; mappers (`PipelineRunMapper`, `PipelineItemMapper`) formatean `ObjectId.toHexString()`.
  - Nuevos tests: writer seedea pointers (test unitario de `PipelineRunService`), endpoint `GET /events/{id}` (test integración MVC-style con `MongoTemplate` mock siguiendo el patrón `PipelineRestTestSupport`), 404 y 400.
- **UI** (`pos-entity-monitor-ui`):
  - Nuevo archivo `src/features/events/EventDetail.tsx` + ruta registrada en `src/app/routes.tsx`.
  - Nuevos componentes compartidos: `src/components/ui/CodeBlock.tsx` (viewer con pretty-print condicional) y helpers para `copyToClipboard` + `downloadBlob`.
  - `src/api/apiSlice.ts`: nuevo `getEventById(eventId)` endpoint RTK Query (sin polling — payload crudo es inmutable, no cambia tras llegar). `src/api/types.ts` ya exporta `PipelineEventResponse`; actualizarlo para incluir los nuevos campos `eventId` en `PipelineRunResponse.Source` y `PipelineItemResponse` según el backend.
  - `RunDetail.tsx` + `ItemDetail.tsx`: 3-4 botones/links nuevos cada uno con el `Button` existente (variantes `ghost`/`secondary`).
- **Sin BREAKING changes** — todos los campos nuevos son nullable, los endpoints existentes siguen devolviendo exactamente lo que devolvían (más 1 campo opcional por documento).
- **Dependencias**: cero nuevas en Maven. En Node, el único candidato opcional sería una librería de syntax highlighting (p.ej. `shiki` o `prism-react-renderer`), pero el MVP de este change usa `<pre><code>` con pretty-print nativo (`JSON.stringify(JSON.parse(x), null, 2)` para JSON, `vkbeautify` ya es demasiado — mejor un pretty-printer de XML en ~30 líneas custom). Se evalúa en design.
