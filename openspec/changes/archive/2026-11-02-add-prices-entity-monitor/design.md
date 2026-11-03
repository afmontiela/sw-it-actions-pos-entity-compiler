# Design

## Context

`liverflow-backend` está estructurado en arquitectura hexagonal por feature (`ingestion`, `query`, `probing`, `realtime` y núcleo compartido `shared`), protegida por 4 tests de frontera arquitectónica (`CoreNoFrameworkImportsTest`, `ApplicationFrameworkWhitelistTest`, `IngestionFeatureBoundaryTest`, `QueryFeatureBoundaryTest`).

Actualmente el monitor sólo escucha el comando del orchestrator para `exrates` y asume que:
1. Cada evento `WORKER_MESSAGING_REQUEST` guarda el XML completo en `pipelineEvents.payloadRaw`.
2. Cada documento en `pipelineItems` tiene `_id = fileName` porque en `exrates` el archivo lleva un hash único (`exchangeRate-<hash>.xml`).
3. El XML raíz es el nombre de la entidad y sus hijos inmediatos son campos escalares únicos.
4. `expectedItems` (`endLine - startLine + 1`) coincide 1-a-1 con el número de mensajes XML publicados en `worker-messaging-request`.

El servicio externo de parseo de `prices` trabaja por lotes (`price-batch-0-0.xml` con raíz `<Batch>` y múltiples nodos `<retail:productPrice>`) y ya persiste en la **misma base de datos MongoDB** dos colecciones:
- **Colección de batches** (default `priceBatches`): `{batchSeq, correlationId, filePath, chunkIndex, batchKey, enactorFileName, publishStatus, publishedAt, skuCount, skus: [...], xmlContent, createdAt, updatedAt}`.
- **Colección de precios individuales** (default `prices`): `{sku, active, correlationId, epl: {priceCents, currencyId, startDate, endDate, priceContext, revision, publicationInfo}, eplf: {...}, createdAt, updatedAt}`.

Ver `proposal.md` para la motivación completa.

## Goals / Non-Goals

**Goals:**
- Suscribir `liverflow-backend` al tópico de comandos del orchestrator para `prices` (`ORCHESTRATOR_PRICES_SUBSCRIPTION_ID`).
- Eliminar por completo la duplicación de payloads XML en `pipelineEvents` (`payloadRaw = null` en `WORKER_MESSAGING_REQUEST`).
- Rediseñar `pipelineItems` con clave compuesta `_id = "{correlationId}:{fileName}"` para soportar nombres de archivo por lote (`price-batch-0-0.xml`) sin colisiones entre corridas, manteniendo compatibilidad con corridas previas.
- Extraer metadatos de lotes `<Batch>` (`isBatch`, `skuCount`, `skus[]`) y reconciliar el estado de corridas por lotes cuando `responded == parsed`.
- Consultar bajo demanda (read-only) las colecciones `priceBatches` y `prices` en la misma base de datos MongoDB para exponer el XML del lote y el desglose de precios por SKU (`epl` y `eplf`) en la API REST y en `liverflow-ui`.

**Non-Goals:**
- Modificar o escribir en las colecciones del parser de precios (`priceBatches`, `prices`) desde el monitor — el acceso es estrictamente de lectura.
- Crear un `pipelineItem` por cada SKU individual (una corrida de precios puede contener decenas de miles de SKUs; la unidad de monitoreo en `pipelineItems` es el lote XML enviado a Enactor).

## Decisions

### D1 — Nuevo handler `PricesOrchestratorEventHandler` y registro declarativo

- **Decisión**: Crear `org.poscompiler.liverflow.ingestion.inbound.orchestrator.PricesOrchestratorEventHandler` anotado con `@Component("pricesOrchestratorEventHandler")`, `LISTENER = "orchestrator-prices"` y `STAGE = PipelineStage.ORCHESTRATOR`. Registrar en `application.yml` bajo `monitor.pubsub.listeners.orchestrator-prices` con `subscription-id: ${ORCHESTRATOR_PRICES_SUBSCRIPTION_ID}` (sin valor por defecto para mantener el contrato *fail-fast*) y agregar `prices` y `productPrice` a `monitor.domains.servicios-retail.entities`.
- **Alternativas consideradas**:
  - *Reutilizar `ExratesOrchestratorEventHandler` para múltiples suscripciones*: descartado porque cada handler identifica el nombre lógico del listener (`orchestrator-exrates` vs `orchestrator-prices`) en logs y en `pipelineEvents.listener`.

