# pos-entity-monitor Delta Specification

## ADDED Requirements

### Requirement: Relación y reconciliación de corridas de `prices` contra `priceBatches` y `prices`

El monitor SHALL relacionar cada corrida de `entity="prices"` (`pipelineRuns._id = correlationId`) con los lotes persistidos en `priceBatches` (`priceBatches.correlationId`) y los SKUs en `prices` (`prices.correlationId`). Cuando una corrida de `prices` permanece en `DISPATCHED` con todos sus chunks recibidos y ha transcurrido la ventana `monitor.prices.no-changes-grace-ms` (default `15000` ms), el monitor SHALL reconciliarla consultando `priceBatches` por `correlationId`.

#### Scenario: Corrida de precios con 0 lotes emitidos (precios duplicados/sin cambios en BD) se reconcilia a COMPLETED
- **GIVEN** un documento en `pipelineRuns` con `_id="corr-dup-1"`, `entity="prices"`, `status="DISPATCHED"`, `counters.expectedTotal=5`, `counters.parsed=0`, `counters.responded=0` y todos los chunks esperados recibidos (`receivedChunks == totalChunks`)
- **AND** han transcurrido al menos `monitor.prices.no-changes-grace-ms` (p.ej. 15 segundos) desde `dispatchedAt` (o `lastEventAt`)
- **WHEN** el monitor consulta `priceBatches` por `correlationId="corr-dup-1"` y obtiene `0` documentos
- **THEN** el monitor actualiza el run en `pipelineRuns` a `status="COMPLETED"` y `completedAt` con el instante de reconciliación, manteniendo `counters.parsed=0`, `counters.responded=0` y `counters.accepted=0`
- **AND** las consultas subsecuentes a `GET /api/pipeline/runs` y `GET /api/pipeline/runs/corr-dup-1` devuelven `status="COMPLETED"`

#### Scenario: Corrida de precios dentro de la ventana de gracia permanece en DISPATCHED
- **GIVEN** un documento en `pipelineRuns` con `_id="corr-fresh-1"`, `entity="prices"`, `status="DISPATCHED"`, `counters.parsed=0` cuyo `dispatchedAt` ocurrió hace menos de `monitor.prices.no-changes-grace-ms`
- **WHEN** se consulta la corrida antes de cumplirse la ventana de gracia
- **THEN** el monitor NO marca el run como `COMPLETED` prematuramente y conserva `status="DISPATCHED"` para dar tiempo a que `worker-prices` procese el chunk

#### Scenario: Corrida de precios con lotes existentes en `priceBatches` no se marca como 0-lotes
- **GIVEN** un documento en `pipelineRuns` con `_id="corr-batches-1"`, `entity="prices"`, `status="DISPATCHED"`, `counters.parsed=0` tras cumplirse la ventana de gracia
- **WHEN** el monitor consulta `priceBatches` por `correlationId="corr-batches-1"` y encuentra 2 documentos (`price-batch-0-0.xml` y `price-batch-0-1.xml`)
- **THEN** el monitor NO cierra el run como corrida sin cambios (`parsed=0`), sino que refleja los lotes encontrados desde `priceBatches` en `pipelineItems` / `counters.parsed`

## MODIFIED Requirements

### Requirement: Agregación por run en la colección `pipelineRuns`

