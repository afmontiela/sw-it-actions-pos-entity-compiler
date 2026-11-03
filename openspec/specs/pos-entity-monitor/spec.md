# liverflow-backend Specification

## Purpose

Define el comportamiento del servicio de monitoreo (`liverflow-backend`) del sistema productivo externo. En su fase 1 el servicio consume eventos operativos publicados en GCP Pub/Sub a través de una abstracción genérica reutilizable, cuya primera suscripción concreta observa los uploads a un bucket de GCP y los registra en el log.

## Requirements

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

### Requirement: Abstracción genérica de listener de Pub/Sub

El módulo SHALL ofrecer una API reutilizable para suscribirse a tópicos de GCP Pub/Sub formada por: una interfaz funcional `PubSubMessageHandler` cuya única operación recibe el mensaje crudo (payload decodificado + atributos + metadata relevante), y un mecanismo autoconfigurado que, por cada entrada declarada bajo `monitor.pubsub.listeners.<name>` en `application.yml` con `subscription-id` y `handler` (nombre de bean), crea un suscriptor activo asociado a ese handler.

#### Scenario: Registro de un nuevo handler sin modificar código del framework
- **WHEN** un desarrollador añade un bean `@Component("miNuevoHandler")` que implementa `PubSubMessageHandler` y declara en `application.yml` una entrada `monitor.pubsub.listeners.mi-nuevo: {subscription-id: "my-sub", handler: "miNuevoHandler"}`
- **THEN** al arrancar el monitor crea un suscriptor adicional sobre `my-sub` que invoca a `miNuevoHandler.handle(...)` por cada mensaje recibido
- **AND** el framework NO requiere cambios en el código existente para registrar el nuevo listener

#### Scenario: Múltiples listeners activos simultáneamente
- **WHEN** `application.yml` declara dos entradas bajo `monitor.pubsub.listeners.*` apuntando a dos suscripciones distintas y a dos handler-beans distintos, y ambos beans existen
- **THEN** el monitor arranca ambos suscriptores en paralelo
- **AND** cada mensaje llega al handler correspondiente a su suscripción, sin cross-wiring

#### Scenario: Handler referenciado inexistente
- **WHEN** `application.yml` declara una entrada cuyo `handler` nombra un bean que no existe
- **THEN** el arranque de Spring falla con un error que identifica el nombre del handler no encontrado y la entrada del registro que lo referenció

### Requirement: ACK tras éxito, NACK tras excepción del handler

El framework SHALL hacer ACK del mensaje a Pub/Sub sólo después de que el handler retorne sin excepción. SHALL hacer NACK si el handler lanza una excepción no capturada, dejando que Pub/Sub reintente conforme a la política de reintentos de la suscripción (sin añadir una política de reintento propia en esta fase).

#### Scenario: Handler exitoso
- **WHEN** un mensaje llega a una suscripción y su handler asociado retorna normalmente
- **THEN** el mensaje es ACK-eado y Pub/Sub no lo reintenta

#### Scenario: Handler que lanza excepción
- **WHEN** un mensaje llega y su handler lanza una excepción no capturada durante `handle(...)`
- **THEN** el mensaje es NACK-eado
- **AND** el framework loguea un WARN con el `messageId`, el nombre del listener y la causa de la excepción
- **AND** el suscriptor sigue vivo y procesando mensajes siguientes

### Requirement: Primer listener concreto — upload a bucket GCS

El módulo SHALL incluir un handler por defecto registrado bajo el nombre `gcs-upload` cuyo `subscription-id` se lee de la variable de entorno `GCS_UPLOAD_SUBSCRIPTION_ID`. Al recibir un mensaje, SHALL registrar en el log a nivel INFO el payload decodificado como UTF-8 y los atributos del mensaje. SHALL NO hacer ningún otro procesamiento sobre el mensaje en esta fase (no parsea el payload GCS, no correlaciona con entidades, no escribe en base de datos ni expone el evento por REST).

#### Scenario: Log de un mensaje recibido
- **WHEN** llega un mensaje a la suscripción `GCS_UPLOAD_SUBSCRIPTION_ID` con un payload JSON de notificación de GCS (bucket, objeto, eventType, etc.) y atributos (`eventType`, `bucketId`, `objectId`, etc.)
- **THEN** el log del monitor contiene una línea a nivel INFO que incluye el `messageId`, el payload decodificado como UTF-8 y los atributos del mensaje
- **AND** el mensaje es ACK-eado inmediatamente después del log

#### Scenario: Mensaje con payload no-UTF-8
- **WHEN** llega un mensaje cuyo payload no se puede decodificar como UTF-8 válido
- **THEN** el handler loguea una línea INFO con el payload como representación hex o base64 (sin lanzar excepción) y hace ACK
- **AND** el suscriptor sigue vivo

### Requirement: Configuración declarativa en application.yml

El registro de listeners SHALL vivir completamente en `application.yml` bajo la raíz `monitor.pubsub.listeners.*`. El framework SHALL soportar que cada entrada reciba su `subscription-id` por placeholder de variable de entorno (p.ej. `${GCS_UPLOAD_SUBSCRIPTION_ID}`) para no comitear nombres de suscripciones productivas al repositorio.

#### Scenario: Configuración por defecto en application.yml
- **WHEN** se inspecciona `liverflow-backend/src/main/resources/application.yml`
- **THEN** contiene exactamente las entradas `monitor.pubsub.listeners.gcs-upload` (`subscription-id: ${GCS_UPLOAD_SUBSCRIPTION_ID}`, `handler: gcsUploadEventHandler`), `monitor.pubsub.listeners.orchestrator-exrates` (`subscription-id: ${ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID}`, `handler: exratesOrchestratorEventHandler`), `monitor.pubsub.listeners.orchestrator-prices` (`subscription-id: ${ORCHESTRATOR_PRICES_SUBSCRIPTION_ID}`, `handler: pricesOrchestratorEventHandler`), `monitor.pubsub.listeners.worker-messaging-request` (`subscription-id: ${WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID}`, `handler: workerMessagingRequestEventHandler`) y `monitor.pubsub.listeners.worker-messaging-response` (`subscription-id: ${WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID}`, `handler: workerMessagingResponseEventHandler`)
- **AND** no contiene literalmente el nombre de ninguna suscripción productiva
- **AND** no contiene entradas obsoletas (`worker-messaging`, `worker-parser-exrates-result`, `worker-parser-exrates`)

