# Proposal

## Why

En el detalle de una corrida el diagrama pinta Parser Telemetry, Worker Persistence, el request XML y el response como seis etapas sueltas en una sola fila. Eso esconde que telemetría y persistencia ocurren dentro del mismo worker-parser, que el request XML lo publica un worker distinto (worker-messaging) hacia Estate Manager, y que el orquestador parte el archivo en chunks que avanzan en paralelo. El operador no puede leer qué módulo está trabajando ni en qué chunk se atora el flujo.

## What Changes

- Envolver Parser Telemetry y Worker Persistence en una caja etiquetada como el módulo **Worker Parser**.
- Sacar el nodo de request XML de esa cadena y agruparlo con el response dentro de una caja **Worker Messaging**: el request sale hacia Estate Manager y el response es la respuesta que ese mismo worker recibe. Estate Manager queda entre ambos, como destino externo.
- Cuando la corrida tiene más de un chunk, bifurcar el tramo del worker-parser en un carril por chunk (índice y rango de líneas) y volver a unir los carriles antes de Worker Messaging.
- Con un solo chunk, o sin chunks declarados, el worker-parser se dibuja como un solo carril. Si hay muchos chunks, se muestran los primeros y un nodo de resto para que el diagrama siga legible.
- Una corrida abortada por cifra control no bifurca: las etapas posteriores siguen en `skipped`.
- Ajustar la copia del detalle que hoy dice "6 stages" y los tests del grafo para el nuevo layout.

## Capabilities

### New Capabilities

- Ninguna.

### Modified Capabilities

- `pos-entity-monitor-ui`: el `PipelineDiagram` del detalle de corrida deja de ser una fila lineal de etapas. Pasa a mostrar dos módulos (Worker Parser y Worker Messaging), coloca Estate Manager entre el request XML y el response, y bifurca el worker-parser por chunk cuando la corrida trae más de uno.

## Impact

- UI: `liverflow-ui/src/components/pipeline/PipelineDiagram.tsx`, sus tests, y el pie de diagrama en `RunDetail.tsx`. Puede hacer falta un helper puro que derive el estado de cada carril a partir de `run.chunks`, `parserTelemetry.processedChunkIndices`, `workerPersistence.processedChunkIndices`, `errorsSample` y `batches`.
- El contrato REST no cambia. Los campos ya expuestos en `PipelineRunResponse` alcanzan para identificar chunks y marcar cuáles ya pasaron por telemetría o persistencia. No hay contadores por chunk más finos que esos índices, las muestras de error y los lotes.
- El requirement vigente de Estate Manager en `openspec/specs/pos-entity-monitor-ui/spec.md` lo ubica después de `response`. El código ya lo intercala entre el nodo de request y `response`; este change alinea el spec con ese orden y lo mete dentro de Worker Messaging. El chip de health del topbar no cambia.
- El change en curso `add-stage-telemetry-and-control-traceability` ya introdujo los nodos de telemetría y persistencia. Este change solo reorganiza cómo se dibujan.
