# 5. Modelo de Datos en MongoDB

## 5.1 Arquitectura de Persistencia: Las 5 Colecciones

El modelo de datos de LiverFlow en MongoDB se compone de **5 colecciones** claramente delimitadas según su propiedad y modo de acceso:

- **3 Colecciones propias de LiverFlow (Lectura y Escritura por `liverflow-backend`)**:
  1. `pipelineEvents`
  2. `pipelineRuns`
  3. `pipelineItems`
- **2 Colecciones externas del Parser de Precios (Solo Lectura / *Read-Only* por `liverflow-backend`)**:
  4. `priceBatches` (nombre configurable vía `PRICES_BATCHES_COLLECTION`, por defecto `priceBatches`)
  5. `prices` (nombre configurable vía `PRICES_ITEMS_COLLECTION`, por defecto `prices`)

### Matriz Resumen de las 5 Colecciones

| Colección | Propósito Principal | Información Almacenada | Origen de los Datos | Tipo de Acceso (LiverFlow) |
| :--- | :--- | :--- | :--- | :--- |
| **`pipelineEvents`** | Bitácora inmutable de mensajería, control de idempotencia y almacén de mensajes DLQ para republicación. | Metadatos de Pub/Sub (`listener`, `stage`, `messageId`, `attributes`), correlación (`correlationId`, `fileName`, `moduleName`), `payloadRaw` (excepto en `WORKER_MESSAGING_REQUEST`) y auditoría de republicación DLQ. | Las 6 suscripciones de GCP Pub/Sub consumidas por `liverflow-backend`. | **Lectura / Escritura** (`insert` idempotente, `update` en enlace GCS y republicación DLQ). |
| **`pipelineRuns`** | Vista consolidada maestra de extremo a extremo por cada archivo procesado (1 documento = 1 corrida). | `_id` (`correlationId`), `entity`, datos del archivo en GCS (`source`), bloques despachados (`chunks[]`), contadores en vivo (`counters`), `status` global y marcas de tiempo UTC (`uploadedAt`, `dispatchedAt`, `lastEventAt`, `completedAt`). | Proyección incremental calculada por `PipelineProjection` a partir de todos los eventos del `correlationId`. | **Lectura / Escritura** (`upsert` e incrementos por etapa). |
| **`pipelineItems`** | Seguimiento individual de cada documento XML o lote `<Batch>` enviado hacia Enactor y sus confirmaciones. | `_id` compuesto (`{correlationId}:{fileName}`), `fileName`, `correlationId`, `entity`, datos extraídos del XML (`parsed.data` o `skus[]`), historial de respuestas HTTP (`responses[]`), `responseCount` y `status` del ítem. | Proyección de los eventos `WORKER_MESSAGING_REQUEST` y `WORKER_MESSAGING_RESPONSE` (y sincronización con `priceBatches`). | **Lectura / Escritura** (`upsert` por llave compuesta). |
| **`priceBatches`** | Almacén externo de los lotes XML generados por el parser de precios. | `correlationId`, `enactorFileName`, `batchKey`, `chunkIndex`, `batchSeq`, `skuCount`, arreglo `skus[]`, `publishStatus` y el documento XML íntegro en **`xmlContent`**. | Escrita directamente por el microservicio productivo `worker-prices` de Servicios Retail. | **Solo Lectura (*Read-Only*)** bajo demanda (visor de XML y reconciliación de corridas de precios). |
| **`prices`** | Catálogo operativo del estado y precios vigentes de cada SKU por canal de venta. | `sku`, `correlationId`, `active`, fechas de actualización y subdocumentos por canal **`epl`** y **`eplf`** (`priceCents`, `currencyId`, `startDate`, `endDate`, `priceContext`, `revision`, `publicationState`). | Escrita directamente por el microservicio productivo `worker-prices` de Servicios Retail. | **Solo Lectura (*Read-Only*)** bajo demanda (desglose de SKUs dentro del detalle de un lote). |

---

## 5.2 Diagrama de Relaciones Lógicas entre Colecciones

