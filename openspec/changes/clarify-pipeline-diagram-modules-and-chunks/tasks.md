# Tasks

## 1. Carriles de chunk

- [x] 1.1 Añadir `deriveChunkLanes(run)` pura (por ejemplo `liverflow-ui/src/utils/chunkLanes.ts`) que devuelva `null` sin bifurcación y, si no, índices `0..N-1` o los índices presentes, con `startLine`/`endLine`, estado de telemetría y de persistencia, y resumen a partir del índice 6. Verificar con `npm test -- src/utils/__tests__/chunkLanes.test.ts` desde `liverflow-ui/`: un chunk o aborto de control → `null`; dos chunks conservan el rango de líneas; `errorsSample` del índice 1 marca telemetría en error y el 0 completado; persistencia completada solo para índices en `processedChunkIndices`; `totalChunkCount` 10 produce 6 carriles y un resumen de 4; sin lista de índices pero `completedChunks` cubriendo el total, los pasos quedan `completed`; `totalChunkCount` 3 sin `chunks[]` produce 3 carriles pendientes.

## 2. Marcos de módulo en el grafo de un carril

- [x] 2.1 Extender `buildPipelineGraph` para aceptar el run (o las lanes) y, con lanes `null`, emitir nodos padre `moduleFrame` "Worker Parser" (Parser Telemetry + Worker Persistence) y "Worker Messaging" (nodo `parser` etiquetado "Request XML" + Response), padre antes que hijos, con `parentNode` y tamaño explícito. Verificar en `PipelineDiagram.test.tsx` que los ids de padre existen, las labels son "Worker Parser", "Worker Messaging" y "Request XML", y los edges son origen → orquestador → telemetría → persistencia → Request XML → Response.
- [x] 2.2 Mantener los endpoints externos como hijos de Worker Messaging, entre Request XML y Response, con edges dashed, color por status y `blockedBy` en Response solo si esa etapa está `pending` o `active`. Verificar en el mismo test: con `estate-manager` UP el orden es Request XML → external → Response y ambos edges son dashed; con DOWN y response `pending` el edge final usa el stroke de peligro y Response lleva el bloqueo; con response `completed` no lleva bloqueo; con `endpoints` vacío no hay nodo `external-*` y Request XML apunta directo a Response.
- [x] 2.3 Pintar el marco solo con utilidades ya tokenizadas (`border-glass`, fondo translúcido) y subir la altura desktop de un carril lo bastante para el título. Verificar que el archivo del marco no contiene un literal hex y que el test de grafo afirma una altura de contenedor mayor que 360 en el modo de un carril.

## 3. Bifurcación y detalle de corrida

- [x] 3.1 Cuando `deriveChunkLanes` no es `null`, dibujar una fila por carril visible dentro de Worker Parser (telemetría → persistencia), edges desde el orquestador a cada telemetría y desde cada persistencia al único Request XML, más el nodo de resumen cuando hay ocultos. Verificar en `PipelineDiagram.test.tsx` con un run de 2 chunks y con uno de 10: dos filas con el rango de líneas y un solo Request XML; en el de 10, seis filas más un nodo cuyo texto indica 4 chunks ocultos; ningún carril extra dentro de Worker Messaging.
- [x] 3.2 En viewport `narrow`, apilar origen, orquestador, Worker Parser y Worker Messaging, y dentro de cada carril apilar telemetría sobre persistencia. La altura del contenedor debe sumar filas en vez de usar `6 + endpoints`. Verificar con un caso `narrow: true` de 2 carriles que la coordenada Y de Worker Messaging es mayor que la del marco parser y que la altura calculada crece frente al modo de un carril.
- [x] 3.3 Pasar el `run` desde `RunDetail` a `PipelineDiagram` y cambiar la copia "6 stages" para nombrar Worker Parser y Worker Messaging. Verificar que `RunDetail.tsx` ya no renderiza el texto "6 stages" y que `npm test -- src/components/pipeline/__tests__/PipelineDiagram.test.tsx src/utils/__tests__/chunkLanes.test.ts` pasa.

## 4. Integración del UI

- [x] 4.1 Desde `liverflow-ui/`, correr `npm test` y `npm run type-check` y confirmar que ambos terminan sin errores.
