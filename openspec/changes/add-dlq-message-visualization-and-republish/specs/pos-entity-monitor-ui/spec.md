# Spec Delta

## ADDED Requirements

### Requirement: Vista dedicada de Dead-Letter Queue en `/monitoring/dlq`

El frontend (`liverflow-ui`) SHALL exponer la ruta `/monitoring/dlq` renderizando la vista `DlqDashboard`, accesible desde el hub de monitoreo (`RunsDashboard` y `EventsExplorer`). La vista SHALL consultar `GET /api/pipeline/events?stage=DLQ` con soporte de filtros por `correlationId`, `listener`, estado de reenvío (`ALL|PENDING|REPUBLISHED`) y rango de fechas (`from`, `to`), mostrando en cada fila la fecha de publicación, listener, `correlationId`, intentos de entrega (`CloudPubSubDeadLetterSourceDeliveryCount`), suscripción origen (`CloudPubSubDeadLetterSourceSubscription`), estado de reenvío y acciones para ver detalle o reenviar al tópico principal.

#### Scenario: Navegación y visualización de mensajes en `/monitoring/dlq`
- **WHEN** el usuario navega a `/monitoring/dlq` y existen eventos con `stage="DLQ"`
- **THEN** la vista consulta `GET /api/pipeline/events?stage=DLQ&page=0&pageSize=50`
- **AND** muestra para cada evento su `publishTime`, `listener` (`orchestrator-prices-dlq`), `correlationId` (con link a `/monitoring/runs/:correlationId`), el conteo de intentos de entrega extraído de `attributes.CloudPubSubDeadLetterSourceDeliveryCount`, la suscripción origen extraída de `attributes.CloudPubSubDeadLetterSourceSubscription`, el badge de estado (`Pendiente` o `Reenviado`) y el botón `"Reenviar"`

#### Scenario: Estado vacío cuando no hay mensajes en DLQ
- **WHEN** el usuario navega a `/monitoring/dlq` y `GET /api/pipeline/events?stage=DLQ` devuelve `items=[]`
- **THEN** la vista muestra un estado vacío informativo indicando que no hay mensajes en la Dead-Letter Queue para los filtros actuales

### Requirement: Alerta, KPI y sección de mensajes DLQ en `RunDetail`

En la vista de detalle de una corrida (`/monitoring/runs/:correlationId`), `RunDetail` SHALL mostrar un KPI para `counters.dlq` (`Mensajes en DLQ`). Cuando `counters.dlq > 0` (o existan eventos con `stage="DLQ"` para ese `correlationId`), `RunDetail` SHALL renderizar un banner de alerta advirtiendo que existen mensajes desviados a la DLQ y una sección con el listado de dichos eventos DLQ, su payload/atributos de entrega fallida y el botón para reenviarlos al tópico principal.

#### Scenario: Corrida con mensajes en DLQ muestra alerta y tabla de eventos DLQ
- **WHEN** el usuario navega a `/monitoring/runs/230ce167-abc` y el run tiene `counters.dlq = 1`
- **THEN** el KPI `"Mensajes en DLQ"` muestra `1` con estilo semántico de alerta/peligro
- **AND** se muestra un banner de alerta indicando que `1` mensaje de esta corrida cayó en la Dead-Letter Queue tras agotar sus reintentos
- **AND** la sección de eventos DLQ de la corrida lista el evento obtenido de `GET /api/pipeline/events?correlationId=230ce167-abc&stage=DLQ` con sus intentos de entrega, payload y botón `"Reenviar al tópico principal"`

#### Scenario: Corrida sin mensajes en DLQ
- **WHEN** el usuario navega a `/monitoring/runs/230ce167-abc` y el run tiene `counters.dlq = 0` (o ausente)
- **THEN** el KPI `"Mensajes en DLQ"` muestra `0` sin banner de alerta de DLQ

### Requirement: Soporte del stage `DLQ` y acción de reenvío en `EventsExplorer` y `EventDetail`

`EventsExplorer` (`/monitoring/events`) SHALL incluir `DLQ` en el selector de `stage` y `orchestrator-prices-dlq` en las sugerencias/opciones de `listener`, renderizando un badge semántico de error (`DLQ`) en la tabla de eventos. En `EventDetail` (`/monitoring/events/:eventId`), cuando el evento tenga `stage == "DLQ"`, el UI SHALL destacar los atributos `CloudPubSubDeadLetter*`, mostrar el historial/estado de reenvío (`republishCount`, `republishedAt`, `republishedMessageId`) y ofrecer el botón `"Reenviar al tópico principal"` que invoca `POST /api/pipeline/events/{eventId}/republish`.

#### Scenario: Filtrado por stage DLQ en EventsExplorer
- **WHEN** el usuario selecciona `stage = DLQ` en `/monitoring/events`
- **THEN** el UI consulta `GET /api/pipeline/events?stage=DLQ&page=0&pageSize=50` y renderiza los eventos resultantes con el badge `DLQ`

#### Scenario: Acción de reenvío desde UI actualiza el estado del evento
- **WHEN** el usuario hace click en `"Reenviar al tópico principal"` (desde `/monitoring/dlq`, `/monitoring/runs/:correlationId` o `/monitoring/events/:eventId`) y confirma la acción
- **THEN** el UI envía `POST /api/pipeline/events/{eventId}/republish`
- **AND** al recibir `HTTP 200`, actualiza el estado visual del evento a `Reenviado` mostrando `republishedAt`, `republishedMessageId` y `republishCount`, y notifica éxito al usuario
