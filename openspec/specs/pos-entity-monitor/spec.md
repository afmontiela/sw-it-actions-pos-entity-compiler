# pos-entity-monitor Specification

## Purpose

Define el comportamiento del servicio de monitoreo (`pos-entity-monitor`) del sistema productivo externo. En su fase 1 el servicio consume eventos operativos publicados en GCP Pub/Sub a través de una abstracción genérica reutilizable, cuya primera suscripción concreta observa los uploads a un bucket de GCP y los registra en el log.

## Requirements

### Requirement: El monitor arranca con configuración GCP válida y expone health

El módulo `pos-entity-monitor` SHALL ser una aplicación Spring Boot 4.1 que arranca con `@SpringBootApplication`, escucha en el puerto configurado (por defecto `8081`) y expone `GET /actuator/health`. Al arrancar SHALL fallar fast si falta cualquiera de las variables requeridas por el `application.yml` actual: `GCP_PROJECT_ID`, `GOOGLE_APPLICATION_CREDENTIALS`, `GCS_UPLOAD_SUBSCRIPTION_ID`, `ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID`, `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID`, `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID` o `MONGODB_URI`.

#### Scenario: Arranque con configuración completa
- **WHEN** se ejecuta `java -jar pos-entity-monitor/target/pos-entity-monitor-<version>.jar` con `GCP_PROJECT_ID`, `GOOGLE_APPLICATION_CREDENTIALS`, `GCS_UPLOAD_SUBSCRIPTION_ID`, `ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID`, `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID`, `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID` y `MONGODB_URI` seteadas y resolubles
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
- **WHEN** se inspecciona `pos-entity-monitor/src/main/resources/application.yml`
- **THEN** contiene exactamente las entradas `monitor.pubsub.listeners.gcs-upload` (`subscription-id: ${GCS_UPLOAD_SUBSCRIPTION_ID}`, `handler: gcsUploadEventHandler`), `monitor.pubsub.listeners.orchestrator-exrates` (`subscription-id: ${ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID}`, `handler: exratesOrchestratorEventHandler`), `monitor.pubsub.listeners.worker-messaging-request` (`subscription-id: ${WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID}`, `handler: workerMessagingRequestEventHandler`) y `monitor.pubsub.listeners.worker-messaging-response` (`subscription-id: ${WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID}`, `handler: workerMessagingResponseEventHandler`)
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

El monitor SHALL persistir cada mensaje recibido por un listener en la colección Mongo `pipelineEvents` como un documento append-only con los campos (todos camelCase): `_id` (ObjectId generado por Mongo), `listener` (nombre del listener según `application.yml`, p.ej. `worker-messaging-request`), `stage` (nombre lógico normalizado derivado del listener), `messageId`, `correlationId` (null para `gcs-upload`), `fileName` (null si el mensaje no lo trae), `moduleName` (null si no viene en atributos), `attributes` (mapa completo de atributos del mensaje), `payloadRaw` (string UTF-8 o representación hex `0x<...>` si no es UTF-8), `publishTime` (timestamp UTC), `receivedAt` (timestamp UTC del momento en que el handler recibió el mensaje). Los documentos SHALL ser idempotentes frente a reentregas de Pub/Sub: dos mensajes con el mismo `(listener, messageId)` SHALL producir un único documento final en Mongo.

#### Scenario: Primer mensaje recibido se persiste
- **WHEN** un handler (p.ej. `GcsUploadEventHandler`) recibe por primera vez un mensaje con `messageId=22015613681401576` y payload JSON de GCS
- **THEN** la colección `pipelineEvents` contiene exactamente un documento con `listener="gcs-upload"`, `stage="gcsUpload"`, `messageId="22015613681401576"`, `attributes` conteniendo todos los pares del mensaje y `payloadRaw` con el JSON del body como string
- **AND** el documento tiene `publishTime` y `receivedAt` como `Date` en UTC

#### Scenario: Reentrega del mismo mensaje no crea duplicado
- **WHEN** Pub/Sub reentrega un mensaje con el mismo `messageId` al mismo listener (por ejemplo porque el ACK deadline venció antes de completarse el flush a Mongo)
- **THEN** la colección `pipelineEvents` sigue teniendo un único documento para ese `(listener, messageId)`
- **AND** la operación de persistencia es un upsert por `(listener, messageId)` que NO sobrescribe campos ya persistidos

#### Scenario: Payload no-UTF-8
- **WHEN** llega un mensaje cuyo payload no se puede decodificar como UTF-8 válido
- **THEN** el documento se persiste con `payloadRaw="0x<hex>"` (mismo fallback que ya aplica el logger)
- **AND** el handler ACK-ea el mensaje sin excepción

#### Scenario: Fallo transitorio al escribir en Mongo
- **WHEN** la escritura a Mongo falla (conexión caída, timeout, etc.) y el handler lanza la excepción resultante
- **THEN** el mensaje queda NACK-eado por el wrapping del framework (comportamiento preexistente) y Pub/Sub lo reintentará conforme a la política de la suscripción
- **AND** cuando la reentrega es exitosa, el documento se persiste bajo el mismo `(listener, messageId)` sin generar duplicado

