# Design

## Context

En Servicios Retail ya se implementaron tres nuevos puntos de emisión hacia GCP Pub/Sub:
1. **Orquestador (`comerciounificado.serviciosretail.monitor.orchestrator.control`)**: Publica **siempre 1 evento por corrida** al evaluar la cabecera `[<expectedRecords>]` de SAP o el `COUNT(*)` de una vista de BigQuery, con `status = DISPATCHED | ABORTED_CONTROL_MISMATCH | ABORTED_INVALID_HEADER`, bloque `source` polimórfico (`SAP_GCS_FILE` o `BIGQUERY_VIEW`) y bloque `control` (`headerRaw`, `expectedRecords`, `physicalRecords`, `matches`, `discrepancy`). Si no aborta, publica además los $N$ comandos de chunk en `orchestrator.<entity>`.
2. **Worker-Parser — Validación en memoria (`comerciounificado.serviciosretail.monitor.parser.telemetry`)**: Publica 1 evento por chunk (`status = PARSED_OK | PARSED_WITH_WARNINGS | FAILED_VALIDATION`) con `metrics` (`expectedChunkRecords`, `recordsRead`, `recordsValidFormat`, `recordsInvalidFormat`, `recordsFilteredOut`) y `errorsSample[]`.
3. **Worker-Parser — Persistencia en Mongo del Worker (`comerciounificado.serviciosretail.monitor.worker.persistence`)**: Publica 1 evento por chunk (`status = PERSISTED | PERSISTED_NO_CHANGES | PERSISTED_WITH_ERRORS`) con `statePersistence` (`collection`, `recordsEvaluated`, `recordsInserted`, `recordsUpdated`, `recordsUnchanged`, `recordsDbError`) y `batchPersistence` (`collection`, `recordsToEmit`, `batchesSaved`, `batches[]`).

`liverflow-backend` sigue arquitectura hexagonal con tres guardas estrictos (`CoreNoFrameworkImportsTest`, `ApplicationFrameworkWhitelistTest`, `IngestionFeatureBoundaryTest`). Ver `proposal.md` para la motivación completa.

## Goals / Non-Goals

**Goals:**
- Consumir de forma fail-fast las 3 nuevas suscripciones (`ORCHESTRATOR_CONTROL_SUBSCRIPTION_ID`, `WORKER_PARSER_TELEMETRY_SUBSCRIPTION_ID`, `WORKER_PERSISTENCE_SUBSCRIPTION_ID`) sin valores por defecto en código ni `application.yml`.
- Proyectar de forma idempotente y tolerante a desorden de llegada (`reordering`) los eventos `ORCHESTRATOR_CONTROL`, `ORCHESTRATOR`, `PARSER_TELEMETRY` y `WORKER_PERSISTENCE` sobre `pipelineRuns` sin duplicar `counters.expectedItems` ni agregar chunks ficticios.
- Cerrar de manera reactiva e inmediata en `COMPLETED` las corridas donde todos los chunks reporten `batchesSaved == 0` en `WORKER_PERSISTENCE` (eliminando la necesidad de esperar `PRICES_NO_CHANGES_GRACE_MS` cuando el evento llega), manteniendo el fallback de lectura para corridas legacy.
- Exponer toda la trazabilidad en el API REST (`/api/pipeline/runs/**`) y visualizar las 6 etapas, la Cifra Control, el origen BigQuery y el embudo de validación/persistencia en `liverflow-ui`.

**Non-Goals:**
- Modificar el protocolo del tópico `worker-messaging-request` (sigue transportando el XML crudo).
- Eliminar la compatibilidad hacia atrás con documentos históricos en MongoDB que no tengan los bloques `control`, `parserTelemetry` o `workerPersistence`.

## Decisions

### 1.Separación entre `ORCHESTRATOR_CONTROL` (nivel corrida) y `ORCHESTRATOR` (nivel chunk) sin doble conteo

