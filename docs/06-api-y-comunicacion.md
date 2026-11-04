# 6. API y Contratos de Comunicación (REST y WebSockets)

Todos los contratos documentados a continuación han sido extraídos directamente de los controladores REST (`org.poscompiler.liverflow.query.inbound.rest.*`), records de respuesta (`org.poscompiler.liverflow.query.inbound.rest.dto.*`) y manejadores WebSocket (`org.poscompiler.liverflow.realtime.*`).

---

## 6.1 Catálogo Resumen de Endpoints REST

### A. Endpoints del Monitor (`liverflow-backend` — Puerto `:8081`)

| # | Método | Ruta | Controlador | Propósito |
| :--- | :--- | :--- | :--- | :--- |
| **1** | `GET` | `/api/pipeline/domains` | `PipelineDomainsController` | Resumen de contadores de corridas agrupados por entidad (`inProgress`, `completed`, `failed`, `total`). |
| **2** | `GET` | `/api/pipeline/runs` | `PipelineRunsController` | Lista paginada de corridas con filtros opcionales (`status`, `entity`, `from`, `to`, `page`, `pageSize`). |
| **3** | `GET` | `/api/pipeline/runs/{correlationId}` | `PipelineRunsController` | Obtiene el detalle completo de una corrida (ejecutando reconciliación en vivo si es de `prices`). |
| **4** | `GET` | `/api/pipeline/runs/{correlationId}/items` | `PipelineRunsController` | Lista paginada de los ítems/lotes XML pertenecientes a una corrida. |
| **5** | `GET` | `/api/pipeline/runs/{correlationId}/items/{fileName:.+}` | `PipelineRunsController` | Detalle de un ítem/lote XML específico dentro de una corrida. |
| **6** | `GET` | `/api/pipeline/runs/{correlationId}/items/{fileName:.+}/xml` | `PipelineRunsController` | Obtiene bajo demanda el XML completo (`xmlContent`) de un lote de precios desde `priceBatches`. |
| **7** | `GET` | `/api/pipeline/runs/{correlationId}/items/{fileName:.+}/skus` | `PipelineRunsController` | Obtiene bajo demanda el desglose de precios por SKU (`epl` y `eplf`) del lote desde `prices`. |
| **8** | `GET` | `/api/pipeline/items/{fileName:.+}` | `PipelineItemsController` | Busca un ítem directamente por su `fileName` (con query param opcional `correlationId`). |
| **9** | `GET` | `/api/pipeline/events` | `PipelineEventsController` | Lista paginada de eventos crudos de Pub/Sub (exige al menos `correlationId`, `listener` o `stage`). |
| **10** | `GET` | `/api/pipeline/events/{eventId}` | `PipelineEventsController` | Obtiene el detalle íntegro de un evento por su ObjectId hexadecimal de 24 caracteres. |
| **11** | `POST` | `/api/pipeline/events/{eventId}/republish` | `PipelineEventsController` | Republicación operativa de un evento `DLQ` hacia su tópico principal de Pub/Sub. |
| **12** | `GET` | `/actuator/health` | Spring Boot Actuator | Verifica la salud operativa del contenedor de `liverflow-backend` (`{"status": "UP"}`). |

### B. Endpoints de Ingesta Manual (`entity-compiler` — Puerto `:8080`)

| # | Método | Ruta | Controlador | Propósito |
| :--- | :--- | :--- | :--- | :--- |
| **13** | `GET` | `/api/convert` | `ConversionRestController` | Devuelve la lista de entidades soportadas (`{"entities": ["commercialhierarchy", "exchangerate", "letters", "store", "user"]}`). |
| **14** | `POST` | `/api/convert/{entity}` | `ConversionRestController` | Compila el contenido plano (`text/plain`) a XML validado contra XSD y, si `?post=true`, lo envía por HTTP POST a Enactor. |

---

## 6.2 Especificación Detallada de Endpoints REST (`liverflow-backend`)

### 1. `GET /api/pipeline/domains`
- **Descripción**: Agrega los contadores de corridas en `pipelineRuns` agrupados por `entity` (`UPLOADED`, `DISPATCHED` e `IN_PROGRESS` se suman en `inProgress`; `COMPLETED` en `completed`; `PARTIAL` y `STALLED` en `failed`).
- **Parámetros**: Ninguno.
- **Response (`200 OK`) — `List<DomainSummaryResponse>`**:
```json
[
  {
    "entity": "prices",
    "inProgress": 1,
    "completed": 42,
    "failed": 2,
    "total": 45
  }
]
```

