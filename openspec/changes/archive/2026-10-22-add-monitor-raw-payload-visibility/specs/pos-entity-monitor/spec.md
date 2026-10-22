# Spec Delta

## ADDED Requirements

### Requirement: Pointer al evento `GCS_UPLOAD` en `pipelineRuns.source.uploadEventId`

Cada documento de `pipelineRuns` creado o actualizado por un evento de stage `GCS_UPLOAD` SHALL persistir el `_id` del `pipelineEvents` correspondiente en el campo `source.uploadEventId` (tipo `ObjectId`). El seeding SHALL hacerse via `$setOnInsert` para que una reentrega Pub/Sub (deduplicada por `(listener, messageId)` en `pipelineEvents`) nunca sobrescriba el pointer existente. El campo SHALL ser `null` cuando el evento no ha llegado todavía (join tolerante a reordering) o el documento es anterior a este cambio.

#### Scenario: Primer `GCS_UPLOAD` seedea el pointer
- **WHEN** llega el primer `GCS_UPLOAD` para `correlationId=X` y el writer lo persiste como `pipelineEvents._id=ObjectId("A")`
- **THEN** el documento `pipelineRuns` resultante tiene `source.uploadEventId == ObjectId("A")`

#### Scenario: Reentrega Pub/Sub no sobrescribe el pointer
- **WHEN** llega una reentrega del mismo `GCS_UPLOAD` (dedupeada por el writer, devuelve el mismo `pipelineEvents._id=ObjectId("A")`)
- **THEN** el `source.uploadEventId` del `pipelineRuns` permanece `ObjectId("A")` sin cambios de valor

#### Scenario: Orchestrator llega antes del upload
- **WHEN** llega un `ORCHESTRATOR` para `correlationId=X` antes que el `GCS_UPLOAD`
- **THEN** el documento `pipelineRuns` se crea con `source.uploadEventId == null`
- **AND** cuando posteriormente llega el `GCS_UPLOAD`, `source.uploadEventId` se setea al `ObjectId` del evento

#### Scenario: Documento legacy sin pointer
- **WHEN** se lee un `pipelineRuns` creado antes de este cambio
- **THEN** `source.uploadEventId` es `null` y el documento permanece válido

### Requirement: Pointer al evento `ORCHESTRATOR` en `pipelineRuns.source.orchestratorEventId`

Cada documento de `pipelineRuns` creado o actualizado por un evento de stage `ORCHESTRATOR` SHALL persistir el `_id` del `pipelineEvents` correspondiente en `source.orchestratorEventId` (tipo `ObjectId`). Mismo contrato de seeding (`$setOnInsert`), tolerancia a reordering y nullability para datos legacy que el pointer de upload.

#### Scenario: Primer `ORCHESTRATOR` seedea el pointer
- **WHEN** llega el primer `ORCHESTRATOR` para `correlationId=X` persistido como `pipelineEvents._id=ObjectId("B")`
- **THEN** el `pipelineRuns` resultante tiene `source.orchestratorEventId == ObjectId("B")`

#### Scenario: Reentrega del `ORCHESTRATOR` no sobrescribe
- **WHEN** llega una reentrega deduplicada del mismo `ORCHESTRATOR`
- **THEN** `source.orchestratorEventId` permanece `ObjectId("B")`

### Requirement: Pointer al evento del XML parseado en `pipelineItems.parsed.eventId`

Cada documento de `pipelineItems` que recibe su stage `WORKER_MESSAGING_REQUEST` SHALL persistir el `_id` del `pipelineEvents` correspondiente en `parsed.eventId` (tipo `ObjectId`). Mismo contrato de seeding, reordering y nullability (p.ej. un item en estado `PARSED_PENDING` tiene `parsed == null` → `parsed.eventId` no existe hasta que llegue el request).

#### Scenario: Item recién parseado seedea el pointer
- **WHEN** llega un `WORKER_MESSAGING_REQUEST` para `fileName=exchangeRate-abc.xml` persistido como `pipelineEvents._id=ObjectId("C")`
- **THEN** el `pipelineItems` resultante tiene `parsed.eventId == ObjectId("C")`

#### Scenario: Reentrega del request no sobrescribe
- **WHEN** llega una reentrega deduplicada del mismo request
- **THEN** `parsed.eventId` permanece `ObjectId("C")`

#### Scenario: Reordering `PARSED_PENDING` → `ACCEPTED`
- **WHEN** llega la respuesta antes que el request (`responses[]` tiene 1 entrada pero `parsed == null`)
- **THEN** `parsed.eventId` no existe en el documento
- **AND** cuando posteriormente llega el request, `parsed` se puebla y `parsed.eventId == ObjectId` del nuevo evento

### Requirement: Pointer al evento de respuesta en `pipelineItems.responses[*].eventId`

Cada elemento del array `pipelineItems.responses[]` creado por un evento de stage `WORKER_MESSAGING_RESPONSE` SHALL persistir el `_id` del `pipelineEvents` correspondiente en el campo `eventId` del elemento (tipo `ObjectId`). El `$push` del elemento SHALL incluir el `eventId`; la deduplicación de responses por `messageId` ya evita que una reentrega inserte una 2ª copia con un `eventId` distinto.

