# Spec Delta

## ADDED Requirements

### Requirement: Listener del comando del orchestrator para la entidad `prices`

El módulo SHALL incluir un handler registrado bajo el nombre `orchestrator-prices` cuyo `subscription-id` se lee de la variable de entorno `ORCHESTRATOR_PRICES_SUBSCRIPTION_ID`. La suscripción consume los comandos que el orchestrator publica para disparar al worker-parser de la entidad `prices`, registrando en el log a nivel INFO el `messageId`, `publishTime`, atributos y payload UTF-8, y delegando la proyección al caso de uso de ingesta con stage `ORCHESTRATOR`.

#### Scenario: Log y proyección de un comando de precios recibido
- **WHEN** llega un mensaje a la suscripción `ORCHESTRATOR_PRICES_SUBSCRIPTION_ID` con payload JSON (`correlationId`, `entity="prices"`, `filePath`, `startLine`, `endLine`, `chunkIndex`, `totalChunkCount`) y atributos de trazabilidad
- **THEN** el log del monitor contiene una línea a nivel INFO con el prefijo `orchestrator-prices event:` que incluye `messageId`, `publishTime`, `attributes` y `payloadUtf8`
- **AND** el evento se proyecta sobre `pipelineEvents` y `pipelineRuns` con `entity="prices"` y es ACK-eado tras persistir

#### Scenario: Mensaje con payload no-UTF-8 en orchestrator-prices
- **WHEN** llega un mensaje a `ORCHESTRATOR_PRICES_SUBSCRIPTION_ID` cuyo payload no se puede decodificar como UTF-8 válido
- **THEN** el handler loguea una línea INFO con el payload como representación hex `0x<hex>` sin lanzar excepción y hace ACK

### Requirement: Extracción de resumen de lotes (`<Batch>`) en `WORKER_MESSAGING_REQUEST`

Cuando el mensaje recibido en `worker-messaging-request` contiene un XML cuya raíz es `<Batch>` (como los lotes `price-batch-{chunkIndex}-{batchSeq}.xml` de `prices`), el monitor SHALL inferir la entidad desde el nombre local de los elementos hijos repetidos (p.ej. `productPrice`) o desde el atributo `x-module-name`, y SHALL poblar `pipelineItems.parsed.data` con un resumen estructurado `{isBatch: true, itemElement: "<childName>", skuCount: <int>, skus: [<string>, ...]}` sin sobrescribir nodos repetidos.

#### Scenario: Lote XML de precios con múltiples SKUs
- **WHEN** llega un `worker-messaging-request` con `x-correlation-id="230ce167-..."`, `x-file-name="price-batch-0-0.xml"`, `x-module-name="prices"` y un XML `<Batch>` con 3 elementos `<retail:productPrice>` para los SKUs `1033795447`, `1033795455` y `1033795463`
- **THEN** `pipelineItems` registra el documento con `_id="230ce167-...:price-batch-0-0.xml"`, `fileName="price-batch-0-0.xml"` y `entity="prices"`
- **AND** `parsed.data` contiene `isBatch=true`, `skuCount=3` y `skus=["1033795447","1033795455","1033795463"]`

#### Scenario: XML de entidad individual sigue extrayendo mapa plano
- **WHEN** llega un `worker-messaging-request` cuyo nodo raíz NO es `<Batch>` (p.ej. `<exchangeRate>`)
- **THEN** `parsed.data` conserva el mapa plano de elementos hijos inmediatos (`fromCurrencyId`, `toCurrencyId`, `regionId`, `buyRate`, `sellRate`) sin regresión

### Requirement: Consulta on-demand de colecciones externas del parser de precios (`priceBatches` y `prices`)

El monitor SHALL leer bajo demanda (read-only) las colecciones de MongoDB donde el parser de precios persiste sus lotes y precios individuales, cuyos nombres SHALL ser configurables bajo `monitor.prices.batches-collection` (default `priceBatches`) y `monitor.prices.items-collection` (default `prices`). El monitor SHALL exponer `GET /api/pipeline/runs/{correlationId}/items/{fileName}/xml` para devolver el `xmlContent` del batch y `GET /api/pipeline/runs/{correlationId}/items/{fileName}/skus` para devolver los precios individuales (`sku`, `epl`, `eplf`, `active`, `updatedAt`) de los SKUs del lote.