El monitor SHALL mantener en la colección `pipelineRuns` un documento por `correlationId` que resume el estado end-to-end de la ingesta de un archivo subido al bucket. El documento SHALL tener (camelCase): `_id` = `correlationId`, `entity` (derivada del `objectId` del upload o del `moduleName` del parser), subdocumento `source` con `{bucket, objectId, generation, gcsMessageId, size, md5Hash}` (poblado desde el evento del orchestator que es el primero que agrupa correlationId + source), arreglo `chunks` con `{chunkIndex, totalChunkCount, startLine, endLine, filePath, messageId}` (poblado desde el orchestator), subdocumento `counters` con `{expectedItems, parsed, responded, accepted}`, `status` ∈ `{UPLOADED, DISPATCHED, IN_PROGRESS, COMPLETED, PARTIAL, STALLED}`, `uploadedAt`, `dispatchedAt`, `lastEventAt`, `completedAt`. Las actualizaciones SHALL ser upsert por `_id`. Para entidades procesadas por lotes (`prices`), donde múltiples líneas se agrupan en lotes XML (`0 <= parsed <= expectedTotal`), la proyección y reconciliación de estado SHALL evaluar la finalización comparando los lotes respondidos contra los lotes emitidos (`counters.responded == counters.parsed` con `counters.parsed > 0` y todos los chunks esperados recibidos) sin exigir `counters.parsed == counters.expectedTotal`, o bien `counters.parsed == 0` cuando tras la ventana de gracia `priceBatches` confirma `0` lotes generados para ese `correlationId`.

#### Scenario: Un evento `orchestrator-exrates` crea o actualiza el run
- **GIVEN** el `pipelineEvents` ya tiene el `gcsUpload` con `messageId=22015613681401576`
- **WHEN** llega el evento del orchestator con `x-correlation-id=34f50155-...`, `x-gcs-message-id=22015613681401576`, `x-source-bucket=...`, `x-source-object-id=exrates/tdc.dat.txt`, `x-source-generation=...` y payload JSON con `filePath`, `startLine`, `endLine`, `chunkIndex`, `totalChunkCount`
- **THEN** la colección `pipelineRuns` contiene un documento con `_id="34f50155-..."`, `entity="exrates"`, `source` completo (incluye `size`, `md5Hash` tomados del documento `gcsUpload` enlazado por `gcsMessageId`), `chunks` con una entrada, `counters.expectedItems = endLine - startLine + 1` sumado por chunk, `status="DISPATCHED"`, `uploadedAt` del upload original y `dispatchedAt` del propio evento

#### Scenario: Eventos de parser y de response actualizan contadores y status
- **GIVEN** un run con `status="DISPATCHED"`, `counters.expectedItems=5`
- **WHEN** llegan 5 eventos `worker-messaging-request` para el mismo `correlationId`
- **THEN** el run queda con `counters.parsed=5`, `status="IN_PROGRESS"`, `lastEventAt` del último evento
- **WHEN** después llegan los 5 `worker-messaging-response` con `acceptedCount=1`
- **THEN** el run queda con `counters.responded=5`, `counters.accepted=5`, `status="COMPLETED"`, `completedAt` del último response

#### Scenario: Corrida por lotes (`prices`) transita a COMPLETED cuando todos los batches emitidos reciben respuesta
- **GIVEN** un run de `entity="prices"` con `counters.expectedItems=5` (líneas del chunk) y todos sus chunks despachados (`receivedChunks == totalChunks`), donde el parser agrupa las líneas en 1 lote (`price-batch-0-0.xml`)
- **WHEN** llega el evento `worker-messaging-request` (`counters.parsed=1`) y posteriormente llega el evento `worker-messaging-response` (`counters.responded=1`, `counters.accepted=1`)
- **THEN** el run transita inmediatamente a `status="COMPLETED"` (o `FAILED` si `rejected > 0`) al cumplirse `counters.responded == counters.parsed` aunque `counters.parsed < counters.expectedItems`

#### Scenario: Run que no completa en tiempo queda STALLED
- **GIVEN** un run con `status="IN_PROGRESS"`, `counters.parsed=5`, `counters.responded=2`
- **WHEN** no llega ningún evento adicional por más que la ventana de staleness configurada (parámetro operativo, no se consulta en Mongo en esta fase; sí queda implícito en `lastEventAt`)
- **THEN** cualquier consumidor que agrupe por `status + lastEventAt` puede detectar al run como atorado
- **AND** este requirement NO exige un job programado que haga la transición automáticamente (ver "Out of scope" del proposal); garantiza sólo que los campos necesarios existen y son indexables

