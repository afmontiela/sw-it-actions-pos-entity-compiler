# Spec Delta

## ADDED Requirements

### Requirement: Pantalla de detalle de evento con viewer de payload crudo

El sistema SHALL exponer una ruta `/events/:eventId` que consume `GET /api/pipeline/events/{eventId}` y renderiza el detalle completo de un `PipelineEventResponse`: metadatos (`listener`, `stage`, `messageId`, `publishTime`, `receivedAt`, `correlationId`, `fileName`, `moduleName`, `attributes`) + viewer del `payloadRaw` con pretty-print condicional según el stage (JSON para `GCS_UPLOAD` / `ORCHESTRATOR` / `WORKER_MESSAGING_RESPONSE`, XML para `WORKER_MESSAGING_REQUEST`) y fallback a texto plano cuando el pretty-print falla. SHALL ofrecer botones "copiar al portapapeles" y "descargar como archivo" sobre el payload. SHALL mostrar breadcrumbs al run padre (si `correlationId` presente) y al item padre (si `fileName` presente).

#### Scenario: Evento JSON (upload de GCS) se muestra pretty-print
- **WHEN** el usuario abre `/events/<id>` donde el evento tiene `stage=GCS_UPLOAD` y `payloadRaw` es un JSON válido
- **THEN** el viewer muestra el JSON indentado (2 espacios) con los campos legibles línea por línea
- **AND** una fila de metadatos muestra `stage: GCS_UPLOAD`, `listener: gcs-upload`, `messageId`, `publishTime`

#### Scenario: Evento XML (request de parser) se muestra pretty-print
- **WHEN** el usuario abre `/events/<id>` donde el evento tiene `stage=WORKER_MESSAGING_REQUEST` y `payloadRaw` es un XML válido
- **THEN** el viewer muestra el XML indentado con los tags abiertos/cerrados alineados verticalmente
- **AND** las entidades XML (`&amp;`, `&lt;`, `&gt;`) se preservan sin escape adicional en la UI

#### Scenario: Payload malformado cae a texto plano
- **WHEN** el usuario abre `/events/<id>` donde `payloadRaw` empieza con `0x` (fallback hex del `PubSubIncomingMessage` ante bytes no-UTF-8) o es un JSON/XML inválido
- **THEN** el viewer muestra el string verbatim (sin intentar pretty-print)
- **AND** NO se muestra un stacktrace ni crash de la UI

#### Scenario: Botón copiar
- **WHEN** el usuario hace clic en "Copiar"
- **THEN** el `payloadRaw` completo (verbatim, sin pretty-print aplicado) se escribe al portapapeles via `navigator.clipboard.writeText`
- **AND** la UI muestra un toast/feedback visual momentáneo "Copiado"

#### Scenario: Botón descargar
- **WHEN** el usuario hace clic en "Descargar"
- **THEN** se dispara una descarga de un archivo cuyo nombre sigue el patrón `event-<messageId>.<ext>` donde `<ext>` es `json` / `xml` / `txt` según el stage
- **AND** el contenido del archivo es el `payloadRaw` verbatim

#### Scenario: Breadcrumbs al run padre
- **WHEN** el evento tiene `correlationId` presente
- **THEN** la UI muestra un link "← Run <correlationId>" que navega a `/runs/<correlationId>` al hacer clic

#### Scenario: Breadcrumbs al item padre
- **WHEN** el evento tiene `fileName` presente (típicamente stage `WORKER_MESSAGING_REQUEST` o `WORKER_MESSAGING_RESPONSE`)
- **THEN** la UI muestra un link adicional "Item <fileName>" que navega a `/items/<fileName>`

#### Scenario: Evento inexistente
- **WHEN** el usuario abre `/events/<id>` donde el id no está en Mongo (backend responde 404)
- **THEN** la UI muestra la pantalla `<NotFound />` dedicada con mensaje "Evento no encontrado" y link al dashboard

