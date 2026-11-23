# Proposal

## Why

Actualmente el monitor (`liverflow-backend` y `liverflow-ui`) sólo observa cuatro puntos del pipeline (`GCS_UPLOAD`, `ORCHESTRATOR`, `WORKER_MESSAGING_REQUEST`, `WORKER_MESSAGING_RESPONSE` más `DLQ`), lo que deja tres puntos ciegos críticos frente a la evolución de Servicios Retail:
1. **Falta de trazabilidad de la Cifra Control y de nuevos orígenes (BigQuery)**: Los archivos SAP ahora incluyen una cabecera `[<expectedRecords>]` en la línea 1 (y los nuevos módulos tendrán vistas de BigQuery como origen con su propio `COUNT(*)`), y el Orquestador publica siempre un evento resumen por corrida en el tópico `comerciounificado.serviciosretail.monitor.orchestrator.control` (`status = DISPATCHED | ABORTED_CONTROL_MISMATCH | ABORTED_INVALID_HEADER`). Sin consumir este evento ni modelar el bloque `control` y el `source` polimórfico (`SAP_GCS_FILE` | `BIGQUERY_VIEW`), el monitor no puede mostrar ni alertar descuadres de cifra control ni corridas abortadas antes del chunking.
2. **Caja negra en la validación de formato del parser (`PARSER_TELEMETRY`) y en la persistencia en la Mongo del worker (`WORKER_PERSISTENCE`)**: El worker de `prices` (y los futuros módulos) ahora emiten dos eventos por chunk en tópicos compartidos: `comerciounificado.serviciosretail.monitor.parser.telemetry` (lectura y validación de formato en memoria con `recordsRead`, `recordsValidFormat`, `recordsInvalidFormat`, `recordsFilteredOut` y `errorsSample`) y `comerciounificado.serviciosretail.monitor.worker.persistence` (comparación y upsert contra la colección de estado `<entidad>` con `recordsInserted`, `recordsUpdated`, `recordsUnchanged`, `recordsDbError`, más los lotes guardados en `<entidad>Batches` con `batchesSaved` y `batches[]`). Consumir ambos eventos permite auditar la ecuación completa de registros por etapa y cerrar corridas sin cambios (`PERSISTED_NO_CHANGES`, `batchesSaved == 0`) de forma inmediata y reactiva por eventos.

## What Changes

- **Tres nuevos stages y listeners Pub/Sub en `liverflow-backend` (sin valores por defecto en código ni `application.yml`, fail-fast al arranque)**:
  - Extender `PipelineStage` (core y persistencia) con `ORCHESTRATOR_CONTROL`, `PARSER_TELEMETRY` y `WORKER_PERSISTENCE`.
  - Registrar en `application.yml` bajo `monitor.pubsub.listeners.*` tres nuevos listeners con suscripciones dedicadas leídas de variables de entorno obligatorias:
    - `orchestrator-control` → `${ORCHESTRATOR_CONTROL_SUBSCRIPTION_ID}` → `orchestratorControlEventHandler` (`OrchestratorControlEventHandler` bajo `ingestion.inbound.orchestrator`).
    - `worker-parser-telemetry` → `${WORKER_PARSER_TELEMETRY_SUBSCRIPTION_ID}` → `workerParserTelemetryEventHandler` (`WorkerParserTelemetryEventHandler` bajo `ingestion.inbound.worker.telemetry`).
    - `worker-persistence` → `${WORKER_PERSISTENCE_SUBSCRIPTION_ID}` → `workerPersistenceEventHandler` (`WorkerPersistenceEventHandler` bajo `ingestion.inbound.worker.persistence`).
- **Enriquecimiento del agregado `PipelineRun`, estado `CONTROL_MISMATCH` y proyección por etapa**:
  - Añadir `CONTROL_MISMATCH` a `PipelineRunStatus` (y `PipelineRun.Status` en persistencia) para corridas abortadas por el Orquestador (`ABORTED_CONTROL_MISMATCH` o `ABORTED_INVALID_HEADER`), contabilizándolas como fallidas (`failed`) en el resumen por dominio.
  - Extender `PipelineRun.Source` para soportar origen polimórfico (`type`: `SAP_GCS_FILE` | `BIGQUERY_VIEW`, `uri`, metadatos `bigQuery` con `projectId`, `dataset`, `viewName`, `jobId`, `queryTimestamp`, `filterCriteria`, y puntero `controlEventId`).
  - Incorporar en `PipelineRun` (core, `@Document` MongoDB y DTO REST `PipelineRunResponse`):
    - Bloque `control` (`headerRaw`, `expectedRecords`, `physicalRecords`, `matches`, `discrepancy`, `orchestratorStatus`, `controlEventId`).
    - Bloque `parserTelemetry` agregado a nivel corrida (y detalle por chunk) con `expectedChunkRecords`, `recordsRead`, `recordsValidFormat`, `recordsInvalidFormat`, `recordsFilteredOut`, `completedChunks`, `errorsSample[]` y punteros `eventIds`.
    - Bloque `workerPersistence` agregado a nivel corrida (y detalle por chunk) con `stateCollection`, `batchesCollection`, `recordsEvaluated`, `recordsInserted`, `recordsUpdated`, `recordsUnchanged`, `recordsDbError`, `recordsToEmit`, `batchesSaved`, `completedChunks` y punteros `eventIds`.
  - Actualizar `PipelineProjection` e `IngestEventService` para:
    - Proyectar `ORCHESTRATOR_CONTROL` a nivel corrida (fijando `source`, `control`, `expectedItems = physicalRecords` y transicionando a `CONTROL_MISMATCH` si `status` es `ABORTED_*`, sin agregar entradas ficticias a `chunks[]` ni duplicar `expectedItems` cuando lleguen los eventos `ORCHESTRATOR` de cada chunk, y tolerando desorden de llegada entre `ORCHESTRATOR_CONTROL` y `ORCHESTRATOR`).
    - Proyectar `PARSER_TELEMETRY` de forma idempotente por `chunkIndex` (acumulando métricas de validación de formato y `errorsSample`).
    - Proyectar `WORKER_PERSISTENCE` de forma idempotente por `chunkIndex` (acumulando métricas de delta en la Mongo del worker y `batchesSaved`, y cerrando la corrida en `COMPLETED` inmediatamente cuando todos los chunks esperados hayan persistido y la suma de `batchesSaved` sea `0`).