#### Scenario: Un evento posterior al upload llega antes que el upload por reordering
- **WHEN** un evento `orchestrator-exrates` o `worker-messaging-request` llega a Mongo antes que el `gcsUpload` del mismo `gcsMessageId` (reordering de Pub/Sub)
- **THEN** el servicio igual crea/actualiza el `pipelineRun` con la información que tiene; los campos de `source` que vienen del upload (`size`, `md5Hash`) quedan como `null` temporalmente y se completan cuando el upload llega después
- **AND** el documento es consistente con todos los eventos recibidos, independiente del orden de llegada

### Requirement: Consulta on-demand de colecciones externas del parser de precios (`priceBatches` y `prices`)

El monitor SHALL leer bajo demanda (read-only) las colecciones de MongoDB donde el parser de precios persiste sus lotes y precios individuales, cuyos nombres SHALL ser configurables bajo `monitor.prices.batches-collection` (default `priceBatches`) y `monitor.prices.items-collection` (default `prices`). El monitor SHALL relacionar las colecciones mediante `correlationId` (`pipelineRuns._id` ↔ `priceBatches.correlationId` y `prices.correlationId`), `{correlationId, enactorFileName}` (`pipelineItems._id` ↔ `priceBatches`) y `skus[]` (`priceBatches.skus` ↔ `prices.sku`), y SHALL exponer `GET /api/pipeline/runs/{correlationId}/items/{fileName}/xml` para devolver el `xmlContent` del batch y `GET /api/pipeline/runs/{correlationId}/items/{fileName}/skus` para devolver los precios individuales (`sku`, `epl`, `eplf`, `active`, `updatedAt`) de los SKUs del lote.

#### Scenario: Consulta on-demand del XML de un batch de precios
- **WHEN** se hace `GET /api/pipeline/runs/230ce167-de50-4993-95c1-8cb7c0bb33ff/items/price-batch-0-0.xml/xml` y existe el documento correspondiente en `priceBatches` con `correlationId="230ce167-de50-4993-95c1-8cb7c0bb33ff"` y `enactorFileName="price-batch-0-0.xml"`
- **THEN** la respuesta es `HTTP 200` con body JSON `{correlationId, fileName, batchKey, skuCount, skus, xmlContent}` leyendo `xmlContent` directamente de `priceBatches` sin haberlo duplicado en `pipelineEvents`

#### Scenario: Batch sin XML disponible en colección externa devuelve 404
- **WHEN** se hace `GET /api/pipeline/runs/no-existe/items/price-batch-0-0.xml/xml` y no existe documento en `priceBatches`
- **THEN** la respuesta es `HTTP 404` con el shape estándar `{error:"NOT_FOUND", message:..., path:...}`

#### Scenario: Consulta de los precios individuales por SKU de un batch
- **WHEN** se hace `GET /api/pipeline/runs/230ce167-de50-4993-95c1-8cb7c0bb33ff/items/price-batch-0-0.xml/skus` para un lote cuyos `skus` son `["1033795447","1033795455","1033795463"]`
- **THEN** el monitor consulta la colección `prices` por `sku in [...]` y devuelve `HTTP 200` con la lista de precios individuales incluyendo `sku`, `active`, `correlationId`, `epl` (`priceCents`, `currencyId`, `startDate`, `endDate`, `priceContext`, `revision`, `publicationInfo`) y `eplf`

#### Scenario: Consulta de todos los lotes de una corrida por `correlationId`
- **WHEN** el monitor consulta `priceBatches` filtrando por `correlationId="230ce167-de50-4993-95c1-8cb7c0bb33ff"`
- **THEN** obtiene todos los lotes generados por el parser para esa corrida ordenados por `chunkIndex` y `batchSeq` (incluyendo `enactorFileName`, `filePath`, `chunkIndex`, `skuCount`, `skus`, `publishStatus` y `publishedAt`) sin cargar `xmlContent` en listados de reconciliación