### D2 — Omitir `payloadRaw` en `pipelineEvents` para `WORKER_MESSAGING_REQUEST`

- **Decisión**: En `IngestEventService.buildCoreEvent(IncomingMessage, PipelineStage, String, String, String)`, asignar `payloadRaw = (stage == PipelineStage.WORKER_MESSAGING_REQUEST) ? null : message.payloadAsUtf8()`. El contenido del mensaje se sigue leyendo en memoria durante `ingest(...)` para extraer `ParsedXmlData` hacia `pipelineItems.parsed.data`, pero no se persiste en `pipelineEvents`.
- **Racional**: En `prices`, cada lote XML pesa decenas o cientos de KB y ya existe íntegro en `priceBatches.xmlContent`. En entidades pequeñas (`exrates`), todos los campos de negocio ya quedan en `pipelineItems.parsed.data`. Los otros 3 stages (`GCS_UPLOAD`, `ORCHESTRATOR`, `WORKER_MESSAGING_RESPONSE`) son JSONs pequeños (< 1 KB) útiles para auditoría y conservan `payloadRaw`.

### D3 — Clave compuesta `_id = "{correlationId}:{fileName}"` en `pipelineItems`

- **Decisión**:
  - En `shared.persistence.model.PipelineItem`, separar `@Id private String id` (con formato `"{correlationId}:{fileName}"`) del campo `@Field("fileName") private String fileName`.
  - En `MongoPipelineItemRepositoryAdapter`:
    - `applyParsed` y `appendResponseIfAbsent` hacen upsert por `_id = item.correlationId() + ":" + item.fileName()` y escriben `.set("fileName", item.fileName())`.
    - `findByRunAndFileName(String correlationId, String fileName)` busca por `_id == "{correlationId}:{fileName}"`, con fallback a `{correlationId: correlationId, _id: fileName}` para documentos legacy creados antes de este cambio.
    - `findById(String idOrFileName)` busca primero por `_id == idOrFileName`; si no encuentra documento, busca el más reciente con `fileName == idOrFileName` (ordenado por `updatedAt DESC`) para mantener compatibilidad con enlaces `/api/pipeline/items/{fileName}`.
  - En `MongoIndexInitializer`, añadir el índice compuesto `{correlationId: 1, fileName: 1}` y `{fileName: 1}` sobre `pipelineItems`.
- **Alternativas consideradas**:
  - *Usar `ObjectId` autogenerado en `pipelineItems`*: descartado porque el upsert concurrente entre `WORKER_MESSAGING_REQUEST` y `WORKER_MESSAGING_RESPONSE` (cuando llegan fuera de orden) requiere una clave determinística derivada de `(correlationId, fileName)`.

### D4 — Parseo de `<Batch>` y reconciliación de corridas por lotes

