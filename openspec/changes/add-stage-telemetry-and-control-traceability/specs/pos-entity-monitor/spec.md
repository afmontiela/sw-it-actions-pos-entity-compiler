# Spec Delta

## ADDED Requirements

### Requirement: Listeners Pub/Sub para control de orquestación, telemetría del parser y persistencia del worker

El módulo `liverflow-backend` SHALL registrar tres listeners adicionales bajo `monitor.pubsub.listeners.*` con suscripciones obligatorias por variables de entorno (fail-fast al arranque si faltan): `orchestrator-control` (`${ORCHESTRATOR_CONTROL_SUBSCRIPTION_ID}`, stage `ORCHESTRATOR_CONTROL`), `worker-parser-telemetry` (`${WORKER_PARSER_TELEMETRY_SUBSCRIPTION_ID}`, stage `PARSER_TELEMETRY`) y `worker-persistence` (`${WORKER_PERSISTENCE_SUBSCRIPTION_ID}`, stage `WORKER_PERSISTENCE`).

#### Scenario: Arranque falla si falta cualquiera de las tres nuevas suscripciones
- **WHEN** se arranca `liverflow-backend` sin definir `ORCHESTRATOR_CONTROL_SUBSCRIPTION_ID`, `WORKER_PARSER_TELEMETRY_SUBSCRIPTION_ID` o `WORKER_PERSISTENCE_SUBSCRIPTION_ID`
- **THEN** Spring falla fast al inicializar el contexto mencionando el placeholder o suscripción faltante
- **AND** el proceso termina con código de salida distinto de 0

#### Scenario: Registro y log de eventos en los tres nuevos listeners
- **WHEN** llega un mensaje a cualquiera de las suscripciones `ORCHESTRATOR_CONTROL_SUBSCRIPTION_ID`, `WORKER_PARSER_TELEMETRY_SUBSCRIPTION_ID` o `WORKER_PERSISTENCE_SUBSCRIPTION_ID`
- **THEN** el handler correspondiente registra una línea `INFO` con `messageId`, `publishTime`, `attributes` y `payloadUtf8`
- **AND** persiste el evento en `pipelineEvents` con su `stage` respectivo (`ORCHESTRATOR_CONTROL`, `PARSER_TELEMETRY` o `WORKER_PERSISTENCE`) preservando `payloadRaw`

### Requirement: Proyección de `ORCHESTRATOR_CONTROL` con cifra control, origen polimórfico y estado `CONTROL_MISMATCH`

Al recibir un evento con stage `ORCHESTRATOR_CONTROL`, el monitor SHALL hacer upsert del `PipelineRun` por `correlationId` persistiendo el origen polimórfico (`source.type` = `SAP_GCS_FILE` o `BIGQUERY_VIEW` y metadatos `source.bigQuery`) y el bloque `control` (`headerRaw`, `expectedRecords`, `physicalRecords`, `matches`, `discrepancy`, `status`, `controlEventId`), sin añadir entradas ficticias a `chunks[]` ni duplicar `counters.expectedItems` frente a los eventos `ORCHESTRATOR` de cada chunk.

#### Scenario: Corrida con cifra control válida fija expectedItems sin duplicar con los chunks
- **WHEN** llega un evento `ORCHESTRATOR_CONTROL` con `correlationId="corr-1"`, `status="DISPATCHED"`, `control.expectedRecords=1000`, `control.physicalRecords=1000`, `control.matches=true` y posteriormente llegan 2 eventos `ORCHESTRATOR` con `chunkIndex=0` (500 líneas) y `chunkIndex=1` (500 líneas)
- **THEN** el documento en `pipelineRuns` tiene `control.expectedRecords=1000`, `control.physicalRecords=1000`, `control.matches=true`, `counters.expectedItems=1000` (sin duplicarse a 2000) y `chunks` con exactamente 2 elementos (`chunkIndex` 0 y 1)
- **AND** el mismo estado final se alcanza si el evento `ORCHESTRATOR` del chunk llega antes que `ORCHESTRATOR_CONTROL`