### Requirement: Listener de respuesta del API al que publica worker-messaging

El módulo SHALL incluir un handler registrado bajo el nombre `worker-messaging-response` cuyo `subscription-id` se lee de la variable de entorno `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID`. La suscripción consume las notificaciones publicadas por el API al que el worker-messaging envía sus mensajes salientes (la respuesta / ACK upstream). Al recibir un mensaje SHALL registrar en el log a nivel INFO el `messageId`, el `publishTime`, los atributos y el payload decodificado como UTF-8. SHALL NO parsear el payload, SHALL NO correlacionar la respuesta con el request original del worker, SHALL NO disparar lógica downstream.

#### Scenario: Log de una respuesta recibida
- **WHEN** llega un mensaje a la suscripción `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID` con un payload cualquiera y atributos arbitrarios (p.ej. `status=OK|ERROR`, `correlationId=...` u otros definidos por el API upstream)
- **THEN** el log del monitor contiene una línea a nivel INFO que incluye el `messageId`, el `publishTime`, los atributos y el payload decodificado como UTF-8
- **AND** el mensaje es ACK-eado inmediatamente después del log

#### Scenario: Mensaje con payload no-UTF-8
- **WHEN** llega un mensaje a la suscripción `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID` cuyo payload no se puede decodificar como UTF-8 válido
- **THEN** el handler loguea una línea INFO con el payload como representación hex (sin lanzar excepción) y hace ACK
- **AND** el suscriptor sigue vivo

### Requirement: Listener del comando del orchestator para la entidad `exrates`

El módulo SHALL incluir un handler registrado bajo el nombre `orchestrator-exrates` cuyo `subscription-id` se lee de la variable de entorno `ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID`. La suscripción consume los comandos que el orchestator publica para disparar al worker-parser de la entidad `exrates` (el eslabón entre la notificación de GCS y el arranque del parser). Al recibir un mensaje SHALL registrar en el log a nivel INFO el `messageId`, el `publishTime`, los atributos y el payload decodificado como UTF-8. SHALL NO parsear el payload a un modelo tipado, SHALL NO disparar lógica downstream, SHALL NO correlacionar el comando con el resultado del parser aguas abajo.

#### Scenario: Log de un comando recibido
- **WHEN** llega un mensaje a la suscripción `ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID` con un payload cualquiera y atributos arbitrarios (p.ej. `bucketId=...`, `objectId=...`, `entity=exrates` u otros definidos por el orchestator)
- **THEN** el log del monitor contiene una línea a nivel INFO que incluye el `messageId`, el `publishTime`, los atributos y el payload decodificado como UTF-8
- **AND** el mensaje es ACK-eado inmediatamente después del log

#### Scenario: Mensaje con payload no-UTF-8
- **WHEN** llega un mensaje a la suscripción `ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID` cuyo payload no se puede decodificar como UTF-8 válido
- **THEN** el handler loguea una línea INFO con el payload como representación hex (sin lanzar excepción) y hace ACK
- **AND** el suscriptor sigue vivo

### Requirement: Listener del canal request de worker-messaging (XML de parsers hacia el messaging-worker)

El módulo SHALL incluir un handler registrado bajo el nombre `worker-messaging-request` cuyo `subscription-id` se lee de la variable de entorno `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID`. La suscripción consume los XMLs que **cada worker-parser** publica cuando termina de parsear un chunk (una entidad por mensaje: hoy `exrates`, en el futuro `prices`, `stores`, `letters`, `commercialhierarchy`, ...). Es un tópico **único, agnóstico a entidad**: su suscripción debe estar **dedicada al monitor** (nunca la del messaging-worker productivo, para no robar mensajes ACK-eando los que corresponden al pipeline). Al recibir un mensaje SHALL registrar en el log a nivel INFO el `messageId`, el `publishTime`, los atributos y el payload decodificado como UTF-8. SHALL NO parsear el XML a un modelo tipado, SHALL NO correlacionar con otros canales ni discriminar por entidad.

#### Scenario: Log de un XML de parser recibido
- **WHEN** llega un mensaje a la suscripción `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID` con payload XML de una entidad (p.ej. `<exchangeRate>...</exchangeRate>`) y atributos (`x-correlation-id`, `x-file-name`, `x-module-name` u otros)
- **THEN** el log del monitor contiene una línea a nivel INFO que incluye el `messageId`, el `publishTime`, los atributos y el payload decodificado como UTF-8
- **AND** el mensaje es ACK-eado inmediatamente después del log

#### Scenario: Mensaje con payload no-UTF-8
- **WHEN** llega un mensaje a la suscripción `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID` cuyo payload no se puede decodificar como UTF-8 válido
- **THEN** el handler loguea una línea INFO con el payload como representación hex (sin lanzar excepción) y hace ACK
- **AND** el suscriptor sigue vivo

#### Scenario: La suscripción NO es compartida con el messaging-worker
- **GIVEN** la suscripción productiva del messaging-worker sobre el mismo tópico (la que consume el worker real para enviar los mensajes outbound)
- **WHEN** se configura `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID` apuntando a esa misma suscripción
- **THEN** se considera una configuración incorrecta: Pub/Sub repartirá los mensajes entre el monitor y el worker, y los mensajes que el monitor ACK-ee nunca llegarán al API upstream
- **AND** la configuración correcta usa una suscripción **dedicada al monitor** sobre el mismo tópico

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

