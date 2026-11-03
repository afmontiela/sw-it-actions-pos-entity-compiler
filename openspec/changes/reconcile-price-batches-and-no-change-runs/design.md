# Design

## Context

Véase `proposal.md` para la motivación completa. El estado actual en el código presenta los siguientes puntos críticos:

1. **Modelo de llaves naturales entre las colecciones del monitor y las del parser de precios**:
   - `pipelineRuns._id` (`correlationId`) ↔ `priceBatches.correlationId` y `prices.correlationId`.
   - `pipelineRuns.chunks[i].{filePath, chunkIndex}` ↔ `priceBatches.{filePath, chunkIndex}`.
   - `pipelineItems._id` (`"{correlationId}:{fileName}"`) ↔ `priceBatches.{correlationId, enactorFileName}`.
   - `priceBatches.skus[]` / `pipelineItems.parsed.data.skus[]` ↔ `prices.sku`.
2. **Proyección de completitud (`PipelineProjection.java`)**:
   - Actualmente, `applyResponseEvent` e `applyRequestEvent` calculan:
     ```java
     boolean nextCompleted = expectedTotal != null
         && responded == expectedTotal
         && parsed == expectedTotal;
     ```
   - Para `exrates`, 1 línea del `.dat` = 1 XML (`parsed == expectedTotal`).
   - Para `prices`, $N$ líneas del `.dat` (`expectedTotal = N`) se empaquetan en $B$ lotes (`parsed = B`, con $0 \le B \le N$). Cuando $1 \le B < N$, `parsed == expectedTotal` es `false` y el run jamás transiciona a `COMPLETED`.
3. **Deduplicación en `worker-prices` ($B = 0$ lotes)**:
   - Cuando todos los SKUs del `.dat` tienen exactamente el mismo precio en la colección `prices`, `worker-prices` no inserta ningún documento en `priceBatches` para ese `correlationId` y no publica ningún evento en `worker-messaging-request`.
   - El run queda en `status = DISPATCHED`, `counters.parsed = 0`, `counters.responded = 0`.
4. **Cálculo de estado y animaciones en `liverflow-ui`**:
   - En `computeStageStatus.ts`:
     - Si `run.status === "DISPATCHED"` y `orchestrator.state === "completed"`, `parserState` cae en `"active"` (`"en progreso"`).
     - Si `parsed > 0 && parsed < expected` (p.ej. `1 < 5`), `parserDone` evalúa `parsed >= expected` (`false`), dejando a `Worker — Parser` en `"active"` con etiqueta `"1/5"`.
   - En `PipelineDiagram.tsx`:
     - Línea 228: `animated: isActive || targetState === "pending"` anima cualquier arista cuyo nodo destino esté `"pending"`.
     - `runStillRelyingOnDeps(stages.response.state)` devuelve `true` cuando `response.state` es `"pending"` o `"active"`, haciendo que las aristas hacia `Estate Manager` y `Messaging Response` se animen incluso cuando no se enviará ningún lote.

## Goals / Non-Goals

**Goals:**
- Formalizar en `PriceParserReadRepositoryPort` y `MongoPriceParserReadRepositoryAdapter` las consultas por `correlationId` hacia `priceBatches` y `prices`.
- Permitir que las corridas de `prices` con $1 \le B \le N$ lotes transicionen a `COMPLETED` (o `FAILED` si `rejected > 0`) en cuanto todos los chunks han sido despachados y `responded == parsed`.
- Reconciliar corridas de `prices` que permanecen en `DISPATCHED` tras una ventana de gracia configurable (`monitor.prices.no-changes-grace-ms`, default `15000` ms) consultando `priceBatches` por `correlationId`:
  - Si `priceBatches` tiene `0` lotes para ese `correlationId` y `parsed == 0`, marcar el run como `COMPLETED` (`parsed = 0, responded = 0, accepted = 0`).
  - Si `priceBatches` tiene $B > 0$ lotes y `pipelineItems` aún no los tenía registrados (o el run seguía en `DISPATCHED`/`IN_PROGRESS` pese a tener `responded == B`), sincronizar los lotes faltantes desde `priceBatches` y actualizar el estado del run.
- Representar explícitamente en `liverflow-ui` tanto las corridas por lotes (`1 lote · 5 líneas`) como las corridas sin cambios (`0 lotes · 5 líneas (sin cambios)` y `Messaging Response` en estado `"skipped"` / `"omitido"`), deteniendo toda animación de aristas cuando no hay trabajo activo.

