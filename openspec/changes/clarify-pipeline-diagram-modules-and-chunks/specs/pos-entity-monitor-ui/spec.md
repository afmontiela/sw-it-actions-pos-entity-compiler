# Spec Delta

## MODIFIED Requirements

### Requirement: Nuevo nodo "Estate Manager" en el `PipelineDiagram`

El diagrama del detalle de corrida SHALL dibujar un nodo por cada endpoint externo de health dentro del módulo Worker Messaging, entre Request XML y Response. Los edges que entran o salen de ese nodo SHALL ser dashed. El color del nodo SHALL mapear al status: verde para `UP`, rojo para `DOWN`, gris neutral para `UNKNOWN`.

#### Scenario: Estate Manager UP

- **WHEN** el state tiene `endpoints["estate-manager"] = {status: "UP", ...}` y el detalle de una corrida muestra el diagrama
- **THEN** el nodo etiquetado "Estate Manager" aparece dentro de Worker Messaging, después de Request XML y antes de Response
- **AND** el nodo tiene fondo o borde verde (token `status-success`)
- **AND** los edges Request XML → Estate Manager y Estate Manager → Response son dashed

#### Scenario: Estate Manager DOWN

- **WHEN** el state tiene `endpoints["estate-manager"] = {status: "DOWN", ...}`
- **THEN** el nodo tiene fondo o borde rojo (token `status-danger`)
- **AND** una label visible indica "DOWN" en texto
- **AND** el tooltip al hover muestra `lastCheckedAt` relativo

#### Scenario: Response aún espera y Estate Manager está DOWN

- **WHEN** Estate Manager está `DOWN` y la etapa Response de la corrida está `pending` o `active`
- **THEN** el nodo Response muestra un indicador visible de bloqueo
- **AND** el edge que llega a Response se pinta en rojo

#### Scenario: Response ya cerró y Estate Manager está DOWN

- **WHEN** Estate Manager está `DOWN` y la etapa Response está `completed`, `error` o `skipped`
- **THEN** el nodo Response no muestra el indicador de bloqueo

#### Scenario: Estate Manager UNKNOWN

- **WHEN** el state tiene `endpoints["estate-manager"] = {status: "UNKNOWN", ...}`
- **THEN** el nodo tiene fondo o borde gris neutral
- **AND** una label visible indica "? sin datos"
- **AND** Response no muestra el indicador de bloqueo

#### Scenario: Varios endpoints externos

- **WHEN** el state tiene más de un endpoint externo
- **THEN** el diagrama los encadena en serie entre Request XML y Response
- **AND** Response queda después del último endpoint

#### Scenario: Sin endpoints registrados en el backend

- **WHEN** el state tiene `endpoints = {}`
- **THEN** el diagrama no renderiza ningún nodo externo ni ningún edge dashed de partner
- **AND** Request XML conecta directo con Response dentro de Worker Messaging

## ADDED Requirements

### Requirement: Módulos Worker Parser y Worker Messaging

El diagrama del detalle de corrida SHALL encerrar Parser Telemetry y Worker Persistence en una caja con el texto "Worker Parser". SHALL encerrar Request XML y Response en una caja con el texto "Worker Messaging". El nodo de salida XML SHALL etiquetarse "Request XML" y SHALL quedar en Worker Messaging, nunca dentro de Worker Parser. El orden SHALL ser origen, orquestador, Worker Parser, Worker Messaging.

#### Scenario: Corrida de un solo carril

- **WHEN** el operador abre el detalle de una corrida con un chunk o sin chunks declarados, y sin aborto de cifra control
- **THEN** ve la caja "Worker Parser" conteniendo Parser Telemetry seguido de Worker Persistence
- **AND** ve la caja "Worker Messaging" conteniendo Request XML seguido de Response
- **AND** un edge une Worker Persistence con Request XML
- **AND** ningún nodo dentro de Worker Parser se llama "Request XML" ni "Worker — Parser"

#### Scenario: Viewport angosto

- **WHEN** el ancho de la ventana es menor a 768px
- **THEN** las mismas cajas, nodos y edges siguen presentes
- **AND** el recorrido se apila en vertical conservando el orden origen → orquestador → Worker Parser → Worker Messaging

### Requirement: Bifurcación por chunk en Worker Parser

Si la corrida no está abortada por cifra control y el total de chunks declarado es mayor que 1, el diagrama SHALL abrir un carril por chunk dentro de Worker Parser y SHALL volver a unirlos en un solo Request XML. Cada carril visible SHALL mostrar el índice del chunk y, si existen, `startLine` y `endLine`. Con total 0, 1 o ausente, SHALL haber un solo carril. Como máximo SHALL mostrar 6 carriles, en orden ascendente de `chunkIndex`; el resto SHALL colapsar en un nodo con la cantidad oculta.

#### Scenario: Dos chunks con rango de líneas

- **WHEN** la corrida trae `totalChunkCount` 2 y chunks `chunkIndex` 0 (`startLine` 1, `endLine` 500) y `chunkIndex` 1 (`startLine` 501, `endLine` 1000)
- **THEN** dentro de Worker Parser hay dos carriles, "chunk 0" con líneas 1–500 y "chunk 1" con líneas 501–1000
- **AND** cada carril tiene su paso de telemetría y su paso de persistencia
- **AND** ambos carriles salen del orquestador y ambos entran a un único Request XML

#### Scenario: Chunk de telemetría con error de formato

- **WHEN** `errorsSample` incluye una entrada con `chunkIndex` 1 y el índice 0 está en `parserTelemetry.processedChunkIndices` sin muestra de error
- **THEN** el paso de telemetría del carril 1 se muestra en error
- **AND** el paso de telemetría del carril 0 se muestra completado

#### Scenario: Chunk persistido y chunk todavía pendiente

- **WHEN** `workerPersistence.processedChunkIndices` contiene solo el índice 0 y el índice 1 ya completó telemetría
- **THEN** la persistencia del carril 0 se muestra completada
- **AND** la persistencia del carril 1 no se muestra completada

#### Scenario: Más de seis chunks

- **WHEN** `totalChunkCount` es 10 y existen índices 0 a 9
- **THEN** se ven los carriles de los índices 0 a 5
- **AND** un nodo de resto indica que hay 4 chunks más
- **AND** sigue habiendo un solo Request XML

#### Scenario: Total declarado y chunks aún no llegados

- **WHEN** `totalChunkCount` es 3 y `chunks` todavía no trae esos índices
- **THEN** el diagrama igual bifurca en tres carriles pendientes, o en el tope visible más el nodo de resto si el total supera 6

#### Scenario: Un solo chunk

- **WHEN** `totalChunkCount` es 1, o no hay total y hay como mucho un elemento en `chunks`
- **THEN** Worker Parser muestra un solo par Parser Telemetry → Worker Persistence, sin carriles paralelos

#### Scenario: Aborto por cifra control

- **WHEN** la corrida está en `CONTROL_MISMATCH` o el control quedó abortado
- **THEN** el diagrama no abre carriles de chunk
- **AND** Parser Telemetry, Worker Persistence, Request XML y Response se muestran `skipped`