### Requirement: Normalización UTC de fechas con zona configurable por fuente

El monitor SHALL exponer una utilidad `NormalizedTimestamp` (record con `raw`, `utc`, `zone`, `skewMs`) para almacenar en Mongo cada fecha de origen externo. Las fechas que llegan con zona (`OffsetDateTime` / sufijo `Z`) SHALL respetarla; las que llegan sin zona (`LocalDateTime`) SHALL interpretarse con la zona configurada en `application.yml` bajo `monitor.timestamps.<source>-zone`. El campo `skewMs` SHALL contener la diferencia (en milisegundos) entre el `utc` resultante y el `publishTime` del mensaje que lo contiene, para detectar deriva de reloj o zonas mal configuradas.

#### Scenario: Fecha con zona se respeta
- **WHEN** se normaliza la cadena `"2026-10-13T17:19:09.957Z"` con zona asumida `America/Mexico_City` y `publishTime=2026-10-13T17:19:09.957Z`
- **THEN** el `NormalizedTimestamp` resultante tiene `raw="2026-10-13T17:19:09.957Z"`, `utc=2026-10-13T17:19:09.957Z`, `zone="Z"` (o equivalente de `UTC`), `skewMs=0`

#### Scenario: Fecha sin zona se interpreta con la zona configurada
- **WHEN** se normaliza la cadena `"2026-10-13T11:19:09.7533341"` con zona asumida `America/Mexico_City` y `publishTime=2026-10-13T17:19:09.957Z`
- **THEN** el `NormalizedTimestamp` resultante tiene `utc=2026-10-13T17:19:09.753Z` (con la precisión que soporta `Instant`), `zone="America/Mexico_City"`, `|skewMs| < 1000` (unos cientos de ms)
- **AND** el `raw` preserva el string original tal cual (con sus 7 decimales)

#### Scenario: Zona asumida incorrecta produce skew grande
- **WHEN** se normaliza una fecha local de México asumiendo `UTC`, resultando un desfase ~6 h
- **THEN** el `NormalizedTimestamp` tiene `|skewMs| > 60000` (ej. ~21,600,000)
- **AND** este umbral se puede monitorear para alertar que la configuración de zonas requiere revisión

#### Scenario: Fecha sin zona de una fuente no configurada
- **WHEN** se normaliza una fecha `LocalDateTime` cuya fuente no tiene zona en `monitor.timestamps.*`
- **THEN** el método falla al compilar/arrancar (uso de API tipada que exige una zona explícita) o lanza `IllegalArgumentException` en runtime con un mensaje que identifica la fuente faltante
- **AND** NO se usa la zona default de la JVM como fallback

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

### Requirement: Listado paginado de runs con filtros

El monitor SHALL exponer `GET /api/pipeline/runs` que devuelve un envelope paginado `{items, totalCount, page, pageSize}` con documentos de `pipelineRuns` mapeados a DTO. SHALL aceptar los query params opcionales `status` (uno de `UPLOADED|DISPATCHED|IN_PROGRESS|COMPLETED|PARTIAL|STALLED`), `entity` (string, match exacto), `from` y `to` (ISO-8601 UTC, filtran por `lastEventAt`), `page` (base 0, default 0), `pageSize` (default `50`, cap duro `200`). Ordenamiento por defecto `lastEventAt desc`.

#### Scenario: Listado sin filtros devuelve la primera página
- **WHEN** se hace `GET /api/pipeline/runs`
- **THEN** la respuesta es `HTTP 200` con `Content-Type: application/json` y body `{items: [...], totalCount: <int>, page: 0, pageSize: 50}`
- **AND** los items vienen ordenados por `lastEventAt desc`
- **AND** `items.length <= 50`

#### Scenario: Filtro por status
- **WHEN** se hace `GET /api/pipeline/runs?status=COMPLETED`
- **THEN** la respuesta sólo contiene items con `status="COMPLETED"`
- **AND** `totalCount` refleja el total con ese filtro aplicado, NO el total de la colección

#### Scenario: Filtro por rango de fechas
- **WHEN** se hace `GET /api/pipeline/runs?from=2026-10-13T00:00:00Z&to=2026-10-14T00:00:00Z`
- **THEN** la respuesta sólo contiene items con `lastEventAt >= from` y `lastEventAt < to`
- **AND** la zona del parámetro SHALL ser siempre interpretada como UTC (ignorando la zona del cliente)

#### Scenario: pageSize mayor al cap duro
- **WHEN** se hace `GET /api/pipeline/runs?pageSize=500`
- **THEN** el servidor responde con `pageSize=200` en el envelope (clamp silencioso al cap)
- **AND** `items.length <= 200`

#### Scenario: Página fuera de rango
- **WHEN** se hace `GET /api/pipeline/runs?page=99999` sobre una colección con 5 documentos
- **THEN** la respuesta es `HTTP 200` con `items=[]`, `totalCount=5`, `page=99999`, `pageSize=50`

#### Scenario: Parámetro inválido
- **WHEN** se hace `GET /api/pipeline/runs?status=INVALID_VALUE` o `?from=not-a-date`
- **THEN** la respuesta es `HTTP 400` con body `{error, message, path}` donde `message` identifica el parámetro inválido y su valor recibido

### Requirement: Detalle de un run por `correlationId`

El monitor SHALL exponer `GET /api/pipeline/runs/{correlationId}` que devuelve el documento completo de `pipelineRuns` cuyo `_id == correlationId`, mapeado a DTO. SHALL responder `404` si no existe.

#### Scenario: Run existente
- **WHEN** se hace `GET /api/pipeline/runs/34f50155-abc` sobre un run existente
- **THEN** la respuesta es `HTTP 200` con body que contiene al menos los campos `correlationId`, `entity`, `source`, `chunks`, `counters`, `status`, `uploadedAt`, `dispatchedAt`, `lastEventAt`, `completedAt`
- **AND** los timestamps son strings ISO-8601 UTC con sufijo `Z` (p.ej. `"2026-10-13T17:19:09.957Z"`)

