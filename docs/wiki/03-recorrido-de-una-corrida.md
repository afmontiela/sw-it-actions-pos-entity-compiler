# 3. Recorrido de una corrida

Una **corrida** (`pipelineRun`) es el viaje de un archivo, o de una lectura de vista BigQuery, por todo Servicios Retail. La identifica el `correlationId` que genera el orquestador. Esta página sigue una corrida de precios de principio a fin y explica qué registra el monitor en cada paso.

## Las ocho etapas

Cada listener del monitor clasifica sus mensajes en una etapa (`PipelineStage`). El orden refleja el flujo:

| # | Etapa | Listener | Quién publica | Frecuencia |
| :--- | :--- | :--- | :--- | :--- |
| 1 | `GCS_UPLOAD` | `gcs-upload` | GCS (notificación nativa del bucket) | 1 por archivo |
| 2 | `ORCHESTRATOR_CONTROL` | `orchestrator-control` | Orchestrator | 1 por corrida |
| 3 | `ORCHESTRATOR` | `orchestrator-exrates`, `orchestrator-prices` | Orchestrator | 1 por chunk |
| 4 | `PARSER_TELEMETRY` | `worker-parser-telemetry` | Worker-parser | 1 por chunk |
| 5 | `WORKER_PERSISTENCE` | `worker-persistence` | Worker-parser | 1 por chunk |
| 6 | `WORKER_MESSAGING_REQUEST` | `worker-messaging-request` | Worker-parser | 1 por XML o lote |
| 7 | `WORKER_MESSAGING_RESPONSE` | `worker-messaging-response` | Worker-messaging | 1 por respuesta de Enactor |
| — | `DLQ` | `orchestrator-prices-dlq` | Pub/Sub, al agotar reintentos | Sólo si algo falla |

## Paso a paso

```mermaid
sequenceDiagram
    autonumber
    participant GCS as Bucket GCS
    participant ORCH as Orchestrator
    participant PARSER as Worker-parser
    participant MSG as Worker-messaging
    participant EM as Estate Manager
    participant MON as liverflow-backend
    participant UI as liverflow-ui

    GCS->>MON: notificación de upload (bucket, objectId, size, md5)
    Note over MON: guarda el evento; aún no hay corrida
    ORCH->>MON: control: cifra de control + origen + nº de chunks
    Note over MON: crea la corrida (DISPATCHED)<br/>o CONTROL_MISMATCH si no cuadra
    ORCH->>MON: comando por chunk (chunkIndex, líneas, filePath)
    Note over MON: agrega el chunk a chunks[]
    PARSER->>MON: telemetría del chunk (válidos, inválidos, muestra de errores)
    PARSER->>MON: persistencia del chunk (insertados, actualizados, sin cambios, lotes)
    Note over MON: corrida IN_PROGRESS; acumula por chunk
    PARSER->>MSG: XML / lote
    PARSER->>MON: (copia) XML / lote
    Note over MON: crea el ítem PARSED; parsed + 1
    MSG->>EM: POST XML
    EM-->>MSG: respuesta
    MSG->>MON: respuesta (fileName, status, acceptedCount)
    Note over MON: ítem ACCEPTED / REJECTED; responded + 1<br/>evalúa si la corrida cerró
    MON-->>UI: aviso por WebSocket en cada cambio
```

### 1. Upload a GCS

Cuando cae un archivo, por ejemplo `prices/20261103.dat`, GCS publica una notificación con `bucketId`, `objectId`, tamaño y MD5. **Todavía no existe `correlationId`**, así que el monitor sólo guarda el evento. Si la corrida ya existe (el orquestador llegó primero), le completa `source.size`, `source.md5Hash` y `source.uploadEventId`, buscándola por el id del mensaje de GCS o, si no, por bucket y objectId.

Las corridas que salen de una vista de BigQuery no tienen esta etapa.

### 2. Control del orquestador

El orquestador lee la cabecera `[n]` del archivo SAP (o hace `COUNT(*)` sobre la vista), cuenta las líneas reales y publica **un** evento por corrida con:

- `source`: `SAP_GCS_FILE` o `BIGQUERY_VIEW`, con sus datos.
- `control`: `headerRaw`, `expectedRecords`, `physicalRecords`, `matches`, `discrepancy`, `status` y `totalChunkCount`.

El monitor crea la corrida en `DISPATCHED` y fija `counters.expectedItems = physicalRecords`. Si `status` empieza con `ABORTED` (`ABORTED_CONTROL_MISMATCH`, `ABORTED_INVALID_HEADER`) o `matches` es `false`, la corrida pasa a **`CONTROL_MISMATCH`** y se queda ahí: el orquestador no despachó nada.

### 3. Comando por chunk