```mermaid
%%{init: {
  'theme': 'base',
  'themeVariables': {
    'fontSize': '20px',
    'fontFamily': 'Segoe UI, Roboto, Helvetica, Arial, sans-serif',
    'lineColor': '#475569'
  },
  'flowchart': {
    'nodeSpacing': 55,
    'rankSpacing': 70,
    'padding': 24,
    'curve': 'basis'
  }
}}%%
flowchart TB
    EVENTS["1️⃣ pipelineEvents (Bitácora Pub/Sub + Idempotencia + DLQ)"]

    RUNS["2️⃣ pipelineRuns (_id = correlationId | Cabecera, Chunks y Contadores)"]
    ITEMS["3️⃣ pipelineItems (_id = correlationId:fileName | XML y Respuestas)"]

    BATCHES["4️⃣ priceBatches (Externa Read-Only | xmlContent y skus[])"]
    PRICES["5️⃣ prices (Externa Read-Only | Precios por SKU en canales epl / eplf)"]

    EVENTS ==>|"Proyecta estado global"| RUNS
    EVENTS ==>|"Proyecta XML y ACKs"| ITEMS
    RUNS ==>|"Relación 1:N por correlationId"| ITEMS
    RUNS -.->|"Reconcilia corridas sin cambios"| BATCHES
    ITEMS -.->|"Lee xmlContent por (correlationId, enactorFileName)"| BATCHES
    BATCHES -.->|"Cruza skus[] contra campo sku"| PRICES

    classDef own fill:#831843,stroke:#500724,stroke-width:4px,color:#ffffff,font-weight:bold;
    classDef ext fill:#059669,stroke:#064e3b,stroke-width:4px,color:#ffffff,font-weight:bold;

    class EVENTS,RUNS,ITEMS own;
    class BATCHES,PRICES ext;
```

### Justificación Arquitectónica del Diseño en 5 Colecciones
1. **Prevención del límite de 16 MB por documento BSON en MongoDB**: Una corrida masiva de precios puede generar miles de lotes XML y decenas de miles de SKUs. Al separar la cabecera de la corrida (`pipelineRuns`) de sus lotes individuales (`pipelineItems`) y de la bitácora de mensajes (`pipelineEvents`), el documento `PipelineRun` se mantiene compacto y rápido de consultar.
2. **Cero duplicación de payloads XML pesados**: En `WORKER_MESSAGING_REQUEST`, `IngestEventService` establece deliberadamente `payloadRaw = null` en `pipelineEvents`. Cuando el operador solicita ver el XML de un lote de precios en la pantalla `ItemDetail`, LiverFlow lo recupera en tiempo real desde `priceBatches.xmlContent`.
3. **Aislamiento de escrituras**: LiverFlow nunca escribe ni bloquea las colecciones `priceBatches` ni `prices` del parser productivo; únicamente ejecuta lecturas indexadas puntuales.

---

## 5.3 Detalle de Campos por Colección (Modelos Java y Documentos BSON)

### 1. Colección `pipelineEvents` (`PipelineEvent.java`)
Representa cada mensaje individual recibido desde cualquiera de las 6 suscripciones de Pub/Sub.

| Campo | Tipo BSON / Java | Descripción |
| :--- | :--- | :--- |
| `_id` | `ObjectId` | Identificador único autogenerado por MongoDB. |
| `listener` | `String` | Nombre lógico del listener (`gcs-upload`, `orchestrator-exrates`, `orchestrator-prices`, `orchestrator-prices-dlq`, `worker-messaging-request`, `worker-messaging-response`). |
| `stage` | `String` (`PipelineStage`) | Etapa del pipeline: `GCS_UPLOAD`, `ORCHESTRATOR`, `DLQ`, `WORKER_MESSAGING_REQUEST` o `WORKER_MESSAGING_RESPONSE`. |
| `messageId` | `String` | ID nativo asignado al mensaje por Google Cloud Pub/Sub. |
| `correlationId` | `String` (nullable) | Identificador de la corrida. En `GCS_UPLOAD` llega inicialmente `null` y se rellena cuando el `ORCHESTRATOR` enlaza el archivo. |
| `fileName` | `String` (nullable) | Nombre del archivo XML o lote (ej. `price-batch-0-0.xml`). Presente en etapas de worker-messaging. |
| `moduleName` | `String` (nullable) | Nombre del módulo/entidad reportado en headers (`x-module-name`). |
| `attributes` | `Map<String, String>` | Mapa íntegro de atributos del mensaje Pub/Sub (incluyendo `x-correlation-id` o cabeceras `CloudPubSubDeadLetter*` en DLQ). |
| `payloadRaw` | `String` (nullable) | Cuerpo UTF-8 del mensaje (JSON en `GCS_UPLOAD`, `ORCHESTRATOR`, `DLQ` y `WORKER_MESSAGING_RESPONSE`; **`null`** en `WORKER_MESSAGING_REQUEST`). |
| `publishTime` | `Date` (`Instant`) | Fecha/hora UTC en que Pub/Sub publicó el mensaje. |
| `receivedAt` | `Date` (`Instant`) | Fecha/hora UTC en que `liverflow-backend` procesó el mensaje. |
| `republishedAt` | `Date` (`Instant`, nullable) | Solo en eventos `DLQ`: fecha/hora UTC de la última republicación manual hacia el tópico principal. |
| `republishedMessageId` | `String` (nullable) | Solo en eventos `DLQ`: nuevo `messageId` devuelto por Pub/Sub al republicar el mensaje. |
| `republishCount` | `Integer` (nullable) | Solo en eventos `DLQ`: número de veces que el evento ha sido republicado desde el UI/API. |