#### Scenario: Run inexistente
- **WHEN** se hace `GET /api/pipeline/runs/no-existe` sobre un `correlationId` que no está en Mongo
- **THEN** la respuesta es `HTTP 404` con body `{error:"NOT_FOUND", message:"PipelineRun not found: correlationId=no-existe", path:"/api/pipeline/runs/no-existe"}`

### Requirement: Items de un run

El monitor SHALL exponer `GET /api/pipeline/runs/{correlationId}/items` que devuelve el envelope paginado de `pipelineItems` cuyo `correlationId` coincide. SHALL aceptar `page`, `pageSize` (mismos defaults y cap que `/runs`) y `status` opcional (`PARSED|ACCEPTED|REJECTED|PARSED_PENDING`).

#### Scenario: Items de un run existente
- **WHEN** se hace `GET /api/pipeline/runs/34f50155-abc/items` sobre un run con 5 items
- **THEN** la respuesta es `HTTP 200` con `items.length <= 50`, `totalCount=5` y todos los `items[*].correlationId == "34f50155-abc"`

#### Scenario: Run existente sin items todavía
- **WHEN** se hace `GET /api/pipeline/runs/34f50155-abc/items` sobre un run que ya existe (status=DISPATCHED) pero cuyos XMLs del parser todavía no llegan
- **THEN** la respuesta es `HTTP 200` con `items=[]`, `totalCount=0`

#### Scenario: Run inexistente
- **WHEN** se hace `GET /api/pipeline/runs/no-existe/items`
- **THEN** la respuesta es `HTTP 404` (no se devuelve `200` con lista vacía, para distinguir "run no existe" de "run existe sin items")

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

### Requirement: Listado filtrable de eventos crudos

El monitor SHALL exponer `GET /api/pipeline/events` que devuelve el envelope paginado de `pipelineEvents`. SHALL exigir **al menos un filtro** (`correlationId`, `listener`, o `stage`) para no permitir dumps completos de la colección (que crece sin cota). SHALL aceptar `page`, `pageSize` (mismos defaults y cap que `/runs`) y los filtros opcionales adicionales `from`/`to` sobre `publishTime`.

#### Scenario: Listado por correlationId
- **WHEN** se hace `GET /api/pipeline/events?correlationId=34f50155-abc`
- **THEN** la respuesta es `HTTP 200` con sólo los eventos de ese correlationId, ordenados por `publishTime asc`
- **AND** incluye los 4 stages esperados cuando el run está completo (`GCS_UPLOAD`, `ORCHESTRATOR`, `WORKER_MESSAGING_REQUEST`, `WORKER_MESSAGING_RESPONSE`)

#### Scenario: Listado por listener (debugging del listener gcs-upload)
- **WHEN** se hace `GET /api/pipeline/events?listener=gcs-upload&from=2026-10-13T00:00:00Z`
- **THEN** la respuesta sólo contiene eventos con `listener="gcs-upload"` y `publishTime >= from`

#### Scenario: Sin ningún filtro
- **WHEN** se hace `GET /api/pipeline/events` sin ningún query param de filtro
- **THEN** la respuesta es `HTTP 400` con body `{error, message, path}` donde `message` indica que al menos uno de `correlationId`, `listener`, `stage` es requerido

#### Scenario: Payload no-UTF-8 (hex fallback) en la respuesta
- **WHEN** se hace `GET /api/pipeline/events?correlationId=X` y uno de los eventos tiene `payloadRaw="0x<hex>"` (fallback hex por payload no-UTF-8)
- **THEN** el DTO devuelve `payloadRaw` tal cual, sin re-decodificar ni fallar la serialización

### Requirement: DTOs normalizan el shape de respuesta

El monitor SHALL exponer DTOs de respuesta distintos de los `@Document` persistidos. Los DTOs SHALL: (a) serializar todos los `Instant` / `Date` como string ISO-8601 UTC con sufijo `Z`, (b) convertir cualquier `ObjectId` a string hex, (c) omitir campos internos irrelevantes al cliente (p.ej. no exponer la clase Java interna; sí exponer todo campo de dominio), (d) usar nombres de campo camelCase idénticos a los del documento Mongo (misma convención ya consolidada). Los `@Document` NO SHALL ser devueltos directamente por los controllers.

#### Scenario: Timestamps se serializan con sufijo Z
- **WHEN** se hace cualquier `GET /api/pipeline/**` que devuelve un documento con timestamps
- **THEN** todos los campos tipo fecha en el JSON de respuesta son strings con formato `yyyy-MM-ddTHH:mm:ss(.SSS)?Z` (siempre UTC, siempre con sufijo `Z`), no epoch millis ni formato local

#### Scenario: ObjectId de pipelineEvents se expone como string hex
- **WHEN** se hace `GET /api/pipeline/events?correlationId=X` y los eventos tienen `_id` tipo `ObjectId` en Mongo
- **THEN** cada item del response tiene `_id` (o `id`) como string hex de 24 caracteres, nunca como objeto `{$oid: "..."}`

#### Scenario: Un cambio al @Document no rompe el contrato HTTP
- **WHEN** un desarrollador añade un campo nuevo al `@Document` `PipelineRun` sin añadirlo al DTO
- **THEN** el response HTTP NO expone el campo nuevo automáticamente — queda opt-in explícito vía el mapper del DTO
- **AND** esto protege contra fugas accidentales de campos internos si se añaden en el futuro

### Requirement: Paginación offset/limit con envelope y cap duro

El monitor SHALL responder a los endpoints de listado con un envelope `PageResponse<T> {items: T[], totalCount: int, page: int, pageSize: int}`. SHALL aplicar un cap duro al `pageSize` (default `200`, configurable por env var `MONITOR_API_MAX_PAGE_SIZE`) y un default (`50`, configurable por env var `MONITOR_API_DEFAULT_PAGE_SIZE`). SHALL devolver `totalCount` reflejando el conteo con los filtros aplicados (no el conteo total de la colección), para que el frontend pueda renderizar un paginador consistente.