El orquestador parte el archivo en bloques de líneas y publica un comando por bloque en el tópico de la entidad. El monitor agrega el chunk a `chunks[]` (sin duplicar si se reentrega) y, si el control aún no llegó, suma `endLine - startLine + 1` a `expectedItems` de forma provisional. Cuando llega el control, su `physicalRecords` sustituye ese valor.

Si el bucket u objectId no vienen en atributos, se sacan del `filePath` (`gs://bucket/objeto`). La entidad se infiere del `objectId` o del nombre del listener.

### 4. Telemetría del parser

Por cada chunk, el parser valida el formato en memoria y publica cuántos registros leyó, cuántos son válidos, inválidos y filtrados, más una muestra de errores (`errorsSample`). El monitor acumula estos números en `run.parserTelemetry`, registrando qué `chunkIndex` ya procesó para no sumar dos veces un mismo chunk. La muestra se limita a 50 errores por corrida.

### 5. Persistencia del worker

Después de validar, el parser compara contra su MongoDB y publica, por chunk, cuántos registros insertó, actualizó, dejó igual o fallaron, y cuántos lotes XML guardó (`batchesSaved`, con la lista de lotes). El monitor acumula en `run.workerPersistence`.

Esto es lo que permite cerrar una corrida "sin cambios": si todos los chunks reportan `batchesSaved = 0`, no saldrá ningún XML hacia Enactor y no hay nada más que esperar.

### 6. XML o lote hacia worker-messaging

Por cada XML (o lote `<Batch>` en precios), el parser publica en el tópico request con los atributos `x-correlation-id`, `x-file-name` y `x-module-name`. El monitor:

- Guarda el evento **sin el XML** (`payloadRaw = null`) para no duplicar megabytes; en precios, el XML se lee bajo demanda de `priceBatches`.
- Parsea el XML en memoria (DTD deshabilitado) y extrae un resumen: campos clave/valor de un XML individual, o el conteo y la lista de SKUs de un lote.
- Crea el ítem `"{correlationId}:{fileName}"` en estado `PARSED` y suma `counters.parsed`.

### 7. Respuesta de Enactor

Worker-messaging hace el `POST` a Estate Manager y publica el resultado. El monitor:

- Toma el `fileName` del cuerpo JSON si viene ahí; si no, del atributo `x-file-name`. **Si no coincide con el nombre del XML enviado, la respuesta no se puede unir a su ítem** y ese ítem se queda esperando.
- Extrae `acceptedCount` de tres formas posibles de payload (objeto, arreglo o envoltura con `responseBody`).
- Agrega la respuesta a `responses[]` del ítem (sin duplicar por `messageId`), lo marca `ACCEPTED` o `REJECTED` y suma `counters.responded` y `counters.accepted`.
- Evalúa si la corrida terminó (reglas abajo).

### DLQ

Si el worker-parser no logra procesar un comando tras `max-delivery-attempts`, Pub/Sub lo manda al tópico DLQ con atributos `CloudPubSubDeadLetter*`. El monitor guarda el mensaje completo, suma `counters.dlq` y la UI muestra una alerta en la corrida. Un operador puede reenviarlo al tópico principal desde la bandeja DLQ; el evento queda marcado con `republishedAt`, `republishedMessageId` y `republishCount`.

Hoy sólo existe DLQ para `prices`.

## Estados de la corrida

```mermaid
stateDiagram-v2
    [*] --> DISPATCHED: control OK o primer chunk
    [*] --> CONTROL_MISMATCH: control abortado
    DISPATCHED --> CONTROL_MISMATCH: llega control abortado
    DISPATCHED --> IN_PROGRESS: telemetría, persistencia o primer XML
    DISPATCHED --> COMPLETED: precios sin lotes (reconciliación al consultar)
    IN_PROGRESS --> COMPLETED: todo respondido y aceptado
    IN_PROGRESS --> PARTIAL: respondido con rechazos o errores
    COMPLETED --> IN_PROGRESS: llega un XML nuevo sin respuesta
    PARTIAL --> IN_PROGRESS: llega un XML nuevo sin respuesta
    CONTROL_MISMATCH --> [*]
```

| Estado | Significado |
| :--- | :--- |
| `DISPATCHED` | El orquestador aceptó el archivo y despachó chunks. |
| `IN_PROGRESS` | Ya hay actividad de parser o de messaging. |
| `COMPLETED` | Todo lo que debía llegar a Enactor llegó y fue aceptado, o no había nada que enviar. |
| `PARTIAL` | Terminó, pero con rechazos de Enactor, registros inválidos, errores de base de datos o mensajes en DLQ. |
| `CONTROL_MISMATCH` | La cifra de control no cuadró o la cabecera era inválida. Terminal. |
| `UPLOADED`, `STALLED` | Existen en el enum y en los filtros, pero **ninguna regla los asigna hoy**. Un upload solo no crea corrida y no hay detector de corridas atoradas. |