---

### 2. `GET /api/pipeline/runs`
- **Descripción**: Consulta paginada de corridas ordenada descendentemente por actividad. Si en la página devuelta existen corridas de `prices` en estado `DISPATCHED` que superaron la ventana de gracia, ejecuta la reconciliación contra `priceBatches` antes de responder.
- **Query Parameters**:
  - `status` (opcional): `UPLOADED` | `DISPATCHED` | `IN_PROGRESS` | `COMPLETED` | `PARTIAL` | `STALLED`.
  - `entity` (opcional): Nombre de la entidad (ej. `prices`, `exrates`).
  - `from` / `to` (opcional): Rango de fechas en formato ISO-8601 (`Instant`).
  - `page` (opcional, default `0`, mín `0`).
  - `pageSize` (opcional, default `25`, mín `1`, máx `200`).
- **Response (`200 OK`) — `PageResponse<PipelineRunResponse>`**:
```json
{
  "items": [
    {
      "correlationId": "b9f8e1fd-7252-40d4-942c-b9ba1e121749",
      "entity": "prices",
      "status": "COMPLETED",
      "source": {
        "bucket": "retail-ingest-bucket",
        "objectId": "prices/20261103_prices.dat",
        "generation": "1730650000123456",
        "size": 1048576,
        "md5Hash": "rL0Y20zC+Fzt72VPzMSk2A==",
        "gcsMessageId": "1234567890",
        "uploadEventId": "6727a1b2c3d4e5f6a7b8c9d0",
        "orchestratorEventId": "6727a1b3c3d4e5f6a7b8c9d1"
      },
      "chunks": [
        {
          "chunkIndex": 0,
          "totalChunkCount": 1,
          "startLine": 1,
          "endLine": 500,
          "filePath": "gs://retail-ingest-bucket/prices/20261103_prices.dat",
          "messageId": "9876543210"
        }
      ],
      "counters": {
        "expectedItems": null,
        "parsed": 5,
        "responded": 5,
        "accepted": 500,
        "dlq": 0
      },
      "uploadedAt": "2026-11-03T16:00:00Z",
      "dispatchedAt": "2026-11-03T16:00:02Z",
      "lastEventAt": "2026-11-03T16:00:15Z",
      "completedAt": "2026-11-03T16:00:15Z"
    }
  ],
  "page": 0,
  "pageSize": 25,
  "totalElements": 1,
  "totalPages": 1
}
```
- **Códigos de respuesta**: `200 OK`, `400 Bad Request` (si `status` es inválido o `from > to`).

---

### 3. `GET /api/pipeline/runs/{correlationId}`
- **Descripción**: Devuelve el objeto `PipelineRunResponse` de la corrida indicada.
- **Path Parameters**: `correlationId` (`String`).
- **Códigos de respuesta**: `200 OK`, `404 Not Found` (`PipelineRunNotFoundException`).

---

### 4. `GET /api/pipeline/runs/{correlationId}/items`
- **Descripción**: Lista paginada de ítems/lotes XML (`PipelineItemResponse`) asociados al `correlationId`.
- **Path Parameters**: `correlationId` (`String`).
- **Query Parameters**:
  - `status` (opcional): `PARSED` | `PARSED_PENDING` | `ACCEPTED` | `REJECTED`.
  - `page` (default `0`), `pageSize` (default `25`, máx `200`).
- **Response (`200 OK`) — `PageResponse<PipelineItemResponse>`**:
```json
{
  "items": [
    {
      "fileName": "price-batch-0-0.xml",
      "correlationId": "b9f8e1fd-7252-40d4-942c-b9ba1e121749",
      "entity": "prices",
      "status": "ACCEPTED",
      "parsed": {
        "messageId": "1122334455",
        "moduleName": "prices",
        "publishedAt": "2026-11-03T16:00:08Z",
        "data": {
          "batch": true,
          "itemElement": "productPrice",
          "skuCount": 100,
          "skus": ["10002345", "10002346"]
        },
        "eventId": "6727a1b8c3d4e5f6a7b8c9d2"
      },
      "responses": [
        {
          "messageId": "5544332211",
          "publishedAt": "2026-11-03T16:00:12Z",
          "acceptedCount": 100,
          "eventId": "6727a1bcc3d4e5f6a7b8c9d3"
        }
      ],
      "responseCount": 1,
      "updatedAt": "2026-11-03T16:00:12Z"
    }
  ],
  "page": 0,
  "pageSize": 25,
  "totalElements": 1,
  "totalPages": 1
}
```
- **Códigos de respuesta**: `200 OK`, `400 Bad Request`, `404 Not Found` (si la corrida no existe).

