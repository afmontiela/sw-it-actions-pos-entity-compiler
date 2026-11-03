# pos-entity-monitor-ui Delta Specification

## ADDED Requirements

### Requirement: Cálculo de estado por lotes y estado `"skipped"` en `computeStageStatus`

El UI SHALL distinguir en `computeStageStatus` las corridas por lotes (`entity === "prices"`) de las corridas ítem-por-ítem, y SHALL soportar el estado `"skipped"` (`"omitido"`). Cuando una corrida está `COMPLETED` con `counters.parsed == 0`, `Worker — Parser` SHALL tener `state="completed"` con etiqueta de `0` lotes sin cambios, y `Messaging Response (API)` SHALL tener `state="skipped"` con etiqueta `"sin envío (duplicados)"`.

#### Scenario: Corrida de precios completada con 0 lotes emitidos (precios duplicados en BD)
- **WHEN** `computeStageStatus(run)` recibe un run con `status="COMPLETED"`, `counters.expectedTotal=5`, `counters.parsed=0`, `counters.responded=0` y `counters.accepted=0`
- **THEN** `parser.state` es `"completed"` y `parser.progressLabel` es `"0 lotes · 5 líneas (sin cambios)"`
- **AND** `response.state` es `"skipped"` y `response.progressLabel` es `"sin envío (duplicados)"`

#### Scenario: Corrida de precios completada con lotes agrupados (`parsed < expectedTotal`)
- **WHEN** `computeStageStatus(run)` recibe un run con `entity="prices"`, `status="COMPLETED"`, `counters.expectedTotal=5`, `counters.parsed=1`, `counters.responded=1` y `counters.accepted=1`
- **THEN** `parser.state` es `"completed"` y `parser.progressLabel` es `"1 lote · 5 líneas"`
- **AND** `response.state` es `"completed"` y `response.progressLabel` es `"1/1 lotes ok"`

#### Scenario: Corrida de precios con respuesta completa mientras el status persiste en IN_PROGRESS o DISPATCHED
- **WHEN** `computeStageStatus(run)` recibe un run de `entity="prices"` con `receivedChunks == totalChunks`, `counters.parsed=1` y `counters.responded=1` (`counters.rejected=0`)
- **THEN** `parser.state` es `"completed"` (nunca `"active"` con `"1/5"`) y `response.state` es `"completed"`

### Requirement: Aristas sin animación en etapas `"pending"` o `"skipped"` en `PipelineDiagram`

El componente `PipelineDiagram` SHALL animar una arista únicamente cuando la etapa correspondiente está en estado `"active"`. Las aristas hacia etapas en estado `"pending"` o `"skipped"`, así como el tramo `Parser → Estate Manager → Messaging Response` cuando `response.state === "skipped"`, SHALL renderizarse sin animación (`animated: false`) y con trazo gris atenuado.

#### Scenario: Tramo hacia Estate Manager y Messaging Response cuando no hubo lotes que enviar (`skipped`)
- **WHEN** se renderiza `PipelineDiagram` para un run cuyo `stages.response.state` es `"skipped"`
- **THEN** la tarjeta `Messaging Response (API)` muestra el badge `"omitido"` en tono neutro sin pulso
- **AND** las aristas `parser → external-estate-manager` y `external-estate-manager → response` tienen `animated: false` y trazo punteado gris (`strokeDasharray: "6 4"`)
- **AND** el nodo `Estate Manager` conserva su indicador de salud (`UP`/`DOWN`/`UNKNOWN`) pero NO muestra pulso de tráfico en curso para la corrida

#### Scenario: Arista hacia una etapa en estado `pending` no se anima
- **WHEN** se renderiza `PipelineDiagram` para un run donde una etapa tiene `state="pending"` (y no `"active"`)
- **THEN** la arista entrante a esa etapa tiene `animated: false`