#### Scenario: Consulta on-demand del XML de un batch de precios
- **WHEN** se hace `GET /api/pipeline/runs/230ce167-de50-4993-95c1-8cb7c0bb33ff/items/price-batch-0-0.xml/xml` y existe el documento correspondiente en `priceBatches` con `correlationId="230ce167-de50-4993-95c1-8cb7c0bb33ff"` y `enactorFileName="price-batch-0-0.xml"`
- **THEN** la respuesta es `HTTP 200` con body JSON `{correlationId, fileName, batchKey, skuCount, skus, xmlContent}` leyendo `xmlContent` directamente de `priceBatches` sin haberlo duplicado en `pipelineEvents`

#### Scenario: Batch sin XML disponible en colección externa devuelve 404
- **WHEN** se hace `GET /api/pipeline/runs/no-existe/items/price-batch-0-0.xml/xml` y no existe documento en `priceBatches`
- **THEN** la respuesta es `HTTP 404` con el shape estándar `{error:"NOT_FOUND", message:..., path:...}`

#### Scenario: Consulta de los precios individuales por SKU de un batch
- **WHEN** se hace `GET /api/pipeline/runs/230ce167-de50-4993-95c1-8cb7c0bb33ff/items/price-batch-0-0.xml/skus` para un lote cuyos `skus` son `["1033795447","1033795455","1033795463"]`
- **THEN** el monitor consulta la colección `prices` por `sku in [...]` y devuelve `HTTP 200` con la lista de precios individuales incluyendo `sku`, `active`, `correlationId`, `epl` (`priceCents`, `currencyId`, `startDate`, `endDate`, `priceContext`, `revision`, `publicationInfo`) y `eplf`

## MODIFIED Requirements

### Requirement: El monitor arranca con configuración GCP válida y expone health

El módulo `liverflow-backend` SHALL ser una aplicación Spring Boot 4.1 que arranca con `@SpringBootApplication` (`org.poscompiler.liverflow.LiverFlowApplication`), escucha en el puerto configurado (por defecto `8081`) y expone `GET /actuator/health`. Al arrancar SHALL fallar fast si falta cualquiera de las variables requeridas por el `application.yml` actual: `GCP_PROJECT_ID`, `GOOGLE_APPLICATION_CREDENTIALS`, `GCS_UPLOAD_SUBSCRIPTION_ID`, `ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID`, `ORCHESTRATOR_PRICES_SUBSCRIPTION_ID`, `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID`, `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID` o `MONGODB_URI`.

#### Scenario: Arranque con configuración completa
- **WHEN** se ejecuta `java -jar liverflow-backend/target/liverflow-backend-<version>.jar` con `GCP_PROJECT_ID`, `GOOGLE_APPLICATION_CREDENTIALS`, `GCS_UPLOAD_SUBSCRIPTION_ID`, `ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID`, `ORCHESTRATOR_PRICES_SUBSCRIPTION_ID`, `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID`, `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID` y `MONGODB_URI` seteadas y resolubles
- **THEN** Spring Boot inicializa el contexto correctamente
- **AND** `GET http://localhost:8081/actuator/health` responde HTTP 200 con `{"status":"UP"}`
- **AND** el proceso termina con exit code 0 al enviarle SIGINT / Ctrl+C

#### Scenario: Falta GCP_PROJECT_ID
- **WHEN** se arranca el monitor sin `GCP_PROJECT_ID`
- **THEN** Spring falla al arrancar con un mensaje de error que menciona `GCP_PROJECT_ID`
- **AND** el proceso termina con exit code distinto de 0

#### Scenario: Falta GCS_UPLOAD_SUBSCRIPTION_ID
- **WHEN** se arranca el monitor sin `GCS_UPLOAD_SUBSCRIPTION_ID`
- **THEN** Spring falla al arrancar con un mensaje de error que menciona la suscripción faltante (ya sea por nombre de la variable o por el path `monitor.pubsub.listeners.gcs-upload.subscription-id`)
- **AND** el proceso termina con exit code distinto de 0

