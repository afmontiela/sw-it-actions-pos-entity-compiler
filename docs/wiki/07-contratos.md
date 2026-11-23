# 7. Contratos

Lo que el monitor espera recibir y lo que expone. Si cambias un formato, avisa a quien está del otro lado: los equipos de Servicios Retail para Pub/Sub, y la UI para REST y WebSocket.

## Pub/Sub

El monitor consume nueve suscripciones. **Cada una debe ser exclusiva del monitor.** Si compartes una suscripción con un worker, Pub/Sub reparte los mensajes entre los dos y ambos pierden datos.

| Listener | Variable de la suscripción | Qué llega | Etapa |
| :--- | :--- | :--- | :--- |
| `gcs-upload` | `GCS_UPLOAD_SUBSCRIPTION_ID` | Notificación de GCS: se subió un archivo | `GCS_UPLOAD` |
| `orchestrator-control` | `ORCHESTRATOR_CONTROL_SUBSCRIPTION_ID` | Resumen de la corrida y resultado de la cifra control | `ORCHESTRATOR_CONTROL` |
| `orchestrator-exrates` | `ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID` | Orden al parser de tipos de cambio (un mensaje por chunk) | `ORCHESTRATOR` |
| `orchestrator-prices` | `ORCHESTRATOR_PRICES_SUBSCRIPTION_ID` | Orden al parser de precios (un mensaje por chunk) | `ORCHESTRATOR` |
| `orchestrator-prices-dlq` | `ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID` | Órdenes de precios que agotaron sus reintentos | `DLQ` |
| `worker-parser-telemetry` | `WORKER_PARSER_TELEMETRY_SUBSCRIPTION_ID` | Conteo de validación de formato por chunk | `PARSER_TELEMETRY` |
| `worker-persistence` | `WORKER_PERSISTENCE_SUBSCRIPTION_ID` | Resultado de guardar en MongoDB por chunk | `WORKER_PERSISTENCE` |
| `worker-messaging-request` | `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID` | XML o lote listo para Estate Manager | `WORKER_MESSAGING_REQUEST` |
| `worker-messaging-response` | `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID` | Respuesta de Estate Manager | `WORKER_MESSAGING_RESPONSE` |

Tópicos compartidos que conocemos: `comerciounificado.serviciosretail.monitor.orchestrator.control`, `...monitor.parser.telemetry`, `...monitor.worker.persistence` y `...monitor.messaging.resp`. Los nombres reales de tópicos y suscripciones los da infraestructura y **no se guardan en el repo**; sólo van en variables de entorno.

Cada entidad tiene su propio tópico de órdenes del orchestrator (`ORCHESTRATOR_<ENTIDAD>_SUBSCRIPTION_ID`). Los tópicos de request y response son únicos para todas las entidades.

### Cómo se relacionan los mensajes

El monitor une los mensajes de una corrida con estos datos, leídos primero de los atributos y, si faltan, del JSON:

| Atributo | Respaldo en el JSON | Para qué sirve |
| :--- | :--- | :--- |
| `x-correlation-id` | `correlationId` | Identifica la corrida. Es el `_id` de `pipelineRuns`. |
| `x-file-name` | `fileName` | Identifica el XML o lote. En respuestas manda el del JSON. |
| `x-module-name` | `moduleName`, `entity` | Entidad (`exrates`, `prices`…). |
| `x-gcs-message-id` | — | Une la orden del orchestrator con la notificación de GCS. |
| `x-source-bucket`, `x-source-object-id`, `x-source-generation` | — | Archivo de origen. También sirven para unir con GCS si falta el anterior. |

Si una respuesta no trae el mismo `fileName` que su request, el monitor no puede asociarlas y el ítem se queda esperando respuesta.

### Formato de cada mensaje

Los campos que el monitor lee. Los demás se guardan en `pipelineEvents` pero no se interpretan.

**`gcs-upload`:** notificación estándar de GCS. Atributos `bucketId`, `objectId`, `objectGeneration`; del JSON, `size` y `md5Hash`.

**`orchestrator-control`**

