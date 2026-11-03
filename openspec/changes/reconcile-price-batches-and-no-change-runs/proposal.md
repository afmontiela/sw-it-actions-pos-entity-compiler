# Proposal

## Why

El worker-parser de la entidad `prices` (`worker-prices`) tiene dos comportamientos que difieren de las entidades ítem-por-ítem (`exrates`):

1. **Publicación por lotes (batches)**: Un archivo `.dat` con $N$ líneas (`expectedTotal = N` reportado por el orchestrator) no produce $N$ mensajes individuales en `worker-messaging-request`, sino $B$ lotes XML (`price-batch-{chunkIndex}-{batchSeq}.xml`, donde $0 \le B \le N$). Cuando $1 \le B < N$, `PipelineProjection` en el backend evalúa `nextCompleted = (responded == expectedTotal && parsed == expectedTotal)`, por lo que el run nunca transiciona a `COMPLETED` en MongoDB (permanece en `DISPATCHED`), y el UI muestra `Worker — Parser` atrapado en `"en progreso"` (`1/5`).
2. **Deduplicación en base de datos (`0` lotes emitidos)**: Cuando todos los precios del archivo `.dat` ya existen en la colección `prices` sin cambios, `worker-prices` descarta los registros duplicados, crea `0` documentos en `priceBatches` y publica `0` mensajes a `worker-messaging-request`. Como resultado, el run queda indefinidamente en `status: "DISPATCHED"` con `counters.parsed = 0`, la tarjeta `Worker — Parser` se queda en `"en progreso"`, y el diagrama anima las aristas hacia `Estate Manager` y `Messaging Response` como si se estuvieran enviando precios que jamás se enviarán.

Adicionalmente, las colecciones reales del parser (`priceBatches` y `prices`) ya comparten llaves naturales con las colecciones del monitor (`correlationId`, `filePath`, `chunkIndex`, `enactorFileName`), lo que permite relacionarlas directamente desde `liverflow-backend` para reconciliar runs de `prices`, recuperar lotes cuando el evento Pub/Sub se retrasa o no existe, y distinguir con certeza cuándo un run terminó con `0` lotes (precios sin cambios) o con $B$ lotes ($B < \text{expectedTotal}$).

## What Changes

- **Relación directa entre colecciones del monitor (`pipelineRuns`, `pipelineItems`) y colecciones del parser de precios (`priceBatches`, `prices`)**:
  - Extender `PriceParserReadRepositoryPort` y `MongoPriceParserReadRepositoryAdapter` con consultas por `correlationId` sobre `priceBatches` (`findBatchesByCorrelationId(String correlationId)`) y sobre `prices` (`countModifiedSkusByCorrelationId(String correlationId)`).
  - Relacionar `pipelineRuns._id` (`correlationId`) ↔ `priceBatches.correlationId` y `prices.correlationId`, así como `pipelineRuns.chunks[i]` (`filePath`, `chunkIndex`) ↔ `priceBatches.{filePath, chunkIndex}` y `pipelineItems._id` (`"{correlationId}:{fileName}"`) ↔ `priceBatches.{correlationId, enactorFileName}`.
- **Completitud de runs basados en lotes (`prices`) y reconciliación de runs sin cambios (`0` lotes)**:
  - Ajustar la regla de completitud de `PipelineProjection` y/o reconciliación para la entidad `prices`: dado que `expectedTotal` cuenta líneas del `.dat` pero `parsed` y `responded` cuentan lotes XML (`price-batch-*.xml`), un run de `prices` con todos sus chunks recibidos (`receivedChunks == totalChunks`) que recibe respuesta para todos sus lotes emitidos (`parsed > 0 && responded == parsed`) y coincide con el total de lotes registrados en `priceBatches` para ese `correlationId` transiciona a `COMPLETED` (`FAILED` si `rejected > 0`).
  - Incorporar reconciliación en `liverflow-backend` para runs de `prices` en estado `DISPATCHED` cuyos chunks ya llegaron (`receivedChunks == totalChunks`) tras una ventana de gracia configurable (`monitor.prices.no-changes-grace-ms`, default `15000` ms, sobreescribible vía `PRICES_NO_CHANGES_GRACE_MS`):
    - Si `priceBatches` tiene `0` documentos para ese `correlationId` y `counters.parsed == 0`, el run se marca como `COMPLETED` con `completedAt = now` y `parsed = 0, responded = 0, accepted = 0` (indicando que el parser procesó el archivo y omitió el envío por tratarse de precios duplicados/sin cambios).
    - Si `priceBatches` tiene $B > 0$ documentos para ese `correlationId` que aún no tenían `pipelineItems` o cuya respuesta ya cerró todos los $B$ lotes (`responded == B`), el monitor sincroniza/reconcilia el estado del run a `COMPLETED` (o `FAILED` si `rejected > 0`).