#### Scenario: Envelope presente en todos los endpoints de listado
- **WHEN** se hace cualquier `GET /api/pipeline/runs|events|runs/{id}/items`
- **THEN** el body de la respuesta tiene exactamente las 4 claves `items`, `totalCount`, `page`, `pageSize` en su raíz, sin wrappers adicionales (`data`, `result`, etc.)

#### Scenario: Cap configurable por env var
- **WHEN** el proceso arranca con `MONITOR_API_MAX_PAGE_SIZE=1000`
- **THEN** `GET /api/pipeline/runs?pageSize=500` responde con `pageSize=500` (no se clampa)
- **AND** `GET /api/pipeline/runs?pageSize=2000` responde con `pageSize=1000` (se clampa al nuevo cap)

#### Scenario: Default configurable por env var
- **WHEN** el proceso arranca con `MONITOR_API_DEFAULT_PAGE_SIZE=20`
- **THEN** `GET /api/pipeline/runs` (sin `pageSize`) responde con `pageSize=20`

### Requirement: CORS configurable por env var

El monitor SHALL leer la env var `MONITOR_API_CORS_ORIGINS` al arranque como lista coma-separada de orígenes permitidos para `/api/pipeline/**`. SHALL devolver los headers `Access-Control-Allow-Origin`, `Access-Control-Allow-Methods: GET, OPTIONS`, `Access-Control-Allow-Headers: Content-Type` para orígenes de la lista. SHALL dejar CORS **deshabilitado** cuando la env var está ausente o vacía (comportamiento default: no se añaden headers CORS, mismo que hoy sobre `/actuator/health`). `/actuator/health` NO SHALL ser afectado por esta configuración (mantiene su política actual).

#### Scenario: CORS deshabilitado por default
- **WHEN** el proceso arranca sin `MONITOR_API_CORS_ORIGINS`
- **AND** un browser hace un preflight `OPTIONS /api/pipeline/runs` con `Origin: https://dashboard.example.com`
- **THEN** la respuesta NO contiene header `Access-Control-Allow-Origin`
- **AND** el browser bloquea la request downstream

#### Scenario: Origin permitido
- **WHEN** el proceso arranca con `MONITOR_API_CORS_ORIGINS=https://dashboard.example.com,http://localhost:3000`
- **AND** se hace `OPTIONS /api/pipeline/runs` con `Origin: http://localhost:3000`
- **THEN** la respuesta tiene `Access-Control-Allow-Origin: http://localhost:3000`
- **AND** `Access-Control-Allow-Methods` incluye `GET` y `OPTIONS`

#### Scenario: Origin no permitido
- **WHEN** el proceso arranca con `MONITOR_API_CORS_ORIGINS=https://dashboard.example.com`
- **AND** se hace `OPTIONS /api/pipeline/runs` con `Origin: https://atacante.com`
- **THEN** la respuesta NO contiene header `Access-Control-Allow-Origin`

### Requirement: Manejo de errores HTTP consistente

El monitor SHALL exponer un `@RestControllerAdvice` que convierte las excepciones de los controllers `/api/pipeline/**` en respuestas JSON con shape consistente `{error: <code>, message: <human>, path: <request-path>}`. Los códigos SHALL ser: `400` para `IllegalArgumentException` / `MethodArgumentTypeMismatchException` / parámetros faltantes o inválidos, `404` para documento no encontrado (via una `PipelineNotFoundException` lanzada por los controllers), `500` para cualquier otra excepción no capturada. Los errores SHALL loguearse a nivel WARN (400/404) o ERROR (500) con el path, método HTTP, y causa.

#### Scenario: 400 por parámetro inválido
- **WHEN** se hace `GET /api/pipeline/runs?pageSize=abc` (no numérico)
- **THEN** la respuesta es `HTTP 400 Bad Request` con body `{error:"BAD_REQUEST", message:"Invalid value for parameter 'pageSize': 'abc'", path:"/api/pipeline/runs"}`
- **AND** el log del monitor contiene una línea WARN con el `path`, método `GET` y la causa

#### Scenario: 404 con body estructurado
- **WHEN** se hace `GET /api/pipeline/runs/no-existe`
- **THEN** la respuesta es `HTTP 404 Not Found` con body `{error:"NOT_FOUND", message:"PipelineRun not found: correlationId=no-existe", path:"/api/pipeline/runs/no-existe"}`

#### Scenario: 500 por fallo inesperado
- **WHEN** un controller lanza una excepción no mapeada (p.ej. `MongoTimeoutException` por caída de la conexión)
- **THEN** la respuesta es `HTTP 500 Internal Server Error` con body `{error:"INTERNAL_ERROR", message:<mensaje genérico sin exponer stacktrace al cliente>, path:<path>}`
- **AND** el log del monitor contiene una línea ERROR con el stacktrace completo

#### Scenario: El manejador no afecta a /actuator/health
- **WHEN** se detiene Mongo y se hace `GET /actuator/health`
- **THEN** el handler del actuator responde según su política propia (p.ej. `503 Service Unavailable` con el payload de health groups), NO con el shape `{error, message, path}` del advice de `/api/pipeline/**`

### Requirement: Los endpoints `/api/pipeline/**` son abiertos (sin autenticación)

El monitor SHALL exponer los endpoints `/api/pipeline/**` sin ninguna capa de autenticación o autorización en el código, consistente con `GET /actuator/health` del mismo módulo. SHALL asumir que la restricción de acceso vive en infra (VPN, reverse-proxy, IP ACL, firewall). SHALL NO introducir `spring-boot-starter-security` ni leer env vars de credenciales. Añadir autenticación es un follow-up explícito, NO parte de este scope.