---

### 5. `GET /api/pipeline/runs/{correlationId}/items/{fileName:.+}` y `GET /api/pipeline/items/{fileName:.+}`
- **Descripción**: Devuelve un único `PipelineItemResponse` buscando por la llave compuesta `{correlationId}:{fileName}` (o por `fileName` cuando se invoca `/api/pipeline/items/{fileName}`).
- **Códigos de respuesta**: `200 OK`, `404 Not Found` (`PipelineItemNotFoundException`).

---

### 6. `GET /api/pipeline/runs/{correlationId}/items/{fileName:.+}/xml`
- **Descripción**: Consulta en modo *Read-Only* la colección `priceBatches` por `(correlationId, enactorFileName)` (con fallback a `batchKey`) y retorna el documento XML completo generado por el parser de precios.
- **Response (`200 OK`) — `PriceBatchXmlResponse`**:
```json
{
  "correlationId": "b9f8e1fd-7252-40d4-942c-b9ba1e121749",
  "enactorFileName": "price-batch-0-0.xml",
  "batchKey": "0-0",
  "chunkIndex": 0,
  "batchSeq": 0,
  "filePath": "gs://retail-ingest-bucket/prices/20261103_prices.dat",
  "skuCount": 100,
  "skus": ["10002345", "10002346"],
  "publishStatus": "PUBLISHED",
  "publishedAt": "2026-11-03T16:00:08Z",
  "xmlContent": "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Batch>...</Batch>"
}
```
- **Códigos de respuesta**: `200 OK`, `404 Not Found` (`PriceBatchXmlNotFoundException` si el lote no existe o no tiene `xmlContent`).

---

### 7. `GET /api/pipeline/runs/{correlationId}/items/{fileName:.+}/skus`
- **Descripción**: Toma la lista `skus[]` del lote y consulta la colección `prices` para devolver el detalle de precios por canal (`epl` y `eplf`) de cada SKU.
- **Response (`200 OK`) — `List<PriceSkuDetailResponse>`**:
```json
[
  {
    "sku": "10002345",
    "correlationId": "b9f8e1fd-7252-40d4-942c-b9ba1e121749",
    "active": true,
    "createdAt": "2026-11-01T10:00:00Z",
    "updatedAt": "2026-11-03T16:00:07Z",
    "epl": {
      "priceCents": 129900,
      "currencyId": "MXN",
      "startDate": "2026-11-03T06:00:00Z",
      "endDate": null,
      "priceContext": "DEFAULT",
      "revision": 3,
      "publicationState": "PUBLISHED",
      "publishedAt": "2026-11-03T16:00:08Z"
    },
    "eplf": null
  }
]
```

---

### 8. `GET /api/pipeline/events` y `GET /api/pipeline/events/{eventId}`
- **Descripción**: Consulta la bitácora `pipelineEvents`. En el listado paginado es **obligatorio enviar al menos uno** de los parámetros `correlationId`, `listener` o `stage` para garantizar lecturas indexadas. En el detalle por `{eventId}`, valida que el ID sea un hexadecimal válido de 24 caracteres.
- **Query Parameters (`/api/pipeline/events`)**: `correlationId`, `listener`, `stage` (`GCS_UPLOAD` | `ORCHESTRATOR` | `WORKER_MESSAGING_REQUEST` | `WORKER_MESSAGING_RESPONSE` | `DLQ`), `from`, `to`, `page`, `pageSize`.
- **Response (`200 OK`) — `PipelineEventResponse`** (o `PageResponse<PipelineEventResponse>`):
```json
{
  "id": "6727a200c3d4e5f6a7b8c9d9",
  "listener": "orchestrator-prices-dlq",
  "stage": "DLQ",
  "messageId": "7788990011",
  "correlationId": "b9f8e1fd-7252-40d4-942c-b9ba1e121749",
  "fileName": null,
  "moduleName": "prices",
  "attributes": {
    "CloudPubSubDeadLetterSourceDeliveryCount": "5",
    "CloudPubSubDeadLetterSourceSubscription": "prices-worker-sub",
    "CloudPubSubDeadLetterSourceSubscriptionProject": "gcp-retail-project"
  },
  "payloadRaw": "{\"correlationId\":\"b9f8e1fd-7252-40d4-942c-b9ba1e121749\",\"chunkIndex\":0,\"totalChunkCount\":1,\"startLine\":1,\"endLine\":500,\"filePath\":\"gs://retail-ingest-bucket/prices/20261103_prices.dat\"}",
  "publishTime": "2026-11-03T16:05:00Z",
  "receivedAt": "2026-11-03T16:05:01Z",
  "republishedAt": null,
  "republishedMessageId": null,
  "republishCount": 0
}
```
- **Códigos de respuesta**: `200 OK`, `400 Bad Request` (si no se envía ningún filtro primario o si `eventId` no tiene 24 caracteres hex), `404 Not Found`.

