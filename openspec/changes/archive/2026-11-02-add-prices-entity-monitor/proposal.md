# Proposal

## Why

El servicio de monitoreo (`liverflow-backend` y `liverflow-ui`) actualmente sólo escucha el comando del orchestrator para `exrates` y asume un modelo 1-a-1 donde cada línea del archivo fuente produce un único XML con nombre globalmente único (`exchangeRate-<hash>.xml`) cuyo contenido completo se duplica en `pipelineEvents.payloadRaw`. Al incorporar la entidad **`prices`**, cuyo parser agrupa múltiples SKUs en lotes (`price-batch-0-0.xml`) y ya persiste en la misma base de datos MongoDB tanto los lotes con su `xmlContent` como los precios individuales por SKU (`epl` y `eplf`), necesitamos suscribir el monitor a `prices`, rediseñar las colecciones de monitoreo para eliminar la duplicación de XMLs y las colisiones de `_id`, y permitir consultar los lotes y SKUs de precios sin duplicar almacenamiento.

## What Changes

- **Nuevo listener Pub/Sub para el orchestrator de `prices`**:
  - Agregar `PricesOrchestratorEventHandler` (`@Component("pricesOrchestratorEventHandler")`, listener `orchestrator-prices`, stage `ORCHESTRATOR`) conectado a la variable de entorno obligatoria `ORCHESTRATOR_PRICES_SUBSCRIPTION_ID`.
  - Registrar la entidad `prices` (y `productPrice`) bajo el dominio `servicios-retail` en `application.yml`.
- **Eliminación de duplicación de XML en `pipelineEvents` (`payloadRaw = null` en `WORKER_MESSAGING_REQUEST`)**:
  - **BREAKING (almacenamiento interno)**: Para todo evento con `stage == WORKER_MESSAGING_REQUEST`, `pipelineEvents.payloadRaw` dejará de almacenar el XML crudo (`null`), conservando los atributos Pub/Sub (`x-correlation-id`, `x-file-name`, `x-module-name`) y el resumen extraído en `pipelineItems.parsed.data`. Los eventos JSON ligeros (`GCS_UPLOAD`, `ORCHESTRATOR`, `WORKER_MESSAGING_RESPONSE`) conservan `payloadRaw`.
- **Nuevo diseño de clave e identidad en `pipelineItems` para soportar batches (`{correlationId}:{fileName}`)**:
  - **BREAKING (esquema `pipelineItems._id`)**: Cambiar el `_id` de `pipelineItems` de `fileName` a la clave compuesta `{correlationId}:{fileName}` para evitar que nombres de lote repetidos entre corridas (`price-batch-0-0.xml`, `price-batch-0-1.xml`) se sobrescriban en MongoDB.
  - Mantener `fileName` y `correlationId` como campos indexados y soportar resolución por `{correlationId}:{fileName}` (o búsqueda por `correlationId` + `fileName`) en la API REST.
- **Soporte de payloads `<Batch>` y reconciliación de corridas por lotes**:
  - Actualizar el extractor XML en `IngestEventService` para detectar raíces `<Batch>` (como en `prices`), inferir la entidad desde `x-module-name` o los elementos hijos (`productPrice`), y extraer un resumen compacto (`isBatch: true`, `skuCount`, lista de `skus`) sin pisar nodos repetidos en el `Map`.
  - Soportar múltiples comandos `ORCHESTRATOR` por corrida (multi-chunk con el mismo `correlationId`) acumulando `expectedItems` sin reiniciar contadores previos, y reconciliar el estado de corridas por lotes a `COMPLETED` / `PARTIAL` cuando todos los batches emitidos (`counters.parsed`) han recibido respuesta (`counters.responded >= counters.parsed`).
- **Consulta on-demand de las colecciones del parser de precios (`priceBatches` y `prices`) en la misma MongoDB**:
  - Configurar los nombres de las colecciones externas del parser en `application.yml` (`monitor.prices.batches-collection: ${PRICES_BATCHES_COLLECTION:priceBatches}` y `monitor.prices.items-collection: ${PRICES_ITEMS_COLLECTION:prices}`).
  - Exponer endpoints de lectura en el feature `query` para:
    1. Obtener bajo demanda el `xmlContent` y metadatos del batch desde la colección `priceBatches` (por `correlationId` y `enactorFileName`) sin duplicarlo en `pipelineEvents`.
    2. Listar/consultar los precios individuales por SKU (`sku`, `epl`, `eplf`, `active`, `publicationInfo`) pertenecientes a un batch o corrida desde la colección `prices`.
- **Actualización de `liverflow-ui` para lotes y desglose de SKUs de precios**:
  - Actualizar la navegación y vista de `ItemDetail` / `RunDetail` para usar la identidad `{correlationId}` + `{fileName}`, mostrar los metadatos del batch (`skuCount`, chips de `skus`), visualizar los precios individuales (`epl` / `eplf`) de los SKUs del lote, y cargar el XML del lote on-demand desde el endpoint del monitor.

## Capabilities

### New Capabilities
<!-- Ninguna capacidad nueva de nivel raíz; se extienden las capacidades existentes del monitor backend y UI. -->

### Modified Capabilities
- `pos-entity-monitor`: Agrega el listener `orchestrator-prices` (`ORCHESTRATOR_PRICES_SUBSCRIPTION_ID`), elimina la persistencia de `payloadRaw` XML en `pipelineEvents` para `WORKER_MESSAGING_REQUEST`, redefine `pipelineItems._id` como `{correlationId}:{fileName}`, añade extracción de `<Batch>` + reconciliación de corridas por lotes, e integra lectura on-demand de las colecciones `priceBatches` y `prices`.
- `pos-entity-monitor-ui`: Actualiza las vistas de detalle de corrida e ítem (`RunDetail`, `ItemDetail`) para direccionar ítems por `{correlationId}` + `{fileName}`, renderizar lotes de precios (`skuCount`, `skus[]`), consultar el detalle de precios individuales por SKU (`epl`, `eplf`) y obtener el XML del batch bajo demanda.

## Impact

- **`liverflow-backend`**:
  - `ingestion/inbound/orchestrator/PricesOrchestratorEventHandler.java` (nuevo handler).
  - `ingestion/application/IngestEventService.java`, `ingestion/core/service/PipelineProjection.java`, `ingestion/infra/MongoPipelineItemRepositoryAdapter.java`, `shared/persistence/MongoIndexInitializer.java` (omisión de `payloadRaw` en `WORKER_MESSAGING_REQUEST`, `_id` compuesto `{correlationId}:{fileName}`, parseo `<Batch>`, reconciliación de corridas por batch).
  - `query/` y `shared/core/port/` (lectura on-demand de colecciones `priceBatches` y `prices`, endpoints REST para XML de batch y SKUs de un batch/corrida).
  - `application.yml`, `.env.example`, `LiverFlowApplicationTests.java`, `AGENTS.md`.
- **`liverflow-ui`**:
  - Clientes API (`src/api/`), rutas y páginas `RunDetail.tsx` e `ItemDetail.tsx` para soportar claves compuestas `{correlationId}` + `{fileName}`, tabla de SKUs (`epl`/`eplf`) y visor de XML del batch on-demand.
- **MongoDB**:
  - `pipelineEvents`: reducción drástica de almacenamiento al omitir `payloadRaw` en `WORKER_MESSAGING_REQUEST`.
  - `pipelineItems`: cambio de `_id` a `{correlationId}:{fileName}` e índice compuesto `{correlationId: 1, fileName: 1}`.
  - Lectura (read-only) sobre las colecciones existentes `priceBatches` y `prices` en la misma base de datos.