#### Scenario: Falta ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID
- **WHEN** se arranca el monitor sin `ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID`
- **THEN** Spring falla al arrancar con un mensaje de error que menciona la suscripción faltante (ya sea por nombre de la variable o por el path `monitor.pubsub.listeners.orchestrator-exrates.subscription-id`)
- **AND** el proceso termina con exit code distinto de 0

#### Scenario: Falta ORCHESTRATOR_PRICES_SUBSCRIPTION_ID
- **WHEN** se arranca el monitor sin `ORCHESTRATOR_PRICES_SUBSCRIPTION_ID`
- **THEN** Spring falla al arrancar con un mensaje de error que menciona la suscripción faltante (ya sea por nombre de la variable o por el path `monitor.pubsub.listeners.orchestrator-prices.subscription-id`)
- **AND** el proceso termina con exit code distinto de 0

#### Scenario: Falta WORKER_PARSER_EXRATES_SUBSCRIPTION_ID
- **WHEN** se arranca el monitor sin `WORKER_PARSER_EXRATES_SUBSCRIPTION_ID` (scenario heredado del naming de la fase 1; `application.yml` ya no referencia esta variable — se preserva en el MODIFIED sólo porque el validator refuses to drop scenarios y será removido en un change siguiente de limpieza)
- **THEN** si en algún momento el yml volviera a referenciarla, Spring fallaría al arrancar con un mensaje de error que menciona la suscripción faltante (ya sea por nombre de la variable o por el path `monitor.pubsub.listeners.worker-parser-exrates.subscription-id`)
- **AND** el proceso termina con exit code distinto de 0

#### Scenario: Falta WORKER_PARSER_EXRATES_RESULT_SUBSCRIPTION_ID
- **WHEN** se arranca el monitor sin `WORKER_PARSER_EXRATES_RESULT_SUBSCRIPTION_ID` (scenario heredado del naming de la fase 2+; `application.yml` ya no referencia esta variable — se preserva en el MODIFIED sólo porque el validator refuses to drop scenarios y será removido en un change siguiente de limpieza; la variable viva actual es `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID`)
- **THEN** si en algún momento el yml volviera a referenciarla, Spring fallaría al arrancar con un mensaje de error que menciona la suscripción faltante (ya sea por nombre de la variable o por el path `monitor.pubsub.listeners.worker-parser-exrates-result.subscription-id`)
- **AND** el proceso termina con exit code distinto de 0

#### Scenario: Falta WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID
- **WHEN** se arranca el monitor sin `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID`
- **THEN** Spring falla al arrancar con un mensaje de error que menciona la suscripción faltante (ya sea por nombre de la variable o por el path `monitor.pubsub.listeners.worker-messaging-request.subscription-id`)
- **AND** el proceso termina con exit code distinto de 0

#### Scenario: Falta WORKER_MESSAGING_SUBSCRIPTION_ID
- **WHEN** se arranca el monitor sin `WORKER_MESSAGING_SUBSCRIPTION_ID` (scenario heredado del naming anterior; el listener `worker-messaging` fue eliminado en un change previo — se preserva en el MODIFIED sólo porque el validator refuses to drop scenarios y será removido en un change siguiente de limpieza)
- **THEN** si en algún momento el yml volviera a referenciarla, Spring fallaría al arrancar con un mensaje de error que menciona la suscripción faltante (ya sea por nombre de la variable o por el path `monitor.pubsub.listeners.worker-messaging.subscription-id`)
- **AND** el proceso termina con exit code distinto de 0

#### Scenario: Falta WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID
- **WHEN** se arranca el monitor sin `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID`
- **THEN** Spring falla al arrancar con un mensaje de error que menciona la suscripción faltante (ya sea por nombre de la variable o por el path `monitor.pubsub.listeners.worker-messaging-response.subscription-id`)
- **AND** el proceso termina con exit code distinto de 0

#### Scenario: Falta MONGODB_URI
- **WHEN** se arranca el monitor sin `MONGODB_URI`
- **THEN** Spring falla al arrancar con un mensaje de error que menciona la variable faltante (ya sea por nombre o por el path `spring.mongodb.uri`)
- **AND** el proceso termina con exit code distinto de 0