---

### 2. Colección `pipelineRuns` (`PipelineRun.java`)
Consolida el ciclo de vida completo de una corrida.

| Campo | Tipo BSON / Java | Descripción |
| :--- | :--- | :--- |
| `_id` (`correlationId`) | `String` | El propio `correlationId` propagado por el Orchestrator actúa como llave primaria natural. |
| `entity` | `String` | Entidad de negocio resuelta (`prices`, `exrates`, `store`, `user`, `commercialhierarchy`, `letters`). |
| `status` | `String` (`Status`) | Estado global: `UPLOADED`, `DISPATCHED`, `IN_PROGRESS`, `COMPLETED`, `PARTIAL`, `STALLED`. |
| `source.bucket` | `String` | Nombre del bucket GCS donde se depositó el archivo origen. |
| `source.objectId` | `String` | Ruta/nombre del objeto dentro del bucket GCS (ej. `prices/archivo.dat`). |
| `source.generation` | `String` | Generación del objeto en GCS (`objectGeneration`). |
| `source.size` | `Long` | Tamaño del archivo origen en bytes (extraído del evento `GCS_UPLOAD`). |
| `source.md5Hash` | `String` | Hash MD5 del archivo en GCS. |
| `source.gcsMessageId` | `String` | `messageId` del evento `GCS_UPLOAD` asociado. |
| `source.uploadEventId` | `ObjectId` | Referencia al `_id` del evento `GCS_UPLOAD` en `pipelineEvents`. |
| `source.orchestratorEventId` | `ObjectId` | Referencia al `_id` del primer evento `ORCHESTRATOR` en `pipelineEvents`. |
| `chunks[]` | `List<Chunk>` | Lista de bloques despachados por el Orchestrator: `{chunkIndex, totalChunkCount, startLine, endLine, filePath, messageId}`. |
| `counters.expectedItems` | `Integer` (nullable) | Total esperado de ítems (suma de `endLine - startLine + 1` para entidades lineales; `null` en entidades por lote como `prices` hasta reconciliar). |
| `counters.parsed` | `Integer` | Cantidad de documentos/lotes XML generados por el parser. |
| `counters.responded` | `Integer` | Cantidad de documentos/lotes XML que ya recibieron respuesta de Enactor. |
| `counters.accepted` | `Integer` | Suma acumulada de `acceptedCount` reportada por Enactor en todas las respuestas de la corrida. |
| `counters.dlq` | `Integer` | Cantidad de mensajes de esta corrida que cayeron en la Dead-Letter Queue (`DLQ`). |
| `uploadedAt` | `Date` (`Instant`) | Timestamp UTC de carga en GCS. |
| `dispatchedAt` | `Date` (`Instant`) | Timestamp UTC de despacho en el Orchestrator. |
| `lastEventAt` | `Date` (`Instant`) | Timestamp UTC del último evento recibido en cualquier etapa de la corrida. |
| `completedAt` | `Date` (`Instant`, nullable) | Timestamp UTC en que la corrida alcanzó un estado terminal (`COMPLETED` o `PARTIAL`). |

---

### 3. Colección `pipelineItems` (`PipelineItem.java`)
Representa un archivo XML individual o un lote `<Batch>` generado durante una corrida.

| Campo | Tipo BSON / Java | Descripción |
| :--- | :--- | :--- |
| `_id` | `String` | Llave primaria compuesta `{correlationId}:{fileName}` (evita colisiones cuando distintos archivos generan lotes llamados `price-batch-0-0.xml`). |
| `fileName` | `String` | Nombre del archivo XML o lote (`x-file-name`). |
| `correlationId` | `String` | Referencia a `pipelineRuns._id`. |
| `entity` | `String` | Entidad resuelta a partir del XML o del `moduleName`. |
| `status` | `String` (`Status`) | Estado del ítem: `PARSED`, `PARSED_PENDING`, `ACCEPTED`, `REJECTED`. |
| `parsed.messageId` | `String` | `messageId` del evento `WORKER_MESSAGING_REQUEST`. |
| `parsed.moduleName` | `String` | Módulo reportado por el worker-parser. |
| `parsed.publishedAt` | `Date` (`Instant`) | Timestamp UTC de publicación del XML. |
| `parsed.data` | `Map<String, Object>` | Para XML simple: mapa clave-valor de tags hijos. Para `<Batch>`: `{batch: true, itemElement: "productPrice", skuCount: N, skus: ["SKU1", ...]}`. |
| `parsed.eventId` | `ObjectId` | Referencia al evento en `pipelineEvents`. |
| `responses[]` | `List<Response>` | Arreglo de confirmaciones recibidas: `{messageId, publishedAt, acceptedCount, eventId}`. |
| `responseCount` | `Integer` | Tamaño de `responses[]` (permite identificar reintentos de entrega a Enactor). |
| `updatedAt` | `Date` (`Instant`) | Timestamp UTC de la última actualización del ítem. |

