# Design

## Context

En GCP Pub/Sub, cuando la suscripción principal de precios (`ORCHESTRATOR_PRICES_SUBSCRIPTION_ID`) falla 5 veces al procesar un mensaje (`--max-delivery-attempts=5`), Pub/Sub publica automáticamente el mensaje en el tópico Dead-Letter Queue y lo encola en la suscripción de lectura aislada (`ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID`). El mensaje recibido en la DLQ conserva íntegramente el payload y los atributos originales, e incluye atributos de diagnóstico inyectados por GCP:
- `CloudPubSubDeadLetterSourceDeliveryCount`
- `CloudPubSubDeadLetterSourceSubscription`
- `CloudPubSubDeadLetterSourceSubscriptionProject`
- `CloudPubSubDeadLetterSourceTopicPublishTime`

`liverflow-backend` está estructurado bajo arquitectura hexagonal con guardas estrictas de paquetes (`CoreNoFrameworkImportsTest`, `ApplicationFrameworkWhitelistTest`, `IngestionFeatureBoundaryTest`). Por su parte, `liverflow-ui` consume la API REST (`/api/pipeline/**`) y el canal WebSocket (`/ws/pipeline`) mediante RTK Query. Ver `proposal.md` para la motivación completa.

## Goals / Non-Goals

**Goals:**
- Consumir de forma aislada la suscripción `ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID` (fail-fast al arranque) sin bloquear el flujo principal.
- Persistir cada mensaje en `pipelineEvents` con `stage = DLQ` preservando `payloadRaw` y todos los atributos `CloudPubSubDeadLetter*`, y correlacionarlo con su `PipelineRun` incrementando `counters.dlq`.
- Permitir el reenvío (republish) manual desde el monitor hacia el tópico principal (`ORCHESTRATOR_PRICES_TOPIC_ID`) vía `POST /api/pipeline/events/{eventId}/republish`, limpiando las cabeceras `CloudPubSubDeadLetter*` y dejando trazabilidad de auditoría (`republishedAt`, `republishedMessageId`, `republishCount`).
- Proveer visualización e interacción completa en `liverflow-ui` mediante una vista dedicada (`/monitoring/dlq`), alertas y sección en `RunDetail`, y soporte en `EventsExplorer` / `EventDetail`.

**Non-Goals:**
- Reenvío automático en bucle sin intervención del operador (evita tormentas de reintentos si la causa raíz sigue activa).
- Edición del payload crudo antes de republicar (el reenvío garantiza integridad republicando el mensaje original exacto).

## Decisions

### 1. Stage `DLQ` en el dominio y listener `orchestrator-prices-dlq`

- **Decisión**: Añadir el valor `DLQ` a `org.poscompiler.liverflow.shared.core.model.PipelineStage` y `org.poscompiler.liverflow.shared.persistence.model.PipelineStage`. Crear `PricesOrchestratorDlqEventHandler` (`@Component("pricesOrchestratorDlqEventHandler")`) bajo `ingestion.inbound.orchestrator` registrado en `application.yml` como `monitor.pubsub.listeners.orchestrator-prices-dlq` con `subscription-id: ${ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID}`.
- **Extracción de correlación**: En `IngestEventService`, cuando `stage == DLQ`, se busca primero `x-correlation-id` en los atributos; si no está presente, se parsea el payload JSON buscando `correlationId` y `entity` (con fallback a `"prices"` cuando el listener es `orchestrator-prices-dlq`), reutilizando la misma estrategia resiliente del stage `ORCHESTRATOR`.
- **Alternativas consideradas**: Tratar los mensajes DLQ como un flag booleano dentro de `ORCHESTRATOR`. Se descartó porque un evento en `ORCHESTRATOR` representa un comando despachado (incrementando chunks despachados y transicionando el run a `DISPATCHED`), mientras que un evento `DLQ` representa un fallo de entrega después de N intentos que debe filtrarse y contabilizarse por separado sin duplicar chunks en el run.

### 2. Contador `counters.dlq` en `PipelineRun` respetando invariantes de MongoDB

- **Decisión**: Extender `PipelineRun.Counters` (core), `PipelineRunDocument.Counters` (persistencia) y `PipelineRunDto.Counters` (REST) con `long dlq`. En `PipelineProjectionResult`, añadir `record DlqResult(String correlationId, String entity, Instant eventTime) implements PipelineProjectionResult`.
- **Invariante Mongo (`$inc` vs `$setOnInsert`)**: En `MongoPipelineRunRepositoryAdapter`, actualizar `COUNTER_FIELDS = List.of("parsed", "accepted", "rejected", "dlq")` y en `upsertRunFromEvent` incluir `.setOnInsert("counters.dlq", 0L)`. Así, cuando `incrementRunCounter(correlationId, "dlq", eventTime, entity)` ejecuta `new Update().inc("counters.dlq", 1L)`, el loop sobre `COUNTER_FIELDS` sólo añade `.setOnInsert("counters.<field>", 0L)` para `parsed`, `accepted` y `rejected`, evitando el error code 40 de MongoDB (`Updating the path 'counters.dlq' would create a conflict at 'counters.dlq'`).
- **Retrocompatibilidad**: En `PipelineRunDocumentMapper`, si un documento preexistente en MongoDB no tiene `counters.dlq`, su tipo primitivo `long` en Java deserializa a `0L` sin requerir migración de documentos históricos.

### 3. Republicación hexagonal de eventos DLQ (`POST /api/pipeline/events/{eventId}/republish`)

