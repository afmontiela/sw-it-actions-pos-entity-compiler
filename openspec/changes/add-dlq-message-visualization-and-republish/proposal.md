# Proposal

## Why

En la infraestructura de GCP Pub/Sub ya se configuró el desvío automático de mensajes fallidos tras 5 intentos de entrega desde la suscripción principal de precios hacia un tópico Dead-Letter Queue (DLQ) y su suscripción de lectura aislada. Sin embargo, `liverflow-backend` y `liverflow-ui` todavía no consumen, persisten, correlacionan ni visualizan los mensajes que caen en la DLQ, ni ofrecen una acción para reenviarlos al tópico principal una vez resuelta la causa del fallo, obligando a realizar diagnósticos y republicaciones manuales desde la consola de GCP sin trazabilidad con la corrida (`correlationId`).

## What Changes

- **Listener de DLQ para precios en `liverflow-backend`**:
  - Registrar el listener `orchestrator-prices-dlq` en `application.yml` con suscripción obligatoria (fail-fast al arranque) vía la variable de entorno `ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID` y el handler `PricesOrchestratorDlqEventHandler`.
- **Nuevo stage `DLQ` en el modelo de dominio, proyección y persistencia**:
  - Añadir `DLQ` al enum `PipelineStage` (tanto en el núcleo de dominio como en el modelo de persistencia).
  - Extraer el `correlationId` (desde el atributo `x-correlation-id` o desde el payload JSON del mensaje original) y preservar todos los atributos inyectados por GCP Pub/Sub al desviar a DLQ (`CloudPubSubDeadLetterSourceDeliveryCount`, `CloudPubSubDeadLetterSourceSubscription`, `CloudPubSubDeadLetterSourceSubscriptionProject`, `CloudPubSubDeadLetterSourceTopicPublishTime`).
  - Persistir cada mensaje en `pipelineEvents` con `stage = DLQ` e incrementar el nuevo contador `counters.dlq` en `pipelineRuns` asociando el evento a la corrida correspondiente y notificando por WebSocket (`run.updated`).
- **Reenvío (republish) de mensajes DLQ al tópico principal**:
  - Configurar declarativamente el mapeo de listener DLQ a tópico destino en `application.yml` (`monitor.pubsub.dlq-republish-topics.orchestrator-prices-dlq: ${ORCHESTRATOR_PRICES_TOPIC_ID}`, fail-fast al arranque sin comitear nombres literales de tópicos productivos).
  - Exponer el endpoint `POST /api/pipeline/events/{eventId}/republish` que verifica que el evento exista y pertenezca al stage `DLQ`, publica el `payloadRaw` junto con los atributos originales (filtrando los atributos `CloudPubSubDeadLetter*` e inyectando trazabilidad de reenvío `x-dlq-republished-from-event-id` y `x-dlq-republished-at`) hacia el tópico principal configurado, actualiza en `pipelineEvents` los metadatos de reenvío (`republishedAt`, `republishedMessageId`, `republishCount`) y devuelve el evento actualizado.
  - Actualizar `PipelineCorsConfig` para incluir `POST` en `Access-Control-Allow-Methods` de `/api/pipeline/**`.
- **Visualización dedicada e integrada en `liverflow-ui`**:
  - **Vista dedicada `/monitoring/dlq` (`DlqDashboard`)**: Accesible desde el hub de monitoreo y la barra de navegación, lista los eventos en stage `DLQ` con filtros por `correlationId`, listener, estado de reenvío y rango de fechas, mostrando intentos de entrega (`CloudPubSubDeadLetterSourceDeliveryCount`), suscripción origen, fecha de publicación, estado de reenvío, inspección de payload/atributos y botón para reenviar al tópico principal.
  - **Integración en `RunDetail` (`/monitoring/runs/:correlationId`)**: Añadir el contador `counters.dlq` en los KPIs de la corrida, mostrar un banner de alerta cuando `counters.dlq > 0` y una sección dedicada con los mensajes DLQ asociados a ese `correlationId`, permitiendo inspeccionar su detalle y reenviarlos directamente.
  - **Soporte en `EventsExplorer` (`/monitoring/events`) y `EventDetail` (`/monitoring/events/:eventId`)**: Incorporar el stage `DLQ` y el listener `orchestrator-prices-dlq` en los selectores de filtros, badges semánticos de stage, visualización de metadatos `CloudPubSubDeadLetter*` y acción de reenvío en el detalle del evento.

## Capabilities

### New Capabilities
<!-- Ninguna capacidad raíz nueva; se extienden las capacidades existentes del monitor backend y UI. -->

### Modified Capabilities
- `pos-entity-monitor`: Registrar el listener `orchestrator-prices-dlq` (`ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID`), incorporar el stage `DLQ` en `pipelineEvents` y el contador `counters.dlq` en `pipelineRuns`, exponer `POST /api/pipeline/events/{eventId}/republish` hacia el tópico principal configurado (`ORCHESTRATOR_PRICES_TOPIC_ID`) y permitir el método `POST` en CORS para `/api/pipeline/**`.
- `pos-entity-monitor-ui`: Añadir la vista dedicada `/monitoring/dlq` para inspección y reenvío de mensajes DLQ, incorporar indicador KPI, banner de alerta y tabla de mensajes DLQ con botón de reenvío en `RunDetail` (`/monitoring/runs/:correlationId`), y habilitar el stage `DLQ`, el listener `orchestrator-prices-dlq` y la acción de reenvío en `EventsExplorer` y `EventDetail`.

## Impact

- **`liverflow-backend`**:
  - Configuración: `src/main/resources/application.yml` y `.env.example` (`ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID`, `ORCHESTRATOR_PRICES_TOPIC_ID`).
  - Ingesta y dominio: `PricesOrchestratorDlqEventHandler`, `PipelineStage` (core y persistencia), `PipelineRun` (`Counters.dlq`), `PipelineProjection`, `PipelineProjectionResult` (`DlqResult`), `IngestEventService`, `MongoPipelineRunRepositoryAdapter` (`COUNTER_FIELDS`), `PipelineEvent` / `PipelineEventDocument` (campos de auditoría de reenvío `republishedAt`, `republishedMessageId`, `republishCount`).
  - Republicación y API REST: Puerto de salida `DlqTopicPublisherPort` y adaptador Pub/Sub, caso de uso `RepublishDlqEventUseCase` / `RepublishDlqEventService`, endpoint `POST /api/pipeline/events/{eventId}/republish` en `PipelineEventsController`, DTO `PipelineEventDto` enriquecido con estado de reenvío, y `PipelineCorsConfig` (`GET, POST, OPTIONS`).
- **`liverflow-ui`**:
  - Tipos y cliente API: `src/api/types.ts` (`PipelineStage` incluye `'DLQ'`, `PipelineRunCounters.dlq`, metadatos de reenvío en `PipelineEventDto`), `src/api/pipelineApi.ts` (`useRepublishDlqEventMutation`).
  - Vistas y componentes: Nueva vista `src/features/dlq/DlqDashboard.tsx` en ruta `/monitoring/dlq` (`src/app/routes.tsx`), enlaces en `RunsDashboard.tsx` / `DomainDetailPage.tsx`, sección y alerta DLQ en `src/features/runs/RunDetail.tsx`, filtros y badges en `src/features/events/EventsFilters.tsx`, `EventsTable.tsx` y `EventDetail.tsx`.
- **Documentación**:
  - `AGENTS.md` y `liverflow-backend/.env.example` actualizados con las nuevas variables de entorno y el endpoint de republicación.