```json
{
  "correlationId": "…",
  "entity": "prices",
  "totalChunkCount": 4,
  "filePath": "gs://bucket/ruta/archivo.dat",
  "source": {
    "type": "SAP_GCS_FILE",
    "uri": "…", "bucket": "…", "objectId": "…",
    "bigQuery": { "projectId": "…", "dataset": "…", "viewName": "…", "queryTimestamp": "…" }
  },
  "control": {
    "status": "DISPATCHED",
    "headerRaw": "…",
    "expectedRecords": 1200,
    "physicalRecords": 1200,
    "matches": true,
    "discrepancy": 0,
    "totalChunkCount": 4
  }
}
```

`source.type` es `SAP_GCS_FILE` o `BIGQUERY_VIEW`; si viene `bigQuery`, se trata como `BIGQUERY_VIEW`. `control.status` es `DISPATCHED`, `ABORTED_CONTROL_MISMATCH` o `ABORTED_INVALID_HEADER`. Cualquier `ABORTED*`, o `matches: false`, deja la corrida en `CONTROL_MISMATCH`.

**`orchestrator-<entidad>`:** una orden por chunk.

```json
{ "correlationId": "…", "entity": "prices", "chunkIndex": 0, "totalChunkCount": 4,
  "startLine": 1, "endLine": 300, "filePath": "…" }
```

**`worker-parser-telemetry`:** los contadores pueden venir en `telemetry`, en `metrics` o en la raíz.

```json
{
  "correlationId": "…", "entity": "prices", "chunkIndex": 0, "totalChunkCount": 4,
  "telemetry": {
    "expectedChunkRecords": 300, "recordsRead": 300,
    "recordsValidFormat": 298, "recordsInvalidFormat": 2, "recordsFilteredOut": 0
  },
  "errorsSample": [ { "chunkIndex": 0, "line": 17, "…": "…" } ]
}
```

Se guardan hasta 50 errores de muestra por corrida.

**`worker-persistence`**

```json
{
  "correlationId": "…", "entity": "prices", "chunkIndex": 0, "totalChunkCount": 4,
  "statePersistence": {
    "collection": "prices", "recordsEvaluated": 298,
    "recordsInserted": 10, "recordsUpdated": 5, "recordsUnchanged": 283, "recordsDbError": 0
  },
  "batchPersistence": {
    "collection": "priceBatches", "recordsToEmit": 15, "batchesSaved": 1,
    "batches": [ { "chunkIndex": 0, "batchSeq": 0, "batchKey": "…", "fileName": "price-batch-0-0.xml", "recordCount": 15 } ]
  }
}
```

**`worker-messaging-request`:** el cuerpo es el XML que irá a Estate Manager, con `x-correlation-id`, `x-file-name` y `x-module-name` en atributos. El monitor saca un resumen plano del XML (en lotes `<Batch>`, la lista de SKU) y **no guarda el XML**. En precios, el XML se consulta después en `priceBatches`.

**`worker-messaging-response`:** JSON con la respuesta de Estate Manager. El monitor la clasifica así:

| Resultado | Regla |
| :--- | :--- |
| Rechazada | `statusCode` o `httpStatus` ≥ 400, o `status` contiene `ERROR` o `FAIL`, o es `REJECTED`. |
| Aceptada | No rechazada, y `statusCode` 2xx o `status` igual a `OK`, `SUCCESS` o `ACCEPTED`. |

En lotes también se lee `acceptedCount`, en la raíz o dentro de `responseBody`.

**`orchestrator-prices-dlq`:** la orden original con los atributos `CloudPubSubDeadLetter*` que agrega Pub/Sub.

### Reenvío desde la DLQ

`POST /api/pipeline/events/{eventId}/republish` publica el payload del evento DLQ en el tópico configurado en `monitor.pubsub.dlq-republish-topics.<listener>` (hoy `ORCHESTRATOR_PRICES_TOPIC_ID`). Quita los atributos `CloudPubSubDeadLetter*` y agrega `x-dlq-republished-from-event-id` y `x-dlq-republished-at`. La cuenta de servicio necesita `roles/pubsub.publisher` en ese tópico.

## REST del monitor

Base: `http://<host>:8081/api/pipeline`. Sin autenticación; el acceso se restringe por red.