#### Scenario: Credenciales GCP inválidas
- **WHEN** se arranca el monitor con `GOOGLE_APPLICATION_CREDENTIALS` apuntando a un archivo inexistente o inválido
- **THEN** el arranque falla con un error que identifica la ruta de credenciales o un `IOException` de carga de ADC
- **AND** el proceso termina con exit code distinto de 0

### Requirement: Configuración declarativa en application.yml

El registro de listeners SHALL vivir completamente en `application.yml` bajo la raíz `monitor.pubsub.listeners.*`. El framework SHALL soportar que cada entrada reciba su `subscription-id` por placeholder de variable de entorno (p.ej. `${GCS_UPLOAD_SUBSCRIPTION_ID}`) para no comitear nombres de suscripciones productivas al repositorio.

#### Scenario: Configuración por defecto en application.yml
- **WHEN** se inspecciona `liverflow-backend/src/main/resources/application.yml`
- **THEN** contiene exactamente las entradas `monitor.pubsub.listeners.gcs-upload` (`subscription-id: ${GCS_UPLOAD_SUBSCRIPTION_ID}`, `handler: gcsUploadEventHandler`), `monitor.pubsub.listeners.orchestrator-exrates` (`subscription-id: ${ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID}`, `handler: exratesOrchestratorEventHandler`), `monitor.pubsub.listeners.orchestrator-prices` (`subscription-id: ${ORCHESTRATOR_PRICES_SUBSCRIPTION_ID}`, `handler: pricesOrchestratorEventHandler`), `monitor.pubsub.listeners.worker-messaging-request` (`subscription-id: ${WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID}`, `handler: workerMessagingRequestEventHandler`) y `monitor.pubsub.listeners.worker-messaging-response` (`subscription-id: ${WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID}`, `handler: workerMessagingResponseEventHandler`)
- **AND** no contiene literalmente el nombre de ninguna suscripción productiva
- **AND** no contiene entradas obsoletas (`worker-messaging`, `worker-parser-exrates-result`, `worker-parser-exrates`)

### Requirement: Persistencia de eventos crudos en la colección `pipelineEvents`

El monitor SHALL persistir cada mensaje recibido por un listener en la colección Mongo `pipelineEvents` como un documento append-only con los campos (todos camelCase): `_id` (ObjectId generado por Mongo), `listener` (nombre del listener según `application.yml`, p.ej. `worker-messaging-request`), `stage` (nombre lógico normalizado derivado del listener), `messageId`, `correlationId` (null para `gcs-upload`), `fileName` (null si el mensaje no lo trae), `moduleName` (null si no viene en atributos), `attributes` (mapa completo de atributos del mensaje), `payloadRaw` (string UTF-8 o representación hex `0x<...>` para los stages `GCS_UPLOAD`, `ORCHESTRATOR` y `WORKER_MESSAGING_RESPONSE`; `null` para `WORKER_MESSAGING_REQUEST` con el fin de no duplicar payloads XML en MongoDB), `publishTime` (timestamp UTC), `receivedAt` (timestamp UTC del momento en que el handler recibió el mensaje). Los documentos SHALL ser idempotentes frente a reentregas de Pub/Sub: dos mensajes con el mismo `(listener, messageId)` SHALL producir un único documento final en Mongo.

#### Scenario: Primer mensaje recibido se persiste
- **WHEN** un handler (p.ej. `GcsUploadEventHandler`) recibe por primera vez un mensaje con `messageId=22015613681401576` y payload JSON de GCS
- **THEN** la colección `pipelineEvents` contiene exactamente un documento con `listener="gcs-upload"`, `stage="gcsUpload"`, `messageId="22015613681401576"`, `attributes` conteniendo todos los pares del mensaje y `payloadRaw` con el JSON del body como string
- **AND** el documento tiene `publishTime` y `receivedAt` como `Date` en UTC