`completedAt` se fija al pasar a `COMPLETED` o `PARTIAL`.

### Reglas de cierre

La función `PipelineProjection.reconcileRunStatus` decide si la corrida terminó. Se evalúa después de cada telemetría, persistencia, XML y respuesta, en este orden de prioridad:

1. **Hay datos de persistencia** (`workerPersistence` presente). Se espera a que todos los chunks esperados (`control.totalChunkCount`, o el máximo `totalChunkCount` de los chunks) reporten persistencia. Luego:
   - `batchesSaved = 0` → `COMPLETED`, o `PARTIAL` si hubo inválidos, errores de BD o DLQ.
   - `batchesSaved = B > 0` → espera `responded ≥ B`; cierra `COMPLETED` si `accepted ≥ B` y no hubo errores, si no `PARTIAL`.
2. **Sólo hay telemetría** y todos los chunks reportaron 0 válidos sin XML → `PARTIAL` si hubo inválidos, `COMPLETED` si todo fue filtrado.
3. **Entidad por lotes sin persistencia** (corridas legacy de precios) → cuando llegaron todos los chunks y `responded ≥ parsed`, cierra según `accepted ≥ parsed`.
4. **Entidad por registro** (por ejemplo `exrates`) → cuando `responded ≥ expectedItems`, cierra según `accepted ≥ expectedItems`.

Si después de cerrar llega un XML que aún no tiene respuesta (`parsed > responded`), la corrida vuelve a `IN_PROGRESS`.

### Reconciliación de precios al consultar

Para corridas de precios sin eventos de persistencia (anteriores a ese tópico), existe un respaldo: cuando la UI pide una corrida `prices` que sigue en `DISPATCHED` con todos sus chunks y `parsed = 0`, y ya pasaron `PRICES_NO_CHANGES_GRACE_MS` (15 s por defecto), el servicio de consulta revisa `priceBatches`. Si no hay lotes, cierra la corrida en `COMPLETED`; si hay, sincroniza los ítems que falten.

## Estados del ítem

| Estado | Significado |
| :--- | :--- |
| `PARSED` | Se vio el XML; aún no hay respuesta. |
| `PARSED_PENDING` | Llegó la respuesta antes que el XML. Se resuelve cuando llega el XML. |
| `ACCEPTED` | Enactor aceptó (status OK/SUCCESS/ACCEPTED, HTTP 2xx o `acceptedCount > 0`). |
| `REJECTED` | Hubo respuesta y no fue aceptada. |

En la UI, el nodo **Response** de un lote dice "Esperando" cuando el XML ya salió y no hay respuesta unida a ese archivo. Que Estate Manager aparezca "arriba" no cambia eso: el health check sólo prueba que el servidor responde HTTP.

## Orden y reentregas

| Situación | Qué hace el monitor |
| :--- | :--- |
| El mismo mensaje llega dos veces | `pipelineEvents` tiene índice único `(listener, messageId)`; la segunda vez no se proyecta de nuevo. |
| Chunk, telemetría o persistencia repetida para el mismo `chunkIndex` | Se ignora; los contadores no se duplican. |
| Respuesta repetida | Se deduplica por `messageId` dentro de `responses[]`; contadores y avisos sólo cambian si de verdad se agregó. |
| Respuesta antes que el XML | Ítem `PARSED_PENDING`; pasa a `ACCEPTED`/`REJECTED` al llegar el XML. |
| Comando del orquestador antes que el upload | Corrida sin tamaño ni MD5; se completan cuando llega el upload. |
| Chunk antes que el control | `expectedItems` provisional; el control lo corrige. |
| Varios eventos de la misma corrida en paralelo | El servicio de ingesta serializa por `correlationId` (64 locks por hash). |

## Fechas y zonas horarias

Los tiempos de la corrida (`dispatchedAt`, `lastEventAt`, `completedAt`…) salen del `publishTime` de Pub/Sub o de la hora del servidor, siempre en UTC. De los payloads sólo se leen fechas ISO-8601 con zona (`2026-11-23T18:00:00Z`); una fecha sin zona se descarta y queda nula.

Existe un normalizador con zona por fuente (`shared/util/TimestampNormalizer`, configurado en `monitor.timestamps.zones.*` y `TIMEZONE_ORCHESTRATOR_PRICES`). Lanza error si la fuente no tiene zona y nunca usa la de la JVM, **pero hoy ningún código lo llama**. Si una fuente empieza a mandar fechas sin zona que importen, ese es el lugar para conectarlo.