| Método y ruta | Parámetros | Respuesta |
| :--- | :--- | :--- |
| `GET /domains` | — | Lista de dominios con entidades, endpoints externos y contadores. |
| `GET /runs` | `status`, `entity`, `from`, `to`, `page`, `pageSize` | Página de corridas, más recientes primero (`lastEventAt`). |
| `GET /runs/{correlationId}` | — | Corrida. |
| `GET /runs/{correlationId}/items` | `status`, `page`, `pageSize` | Página de ítems de la corrida. |
| `GET /runs/{correlationId}/items/{fileName}` | — | Ítem de esa corrida. |
| `GET /runs/{correlationId}/items/{fileName}/xml` | — | XML del lote, leído de `priceBatches`. |
| `GET /runs/{correlationId}/items/{fileName}/skus` | — | Precios por SKU del lote, leídos de `prices`. |
| `GET /items/{fileName}` | `correlationId` (opcional, para desambiguar) | Ítem. |
| `GET /events` | `correlationId`, `listener`, `stage`, `from`, `to`, `page`, `pageSize` | Página de eventos en orden de `publishTime`. **Requiere al menos uno de** `correlationId`, `listener`, `stage`. |
| `GET /events/{eventId}` | — | Evento con su `payloadRaw`. `eventId` es un `ObjectId` de 24 caracteres hex. |
| `POST /events/{eventId}/republish` | — | Evento con `republishedAt`, `republishedMessageId`, `republishCount`. Sólo para eventos `DLQ`. |

- Las listas usan el mismo sobre: `{ "items": [...], "totalCount": 123, "page": 0, "pageSize": 50 }`. `page` empieza en 0; `pageSize` por defecto 50, máximo 200.
- Fechas en ISO-8601 UTC con `Z`, tanto en parámetros como en respuestas.
- `{fileName:.+}` en Spring evita que se corte la extensión `.xml`.

Errores:

```json
{ "error": "NOT_FOUND", "message": "…", "path": "/api/pipeline/runs/xyz" }
```

| Código | `error` | Cuándo |
| :--- | :--- | :--- |
| 400 | `BAD_REQUEST` | Parámetro inválido, `/events` sin filtro, `eventId` mal formado, reenvío de un evento que no es DLQ. |
| 404 | `NOT_FOUND` | No existe. |
| 500 | `INTERNAL_ERROR` | Cualquier otro error. El detalle sólo queda en el log. |

CORS: apagado por defecto. `MONITOR_API_CORS_ORIGINS` habilita `GET`, `POST` y `OPTIONS` sólo en `/api/pipeline/**`.

## WebSocket del monitor

`ws://<host>:8081/ws/pipeline`. WebSocket puro con mensajes JSON. Los avisos **no traen datos**: indican qué cambió para que la UI lo vuelva a pedir por REST.

Del cliente al servidor:

```json
{ "type": "subscribe",   "topic": "runs" }
{ "type": "unsubscribe", "topic": "items" }
```

Temas: `runs`, `items`, `external-health`.

Del servidor al cliente:

| `type` | Tema | Campos |
| :--- | :--- | :--- |
| `run.created` | `runs` | `correlationId`, `updatedAt` |
| `run.updated` | `runs` | `correlationId`, `updatedAt` |
| `item.updated` | `items` | `fileName`, `correlationId`, `updatedAt` |
| `external-health.snapshot` | `external-health` | `endpoints: [{ name, status, lastCheckedAt, changedAt }]`. Se envía justo al suscribirse. |
| `external-health.changed` | `external-health` | `name`, `status` (`UP`/`DOWN`), `changedAt`, `lastCheckedAt` |
| `error` | — | `message`, por ejemplo `unknown topic: X`. La conexión sigue abierta. |

Los campos nulos se omiten. Un mensaje que no se puede leer se ignora y queda un WARN en el log; nunca se cierra la sesión por eso.

El handshake valida `Origin` contra `MONITOR_API_CORS_ORIGINS` (vacío = cualquiera; si no está en la lista, 403).

## REST del entity-compiler

Ver [entity-compiler](06-entity-compiler.md#rest).