#### Scenario: GET sin credenciales devuelve 200
- **WHEN** se hace `GET /api/pipeline/runs` sin ningún header `Authorization`, `Cookie`, ni `X-API-Key`
- **THEN** la respuesta es `HTTP 200` con el envelope paginado habitual

#### Scenario: No se declaran dependencias de seguridad
- **WHEN** se inspecciona el `pom.xml` de `liverflow-backend` después del change
- **THEN** NO contiene `spring-boot-starter-security`, `spring-security-core`, ni ninguna otra dependencia de seguridad

#### Scenario: AGENTS.md documenta la decisión explícita
- **WHEN** se lee la sección "REST API del monitor" de `AGENTS.md`
- **THEN** incluye una línea explícita indicando que los endpoints son abiertos por diseño, consistente con `/actuator/health`, y que la restricción de acceso se delega a infra

### Requirement: Framework de health-probe para endpoints externos

El monitor SHALL soportar la configuración declarativa de una lista de endpoints HTTP externos a verificar periódicamente, bajo la raíz `monitor.external-health.endpoints.*` del `application.yml`. Cada entrada SHALL permitir configurar `url` (string, requerido para que la entrada sea activa), `interval-ms` (long, intervalo entre probes del mismo endpoint, default `30000`), y `timeout-ms` (long, timeout del HTTP request, default `5000`). El nombre de la entrada (la key del map) SHALL ser el identificador externo del endpoint usado en logs, API y UI.

#### Scenario: Entrada completa seedeada por env vars
- **WHEN** el monitor arranca con `monitor.external-health.endpoints.estate-manager.url=https://ema-cu-dev.liverpool.com.mx/WebRestApi/`, `interval-ms=30000`, `timeout-ms=5000`
- **THEN** se registra un prober para el endpoint llamado `estate-manager`
- **AND** el primer probe se dispara dentro del primer intervalo tras el arranque
- **AND** subsecuentes probes se disparan cada `interval-ms` tras el anterior

#### Scenario: Entrada con URL vacía se ignora
- **WHEN** el monitor arranca con `monitor.external-health.endpoints.estate-manager.url=` (string vacío) o con la env var `ESTATE_MANAGER_HEALTH_URL` ausente
- **THEN** la entrada se ignora silenciosamente
- **AND** se escribe UN log de nivel INFO: `External health endpoint 'estate-manager' skipped: no URL configured`
- **AND** la entrada queda registrada con status `UNKNOWN` para que el UI pueda mostrar el chip sin fallar
- **AND** NO se dispara ningún probe para ese endpoint

#### Scenario: Lista vacía
- **WHEN** el monitor arranca sin ninguna entrada bajo `monitor.external-health.endpoints`
- **THEN** no se registra ningún prober
- **AND** el topic `external-health` del WebSocket responde al subscribe con un snapshot vacío (`"endpoints": []`)
- **AND** NO se emite ningún frame `external-health.changed`

### Requirement: Primera entrada registrada — `estate-manager`

El monitor SHALL incluir en su `application.yml` por defecto una entrada bajo `monitor.external-health.endpoints.estate-manager` con sus tres campos seedeados por las env vars opcionales `ESTATE_MANAGER_HEALTH_URL`, `ESTATE_MANAGER_HEALTH_INTERVAL_MS` (default `30000`), `ESTATE_MANAGER_HEALTH_TIMEOUT_MS` (default `5000`). El entry debe estar presente en el `application.yml` comiteado — NO se crea por código al arranque; es config declarativa.

#### Scenario: Monitor arranca con las 3 vars seteadas
- **WHEN** el operador exporta `ESTATE_MANAGER_HEALTH_URL=https://ema-cu-dev.liverpool.com.mx/WebRestApi/` + `ESTATE_MANAGER_HEALTH_INTERVAL_MS=15000` + `ESTATE_MANAGER_HEALTH_TIMEOUT_MS=3000`
- **THEN** el prober queda registrado con esas 3 propiedades
- **AND** el log de arranque incluye `External health endpoint 'estate-manager' probing https://ema-cu-dev.liverpool.com.mx/WebRestApi/ every 15000ms (timeout 3000ms)`

#### Scenario: Monitor arranca sin las vars opcionales
- **WHEN** el operador exporta solo `ESTATE_MANAGER_HEALTH_URL=https://ema-cu-dev.liverpool.com.mx/WebRestApi/`
- **THEN** el prober queda registrado con `interval-ms=30000` y `timeout-ms=5000` (defaults aplicados)

#### Scenario: Monitor arranca sin ninguna var del Estate Manager
- **WHEN** el operador NO exporta `ESTATE_MANAGER_HEALTH_URL`
- **THEN** la entrada se ignora silenciosamente conforme al requirement de "Entrada con URL vacía"
- **AND** el monitor arranca sin fallar
- **AND** el UI muestra el chip de Estate Manager en estado `UNKNOWN`

### Requirement: Semántica del probe HTTP — qué cuenta como UP y qué como DOWN

Cada probe SHALL ejecutar una request `HTTP GET` sin cuerpo, sin headers de autenticación, sin seguir redirects (seguir redirects es irrelevante — el objetivo es verificar que el server contesta HTTP), con el timeout configurado por la entrada. CUALQUIER respuesta HTTP del servidor (status entre `100` y `599` inclusive) SHALL ser interpretada como `UP`. CUALQUIER fallo de red previo a recibir una respuesta HTTP (timeout, `ConnectException`, `SSLHandshakeException`, `UnknownHostException`, cualquier `IOException`) SHALL ser interpretado como `DOWN`.

#### Scenario: Respuesta 200
- **WHEN** el servidor responde `HTTP 200 OK` dentro del timeout
- **THEN** el status del endpoint se evalúa como `UP`

#### Scenario: Respuesta 404
- **WHEN** el servidor responde `HTTP 404 Not Found` dentro del timeout
- **THEN** el status del endpoint se evalúa como `UP`
- **AND** el log del probe no reporta error (es el comportamiento esperado del `GET /WebRestApi/` sin verbo específico)