- **Decisión**:
  1. **Detección de `<Batch>` en `IngestEventService.extractXmlData`**:
     - Si el elemento raíz del XML es `Batch` (`"Batch".equalsIgnoreCase(rootName)`):
       - Determinar el nombre del elemento hijo repetido (p.ej. `productPrice`) y normalizar `entity`: si `moduleName` contiene `"price"` o el hijo es `"productPrice"`, `entity = "prices"`.
       - Recorrer todos los elementos hijos directos del `<Batch>`, contando `skuCount` y extrayendo el identificador de cada ítem (buscando sub-elementos o atributos `sku`, `productId`, `itemId`, `id` dentro de cada hijo).
       - Si el XML de Enactor no expone un tag `sku` plano o para enriquecer datos exactos, si la colección `priceBatches` ya contiene el documento `{correlationId, enactorFileName}`, complementar `skuCount` y `skus` desde ahí.
       - Guardar en `parsed.data`: `{"isBatch": true, "itemElement": childElementName, "skuCount": count, "skus": skusList}`.
  2. **Acumulación multi-chunk y reconciliación en `PipelineProjection`**:
     - En `projectOrchestrator`: cuando llegan varios eventos `ORCHESTRATOR` para el mismo `correlationId` (varios chunks), cada nuevo `chunkIndex` incrementa `expectedItems` y añade el chunk a `chunks[]`. Si la corrida ya estaba en `IN_PROGRESS` (porque un parser de un chunk anterior ya emitió XMLs), preservar `IN_PROGRESS` en lugar de regresarla a `DISPATCHED`.
     - En `reconcileRunStatus(PipelineRun current)`:
       - Para corridas por lote (`"prices".equalsIgnoreCase(entity)` o `"productPrice".equalsIgnoreCase(entity)`): un chunk de `N` líneas produce `M` batches (`M << N`), donde `counters.parsed` cuenta los batches emitidos y `counters.responded` cuenta los batches con ACK. Cuando todos los chunks del orchestrator fueron recibidos (`chunks.isEmpty()` o `chunks.size() >= totalChunkCount`) y `counters.parsed > 0 && counters.responded >= counters.parsed`, la corrida se marca `COMPLETED` (si `counters.accepted > 0` y ningún batch falló) o `PARTIAL`.

### D5 — Lectura on-demand de `priceBatches` y `prices` respetando la arquitectura hexagonal

```mermaid
flowchart LR
  UI["liverflow-ui (ItemDetail)"]
  CTRL["query/rest/PipelineRunsController"]
  SVC["query/application/QueryPipelineItemService"]
  PORT["shared/core/port/out/PriceParserReadRepositoryPort"]
  ADAPT["ingestion/infra/MongoPriceParserReadRepositoryAdapter"]
  MONGO[("MongoDB: priceBatches & prices")]

  UI -->|"GET /api/pipeline/runs/{cid}/items/{fileName}/xml"| CTRL
  UI -->|"GET /api/pipeline/runs/{cid}/items/{fileName}/skus"| CTRL
  CTRL --> SVC
  SVC --> PORT
  PORT <|.. ADAPT
  ADAPT --> MONGO
```

- **Decisión**:
  - Agregar `MonitorPricesProperties` (`@ConfigurationProperties(prefix = "monitor.prices")`) en `shared/` con `batchesCollection` (default `"priceBatches"`, env `PRICES_BATCHES_COLLECTION`) e `itemsCollection` (default `"prices"`, env `PRICES_ITEMS_COLLECTION`).
  - Definir records puros en `shared/core/model/`:
    - `PriceBatchDetail(String correlationId, String fileName, String batchKey, Integer chunkIndex, Integer batchSeq, Integer skuCount, List<String> skus, String publishStatus, Instant publishedAt, String xmlContent)`
    - `PriceSkuDetail(String sku, String correlationId, Boolean active, Instant createdAt, Instant updatedAt, PriceChannelDetail epl, PriceChannelDetail eplf)` con `PriceChannelDetail(BigDecimal priceCents, String currencyId, Instant startDate, Instant endDate, String priceContext, Long revision, String publicationState, Instant publishedAt)`
  - Definir el puerto `PriceParserReadRepositoryPort` en `shared/core/port/out/` con:
    - `Optional<PriceBatchDetail> findBatchByCorrelationAndFileName(String correlationId, String fileName)`
    - `List<PriceSkuDetail> findSkusByCodes(List<String> skus)`
  - Implementar `MongoPriceParserReadRepositoryAdapter` en `ingestion/infra/` usando `MongoTemplate` y `org.bson.Document` sobre los nombres de colección configurados (evitando depender de la clase `_class` del servicio externo y convirtiendo `Decimal128` / `NumberDecimal` a `BigDecimal` de forma segura).
  - Exponer en `PipelineRunsController`:
    - `GET /api/pipeline/runs/{correlationId}/items/{fileName:.+}` → `PipelineItemResponse`
    - `GET /api/pipeline/runs/{correlationId}/items/{fileName:.+}/xml` → `PriceBatchDetailResponse` (404 si no existe en `priceBatches`)
    - `GET /api/pipeline/runs/{correlationId}/items/{fileName:.+}/skus` → `List<PriceSkuDetailResponse>` (resuelve la lista de SKUs desde `pipelineItems.parsed.data.skus` o desde `priceBatches.skus`, y consulta la colección `prices` por `sku in [...]`).