---

### 9. `POST /api/pipeline/events/{eventId}/republish`
- **Descripción**: Toma un evento con `stage == DLQ`, elimina todos los atributos `CloudPubSubDeadLetter*`, inyecta los atributos de trazabilidad `x-dlq-republished-from-event-id` y `x-dlq-republished-at`, publica el `payloadRaw` en el tópico principal mapeado para ese listener (`ORCHESTRATOR_PRICES_TOPIC_ID`), actualiza `republishCount`, `republishedAt` y `republishedMessageId` en MongoDB, emite un evento `run.updated` por WebSocket y retorna el `PipelineEventResponse` actualizado.
- **Request Body**: Vacío.
- **Códigos de respuesta**:
  - `200 OK`: Republicado con éxito (`PipelineEventResponse` con los nuevos metadatos de republicación).
  - `400 Bad Request`: Si el `eventId` no es válido, el evento no pertenece a `stage == DLQ`, su `payloadRaw` está vacío o el listener no tiene tópico de republicación configurado.
  - `404 Not Found`: Si el evento no existe en `pipelineEvents`.
  - `502 Bad Gateway`: Si GCP Pub/Sub rechaza la publicación o vence el timeout de 10 segundos (`DlqRepublishFailedException`).

---

## 6.3 Protocolo y Contratos de Eventos WebSocket (`/ws/pipeline`)

### Conexión y Suscripción (Cliente → Servidor)
El frontend abre una conexión WebSocket hacia `ws://<host>:8081/ws/pipeline` y envía mensajes JSON para suscribirse o desuscribirse de los **3 tópicos soportados**: `runs`, `items` y `external-health`.

```json
{ "type": "subscribe", "topic": "runs" }
{ "type": "subscribe", "topic": "items" }
{ "type": "subscribe", "topic": "external-health" }
```

Si un cliente envía un tópico desconocido, el servidor responde en esa sesión:
```json
{ "type": "error", "message": "unknown topic: foo" }
```

### Catálogo de Eventos Push (Servidor → Cliente)

| Tipo de Evento (`type`) | Tópico | Clase Java en `realtime.core.model` | Payload JSON Enviado al Cliente | Cuándo se Emite |
| :--- | :--- | :--- | :--- | :--- |
| **`run.created`** | `runs` | `PipelineChangeEvent` | `{"type": "run.created", "correlationId": "...", "updatedAt": "2026-11-03T16:00:02Z"}` | Cuando `IngestEventService` inserta por primera vez un documento en `pipelineRuns`. |
| **`run.updated`** | `runs` | `PipelineChangeEvent` | `{"type": "run.updated", "correlationId": "...", "updatedAt": "2026-11-03T16:00:15Z"}` | Cada vez que una corrida existente cambia de estado, recibe un chunk, actualiza contadores, se reconcilia o se republica un evento DLQ suyo. |
| **`item.updated`** | `items` | `PipelineChangeEvent` | `{"type": "item.updated", "fileName": "price-batch-0-0.xml", "correlationId": "...", "updatedAt": "2026-11-03T16:00:08Z"}` | Cuando se crea o actualiza un documento en `pipelineItems` (al parsear un XML o al recibir respuesta de Enactor). |
| **`external-health.snapshot`** | `external-health` | `ExternalHealthSnapshotEvent` | `{"type": "external-health.snapshot", "endpoints": [{"name": "estate-manager", "status": "UP", "lastCheckedAt": "...", "changedAt": "..."}]}` | Inmediatamente en el instante en que un cliente envía `{"type": "subscribe", "topic": "external-health"}`. |
| **`external-health.changed`** | `external-health` | `ExternalHealthChangedEvent` | `{"type": "external-health.changed", "name": "estate-manager", "status": "DOWN", "changedAt": "...", "lastCheckedAt": "..."}` | Solo cuando el prober detecta una transición real de estado (`UP` → `DOWN` o `DOWN` → `UP`) tras el primer chequeo de arranque. |