- **Visualización de las 6 etapas, Cifra Control, Telemetría de Formato y Persistencia del Worker en `liverflow-ui`**:
  - Extender `types.ts` con los nuevos `PipelineStage`, `ListenerName`, `RunStatus` (`"CONTROL_MISMATCH"`), y los bloques `control`, `parserTelemetry`, `workerPersistence` y `source.bigQuery` en `PipelineRunResponse`.
  - Actualizar `computeStageStatus.ts` y `PipelineDiagram.tsx` para representar las etapas de trazabilidad enriquecida (`Origen GCS / BigQuery` → `Orchestrator & Control` → `Parser Telemetry` → `Worker Persistence` → `Messaging Request` → `Estate Manager` → `Messaging Response`), reflejando errores de cifra control (`CONTROL_MISMATCH`), advertencias/errores de formato y estado `"skipped"` cuando `batchesSaved == 0`.
  - Actualizar `RunDetail.tsx`, `RunsTable.tsx`, `RunStatusBadge.tsx`, `EventsFilters.tsx`, `EventsTable.tsx` y `EventDetail.tsx` para mostrar:
    - Tarjeta de **Cifra Control y Origen** (comparativa `expectedRecords` vs `physicalRecords`, `headerRaw` `[1000]` o metadatos de `BigQuery`, badge de cuadre/descuadre y link al evento `ORCHESTRATOR_CONTROL`).
    - Tarjeta de **Validación del Parser y Persistencia en Mongo del Worker** (embudo de registros: leídos, válidos, inválidos con tabla de `errorsSample`, insertados, actualizados, sin cambios y lotes guardados en BD, más links a los eventos crudos).

## Capabilities

### New Capabilities
<!-- Ninguna capacidad raíz nueva; se extienden las capacidades existentes del monitor backend y UI. -->

### Modified Capabilities
- `pos-entity-monitor`: Nuevos listeners obligatorios `orchestrator-control` (`ORCHESTRATOR_CONTROL_SUBSCRIPTION_ID`), `worker-parser-telemetry` (`WORKER_PARSER_TELEMETRY_SUBSCRIPTION_ID`) y `worker-persistence` (`WORKER_PERSISTENCE_SUBSCRIPTION_ID`); nuevos stages `ORCHESTRATOR_CONTROL`, `PARSER_TELEMETRY` y `WORKER_PERSISTENCE`; estado `CONTROL_MISMATCH`; persistencia y exposición REST de `source` polimórfico (GCS/BigQuery), bloque `control` (cifra control), `parserTelemetry` (con `errorsSample`) y `workerPersistence` (delta en Mongo del worker y cierre reactivo cuando `batchesSaved == 0`).
- `pos-entity-monitor-ui`: Soporte visual para el estado `CONTROL_MISMATCH`, nuevos stages en el diagrama de pipeline (`PipelineDiagram` / `computeStageStatus`), tarjetas de Cifra Control / Origen BigQuery y de Telemetría + Persistencia del Worker (incluyendo tabla de `errorsSample`) en `RunDetail`, y filtros/badges para los 3 nuevos stages y listeners en `EventsExplorer` y `EventDetail`.

## Impact

- **`liverflow-backend`**:
  - Configuración: `src/main/resources/application.yml` y `.env.example` (`ORCHESTRATOR_CONTROL_SUBSCRIPTION_ID`, `WORKER_PARSER_TELEMETRY_SUBSCRIPTION_ID`, `WORKER_PERSISTENCE_SUBSCRIPTION_ID`).
  - Handlers inbound: `OrchestratorControlEventHandler`, `WorkerParserTelemetryEventHandler`, `WorkerPersistenceEventHandler`.
  - Modelos y Persistencia: `PipelineStage`, `PipelineRunStatus`, `PipelineRun` (core y `@Document`), `PipelineRunDocumentMapper`, `PipelineRunRepositoryPort`, `MongoPipelineRunRepositoryAdapter`.
  - Proyección y Aplicación: `PipelineProjection`, `PipelineProjectionContext`, `PipelineProjectionResult`, `IngestEventService`, `QueryPipelineRunService`.
  - REST DTOs y Mappers: `PipelineRunResponse`, `PipelineRunDtoMapper`.
- **`liverflow-ui`**:
  - Tipos y utilidades: `src/api/types.ts`, `src/utils/computeStageStatus.ts`.
  - Componentes y vistas: `src/components/pipeline/PipelineDiagram.tsx`, `src/components/runs/RunStatusBadge.tsx`, `src/features/runs/RunsTable.tsx`, `src/features/runs/RunDetail.tsx`, `src/features/events/EventsFilters.tsx`, `src/features/events/EventsTable.tsx`, `src/features/events/EventDetail.tsx`.
- **Documentación**:
  - `AGENTS.md` y `liverflow-backend/.env.example` actualizados con los 3 nuevos listeners y variables de entorno.