- **Decisión**:
  - `ORCHESTRATOR_CONTROL` produce un `OrchestratorControlResult` en `PipelineProjection` que actualiza a nivel corrida: `source` (incluyendo `type`, `uri`, `bigQuery` y `controlEventId`), el nuevo subdocumento `control` (`headerRaw`, `expectedRecords`, `physicalRecords`, `matches`, `discrepancy`, `status`, `totalChunkCount`, `eventId`) y fija `counters.expectedItems = control.physicalRecords` (cuando `physicalRecords != null`). **Nunca** añade elementos a `chunks[]`.
  - Si `ORCHESTRATOR_CONTROL` trae `status` `ABORTED_CONTROL_MISMATCH` o `ABORTED_INVALID_HEADER`, la corrida transiciona directamente a `PipelineRunStatus.CONTROL_MISMATCH` con `completedAt = event.publishTime()`.
  - `ORCHESTRATOR` (el comando por chunk) sigue agregando el `Chunk` (con `chunkIndex != null`) a `chunks[]`. Para evitar duplicar `counters.expectedItems` cuando ambos eventos llegan en cualquier orden:
    - Si el `PipelineRun` ya tiene `control != null && control.physicalRecords() != null`, `ORCHESTRATOR` pone `expectedItemsInc = 0`.
    - Si `ORCHESTRATOR` llegó antes que `ORCHESTRATOR_CONTROL` y sumó `endLine - startLine + 1` a `counters.expectedItems`, cuando llega `ORCHESTRATOR_CONTROL` con `control.physicalRecords != null` el adaptador Mongo hace `$set("counters.expectedItems", control.physicalRecords())` para que el valor autoritativo sea siempre `physicalRecords` sin duplicarse.
- **Alternativas consideradas**: Reutilizar `ORCHESTRATOR` para ambos tópicos. Se descartó porque causaría doble incremento en `counters.expectedItems` y agregaría un chunk con `chunkIndex = null` en `chunks[]`.

### 2. Acumulación idempotente por chunk para `PARSER_TELEMETRY` y `WORKER_PERSISTENCE`

- **Decisión**:
  - Guardar en `PipelineRun` dos bloques agregados (`parserTelemetry` y `workerPersistence`) que contienen tanto los totales acumulados de la corrida como el conjunto de `processedChunkIndices` (o lista de resúmenes por chunk `chunks[]`) para garantizar **idempotencia ante reentregas de Pub/Sub**:
    - Si un evento `PARSER_TELEMETRY` (o `WORKER_PERSISTENCE`) trae un `chunkIndex` que ya está registrado en `parserTelemetry.chunks` (o `workerPersistence.chunks`), la proyección retorna `NoOpResult("duplicate telemetry/persistence for chunkIndex")` y no vuelve a incrementar los contadores.
  - En `parserTelemetry`: se acumulan `expectedChunkRecords`, `recordsRead`, `recordsValidFormat`, `recordsInvalidFormat`, `recordsFilteredOut`, `completedChunks`, y se concatenan los elementos de `errorsSample` (hasta un tope seguro en el documento, ej. 50 muestras por corrida) junto con el `eventId` del evento crudo.
  - En `workerPersistence`: se guardan `stateCollection`, `batchesCollection`, y se acumulan `recordsEvaluated`, `recordsInserted`, `recordsUpdated`, `recordsUnchanged`, `recordsDbError`, `recordsToEmit`, `batchesSaved`, `completedChunks` y la lista de lotes reportados.

### 3. Reconciliación universal de corridas con `WORKER_PERSISTENCE`

- **Decisión**:
  - En `PipelineProjection.reconcileRunStatus(PipelineRun run)`:
    - Cuando `run.workerPersistence()` está presente y `workerPersistence.completedChunks() >= totalExpectedChunks(run)` (todos los chunks declarados por el Orquestador ya completaron su persistencia en la Mongo del worker):
      - El número total de lotes esperados de la corrida es `expectedBatches = workerPersistence.batchesSaved()`.
      - **Caso 0 lotes (`expectedBatches == 0`)**: Si no hubo errores (`recordsInvalidFormat == 0 && recordsDbError == 0`), la corrida transiciona inmediatamente a `COMPLETED` (o `PARTIAL` si hubo registros inválidos/errores de BD). Esto cierra las corridas sin cambios al instante sin esperar los 15 segundos de `PRICES_NO_CHANGES_GRACE_MS`.
      - **Caso $B > 0$ lotes (`expectedBatches > 0`)**: La corrida espera hasta que `counters.responded >= expectedBatches`, cerrando en `COMPLETED` si `counters.accepted >= expectedBatches` y no hubo errores previos, o `PARTIAL` en caso contrario.
    - Para corridas o entidades que aún no emiten `WORKER_PERSISTENCE` (ej. `exrates` hoy), se preserva intacta la regla de reconciliación existente.