- **Estado `"skipped"` (`"omitido"`) y corrección de animación de aristas en `liverflow-ui`**:
  - Extender `StageState` en `computeStageStatus.ts` con el valor `"skipped"`.
  - Para runs `COMPLETED` con `parsed == 0` (sin lotes emitidos por deduplicación):
    - `Worker — Parser` se reporta como `"completed"` con etiqueta `"0 lotes · N líneas (sin cambios)"` (o `"0 lotes (sin cambios)"`).
    - `Messaging Response (API)` se reporta como `"skipped"` con etiqueta `"sin envío (duplicados)"`.
  - Para runs de `prices` donde `parsed > 0` representa lotes y `expectedTotal` representa líneas del `.dat`, las etiquetas de progreso de `Worker — Parser` y `Messaging Response (API)` muestran el conteo de lotes (`"{parsed} lote(s) · {expected} líneas"` y `"{responded}/{parsed} lotes ok"`) en lugar de comparar lotes contra líneas (`1/5`) y dejar a `Worker — Parser` en `"active"` cuando todos los lotes ya fueron emitidos y respondidos.
  - Corregir `PipelineDiagram.tsx` (`buildStageEdge`) para que las aristas **solo** se animen cuando la etapa está `"active"` (`animated: isActive`, eliminando `|| targetState === "pending"`), y para que cuando `stages.response.state === "skipped"` el tramo `Parser → Estate Manager → Response` se renderice en gris punteado (`strokeDasharray: "6 4"`, `animated: false`) y `ExternalEndpointNode` no pulse ni muestre actividad en curso.

## Capabilities

### New Capabilities
<!-- Ninguna capacidad nueva; se extienden las capacidades existentes del monitor backend y UI. -->

### Modified Capabilities
- `pos-entity-monitor`: Relación por `correlationId` entre `pipelineRuns`/`pipelineItems` y `priceBatches`/`prices`, regla de completitud por lotes para `prices`, y reconciliación de runs `DISPATCHED` cuando `worker-prices` emite `0` lotes (precios sin cambios) o $B < \text{expectedTotal}$ lotes.
- `pos-entity-monitor-ui`: Nuevo estado visual `"skipped"` (`"omitido"`), cálculo de estado y etiquetas por lotes para `prices` en `computeStageStatus.ts`, y desactivación de animaciones de aristas en etapas `"pending"` / `"skipped"` en `PipelineDiagram.tsx`.

## Impact

- **`liverflow-backend`**:
  - `shared/core/port/out/PriceParserReadRepositoryPort.java` y `ingestion/infra/MongoPriceParserReadRepositoryAdapter.java`: métodos adicionales para consultar lotes por `correlationId` (`findBatchesByCorrelationId`) y contar SKUs modificados por `correlationId` (`countModifiedSkusByCorrelationId`).
  - `ingestion/core/service/PipelineProjection.java`: soporte para completitud de `prices` cuando todos los lotes emitidos han sido respondidos (`responded == parsed`) y todos los chunks llegaron.
  - `query/application/QueryPipelineRunService.java` (y/o reconciliador programado / on-read): reconciliación de runs `DISPATCHED` de `prices` contra `priceBatches` una vez cumplida la ventana `monitor.prices.no-changes-grace-ms`.
  - `src/main/resources/application.yml` y `.env.example`: propiedad opcional `monitor.prices.no-changes-grace-ms: ${PRICES_NO_CHANGES_GRACE_MS:15000}`.
- **`liverflow-ui`**:
  - `src/utils/computeStageStatus.ts`: adición de `"skipped"` a `StageState`, manejo de runs con `parsed == 0` y de runs por lotes (`entity === "prices"`).
  - `src/components/pipeline/StageNode.tsx`: estilos y badge `"omitido"` para `state === "skipped"`.
  - `src/components/pipeline/PipelineDiagram.tsx` y `src/components/pipeline/ExternalEndpointNode.tsx`: corrección de `animated: isActive` en aristas y estilo punteado inactivo para el tramo hacia Estate Manager cuando `response.state === "skipped"`.
  - `src/features/runs/RunDetail.tsx`: mensaje informativo cuando un run completó con `0` lotes emitidos por deduplicación de precios.