#### Scenario: Corrida abortada por descuadre de cifra control o cabecera inválida pasa a CONTROL_MISMATCH
- **WHEN** llega un evento `ORCHESTRATOR_CONTROL` con `status="ABORTED_CONTROL_MISMATCH"` o `status="ABORTED_INVALID_HEADER"` y `totalChunkCount=0`
- **THEN** el `PipelineRun` queda en `status="CONTROL_MISMATCH"` con `completedAt` poblado, `control.matches=false` y `control.discrepancy` (o `headerRaw`) persistido
- **AND** en `GET /api/pipeline/domains` la corrida se contabiliza dentro de `counters.failed`

#### Scenario: Origen BigQuery se persiste y expone en `source`
- **WHEN** llega un evento `ORCHESTRATOR_CONTROL` (u `ORCHESTRATOR`) con `source.type="BIGQUERY_VIEW"` y objeto `source.bigQuery` (`projectId`, `dataset`, `viewName`, `jobId`, `queryTimestamp`, `filterCriteria`)
- **THEN** `GET /api/pipeline/runs/{correlationId}` devuelve `source.type="BIGQUERY_VIEW"`, `source.uri` y el subobjeto `source.bigQuery` completo junto con el bloque `control`

### Requirement: Proyección de `PARSER_TELEMETRY` con métricas de validación y muestra de errores

Al recibir un evento con stage `PARSER_TELEMETRY`, el monitor SHALL actualizar de forma idempotente por `chunkIndex` el bloque `parserTelemetry` del `PipelineRun` (`expectedChunkRecords`, `recordsRead`, `recordsValidFormat`, `recordsInvalidFormat`, `recordsFilteredOut`, `completedChunks`, `errorsSample[]` y `eventIds`) y notificar `run.updated` por WebSocket.

#### Scenario: Acumulación idempotente de telemetría de formato de múltiples chunks
- **WHEN** llegan dos eventos `PARSER_TELEMETRY` para `correlationId="corr-1"` con `chunkIndex=0` (`recordsRead=500, recordsValidFormat=498, recordsInvalidFormat=2`, 2 entradas en `errorsSample`) y `chunkIndex=1` (`recordsRead=500, recordsValidFormat=500, recordsInvalidFormat=0`)
- **THEN** `pipelineRuns.parserTelemetry` refleja `recordsRead=1000`, `recordsValidFormat=998`, `recordsInvalidFormat=2`, `completedChunks=2` y los 2 errores en `errorsSample`
- **AND** si Pub/Sub reentrega el evento del `chunkIndex=0`, las métricas no se duplican

### Requirement: Proyección de `WORKER_PERSISTENCE` con delta en Mongo del worker y cierre reactivo sin cambios

Al recibir un evento con stage `WORKER_PERSISTENCE`, el monitor SHALL actualizar de forma idempotente por `chunkIndex` el bloque `workerPersistence` del `PipelineRun` (`stateCollection`, `batchesCollection`, `recordsEvaluated`, `recordsInserted`, `recordsUpdated`, `recordsUnchanged`, `recordsDbError`, `recordsToEmit`, `batchesSaved`, `completedChunks` y `eventIds`), y reconciliar el estado de la corrida usando `batchesSaved` como el total de lotes esperados.

#### Scenario: Corrida donde todos los chunks reportan 0 lotes guardados cierra inmediatamente en COMPLETED
- **WHEN** una corrida con `totalChunkCount=2` recibe los eventos `WORKER_PERSISTENCE` de `chunkIndex=0` y `chunkIndex=1` ambos con `status="PERSISTED_NO_CHANGES"`, `recordsUnchanged=500` y `batchesSaved=0`
- **THEN** el `PipelineRun` transiciona inmediatamente a `status="COMPLETED"` con `completedAt` poblado, sin esperar la ventana `monitor.prices.no-changes-grace-ms`
- **AND** `workerPersistence` expone `recordsEvaluated=1000`, `recordsUnchanged=1000`, `batchesSaved=0`

#### Scenario: Reconciliación por lotes esperados reportados en WORKER_PERSISTENCE
- **WHEN** una corrida recibe `WORKER_PERSISTENCE` para todos sus chunks sumando `batchesSaved=3` y posteriormente recibe las 3 respuestas en `WORKER_MESSAGING_RESPONSE` con `acceptedCount > 0`
- **THEN** el `PipelineRun` transiciona a `status="COMPLETED"` (o `PARTIAL` si algún lote fue rechazado o si hubo `recordsInvalidFormat > 0` / `recordsDbError > 0`)