#### Scenario: Evento WORKER_MESSAGING_REQUEST omite payloadRaw para evitar duplicar XML
- **WHEN** el handler `WorkerMessagingRequestEventHandler` recibe un mensaje con `messageId="msg-xml-1"` y un payload XML (sea de `exrates` o un `<Batch>` de `prices`)
- **THEN** el documento persistido en `pipelineEvents` tiene `stage="WORKER_MESSAGING_REQUEST"`, `correlationId`, `fileName`, `moduleName` y `attributes` poblados, pero `payloadRaw=null`
- **AND** los campos relevantes del XML quedan extraídos en `pipelineItems.parsed.data`

#### Scenario: Reentrega del mismo mensaje no crea duplicado
- **WHEN** Pub/Sub reentrega un mensaje con el mismo `messageId` al mismo listener (por ejemplo porque el ACK deadline venció antes de completarse el flush a Mongo)
- **THEN** la colección `pipelineEvents` sigue teniendo un único documento para ese `(listener, messageId)`
- **AND** la operación de persistencia es un upsert por `(listener, messageId)` que NO sobrescribe campos ya persistidos

#### Scenario: Payload no-UTF-8
- **WHEN** llega un mensaje a un stage que persiste `payloadRaw` (`GCS_UPLOAD`, `ORCHESTRATOR`, `WORKER_MESSAGING_RESPONSE`) cuyo payload no se puede decodificar como UTF-8 válido
- **THEN** el documento se persiste con `payloadRaw="0x<hex>"` (mismo fallback que ya aplica el logger)
- **AND** el handler ACK-ea el mensaje sin excepción

#### Scenario: Fallo transitorio al escribir en Mongo
- **WHEN** la escritura a Mongo falla (conexión caída, timeout, etc.) y el handler lanza la excepción resultante
- **THEN** el mensaje queda NACK-eado por el wrapping del framework (comportamiento preexistente) y Pub/Sub lo reintentará conforme a la política de la suscripción
- **AND** cuando la reentrega es exitosa, el documento se persiste bajo el mismo `(listener, messageId)` sin generar duplicado

### Requirement: Agregación por run en la colección `pipelineRuns`

El monitor SHALL mantener en la colección `pipelineRuns` un documento por `correlationId` que resume el estado end-to-end de la ingesta de un archivo subido al bucket. El documento SHALL tener (camelCase): `_id` = `correlationId`, `entity` (derivada del `objectId` del upload o del `moduleName` del parser), subdocumento `source` con `{bucket, objectId, generation, gcsMessageId, size, md5Hash}` (poblado desde el evento del orchestator que es el primero que agrupa correlationId + source), arreglo `chunks` con `{chunkIndex, totalChunkCount, startLine, endLine, filePath, messageId}` (poblado desde el orchestator), subdocumento `counters` con `{expectedItems, parsed, responded, accepted}`, `status` ∈ `{UPLOADED, DISPATCHED, IN_PROGRESS, COMPLETED, PARTIAL, STALLED}`, `uploadedAt`, `dispatchedAt`, `lastEventAt`, `completedAt`. Las actualizaciones SHALL ser upsert por `_id`. Para entidades procesadas por lotes (`prices`), donde múltiples líneas se agrupan en lotes XML, la reconciliación de estado SHALL evaluar la finalización comparando los lotes respondidos contra los lotes emitidos (`counters.responded >= counters.parsed` con `counters.parsed > 0`) cuando todos los chunks esperados han sido despachados.

#### Scenario: Un evento `orchestrator-exrates` crea o actualiza el run
- **GIVEN** el `pipelineEvents` ya tiene el `gcsUpload` con `messageId=22015613681401576`
- **WHEN** llega el evento del orchestator con `x-correlation-id=34f50155-...`, `x-gcs-message-id=22015613681401576`, `x-source-bucket=...`, `x-source-object-id=exrates/tdc.dat.txt`, `x-source-generation=...` y payload JSON con `filePath`, `startLine`, `endLine`, `chunkIndex`, `totalChunkCount`
- **THEN** la colección `pipelineRuns` contiene un documento con `_id="34f50155-..."`, `entity="exrates"`, `source` completo (incluye `size`, `md5Hash` tomados del documento `gcsUpload` enlazado por `gcsMessageId`), `chunks` con una entrada, `counters.expectedItems = endLine - startLine + 1` sumado por chunk, `status="DISPATCHED"`, `uploadedAt` del upload original y `dispatchedAt` del propio evento

