# Design

## Context

Hoy `buildPipelineGraph` arma una fila horizontal de seis `stageNode`: origen, orquestador, Parser Telemetry, Worker Persistence, un nodo `parser` etiquetado "Worker — Parser" (sub `request · xml`) y Response. Si hay endpoints de health, los inserta entre `parser` y `response` con edges dashed. El contenedor mide 360px en desktop y crece en vertical solo bajo 768px.

`RunDetail` le pasa únicamente el resultado agregado de `computeStageStatus(run)`. Los chunks ya vienen en el run (`chunks[]`, `control.totalChunkCount`, `parserTelemetry.processedChunkIndices`, `workerPersistence.processedChunkIndices`, `errorsSample[].chunkIndex`) y no se usan para dibujar. Los índices son base 0. Un aborto de control deja `totalChunkCount` en 0 y `computeStageStatus` marca las etapas posteriores como `skipped`.

React Flow 11 ya está en el diagrama. No hay nodos padre. Ver los escenarios en `specs/pos-entity-monitor-ui/spec.md`.

## Goals / Non-Goals

**Goals:**

- Dibujar dos marcos con título, "Worker Parser" y "Worker Messaging", sin cambiar el significado de los estados agregados que ya calcula `computeStageStatus`.
- Bifurcar solo el interior de Worker Parser, con tope de 6 carriles, y reunir esos carriles en un único Request XML.
- Seguir pintando Estate Manager (y cualquier otro endpoint) entre Request XML y Response, con el badge de bloqueo que ya existe.

**Non-Goals:**

- Cambiar el API, persistir contadores por chunk o partir Worker Messaging por chunk o por lote XML.
- Hacer clic en un carril para filtrar eventos.
- Reescribir las reglas agregadas de `computeStageStatus` que alimentan badges fuera del diagrama.

## Decisions

### 1. Marcos como nodos padre de React Flow

Cada módulo es un nodo custom `moduleFrame` (título arriba a la izquierda, borde `border-glass`, fondo translúcido). Telemetría, persistencia, Request XML, endpoints y Response son hijos con `parentNode` y posición relativa al marco. El padre va antes que sus hijos en el array de nodos, `zIndex` menor, y no es seleccionable ni arrastrable.

Alternativa descartada: un `div` absoluto encima del canvas. `fitView` y el zoom lo desalinean del grafo. Otra descartada: dos diagramas separados. El operador tiene que leer un solo flujo.

### 2. Los carriles se derivan aparte del status agregado

Nueva función pura `deriveChunkLanes(run)` consumida solo por el diagrama. `PipelineDiagram` recibe el `run` además de `stages`. `computeStageStatus` sigue devolviendo un estado por etapa para el color de Request XML, Response y el modo de un solo carril.

`deriveChunkLanes` devuelve `null` cuando no hay bifurcación:

- status `CONTROL_MISMATCH`, `control.matches === false`, o `control.status` que empieza con `ABORTED`;
- total declarado 0, 1 o ausente, y `chunks` trae como mucho un elemento.

Si `control.totalChunkCount` (o, en su defecto, el máximo `chunks[].totalChunkCount`) es N > 1, los índices son `0 .. N-1`. Si no hay total pero `chunks` trae más de un índice, se usan esos índices ordenados. El rango de líneas sale de `chunks[]` cuando el índice existe.

Tope: los primeros 6 índices. El resto es un nodo de resumen, "+N chunks", cuyo estado es el peor de los ocultos: error, luego active, luego pending, luego completed.

Alternativa descartada: clonar `PipelineStageStatuses` por chunk. Mezclaría el status agregado (counters de la corrida) con el status de un índice y rompería los tests actuales de `computeStageStatus`.

### 3. Estado de cada paso del carril

Para telemetría, en este orden:

1. `error` si `errorsSample` tiene ese `chunkIndex`.
2. `completed` si el índice está en `parserTelemetry.processedChunkIndices`.
3. Si `processedChunkIndices` viene vacío o ausente y `completedChunks` cubre el total, `completed` (corridas viejas sin la lista de índices).
4. Si no, `active` cuando el orquestador ya está `completed` y este es el menor índice de telemetría aún abierto; el resto queda `pending`.

Persistencia usa `workerPersistence.processedChunkIndices` y `completedChunks` con la misma regla. Si la telemetría de ese índice está en `error` y el índice no está persistido, persistencia queda `skipped`. El nodo de resumen aplica la misma escala sobre el conjunto oculto.

Esos estados alimentan los nodos del carril y el color del edge, reutilizando `edgeStroke`. El estado agregado de `stages.parserTelemetry` y `stages.workerPersistence` se conserva en el título del marco (una línea, por ejemplo "2/4 chunks") para que el módulo se lea aunque un carril quede fuera del tope.

### 4. Geometría

Desktop, un carril: la altura del contenedor sube lo justo para el título del marco (cerca de 420px). Con L carriles visibles (más el resumen si existe), la altura es `padding + L * 180`.

Columnas, de izquierda a derecha:

1. Origen y orquestador, fuera de los marcos, centrados en vertical respecto al marco del parser.
2. Worker Parser: columna telemetría y columna persistencia. Cada carril es una fila.
3. Worker Messaging: Request XML, luego un nodo externo por endpoint, luego Response, en una sola fila centrada respecto al marco del parser.

Edges: orquestador → cada telemetría; telemetría → persistencia del mismo carril; cada persistencia → el único Request XML; Request XML → endpoints → Response, igual que hoy. En el modo de un carril hay un solo par telemetría → persistencia dentro del marco.

Bajo 768px los marcos se apilan en el orden origen, orquestador, Worker Parser, Worker Messaging. Dentro del parser, cada carril apila telemetría sobre persistencia. La altura estrecha suma filas en vez de fijar `6 + endpoints`.

### 5. Etiquetas y copia

El default del nodo `parser` pasa de "Worker — Parser" a "Request XML"; el sub sigue describiendo la salida XML. "Parser Telemetry" y "Worker Persistence" no cambian. En `RunDetail`, el texto "6 stages" pasa a nombrar los dos módulos, para no contradecir el dibujo.

Los colores siguen saliendo de tokens (`var(--color-status-*)`, `border-glass`). Ningún hex nuevo en componentes.

## Risks / Trade-offs

- [React Flow recorta el título del marco o calcula mal `fitView` con padres] → dar al padre `width`/`height` explícitos, padding interno de ~48px arriba para el título, y un test que afirma `parentNode`, posiciones relativas y el orden de los nodos padre-antes-que-hijos.
- [Seis flechas entrando a Request XML se enciman] → aceptado; el tope de 6 existe por eso. El resumen absorbe el resto.
- [Una corrida vieja no trae `processedChunkIndices` y mostraría todos los carriles en pending] → si `completedChunks` cubre el total, todos esos índices se pintan `completed`.
- [El spec principal todavía dice que Estate Manager va después de Response] → este change lo modifica. El chip del topbar no se toca.
- [`add-stage-telemetry-and-control-traceability` sigue sin archivar] → este diseño asume el código actual de seis etapas. No depende de que ese change se archive antes.

## Migration Plan

Cambio solo de frontend. Se despliega con el bundle de `liverflow-ui`. No hay migración de datos ni flag. Rollback: volver al bundle anterior; el API no cambia.

## Open Questions

Ninguna. El tope de 6, el texto "Request XML" y el no bifurcar en aborto de control ya están cerrados en el spec.