#### Scenario: Respuesta 500
- **WHEN** el servidor responde `HTTP 500 Internal Server Error` dentro del timeout
- **THEN** el status del endpoint se evalúa como `UP`
- **AND** el log del probe no reporta error (el server está vivo aunque esté respondiendo mal)

#### Scenario: Timeout
- **WHEN** el servidor no responde en el `timeout-ms` configurado y se lanza `HttpTimeoutException`
- **THEN** el status del endpoint se evalúa como `DOWN`
- **AND** el log del probe reporta WARN: `External health endpoint 'estate-manager' probe failed: timeout after Xms`

#### Scenario: Error de conexión
- **WHEN** el host no es resoluble (`UnknownHostException`), el puerto rechaza la conexión (`ConnectException`), o falla el handshake TLS (`SSLHandshakeException`)
- **THEN** el status del endpoint se evalúa como `DOWN`
- **AND** el log del probe reporta WARN con el nombre de la excepción y su mensaje (sin stacktrace completo para no inundar logs cuando el endpoint está caído por horas)

### Requirement: Estado inicial `UNKNOWN` y transiciones

Un endpoint recién registrado SHALL arrancar con status `UNKNOWN` hasta completarse el primer probe. El resultado del primer probe (sea `UP` o `DOWN`) SHALL actualizar el status del endpoint pero NO SHALL ser considerado una transición (no se emite el frame `external-health.changed`). A partir del segundo probe, el prober SHALL emitir un `external-health.changed` SOLO cuando el status actual difiere del previo (dedupe de UP→UP y DOWN→DOWN).

#### Scenario: Primer probe exitoso
- **WHEN** el monitor arranca y el primer probe del endpoint responde `UP`
- **THEN** el status del endpoint queda registrado como `UP`
- **AND** `lastCheckedAt` se setea al timestamp del probe
- **AND** NO se broadcastea ningún frame `external-health.changed`

#### Scenario: Primer probe fallido
- **WHEN** el monitor arranca y el primer probe del endpoint responde `DOWN`
- **THEN** el status del endpoint queda registrado como `DOWN`
- **AND** NO se broadcastea ningún frame `external-health.changed`

#### Scenario: Transición UP → DOWN
- **WHEN** un endpoint estaba `UP` y el siguiente probe responde `DOWN`
- **THEN** el status del endpoint queda registrado como `DOWN`
- **AND** `changedAt` se setea al timestamp de la transición
- **AND** se broadcastea un frame `{"type":"external-health.changed","name":"<name>","status":"DOWN","changedAt":"<iso>","lastCheckedAt":"<iso>"}` a todas las sesiones suscritas al topic `external-health`

#### Scenario: Transición DOWN → UP
- **WHEN** un endpoint estaba `DOWN` y el siguiente probe responde `UP`
- **THEN** se broadcastea un frame `{"type":"external-health.changed","name":"<name>","status":"UP","changedAt":"<iso>","lastCheckedAt":"<iso>"}`

#### Scenario: Probe consecutivo del mismo status
- **WHEN** un endpoint estaba `UP` y los siguientes 5 probes responden `UP`
- **THEN** NO se broadcastea ningún frame `external-health.changed`
- **AND** `lastCheckedAt` se actualiza en cada probe (visible para clientes nuevos que se suscriban después)

### Requirement: Nuevo topic WebSocket `external-health` sobre el canal `/ws/pipeline`

El endpoint WebSocket existente `/ws/pipeline` SHALL aceptar un nuevo topic llamado `external-health` en los frames `subscribe`/`unsubscribe`. Al recibir `{"type":"subscribe","topic":"external-health"}`, el servidor SHALL responder inmediatamente con un frame `{"type":"external-health.snapshot","endpoints":[...]}` conteniendo el estado actual de TODOS los endpoints registrados, independientemente de su status. A partir de ese momento, la sesión SHALL recibir cada `external-health.changed` que se broadcastee. Suscribirse a `external-health` NO SHALL afectar las suscripciones a `runs` o `items` (son topics independientes).

#### Scenario: Subscribe recibe snapshot inmediato
- **WHEN** un cliente conectado envía `{"type":"subscribe","topic":"external-health"}`
- **THEN** el servidor responde con `{"type":"external-health.snapshot","endpoints":[{"name":"estate-manager","status":"UP","lastCheckedAt":"<iso>","changedAt":"<iso>"}]}` dentro de la misma conexión
- **AND** la sesión queda registrada en la lista del topic `external-health`

#### Scenario: Snapshot incluye endpoints en estado UNKNOWN
- **WHEN** un cliente se suscribe antes de que el primer probe de `estate-manager` se complete
- **THEN** el snapshot incluye `{"name":"estate-manager","status":"UNKNOWN","lastCheckedAt":null,"changedAt":null}`

#### Scenario: Snapshot sin endpoints registrados
- **WHEN** el monitor arranca con `monitor.external-health.endpoints` vacío (o sin la raíz definida) y un cliente se suscribe
- **THEN** el snapshot es `{"type":"external-health.snapshot","endpoints":[]}`
- **AND** la sesión queda registrada en el topic pero nunca recibirá un `external-health.changed`

#### Scenario: Unsubscribe deja de recibir changes
- **WHEN** un cliente previamente suscrito a `external-health` envía `{"type":"unsubscribe","topic":"external-health"}`
- **THEN** cualquier `external-health.changed` posterior NO se envía a este cliente
- **AND** suscripciones a `runs` o `items` siguen activas si existían

#### Scenario: Topic coexiste con los existentes
- **WHEN** un cliente envía `subscribe` a `runs`, `items`, y `external-health` en 3 frames separados
- **THEN** la sesión queda registrada en los 3 topics
- **AND** recibe eventos de cualquiera de ellos sin interferencia (p.ej. una respuesta `run.updated` no evita que llegue un `external-health.changed`)

### Requirement: El prober comparte el feature flag `MONITOR_WS_ENABLED`