#### Scenario: Eventos de parser y de response actualizan contadores y status
- **GIVEN** un run con `status="DISPATCHED"`, `counters.expectedItems=5`
- **WHEN** llegan 5 eventos `worker-messaging-request` para el mismo `correlationId`
- **THEN** el run queda con `counters.parsed=5`, `status="IN_PROGRESS"`, `lastEventAt` del último evento
- **WHEN** después llegan los 5 `worker-messaging-response` con `acceptedCount=1`
- **THEN** el run queda con `counters.responded=5`, `counters.accepted=5`, `status="COMPLETED"`, `completedAt` del último response

#### Scenario: Corrida por lotes (`prices`) transita a COMPLETED cuando todos los batches emitidos reciben respuesta
- **GIVEN** un run de `entity="prices"` con `counters.expectedItems=100` (líneas del chunk) donde el parser agrupa las líneas en 2 lotes (`price-batch-0-0.xml` y `price-batch-0-1.xml`)
- **WHEN** llegan los 2 eventos `worker-messaging-request` (`counters.parsed=2`) y posteriormente llegan los 2 eventos `worker-messaging-response` (`counters.responded=2`, `counters.accepted>0`)
- **THEN** el run reconcilia su estado a `status="COMPLETED"` (o `PARTIAL` si algún lote fue rechazado con `acceptedCount=0`) al cumplirse `counters.responded == counters.parsed`

#### Scenario: Run que no completa en tiempo queda STALLED
- **GIVEN** un run con `status="IN_PROGRESS"`, `counters.parsed=5`, `counters.responded=2`
- **WHEN** no llega ningún evento adicional por más que la ventana de staleness configurada (parámetro operativo, no se consulta en Mongo en esta fase; sí queda implícito en `lastEventAt`)
- **THEN** cualquier consumidor que agrupe por `status + lastEventAt` puede detectar al run como atorado
- **AND** este requirement NO exige un job programado que haga la transición automáticamente (ver "Out of scope" del proposal); garantiza sólo que los campos necesarios existen y son indexables

#### Scenario: Un evento posterior al upload llega antes que el upload por reordering
- **WHEN** un evento `orchestrator-exrates` o `worker-messaging-request` llega a Mongo antes que el `gcsUpload` del mismo `gcsMessageId` (reordering de Pub/Sub)
- **THEN** el servicio igual crea/actualiza el `pipelineRun` con la información que tiene; los campos de `source` que vienen del upload (`size`, `md5Hash`) quedan como `null` temporalmente y se completan cuando el upload llega después
- **AND** el documento es consistente con todos los eventos recibidos, independiente del orden de llegada

### Requirement: Agregación por item/XML en la colección `pipelineItems`

El monitor SHALL mantener en la colección `pipelineItems` un documento por XML o lote generado dentro de una corrida, con (camelCase): `_id` = `{correlationId}:{fileName}` (clave compuesta para evitar colisiones cuando distintas corridas producen el mismo nombre de lote, p.ej. `price-batch-0-0.xml`), `fileName`, `correlationId`, `entity` (ej. `"exchangeRate"` o `"prices"`, inferida del payload o del `moduleName`), subdocumento `parsed` con `{messageId, moduleName, publishedAt, data, eventId}` (donde `data` es el payload del XML parseado a un mapa plano de campos relevantes o el resumen de SKUs del lote), arreglo `responses` con `{messageId, publishedAt, acceptedCount, eventId}`, `status` ∈ `{PARSED, PARSED_PENDING, ACCEPTED, REJECTED}`, `responseCount` (= `responses.length` cacheado), `updatedAt`. El arreglo `responses` SHALL deduplicar por `messageId` para no duplicar entradas cuando Pub/Sub reentrega.

#### Scenario: Evento del parser crea el item
- **WHEN** llega un `worker-messaging-request` con `x-file-name=exchangeRate-6ace620f04695a1dd1dedfed.xml`, `x-correlation-id=34f50155-...`, `x-module-name=rate-parser-worker` y payload XML válido
- **THEN** la colección `pipelineItems` contiene un documento con `_id="34f50155-...:exchangeRate-6ace620f04695a1dd1dedfed.xml"`, `fileName="exchangeRate-6ace620f04695a1dd1dedfed.xml"`, `correlationId="34f50155-..."`, `entity="exchangeRate"`, `parsed` poblado con el `messageId`, `publishedAt`, `moduleName` y un `data` que extrae al menos `{fromCurrencyId, toCurrencyId, regionId, buyRate, sellRate}` del XML
- **AND** `status="PARSED"`, `responses` es un arreglo vacío, `responseCount=0`

