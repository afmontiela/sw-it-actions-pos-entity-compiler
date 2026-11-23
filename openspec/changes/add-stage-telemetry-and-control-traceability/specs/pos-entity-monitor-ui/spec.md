# Spec Delta

## ADDED Requirements

### Requirement: Visualización de las 6 etapas del pipeline y estado `CONTROL_MISMATCH` en `liverflow-ui`

El frontend (`liverflow-ui`) SHALL soportar el estado de corrida `CONTROL_MISMATCH` y los stages `ORCHESTRATOR_CONTROL`, `PARSER_TELEMETRY` y `WORKER_PERSISTENCE` en `computeStageStatus.ts`, `PipelineDiagram.tsx`, `RunStatusBadge.tsx`, `RunsDashboard.tsx` y `EventsExplorer.tsx`, representando en el diagrama las etapas de Origen (`GCS / BigQuery`), Orquestador y Cifra Control, Telemetría del Parser, Persistencia del Worker, Messaging Request y Messaging Response.

#### Scenario: Corrida en CONTROL_MISMATCH marca error en el nodo del Orquestador y omite etapas posteriores
- **WHEN** el usuario visualiza una corrida con `status="CONTROL_MISMATCH"` y `control.matches=false`
- **THEN** `RunStatusBadge` muestra el estado de error de cifra control (`Descuadre Control` / `CONTROL_MISMATCH`) con estilo `status-danger`
- **AND** en `PipelineDiagram` el nodo de Orquestador/Control se muestra en estado `"error"` con el detalle de la discrepancia y las etapas posteriores permanecen inactivas

#### Scenario: Nodos de Parser Telemetry y Worker Persistence reflejan progreso y estado skipped sin cambios
- **WHEN** una corrida completa con `workerPersistence.batchesSaved = 0` y `workerPersistence.recordsUnchanged > 0`
- **THEN** el nodo de `Parser Telemetry` muestra los registros validados en estado `"completed"`, el nodo de `Worker Persistence` muestra `"0 lotes · N sin cambios"` en `"completed"`, y los nodos de envío a Enactor se muestran en estado `"skipped"`

### Requirement: Tarjetas de Cifra Control, Origen Multi-Fuente y Embudo del Worker en `RunDetail`

En `/monitoring/runs/:correlationId`, `RunDetail` SHALL mostrar: (1) los metadatos de origen tanto para `SAP_GCS_FILE` como para `BIGQUERY_VIEW` (`projectId`, `dataset`, `viewName`, `jobId`), (2) la validación de **Cifra Control** (`expectedRecords` de cabecera `[n]` o `COUNT` de BQ vs `physicalRecords` y `discrepancy`, con enlace al evento `ORCHESTRATOR_CONTROL`), y (3) el desglose de **Telemetría del Parser** (incluyendo tabla de `errorsSample` si existen líneas inválidas) y **Persistencia en Mongo del Worker** (`recordsInserted`, `recordsUpdated`, `recordsUnchanged`, `batchesSaved`).

#### Scenario: Visualización de Cifra Control y desglose de persistencia del worker en RunDetail
- **WHEN** el usuario abre `/monitoring/runs/:correlationId` para una corrida con bloques `control`, `parserTelemetry` y `workerPersistence`
- **THEN** la vista muestra la comparativa `Esperados (Cabecera)` vs `Físicos Leídos` con badge de cuadre (`Cuadre OK` o `Descuadre`) y CTA para ver el evento crudo `controlEventId`
- **AND** muestra los contadores de validación (`recordsValidFormat`, `recordsInvalidFormat`) y de persistencia en la Mongo del worker (`recordsInserted`, `recordsUpdated`, `recordsUnchanged`, `batchesSaved`)
- **AND** si `parserTelemetry.errorsSample` no está vacío, renderiza la tabla de errores de formato con línea, llave (`recordKey`), código y mensaje

#### Scenario: Filtros y badges para los nuevos stages y listeners en EventsExplorer
- **WHEN** el usuario abre `/monitoring/events`
- **THEN** el selector de `stage` incluye `ORCHESTRATOR_CONTROL`, `PARSER_TELEMETRY` y `WORKER_PERSISTENCE`, y el selector/sugerencias de `listener` incluye `orchestrator-control`, `worker-parser-telemetry` y `worker-persistence`