#### Scenario: Primera respuesta seedea su pointer
- **WHEN** llega una `WORKER_MESSAGING_RESPONSE` para `fileName=exchangeRate-abc.xml` persistida como `pipelineEvents._id=ObjectId("D")`
- **THEN** `pipelineItems.responses[]` contiene 1 elemento con `eventId == ObjectId("D")`

#### Scenario: Reentrega de response no inserta duplicado
- **WHEN** llega una reentrega deduplicada de la misma response (mismo `messageId`)
- **THEN** `pipelineItems.responses[]` sigue teniendo 1 elemento con `eventId == ObjectId("D")` (no se añade un segundo con un `ObjectId` nuevo)

#### Scenario: Múltiples responses legítimas distintas
- **WHEN** el downstream API publica 2 responses distintas (diferentes `messageId`) para el mismo fileName
- **THEN** `pipelineItems.responses[]` tiene 2 elementos, cada uno con su propio `eventId`

### Requirement: Detalle de un evento por `ObjectId`

El monitor SHALL exponer `GET /api/pipeline/events/{eventId}` que devuelve un único `PipelineEventResponse` (shape ya definido por el requirement existente "Listado filtrable de eventos crudos") cuyo `_id` (hex 24-char) coincida con `eventId`. SHALL responder `404` si no existe y `400` si el path variable no es un `ObjectId` válido. SHALL ser idempotente, sin paginación ni filtros.

#### Scenario: Evento existente
- **WHEN** se hace `GET /api/pipeline/events/652f4e3b1234567890abcdef` sobre un evento existente
- **THEN** la respuesta es `HTTP 200` con body del shape `PipelineEventResponse` ({id, listener, stage, messageId, correlationId, fileName, moduleName, attributes, payloadRaw, publishTime, receivedAt})
- **AND** `id` es el string hex de 24 caracteres (nunca `{$oid: "..."}`)

#### Scenario: Evento inexistente
- **WHEN** se hace `GET /api/pipeline/events/652f4e3b000000000000dead` sobre un `ObjectId` bien formado que no está en Mongo
- **THEN** la respuesta es `HTTP 404` con body `{error:"NOT_FOUND", message:"PipelineEvent not found: eventId=652f4e3b000000000000dead", path:"/api/pipeline/events/652f4e3b000000000000dead"}`

#### Scenario: ObjectId mal formado
- **WHEN** se hace `GET /api/pipeline/events/not-a-valid-oid`
- **THEN** la respuesta es `HTTP 400` con body `{error:"BAD_REQUEST", message:"<mensaje que identifica el valor inválido>", path:"/api/pipeline/events/not-a-valid-oid"}`

#### Scenario: `payloadRaw` del evento se devuelve verbatim
- **WHEN** se hace `GET /api/pipeline/events/{eventId}` sobre un evento cuyo `payloadRaw` es un XML válido
- **THEN** el campo `payloadRaw` de la respuesta contiene exactamente ese XML sin re-encode (ni escape adicional, ni re-indent, ni re-codificación de carácteres)

### Requirement: DTOs REST exponen los pointers de evento con shape estable

Los DTOs `PipelineRunResponse.Source`, `PipelineItemResponse.Parsed` y `PipelineItemResponse.Response` SHALL incluir un campo adicional `eventId` serializado como string hex de 24 caracteres cuando el pointer está presente en Mongo, o como `null` cuando no. El nombre del campo SHALL ser literal `eventId` (camelCase) en los 3 DTOs para consistencia. El tipo serializado NUNCA SHALL ser `{$oid: "..."}` ni ningún otro wrapper BSON.

#### Scenario: Run con pointers presentes
- **WHEN** se hace `GET /api/pipeline/runs/<correlationId>` sobre un run con `source.uploadEventId` y `source.orchestratorEventId` seteados
- **THEN** el JSON de la respuesta contiene `"source": { ..., "uploadEventId": "652f...", "orchestratorEventId": "652f..." }` donde los valores son strings hex de 24 caracteres

#### Scenario: Run con pointers ausentes
- **WHEN** se hace `GET /api/pipeline/runs/<correlationId>` sobre un run creado antes del cambio o cuyos eventos aún no han llegado
- **THEN** el JSON contiene `"source": { ..., "uploadEventId": null, "orchestratorEventId": null }` (los campos aparecen con valor `null`, no se omiten)

#### Scenario: Item con pointer de parsed presente
- **WHEN** se hace `GET /api/pipeline/items/<fileName>` sobre un item con `parsed.eventId` seteado y una `response.eventId` seteada
- **THEN** el JSON contiene `"parsed": { ..., "eventId": "652f..." }` y `"responses": [{ ..., "eventId": "652f..." }]`

#### Scenario: Item con `parsed == null`
- **WHEN** se hace `GET /api/pipeline/items/<fileName>` sobre un item en estado `PARSED_PENDING` (sin `parsed`)
- **THEN** el JSON contiene `"parsed": null` (igual que hoy); el campo `eventId` no se expone en una Parsed inexistente