#### Scenario: Dos corridas de precios con el mismo `enactorFileName` no colisionan
- **WHEN** la corrida `corr-1` y la corrida `corr-2` emiten ambas un lote con `x-file-name="price-batch-0-0.xml"`
- **THEN** `pipelineItems` almacena dos documentos independientes: `_id="corr-1:price-batch-0-0.xml"` y `_id="corr-2:price-batch-0-0.xml"` sin sobrescribirse entre sí

#### Scenario: Response del API actualiza el item sin perder el parse
- **GIVEN** el item ya existe con `status="PARSED"`, `responses=[]`
- **WHEN** llega un `worker-messaging-response` con el mismo `x-correlation-id` y `x-file-name` y payload `[{"entityName":"exchangeRate","acceptedCount":1}]`
- **THEN** el documento queda con `responses=[{messageId, publishedAt, acceptedCount:1}]`, `responseCount=1`, `status="ACCEPTED"`, `parsed` intacto

#### Scenario: Múltiples responses para el mismo item (reintento del messaging-worker)
- **GIVEN** el item ya tiene `responses=[{messageId:"msg-a", acceptedCount:1}]`, `responseCount=1`
- **WHEN** llega un segundo `worker-messaging-response` con `messageId="msg-b"` para el mismo `(correlationId, fileName)`
- **THEN** el arreglo pasa a `responses=[{msg-a, ...}, {msg-b, ...}]`, `responseCount=2`
- **AND** si llega una reentrega de `msg-a`, el arreglo NO duplica esa entrada (deduplicación por `messageId`)

#### Scenario: Response llega antes que el parse (reordering)
- **WHEN** llega un `worker-messaging-response` para un `(correlationId, fileName)` del que todavía no se ha persistido el `parsed`
- **THEN** el servicio crea el documento con `_id="{correlationId}:{fileName}"`, `parsed=null`, `responses=[{...}]`, `responseCount=1`, `status="PARSED_PENDING"` o equivalente que permita completarlo cuando llegue el parse después
- **AND** cuando llega el parse, `parsed` se completa y `status` transita a `ACCEPTED`

### Requirement: Índices Mongo creados al arranque

El monitor SHALL crear al arranque los índices necesarios para los patrones de consulta esperados en las 3 colecciones. SHALL fallar fast si Mongo no es alcanzable, con un error distinguible del de las variables de entorno. Los índices requeridos son: en `pipelineEvents` → `{listener:1, messageId:1}` único (dedup), `{correlationId:1, publishTime:1}`, `{stage:1, messageId:1}`, opcionalmente TTL sobre `receivedAt`; en `pipelineRuns` → `{"source.gcsMessageId":1}`, `{"source.bucket":1, "source.objectId":1, "source.generation":1}`, `{status:1, lastEventAt:1}`; en `pipelineItems` → `{correlationId:1, status:1}`, `{correlationId:1, fileName:1}`, `{fileName:1}`, `{status:1, updatedAt:1}`.

#### Scenario: Arranque con Mongo alcanzable crea los índices
- **WHEN** el monitor arranca con `MONGODB_URI` apuntando a un Mongo accesible
- **THEN** las 3 colecciones existen (vacías o pobladas) y tienen los índices listados
- **AND** `db.pipelineEvents.getIndexes()` incluye el único compuesto por `{listener:1, messageId:1}`

#### Scenario: Mongo inalcanzable al arranque hace fail-fast
- **WHEN** el monitor arranca con `MONGODB_URI` apuntando a un host/puerto no accesible
- **THEN** el proceso termina con exit code distinto de 0 dentro de un timeout de conexión configurable
- **AND** el log contiene un error que identifica la URI (sin exponer credenciales) y la causa (`MongoSocketOpenException` o equivalente)