El framework de health-probe SHALL arrancar sus schedulers solo cuando `MONITOR_WS_ENABLED=true` (el default). Cuando el flag está en `false`, los probers NO SHALL arrancar (cero overhead), el topic `external-health` NO existe (consistente con que `/ws/pipeline` entero responde `404`), y el registry NO mantiene estado alguno. Esta decisión es deliberada: el health externo sólo es útil cuando el canal WS está vivo, porque es su único transporte al UI.

#### Scenario: Flag false evita probes
- **WHEN** el monitor arranca con `MONITOR_WS_ENABLED=false`
- **THEN** NO se registra ningún prober aunque el YAML tenga entradas pobladas
- **AND** NO se dispara ningún `HttpClient.send(...)` a los endpoints externos
- **AND** el log al arranque incluye una línea `External health probing DISABLED (MONITOR_WS_ENABLED=false)` para que el operador sepa por qué no ve actividad

#### Scenario: Flag true activa probes
- **WHEN** el monitor arranca con `MONITOR_WS_ENABLED=true` (o sin la var)
- **THEN** los probers de cada entry con URL se registran y empiezan a correr
- **AND** el log de arranque incluye una línea por entrada activa indicando URL + intervalo (ver requirement de `estate-manager`)


### Requirement: Catálogo declarativo de dominios en configuración

El backend (`liverflow-backend`) SHALL soportar la definición declarativa de dominios bajo `monitor.domains.<domain-id>` en `application.yml`, con campos `name`, `description`, `entities` (lista de identificadores de entidad), `endpoints` (lista de nombres de endpoints de salud externa) y `default-domain` (booleano). Por defecto SHALL incluir el dominio `servicios-retail` ("Servicios Retail") marcado como `default-domain: true` con el endpoint `estate-manager`.

#### Scenario: Configuración por defecto incluye Servicios Retail
- **WHEN** `liverflow-backend` arranca con el `application.yml` por defecto
- **THEN** el catálogo de dominios contiene `servicios-retail` con `name="Servicios Retail"`, `defaultDomain=true`, `endpoints=["estate-manager"]` y las entidades de `entity-compiler` más `prices` (`exrates`, `exchangerate`, `prices`, `productPrice`, `user`, `store`, `commercialhierarchy`, `letters`, `employee`, `subbrand`)

#### Scenario: Adición de un dominio nuevo por configuración
- **WHEN** se añade una entrada `monitor.domains.tenders` en `application.yml` con `name="Tenders"`, `entities=["tenders"]` y `endpoints=["tenders-api"]`
- **THEN** el catálogo expone ambos dominios (`servicios-retail` y `tenders`) en el orden configurado sin requerir cambios de código

### Requirement: Asociación retrocompatible de runs a dominios y conteo por estado

El backend SHALL asociar cada documento de `pipelineRuns` a un dominio comparando su campo `entity` (case-insensitive) con la lista `entities` de cada dominio configurado. Cualquier documento cuyo `entity` sea `null`, vacío o no coincida con ningún dominio explícito SHALL asociarse al dominio marcado con `default-domain: true` (`servicios-retail`), garantizando compatibilidad total con los documentos ya persistidos en MongoDB sin migración de schema.

#### Scenario: Run con entidad explícita de Servicios Retail
- **WHEN** existe un documento en `pipelineRuns` con `entity="exrates"` y `status="COMPLETED"`
- **THEN** el conteo del dominio `servicios-retail` incrementa su bucket `completed` en 1

#### Scenario: Run legacy o en reordenamiento con entity null
- **WHEN** existe un documento en `pipelineRuns` con `entity=null` (por ejemplo, creado por evento de mensajería antes de llegar el evento de `orchestrator`) y `status="IN_PROGRESS"`
- **THEN** el documento se contabiliza dentro del dominio default `servicios-retail` en el bucket `inProgress`

#### Scenario: Clasificación de estados de run en los 3 contadores del dominio
- **WHEN** existen documentos en `pipelineRuns` para un dominio con estados `UPLOADED`, `DISPATCHED`, `IN_PROGRESS`, `COMPLETED`, `PARTIAL` y `STALLED`
- **THEN** `inProgress` suma los runs en `UPLOADED`, `DISPATCHED` e `IN_PROGRESS`
- **AND** `completed` suma los runs en `COMPLETED`
- **AND** `failed` suma los runs en `PARTIAL` y `STALLED`
- **AND** `total` es igual a `inProgress + completed + failed`

### Requirement: Endpoint REST `GET /api/pipeline/domains` para el dashboard de dominios

El backend SHALL exponer `GET /api/pipeline/domains` sin autenticación (consistente con el resto de `/api/pipeline/**`), devolviendo HTTP 200 con un arreglo JSON de objetos de resumen por cada dominio configurado: `{id, name, description, entities, endpoints, counters: {inProgress, completed, failed, total}}`. Este endpoint es puramente aditivo y NO SHALL alterar ninguno de los endpoints REST ni wire-formats WebSocket existentes.

#### Scenario: Consulta exitosa con runs en distintos estados
- **WHEN** existen en `pipelineRuns` 2 runs en `IN_PROGRESS`, 5 en `COMPLETED` y 1 en `PARTIAL` para entidades de `servicios-retail`
- **AND** un cliente invoca `GET /api/pipeline/domains`
- **THEN** el backend responde HTTP 200 con `Content-Type: application/json`
- **AND** el primer elemento tiene `id="servicios-retail"`, `name="Servicios Retail"`, `endpoints=["estate-manager"]` y `counters={"inProgress":2,"completed":5,"failed":1,"total":8}`

#### Scenario: Consulta cuando la colección pipelineRuns está vacía
- **WHEN** la colección `pipelineRuns` no tiene documentos y se invoca `GET /api/pipeline/domains`
- **THEN** el backend responde HTTP 200 con `servicios-retail` y `counters={"inProgress":0,"completed":0,"failed":0,"total":0}`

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