- **Decisión**:
  - Configurar declarativamente en `application.yml` el mapa `monitor.pubsub.dlq-republish-topics` asociando el nombre del listener DLQ con el tópico destino:
    ```yaml
    monitor:
      pubsub:
        dlq-republish-topics:
          orchestrator-prices-dlq: ${ORCHESTRATOR_PRICES_TOPIC_ID}
    ```
  - Validar al arranque en `PubSubListenerRegistrar` (o inicializador dedicado) que ningún tópico configurado bajo `monitor.pubsub.dlq-republish-topics` sea blank.
  - Definir el puerto de salida `DlqTopicPublisherPort` en `shared.core.port.out` (núcleo puro sin imports de Spring ni GCP) con `String publish(String listener, byte[] payload, Map<String, String> attributes)`.
  - Implementar el adaptador `PubSubDlqTopicPublisherAdapter` en `shared.pubsub` utilizando `PubSubPublisherTemplate` de Spring Cloud GCP (y proveyendo un `@Bean @Primary` mock en `LiverFlowApplicationTests` donde `GcpPubSubAutoConfiguration` está excluido).
  - Al ejecutar `POST /api/pipeline/events/{eventId}/republish`:
    1. Buscar el evento por `eventId` en `pipelineEvents`. Si no existe → `404 NOT_FOUND` (`PipelineNotFoundException`).
    2. Verificar que `event.stage() == PipelineStage.DLQ`. Si no → `400 BAD_REQUEST` (`IllegalArgumentException`).
    3. Construir el mapa de atributos filtrando toda clave que empiece con `CloudPubSubDeadLetter` y añadiendo `x-dlq-republished-from-event-id = event.id()` y `x-dlq-republished-at = Instant.now().toString()`.
    4. Publicar el payload en el tópico correspondiente a `event.listener()` y obtener el `republishedMessageId`.
    5. Actualizar atómicamente el documento en `pipelineEvents` con `$inc: { republishCount: 1 }` y `$set: { republishedAt: now, republishedMessageId: msgId }`, devolviendo el `PipelineEventDto` actualizado.
  - Actualizar `PipelineCorsConfig` para permitir `GET`, `POST` y `OPTIONS` en `/api/pipeline/**`.

### 4. Experiencia de usuario en `liverflow-ui`

- **Decisión**: Cubrir los 3 puntos de entrada operativos:
  1. **Vista dedicada `/monitoring/dlq` (`DlqDashboard`)**: Tabla especializada para eventos con `stage=DLQ`, mostrando columnas específicas de DLQ (`Intentos` desde `CloudPubSubDeadLetterSourceDeliveryCount`, `Suscripción origen` desde `CloudPubSubDeadLetterSourceSubscription`, `Correlation ID` enlazado al run, `Estado de reenvío` con badge `Pendiente` / `Reenviado (N)` y botón `"Reenviar"`). Incluye filtro rápido en cliente por estado de reenvío (`Todos`, `Pendientes`, `Reenviados`) además de los filtros de servidor (`correlationId`, `listener`, `from`, `to`).
  2. **Integración en `RunDetail` (`/monitoring/runs/:correlationId`)**: Añadir KPI `"Mensajes en DLQ"` (`counters.dlq`), banner de alerta de alto contraste cuando `counters.dlq > 0`, y sección con los eventos DLQ de la corrida y botón de reenvío directo.
  3. **`EventsExplorer` y `EventDetail`**: Añadir `DLQ` al filtro de `stage`, badge rojo para `DLQ`, tarjeta destacada de metadatos Dead-Letter en `EventDetail` cuando `stage === 'DLQ'`, y botón `"Reenviar al tópico principal"`.

## Risks / Trade-offs

- **[Risk] Republicación duplicada por múltiples clicks del operador** → **Mitigation**: El botón en UI se deshabilita mientras la mutación está en vuelo (`isLoading`), muestra confirmación visual y registra `republishCount`, `republishedAt` y `republishedMessageId` en el evento para que cualquier operador vea claramente si un mensaje ya fue reenviado y cuándo.
- **[Risk] Guardas de arquitectura (`CoreNoFrameworkImportsTest`, `ApplicationFrameworkWhitelistTest`, `IngestionFeatureBoundaryTest`) fallan si se introducen clases de GCP o Spring en paquetes prohibidos** → **Mitigation**: Los puertos (`DlqTopicPublisherPort`) y modelos (`PipelineStage`, `PipelineEvent`) permanecen en `shared.core` con Java puro; el adaptador de publicación vive en `shared.pubsub` y el endpoint en `query.rest.PipelineEventsController`.
- **[Risk] `LiverFlowApplicationTests` excluye `GcpPubSubAutoConfiguration`** → **Mitigation**: Registrar un bean mock `@Primary` de `PubSubPublisherTemplate` (o `DlqTopicPublisherPort`) en `LiverFlowApplicationTests.TestConfig` y añadir las propiedades `ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID` y `ORCHESTRATOR_PRICES_TOPIC_ID` en las anotaciones `@SpringBootTest` de los tests de contexto.

## Migration Plan

1. Configurar en el entorno del monitor las variables `ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID` (ej. `serviciosretail.orchestrate-prices.sub.dlq.v1.dev.monitor1`) y `ORCHESTRATOR_PRICES_TOPIC_ID` (tópico principal de precios al que se republicará).
2. Desplegar `liverflow-backend` y verificar en el log de arranque `Started listener name=orchestrator-prices-dlq subscriptionId=...`.
3. Desplegar `liverflow-ui`. No se requiere migración de base de datos en MongoDB (los nuevos campos `counters.dlq`, `republishedAt`, `republishedMessageId` y `republishCount` son aditivos y retrocompatibles).