#### Scenario: Idempotencia de la creación de índices
- **WHEN** el monitor arranca contra un Mongo que ya tiene los índices creados (del arranque anterior)
- **THEN** el arranque no falla y no duplica índices (`createIndex` con mismas keys es idempotente en Mongo)

### Requirement: Detalle de un item por `fileName`

El monitor SHALL exponer `GET /api/pipeline/runs/{correlationId}/items/{fileName}` y `GET /api/pipeline/items/{fileName}` (con query param opcional `?correlationId=`) que devuelven el documento completo de `pipelineItems` mapeado a DTO. Cuando se provee `correlationId`, el monitor SHALL buscar por `_id == "{correlationId}:{fileName}"` (con fallback a Documentos legacy cuyo `_id == fileName` y `correlationId` coincida). Cuando se invoca `GET /api/pipeline/items/{fileName}` sin `correlationId`, SHALL aceptar tanto un identificador compuesto `{correlationId}:{fileName}` como un `fileName` directo (buscando por `_id` o por campo `fileName` más reciente). SHALL responder `404` si no existe.

#### Scenario: Item existente por ruta con correlationId
- **WHEN** se hace `GET /api/pipeline/runs/230ce167-abc/items/price-batch-0-0.xml`
- **THEN** la respuesta es `HTTP 200` con body que contiene al menos `fileName`, `correlationId`, `entity`, `parsed`, `responses`, `responseCount`, `status`, `updatedAt`
- **AND** corresponde exactamente al lote de la corrida `230ce167-abc`

#### Scenario: Item existente
- **WHEN** se hace `GET /api/pipeline/items/exchangeRate-6ace620f04695a1dd1dedfed.xml`
- **THEN** la respuesta es `HTTP 200` con body que contiene al menos `fileName`, `correlationId`, `entity`, `parsed`, `responses`, `responseCount`, `status`, `updatedAt`
- **AND** `parsed.publishedAt` y `responses[*].publishedAt` son strings ISO-8601 UTC con sufijo `Z`

#### Scenario: Item con fileName con caracteres especiales
- **WHEN** se hace `GET /api/pipeline/items/exchangeRate-6ace620f04695a1dd1dedfed.xml` donde el `fileName` incluye puntos y guiones
- **THEN** el matching path-variable captura el fileName completo (incluyendo la extensión `.xml`) sin truncar en el punto
- **AND** la respuesta es `HTTP 200` para un fileName existente

#### Scenario: Item inexistente
- **WHEN** se hace `GET /api/pipeline/items/no-existe.xml`
- **THEN** la respuesta es `HTTP 404` con body `{error:"NOT_FOUND", message:"PipelineItem not found: fileName=no-existe.xml", path:"/api/pipeline/items/no-existe.xml"}`

### Requirement: Catálogo declarativo de dominios en configuración

El backend (`liverflow-backend`) SHALL soportar la definición declarativa de dominios bajo `monitor.domains.<domain-id>` en `application.yml`, con campos `name`, `description`, `entities` (lista de identificadores de entidad), `endpoints` (lista de nombres de endpoints de salud externa) y `default-domain` (booleano). Por defecto SHALL incluir el dominio `servicios-retail` ("Servicios Retail") marcado como `default-domain: true` con el endpoint `estate-manager`.

#### Scenario: Configuración por defecto incluye Servicios Retail
- **WHEN** `liverflow-backend` arranca con el `application.yml` por defecto
- **THEN** el catálogo de dominios contiene `servicios-retail` con `name="Servicios Retail"`, `defaultDomain=true`, `endpoints=["estate-manager"]` y las entidades de `entity-compiler` más `prices` (`exrates`, `exchangerate`, `prices`, `productPrice`, `user`, `store`, `commercialhierarchy`, `letters`, `employee`, `subbrand`)

#### Scenario: Adición de un dominio nuevo por configuración
- **WHEN** se añade una entrada `monitor.domains.tenders` en `application.yml` con `name="Tenders"`, `entities=["tenders"]` y `endpoints=["tenders-api"]`
- **THEN** el catálogo expone ambos dominios (`servicios-retail` y `tenders`) en el orden configurado sin requerir cambios de código