#### Scenario: ObjectId inválido en la URL
- **WHEN** el usuario abre `/events/not-a-valid-oid` (backend responde 400)
- **THEN** la UI muestra el `ErrorBanner` inline con el `message` del backend sin crashear ni redirigir

### Requirement: Deep-link al payload crudo desde el detalle de run

La pantalla `/runs/:correlationId` SHALL ofrecer CTAs visibles para abrir el detalle del evento crudo correspondiente a los stages `GCS_UPLOAD` y `ORCHESTRATOR` del run. Los CTAs SHALL enlazar a `/events/<run.source.uploadEventId>` y `/events/<run.source.orchestratorEventId>` respectivamente. Cuando el pointer está ausente (`null` — evento no llegado o documento legacy), el CTA SHALL renderizarse deshabilitado con un tooltip explicativo, nunca ocultado.

#### Scenario: Ambos pointers presentes
- **WHEN** el usuario abre `/runs/<cid>` sobre un run con `source.uploadEventId` y `source.orchestratorEventId` seteados
- **THEN** aparece un botón "Ver payload de GCS" en el card "Source" habilitado y navega a `/events/<uploadEventId>` al hacer clic
- **AND** aparece un botón "Ver comando del orchestrator" habilitado y navega a `/events/<orchestratorEventId>` al hacer clic

#### Scenario: Pointer de upload ausente
- **WHEN** el usuario abre `/runs/<cid>` sobre un run cuyo `source.uploadEventId == null`
- **THEN** el botón "Ver payload de GCS" aparece visible pero deshabilitado
- **AND** el tooltip del botón explica "Evento aún no recibido" (o equivalente)

#### Scenario: Pointer de orchestrator ausente
- **WHEN** el usuario abre `/runs/<cid>` sobre un run cuyo `source.orchestratorEventId == null`
- **THEN** el botón "Ver comando del orchestrator" aparece visible pero deshabilitado con el mismo tratamiento

### Requirement: Deep-link al payload crudo desde el detalle de item

La pantalla `/items/:fileName` SHALL ofrecer un CTA en el card "XML parseado" para abrir el detalle del evento `WORKER_MESSAGING_REQUEST` cuyo payload es el XML del item. Cada fila del card "Responses" SHALL incluir un CTA/link para abrir el detalle del evento `WORKER_MESSAGING_RESPONSE` correspondiente. Mismo fallback de "deshabilitado + tooltip" cuando el `eventId` es `null`.

#### Scenario: Item con `parsed.eventId` presente
- **WHEN** el usuario abre `/items/<fileName>` sobre un item con `parsed.eventId` seteado
- **THEN** el card "XML parseado" muestra un CTA "Ver XML crudo" habilitado
- **AND** al hacer clic navega a `/events/<parsed.eventId>`

#### Scenario: Item con `parsed == null` (estado `PARSED_PENDING`)
- **WHEN** el usuario abre `/items/<fileName>` sobre un item en estado `PARSED_PENDING` (sin `parsed`)
- **THEN** el card "XML parseado" sigue mostrando el empty-state existente ("El worker-parser todavía no ha publicado este XML.")
- **AND** NO se renderiza ningún CTA de deep-link (porque no hay `parsed` del cual tomar `eventId`)

#### Scenario: Response con `eventId` presente
- **WHEN** el usuario abre `/items/<fileName>` sobre un item con `responses[*].eventId` seteado en al menos una entrada
- **THEN** cada fila con `eventId` presente muestra un link "Ver response cruda" que navega a `/events/<eventId>` al hacer clic

#### Scenario: Response con `eventId` ausente (datos legacy)
- **WHEN** el usuario abre `/items/<fileName>` sobre un item donde algún `responses[*].eventId == null`
- **THEN** la fila correspondiente muestra el link deshabilitado con tooltip "evento legacy sin pointer"
- **AND** la fila sigue mostrando el resto de los campos (`messageId`, `publishedAt`, `acceptedCount`) sin cambios