**Non-Goals:**
- Modificar el microservicio externo `worker-prices` ni el contrato de los tópicos Pub/Sub existentes.
- Escribir o mutar documentos en las colecciones externas `priceBatches` o `prices` (el monitor mantiene acceso estrictamente read-only sobre ellas).

## Decisions

### 1. Extensión de `PriceParserReadRepositoryPort` para consultas a nivel `correlationId`
- **Decisión**: Añadir al puerto `PriceParserReadRepositoryPort`:
  - `List<PriceBatchSummary> findBatchesByCorrelationId(String correlationId)`: consulta `priceBatches` con filtro `{ correlationId: correlationId }`, proyectando `{ correlationId, enactorFileName, batchKey, filePath, chunkIndex, batchSeq, skuCount, skus, publishStatus, publishedAt, createdAt }` (excluyendo `xmlContent` para no transferir megabytes innecesarios en listados/reconciliación) y ordenando por `{ chunkIndex: 1, batchSeq: 1 }`.
  - `long countModifiedSkusByCorrelationId(String correlationId)`: ejecuta `countDocuments({ correlationId: correlationId })` sobre la colección `prices`.
- **Alternativa descartada**: Traer `PriceBatchXmlView` completo con `xmlContent` para cada lote de la corrida. Descartado porque `xmlContent` solo se necesita cuando el usuario abre el detalle de un lote específico (`GET .../xml`).

### 2. Regla de completitud para `prices` en `PipelineProjection`
- **Decisión**: En `PipelineProjection.java`, diferenciar la condición de completitud cuando la entidad del run es `"prices"` (o cuando el ítem es un lote de precios):
  - Para entidades ítem-por-ítem (`exrates`): se conserva `expectedTotal != null && responded == expectedTotal && parsed == expectedTotal`.
  - Para `prices`: dado que `expectedTotal` suma las líneas de los chunks (`endLine - startLine + 1`) mientras que `parsed` y `responded` cuentan archivos de lote XML (`price-batch-*.xml`), cuando todos los chunks esperados del orchestrator ya llegaron (`totalChunks != null && receivedChunks != null && receivedChunks >= totalChunks`) y `parsed > 0 && responded >= parsed`:
    - Si un chunk produce múltiples lotes, `worker-prices` inserta todos los lotes del chunk en `priceBatches` antes de terminar. Para evitar que el primer lote respondido (`1/1`) cierre prematuramente un run cuyo segundo lote aún está en vuelo, `PipelineProjection` marca `IN_PROGRESS` (o `COMPLETED` cuando `responded == parsed`) y el servicio de consulta/reconciliación verifica contra `priceBatches.count(correlationId)` que `responded >= batchCountInDb`. Si además `responded == parsed` en `PipelineProjection` y `parsed > 0` con todos los chunks recibidos, `PipelineProjection` transiciona a `COMPLETED` (o `FAILED` si `rejected > 0`); si posteriormente llega otro `worker-messaging-request` de un lote adicional del mismo run, `applyRequestEvent` reabre el run a `IN_PROGRESS` hasta que ese nuevo lote reciba su `worker-messaging-response`.
- **Racional**: En `PipelineProjection.applyRequestEvent`, `nextCompleted` ya se recalcula en cada evento entrante. Si el lote 1 recibe response antes de que llegue el request del lote 2, cuando llega el request del lote 2 `parsed` sube a `2` mientras `responded` es `1`, regresando limpiamente a `IN_PROGRESS` hasta que llega el response del lote 2 (`responded == 2 == parsed` → `COMPLETED`).