### 4. Representación visual de las 6 etapas en `liverflow-ui`

- **Decisión**:
  - Extender `PipelineStageStatuses` en `computeStageStatus.ts` con `parserTelemetry` y `workerPersistence` (manteniendo `gcs`, `orchestrator`, `parser` para Messaging Request y `response` para Messaging Response):
    - `gcs`: etiquetado dinámicamente como `"GCS Upload"` para `SAP_GCS_FILE` (o runs legacy) y `"BigQuery View"` cuando `source.type === "BIGQUERY_VIEW"` (mostrando `completed` desde el inicio de la corrida BQ).
    - `orchestrator`: muestra el resultado de Cifra Control (`"Cuadre OK · 1,000 reg"` o estado `"error"` con `"Descuadre (-150)"` cuando `status === "CONTROL_MISMATCH"` o `control.matches === false`).
    - `parserTelemetry`: muestra `"998 válidos · 2 inv."` (en `"completed"` o `"error"` si `FAILED_VALIDATION`).
    - `workerPersistence`: muestra `"50 nuevos · 350 edit. · 98 igual"` y `"2 lotes en BD"` (o `"0 lotes (sin cambios)"`).
    - `parser` (`Messaging Request`) y `response` (`Messaging Response`): pasan a `"skipped"` cuando `workerPersistence` completó todos los chunks con `batchesSaved === 0` o cuando la corrida abortó en `CONTROL_MISMATCH`.

## Risks / Trade-offs

- **[Risk] Desorden de llegada entre `ORCHESTRATOR_CONTROL` y `ORCHESTRATOR` (chunks)** → **Mitigation**: `MongoPipelineRunRepositoryAdapter` usa operaciones parciales (`$set` sobre `control` y `source.*`, `$addToSet` / `$push` sobre `chunks`) de modo que ninguno sobrescribe los campos del otro, y `counters.expectedItems` se corrige con `$set` al valor de `control.physicalRecords` cuando llega el evento de control.
- **[Risk] Violación de los 3 guards arquitectónicos de `liverflow-backend`** → **Mitigation**: Todos los records nuevos (`ControlInfo`, `BigQuerySource`, `ParserTelemetrySummary`, `WorkerPersistenceSummary`) se declaran como records Java puros en `shared.core.model`; el parseo JSON con Jackson permanece en `IngestEventService` (ya whitelisted en `ApplicationFrameworkWhitelistTest`).
- **[Risk] Tests de contexto (`LiverFlowApplicationTests`) fallan por las 3 nuevas variables de entorno obligatorias** → **Mitigation**: Añadir placeholders de prueba para `ORCHESTRATOR_CONTROL_SUBSCRIPTION_ID`, `WORKER_PARSER_TELEMETRY_SUBSCRIPTION_ID` y `WORKER_PERSISTENCE_SUBSCRIPTION_ID` en `@SpringBootTest(properties = ...)` de `LiverFlowApplicationTests`.

## Migration Plan

1. Crear en GCP Pub/Sub los tópicos y suscripciones `comerciounificado.serviciosretail.monitor.orchestrator.control(-sub)`, `comerciounificado.serviciosretail.monitor.parser.telemetry(-sub)` y `comerciounificado.serviciosretail.monitor.worker.persistence(-sub)`.
2. Exportar en el entorno de `liverflow-backend` las variables `ORCHESTRATOR_CONTROL_SUBSCRIPTION_ID`, `WORKER_PARSER_TELEMETRY_SUBSCRIPTION_ID` y `WORKER_PERSISTENCE_SUBSCRIPTION_ID`.
3. Desplegar `liverflow-backend` y `liverflow-ui`. Los documentos existentes en `pipelineRuns` sin los nuevos bloques se deserializan con valores `null` y siguen renderizándose en la UI con el comportamiento previo.