### D6 — Rutas y vista de lotes en `liverflow-ui`

- **Decisión**:
  - Añadir la ruta `/monitoring/runs/:correlationId/items/:fileName` en `liverflow-ui` y actualizar `RunDetail.tsx` para navegar a ella al hacer click en un ítem.
  - En `ItemDetail.tsx`:
    - Si la ruta provee `correlationId`, consultar `GET /api/pipeline/runs/${correlationId}/items/${fileName}`; si se entra por la ruta legacy `/monitoring/items/:fileName`, consultar `GET /api/pipeline/items/${fileName}`.
    - Si el ítem es un lote (`parsed?.data?.isBatch === true` o `entity === 'prices'`):
      - Mostrar tarjeta de resumen del lote (`skuCount`, chips de SKUs).
      - Consultar automáticamente `GET /api/pipeline/runs/${correlationId}/items/${fileName}/skus` y mostrar una tabla con cada SKU y sus precios `EPL` y `EPLF` (precio formateado desde `priceCents / 100`, moneda, vigencia `startDate`–`endDate`, `revision` y estado de publicación).
      - Reemplazar el enlace a `pipelineEvents` para el XML por un botón `"Ver XML del batch"` que invoca `GET /api/pipeline/runs/${correlationId}/items/${fileName}/xml` bajo demanda y muestra el `xmlContent` en línea.

## Risks / Trade-offs

- **[Risk] Nombres de colección en MongoDB del parser de precios difieren entre ambientes** → **Mitigación**: Hacerlos configurables en `application.yml` vía variables de entorno opcionales `PRICES_BATCHES_COLLECTION` (default `priceBatches`) y `PRICES_ITEMS_COLLECTION` (default `prices`).
- **[Risk] Llegada de `WORKER_MESSAGING_REQUEST` de todos los lotes de un chunk rápido antes del último lote** → **Mitigación**: `reconcileRunStatus` sólo evalúa `responded >= parsed` cuando todos los chunks declarados por `totalChunkCount` ya están registrados en `run.chunks()`, evitando cerrar la corrida cuando apenas terminó el primer chunk de varios.
- **[Risk] Conversión de `NumberDecimal` (`Decimal128` en BSON) al leer `epl.priceCents` y `eplf.priceCents` desde Mongo** → **Mitigación**: Mapear explícitamente `org.bson.types.Decimal128` / `Number` a `BigDecimal` en `MongoPriceParserReadRepositoryAdapter` en lugar de usar mapeo reflexivo rígido.
- **[Risk] Enlaces antiguos `/monitoring/items/:fileName` sin `correlationId`** → **Mitigación**: Mantener el endpoint `GET /api/pipeline/items/{fileName}` con búsqueda por `_id` directo y fallback por campo `fileName` ordenado por `updatedAt DESC`.

## Migration Plan

1. **Despliegue de configuración**: Definir `ORCHESTRATOR_PRICES_SUBSCRIPTION_ID` en el entorno del monitor (y opcionalmente `PRICES_BATCHES_COLLECTION` / `PRICES_ITEMS_COLLECTION` si los nombres difieren de `priceBatches` / `prices`).
2. **Índices y documentos existentes en MongoDB**:
   - `MongoIndexInitializer` creará de forma idempotente los nuevos índices `{correlationId: 1, fileName: 1}` y `{fileName: 1}` en `pipelineItems`.
   - Los documentos existentes de `exrates` con `_id = fileName` seguirán siendo legibles gracias al fallback en `MongoPipelineItemRepositoryAdapter` y seguirán listándose en `GET /api/pipeline/runs/{correlationId}/items` porque filtran por `correlationId`.
3. **Rollback**: Si se requiere revertir el binario, las colecciones del parser (`priceBatches`, `prices`) no sufren ninguna mutación porque el monitor sólo las lee.