---

### 4. Colecciones Externas: `priceBatches` (`PriceBatchDetail.java`) y `prices` (`PriceSkuDetail.java`)

Consultadas a través de `MongoPriceParserReadRepositoryAdapter`:
- **`priceBatches`**: Se consulta por `(correlationId, enactorFileName)` o `(correlationId, batchKey)` para obtener `xmlContent` (el XML completo del lote), `skuCount`, `skus[]`, `chunkIndex`, `batchSeq`, `publishStatus` y `publishedAt`. También se consulta por `correlationId` para reconciliar corridas de precios.
- **`prices`**: Se consulta mediante `Criteria.where("sku").in(skus)` a partir de la lista de SKUs del lote. De cada documento extrae `sku`, `correlationId`, `active`, `createdAt`, `updatedAt` y los objetos de canal **`epl`** y **`eplf`** (`priceCents`, `currencyId`, `startDate`, `endDate`, `priceContext`, `revision`, `publicationState`, `publishedAt`).

---

## 5.4 Catálogo de los 13 Índices Creados por `MongoIndexInitializer`

Al arrancar `liverflow-backend`, la clase `MongoIndexInitializer` asegura de forma idempotente la existencia de **13 índices** estratégicos:

| Colección | Nombre del Índice | Definición de Campos | Tipo | Propósito Técnico |
| :--- | :--- | :--- | :--- | :--- |
| `pipelineEvents` | `listener_messageId_unique` | `{listener: 1, messageId: 1}` | **Único** | Garantiza **idempotencia estricta** ante entregas duplicadas de Pub/Sub (`DuplicateKeyException`). |
| `pipelineEvents` | `correlationId_publishTime` | `{correlationId: 1, publishTime: 1}` | Compuesto | Acelera la consulta cronológica de eventos de una corrida en el explorador. |
| `pipelineEvents` | `stage_messageId` | `{stage: 1, messageId: 1}` | Compuesto | Acelera búsquedas por etapa (ej. bandeja `DLQ` y enlace de eventos `GCS_UPLOAD`). |
| `pipelineEvents` | `gcs_upload_bucket_object_publishTime` | `{stage: 1, 'attributes.bucketId': 1, 'attributes.objectId': 1, publishTime: -1}` | Compuesto | Permite al evento `ORCHESTRATOR` encontrar en milisegundos el evento `GCS_UPLOAD` más reciente del mismo archivo. |
| `pipelineRuns` | `source_bucket_object_generation` | `{'source.bucket': 1, 'source.objectId': 1, 'source.generation': 1}` | Compuesto | Permite enlazar notificaciones tardías de `GCS_UPLOAD` con corridas ya creadas por el Orchestrator. |
| `pipelineRuns` | `status_lastEventAt` | `{status: 1, lastEventAt: 1}` | Compuesto | Optimiza los filtros del dashboard principal de corridas y el conteo por estado. |
| `pipelineRuns` | `entity_status_lastEventAt` | `{entity: 1, status: 1, lastEventAt: -1}` | Compuesto | Cubre las consultas filtradas por entidad/dominio y las agregaciones de `QueryDomainSummaryService`. |
| `pipelineItems` | `correlationId_status` | `{correlationId: 1, status: 1}` | Compuesto | Acelera el listado paginado de ítems dentro de una corrida y la verificación `hasRejectedItems`. |
| `pipelineItems` | `status_updatedAt` | `{status: 1, updatedAt: 1}` | Compuesto | Soporta consultas globales de ítems por estado ordenadas por fecha de actualización. |
| `pipelineItems` | `correlationId_fileName` | `{correlationId: 1, fileName: 1}` | Compuesto | Resuelve instantáneamente el detalle de un lote dentro de una corrida (`GET /runs/{id}/items/{fileName}`). |
| `pipelineItems` | `fileName_idx` | `{fileName: 1}` | Simple | Resuelve la búsqueda directa por nombre de archivo (`GET /api/pipeline/items/{fileName}`). |
| `priceBatches` | `correlationId_enactorFileName` | `{correlationId: 1, enactorFileName: 1}` | Compuesto | Acelera la lectura bajo demanda del `xmlContent` y la reconciliación de lotes de precios. |
| `prices` | `sku_idx` | `{sku: 1}` | Simple | Acelera la consulta `$in` para recuperar el desglose de precios `epl`/`eplf` de todos los SKUs de un lote. |