### 3. Reconciliación de runs `DISPATCHED` de `prices` (Opción B + vínculo con `priceBatches`)
- **Decisión**: Implementar la reconciliación en `QueryPipelineRunService` (ejecutada de forma transparente al consultar runs por listado o por detalle, con opción de invocarse también desde un scheduler ligero):
  - Condición de elegibilidad:
    1. `"prices".equalsIgnoreCase(run.entity())`
    2. `run.status() == RunStatus.DISPATCHED` (o `IN_PROGRESS` donde `responded == parsed && parsed > 0`)
    3. Todos los chunks esperados han llegado (`totalChunks == null || receivedChunks >= totalChunks`)
    4. Para runs con `parsed == 0`: ha transcurrido al menos `monitor.prices.no-changes-grace-ms` (default `15000` ms) desde `dispatchedAt` (o `lastEventAt` / `uploadedAt`).
  - Acción al reconciliar:
    - Se consulta `priceParserReadRepository.findBatchesByCorrelationId(run.correlationId())`.
    - **Caso A (`batches.isEmpty()` y `parsed == 0`)**: `worker-prices` ya procesó el archivo y no generó lotes porque todos los precios estaban duplicados/sin cambios en BD. Se actualiza el `PipelineRun` en MongoDB con `status = RunStatus.COMPLETED`, `completedAt = Instant.now()`, y se publica `PipelineRunUpdatedEvent` para notificar a clientes WebSocket.
    - **Caso B (`!batches.isEmpty()`)**: Si existen lotes en `priceBatches` que aún no estaban en `pipelineItems` (por ejemplo, si un mensaje de `worker-messaging-request` se perdió o retrasó), se aseguran los `PipelineItem` correspondientes desde los metadatos de `priceBatches` (`enactorFileName`, `skuCount`, `skus`, `publishedAt`) y se actualiza `counters.parsed = Math.max(parsed, batches.size())`. Si `responded >= batches.size()`, el run pasa a `COMPLETED` (o `FAILED` si `rejected > 0`).
- **Racional**: Al reconciliar en lectura (`findById` / `findByFilter`) y persistir la transición en `pipelineRuns`, la consulta a `priceBatches` ocurre **una sola vez** por corrida elegible; una vez que el run queda en `COMPLETED` en MongoDB, las lecturas subsecuentes ya no vuelven a consultar `priceBatches`.

### 4. Nuevo estado `"skipped"` y desactivación de aristas en `liverflow-ui`
- **Decisión**:
  - En `computeStageStatus.ts`:
    - `export type StageState = "completed" | "active" | "pending" | "failed" | "skipped";`
    - Detectar `isBatchEntity = run.entity?.toLowerCase() === "prices"`.
    - Detectar `isNoChangesCompleted = run.status === "COMPLETED" && parsed === 0 && responded === 0`.
    - Cuando `isNoChangesCompleted`:
      - `parser`: `state = "completed"`, `progressLabel = expected > 0 ? "0 lotes · " + expected + " líneas (sin cambios)" : "0 lotes (sin cambios)"`.
      - `response`: `state = "skipped"`, `progressLabel = "sin envío (duplicados)"`.
    - Cuando `isBatchEntity && parsed > 0`:
      - `parserDone` es `true` cuando `allChunksArrived && (run.status === "COMPLETED" || run.status === "FAILED" || responded >= parsed)`.
      - `parser.progressLabel`: `${parsed} ${parsed === 1 ? "lote" : "lotes"}${expected > 0 ? ` · ${expected} líneas` : ""}`.
      - `response.progressLabel`: `${responded}/${parsed} lotes ok` (o con rechazados si `rejected > 0`).
  - En `StageNode.tsx`:
    - Añadir entradas en `STATE_STYLES`, `BADGE_STYLES` y `STATE_LABELS` para `skipped`: borde punteado sutil (`border-dashed border-border bg-surface/60 opacity-75`), badge `"omitido"` en texto `text-muted`, sin animación `animate-pulse`.
  - En `PipelineDiagram.tsx`:
    - Cambiar `animated: isActive || targetState === "pending"` a `animated: isActive` en `buildStageEdge`.
    - Añadir soporte para `"skipped"` en `edgeStroke`: color `var(--color-border)` con `strokeDasharray: "6 4"` y `animated: false`.
    - En la cadena `parser → external-estate-manager → response`, cuando `stages.response.state === "skipped"`, las aristas usan trazo gris punteado con `animated: false` y `runStillRelyingOnDeps` devuelve `false`.

## Risks / Trade-offs

- **[Risk] Archivo `.dat` de precios muy grande que tarda más de 15s en parsear el primer lote** → **Mitigation**: La ventana `monitor.prices.no-changes-grace-ms` es configurable por variable de entorno (`PRICES_NO_CHANGES_GRACE_MS`). Además, si después de que un run fue reconciliado a `COMPLETED` con `parsed = 0` llegara tardíamente un evento real `worker-messaging-request` desde Pub/Sub, `PipelineProjection.applyRequestEvent` actualiza `parsed` a `1` y reabre el estado del run a `IN_PROGRESS` automáticamente (y cuando llegue el response pasará a `COMPLETED` con los lotes reales). Es decir, la reconciliación es **auto-reparable** si un parser lento emite lotes después de la ventana de gracia.