### Requirement: Agregación por run en la colección `pipelineRuns`

El monitor SHALL mantener en la colección `pipelineRuns` un documento por `correlationId` que resume el estado end-to-end de la ingesta de un archivo subido al bucket. El documento SHALL tener (camelCase): `_id` = `correlationId`, `entity` (derivada del `objectId` del upload o del `moduleName` del parser), subdocumento `source` con `{bucket, objectId, generation, gcsMessageId, size, md5Hash}` (poblado desde el evento del orchestator que es el primero que agrupa correlationId + source), arreglo `chunks` con `{chunkIndex, totalChunkCount, startLine, endLine, filePath, messageId}` (poblado desde el orchestator), subdocumento `counters` con `{expectedItems, parsed, responded, accepted}`, `status` ∈ `{UPLOADED, DISPATCHED, IN_PROGRESS, COMPLETED, PARTIAL, STALLED}`, `uploadedAt`, `dispatchedAt`, `lastEventAt`, `completedAt`. Las actualizaciones SHALL ser upsert por `_id`.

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

El monitor SHALL mantener en la colección `pipelineItems` un documento por XML generado (`fileName`), con (camelCase): `_id` = `fileName`, `correlationId`, `entity` (ej. `"exchangeRate"`, inferida del payload o del `moduleName`), subdocumento `parsed` con `{messageId, moduleName, publishedAt, data}` (donde `data` es el payload del XML parseado a un mapa plano de campos relevantes), arreglo `responses` con `{messageId, publishedAt, acceptedCount}`, `status` ∈ `{PARSED, ACCEPTED, REJECTED}`, `responseCount` (= `responses.length` cacheado), `updatedAt`. El arreglo `responses` SHALL deduplicar por `messageId` para no duplicar entradas cuando Pub/Sub reentrega.

#### Scenario: Evento del parser crea el item
- **WHEN** llega un `worker-messaging-request` con `x-file-name=exchangeRate-6ace620f04695a1dd1dedfed.xml`, `x-correlation-id=34f50155-...`, `x-module-name=rate-parser-worker` y payload XML válido
- **THEN** la colección `pipelineItems` contiene un documento con `_id="exchangeRate-6ace620f04695a1dd1dedfed.xml"`, `correlationId="34f50155-..."`, `entity="exchangeRate"`, `parsed` poblado con el `messageId`, `publishedAt`, `moduleName` y un `data` que extrae al menos `{fromCurrencyId, toCurrencyId, regionId, buyRate, sellRate}` del XML
- **AND** `status="PARSED"`, `responses` es un arreglo vacío, `responseCount=0`

#### Scenario: Response del API actualiza el item sin perder el parse
- **GIVEN** el item ya existe con `status="PARSED"`, `responses=[]`
- **WHEN** llega un `worker-messaging-response` con el mismo `x-file-name` y payload `[{"entityName":"exchangeRate","acceptedCount":1}]`
- **THEN** el documento queda con `responses=[{messageId, publishedAt, acceptedCount:1}]`, `responseCount=1`, `status="ACCEPTED"`, `parsed` intacto

#### Scenario: Múltiples responses para el mismo item (reintento del messaging-worker)
- **GIVEN** el item ya tiene `responses=[{messageId:"msg-a", acceptedCount:1}]`, `responseCount=1`
- **WHEN** llega un segundo `worker-messaging-response` con `messageId="msg-b"` para el mismo `fileName`
- **THEN** el arreglo pasa a `responses=[{msg-a, ...}, {msg-b, ...}]`, `responseCount=2`
- **AND** si llega una reentrega de `msg-a`, el arreglo NO duplica esa entrada (deduplicación por `messageId`)

#### Scenario: Response llega antes que el parse (reordering)
- **WHEN** llega un `worker-messaging-response` para un `fileName` del que todavía no se ha persistido el `parsed`
- **THEN** el servicio crea el documento con `parsed=null`, `responses=[{...}]`, `responseCount=1`, `status="PARSED_PENDING"` o equivalente que permita completarlo cuando llegue el parse después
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

El monitor SHALL crear al arranque los índices necesarios para los patrones de consulta esperados en las 3 colecciones. SHALL fallar fast si Mongo no es alcanzable, con un error distinguible del de las variables de entorno. Los índices requeridos son: en `pipelineEvents` → `{listener:1, messageId:1}` único (dedup), `{correlationId:1, publishTime:1}`, `{stage:1, messageId:1}`, opcionalmente TTL sobre `receivedAt`; en `pipelineRuns` → `{"source.gcsMessageId":1}`, `{"source.bucket":1, "source.objectId":1, "source.generation":1}`, `{status:1, lastEventAt:1}`; en `pipelineItems` → `{correlationId:1, status:1}`, `{status:1, updatedAt:1}`.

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
