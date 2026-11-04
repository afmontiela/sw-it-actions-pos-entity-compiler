# Spec Delta

## ADDED Requirements

### Requirement: Listener de DLQ del orchestrator para la entidad `prices`

El módulo SHALL incluir un handler registrado bajo el nombre `orchestrator-prices-dlq` cuyo `subscription-id` se lee de la variable de entorno `ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID`. La suscripción consume los mensajes desviados a la Dead-Letter Queue de precios tras agotar sus intentos de entrega, registrando en el log a nivel INFO el `messageId`, `publishTime`, atributos (incluyendo `CloudPubSubDeadLetter*`) y `payloadUtf8`, y delegando la proyección al caso de uso de ingesta con stage `DLQ`.

#### Scenario: Log y proyección de un mensaje de DLQ de precios recibido
- **WHEN** llega un mensaje a la suscripción `ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID` con payload JSON (`correlationId`, `entity="prices"`, `filePath`, `startLine`, `endLine`, `chunkIndex`, `totalChunkCount`) y atributos `CloudPubSubDeadLetterSourceDeliveryCount="5"` y `CloudPubSubDeadLetterSourceSubscription="serviciosretail.orchestrate-prices.sub.add.v1.dev.monitor1"`
- **THEN** el log del monitor contiene una línea a nivel INFO con el prefijo `orchestrator-prices-dlq event:` que incluye `messageId`, `publishTime`, `attributes` y `payloadUtf8`
- **AND** el evento se proyecta sobre `pipelineEvents` con `stage="DLQ"` y sobre `pipelineRuns` incrementando `counters.dlq`, y es ACK-eado tras persistir

#### Scenario: Mensaje con payload no-UTF-8 en orchestrator-prices-dlq
- **WHEN** llega un mensaje a `ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID` cuyo payload no se puede decodificar como UTF-8 válido
- **THEN** el handler loguea una línea INFO con el payload como representación hex `0x<hex>` sin lanzar excepción y hace ACK

### Requirement: Proyección del stage `DLQ` en `pipelineEvents` y `pipelineRuns`

Cuando se ingesta un evento con stage `DLQ`, el monitor SHALL extraer el `correlationId` desde el atributo `x-correlation-id` o desde el campo `correlationId` del payload JSON, persistir el evento en `pipelineEvents` preservando el `payloadRaw` y todos los atributos `CloudPubSubDeadLetter*`, e incrementar el contador `counters.dlq` en `pipelineRuns` actualizando `lastEventAt` y emitiendo `run.updated` por WebSocket.

#### Scenario: Evento DLQ con correlationId en payload JSON se asocia al run
- **WHEN** llega un evento con `stage="DLQ"` y `listener="orchestrator-prices-dlq"` sin atributo `x-correlation-id` pero con `"correlationId":"230ce167-abc"` y `"entity":"prices"` en el payload JSON
- **THEN** el documento en `pipelineEvents` queda persistido con `correlationId="230ce167-abc"`, `stage="DLQ"`, `listener="orchestrator-prices-dlq"` y sus atributos `CloudPubSubDeadLetter*` intactos
- **AND** el documento en `pipelineRuns` con `_id="230ce167-abc"` incrementa `counters.dlq` en 1 y actualiza `lastEventAt`
- **AND** si el run no existía aún, se hace upsert con `entity="prices"` y `counters.dlq=1` sin colisión entre `$inc` y `$setOnInsert`

#### Scenario: Filtro por stage DLQ en listado de eventos
- **WHEN** se invoca `GET /api/pipeline/events?stage=DLQ`
- **THEN** el backend responde `HTTP 200` con el envelope paginado de los eventos cuyo `stage == "DLQ"`, incluyendo en cada item los campos de auditoría de reenvío (`republishedAt`, `republishedMessageId`, `republishCount`)

### Requirement: Reenvío de mensajes DLQ al tópico principal vía REST

El monitor SHALL exponer `POST /api/pipeline/events/{eventId}/republish` para republicar el mensaje de un evento con `stage == "DLQ"` hacia el tópico principal configurado para su `listener` bajo `monitor.pubsub.dlq-republish-topics.<listener>` (para `orchestrator-prices-dlq`, alimentado por `${ORCHESTRATOR_PRICES_TOPIC_ID}`). Al republicar SHALL enviar el `payloadRaw` y los atributos originales removiendo las claves con prefijo `CloudPubSubDeadLetter` y añadiendo `x-dlq-republished-from-event-id` y `x-dlq-republished-at`.

#### Scenario: Reenvío exitoso de un evento DLQ
- **WHEN** se invoca `POST /api/pipeline/events/670b1234567890abcdef1234/republish` sobre un evento existente con `stage="DLQ"`, `listener="orchestrator-prices-dlq"`, `payloadRaw="{\"correlationId\":\"230ce167-abc\"}"` y atributos `{"x-correlation-id":"230ce167-abc","CloudPubSubDeadLetterSourceDeliveryCount":"5"}`
- **THEN** el monitor publica en el tópico configurado para `orchestrator-prices-dlq` el payload `{"correlationId":"230ce167-abc"}` con atributo `x-correlation-id="230ce167-abc"`, `x-dlq-republished-from-event-id="670b1234567890abcdef1234"` y `x-dlq-republished-at`, sin el atributo `CloudPubSubDeadLetterSourceDeliveryCount`
- **AND** actualiza el documento en `pipelineEvents` incrementando `republishCount` en 1 y registrando `republishedAt` (ISO-8601 UTC) y `republishedMessageId` (ID devuelto por Pub/Sub)
- **AND** responde `HTTP 200` con el DTO actualizado del evento

#### Scenario: Reenvío rechazado cuando el evento no es de stage DLQ
- **WHEN** se invoca `POST /api/pipeline/events/{eventId}/republish` sobre un evento cuyo `stage` es `ORCHESTRATOR` (distinto de `DLQ`)
- **THEN** el monitor responde `HTTP 400 Bad Request` con body `{error:"BAD_REQUEST", message:..., path:...}` indicando que sólo eventos en stage `DLQ` pueden ser republicados

#### Scenario: Reenvío de un eventId inexistente devuelve 404
- **WHEN** se invoca `POST /api/pipeline/events/000000000000000000000000/republish` y el evento no existe en `pipelineEvents`
- **THEN** el monitor responde `HTTP 404 Not Found` con body `{error:"NOT_FOUND", message:..., path:...}`

## MODIFIED Requirements

### Requirement: El monitor arranca con configuración GCP válida y expone health

El módulo `liverflow-backend` SHALL ser una aplicación Spring Boot 4.1 que arranca con `@SpringBootApplication` (`org.poscompiler.liverflow.LiverFlowApplication`), escucha en el puerto configurado (por defecto `8081`) y expone `GET /actuator/health`. Al arrancar SHALL fallar fast si falta cualquiera de las variables requeridas por el `application.yml` actual: `GCP_PROJECT_ID`, `GOOGLE_APPLICATION_CREDENTIALS`, `GCS_UPLOAD_SUBSCRIPTION_ID`, `ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID`, `ORCHESTRATOR_PRICES_SUBSCRIPTION_ID`, `ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID`, `ORCHESTRATOR_PRICES_TOPIC_ID`, `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID`, `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID` o `MONGODB_URI`.

#### Scenario: Arranque con configuración completa
- **WHEN** se ejecuta `java -jar liverflow-backend/target/liverflow-backend-<version>.jar` con `GCP_PROJECT_ID`, `GOOGLE_APPLICATION_CREDENTIALS`, `GCS_UPLOAD_SUBSCRIPTION_ID`, `ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID`, `ORCHESTRATOR_PRICES_SUBSCRIPTION_ID`, `ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID`, `ORCHESTRATOR_PRICES_TOPIC_ID`, `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID`, `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID` y `MONGODB_URI` seteadas y resolubles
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

#### Scenario: Falta ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID
- **WHEN** se arranca el monitor sin `ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID`
- **THEN** Spring falla al arrancar con un mensaje de error que menciona la suscripción faltante (ya sea por nombre de la variable o por el path `monitor.pubsub.listeners.orchestrator-prices-dlq.subscription-id`)
- **AND** el proceso termina con exit code distinto de 0

#### Scenario: Falta ORCHESTRATOR_PRICES_TOPIC_ID
- **WHEN** se arranca el monitor sin `ORCHESTRATOR_PRICES_TOPIC_ID`
- **THEN** Spring falla al arrancar con un mensaje de error que menciona el tópico faltante (ya sea por nombre de la variable o por el path `monitor.pubsub.dlq-republish-topics.orchestrator-prices-dlq`)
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

El registro de listeners SHALL vivir completamente en `application.yml` bajo la raíz `monitor.pubsub.listeners.*`, y el mapeo de tópicos destino para reenvío de DLQ bajo `monitor.pubsub.dlq-republish-topics.*`. El framework SHALL soportar que cada entrada reciba su `subscription-id` o `topic-id` por placeholder de variable de entorno (p.ej. `${GCS_UPLOAD_SUBSCRIPTION_ID}`, `${ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID}`, `${ORCHESTRATOR_PRICES_TOPIC_ID}`) para no comitear nombres de suscripciones o tópicos productivos al repositorio.

#### Scenario: Configuración por defecto en application.yml
- **WHEN** se inspecciona `liverflow-backend/src/main/resources/application.yml`
- **THEN** contiene exactamente las entradas `monitor.pubsub.listeners.gcs-upload` (`subscription-id: ${GCS_UPLOAD_SUBSCRIPTION_ID}`, `handler: gcsUploadEventHandler`), `monitor.pubsub.listeners.orchestrator-exrates` (`subscription-id: ${ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID}`, `handler: exratesOrchestratorEventHandler`), `monitor.pubsub.listeners.orchestrator-prices` (`subscription-id: ${ORCHESTRATOR_PRICES_SUBSCRIPTION_ID}`, `handler: pricesOrchestratorEventHandler`), `monitor.pubsub.listeners.orchestrator-prices-dlq` (`subscription-id: ${ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID}`, `handler: pricesOrchestratorDlqEventHandler`), `monitor.pubsub.listeners.worker-messaging-request` (`subscription-id: ${WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID}`, `handler: workerMessagingRequestEventHandler`) y `monitor.pubsub.listeners.worker-messaging-response` (`subscription-id: ${WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID}`, `handler: workerMessagingResponseEventHandler`), además de `monitor.pubsub.dlq-republish-topics.orchestrator-prices-dlq: ${ORCHESTRATOR_PRICES_TOPIC_ID}`
- **AND** no contiene literalmente el nombre de ninguna suscripción ni tópico productivo
- **AND** no contiene entradas obsoletas (`worker-messaging`, `worker-parser-exrates-result`, `worker-parser-exrates`)

### Requirement: CORS configurable por env var

El monitor SHALL leer la env var `MONITOR_API_CORS_ORIGINS` al arranque como lista coma-separada de orígenes permitidos para `/api/pipeline/**`. SHALL devolver los headers `Access-Control-Allow-Origin`, `Access-Control-Allow-Methods: GET, POST, OPTIONS`, `Access-Control-Allow-Headers: Content-Type` para orígenes de la lista. SHALL dejar CORS **deshabilitado** cuando la env var está ausente o vacía (comportamiento default: no se añaden headers CORS, mismo que hoy sobre `/actuator/health`). `/actuator/health` NO SHALL ser afectado por esta configuración (mantiene su política actual).

#### Scenario: CORS deshabilitado por default
- **WHEN** el proceso arranca sin `MONITOR_API_CORS_ORIGINS`
- **AND** un browser hace un preflight `OPTIONS /api/pipeline/runs` con `Origin: https://dashboard.example.com`
- **THEN** la respuesta NO contiene header `Access-Control-Allow-Origin`
- **AND** el browser bloquea la request downstream

#### Scenario: Origin permitido
- **WHEN** el proceso arranca con `MONITOR_API_CORS_ORIGINS=https://dashboard.example.com,http://localhost:3000`
- **AND** se hace `OPTIONS /api/pipeline/runs` o `OPTIONS /api/pipeline/events/123/republish` con `Origin: http://localhost:3000`
- **THEN** la respuesta tiene `Access-Control-Allow-Origin: http://localhost:3000`
- **AND** `Access-Control-Allow-Methods` incluye `GET`, `POST` y `OPTIONS`

#### Scenario: Origin no permitido
- **WHEN** el proceso arranca con `MONITOR_API_CORS_ORIGINS=https://dashboard.example.com`
- **AND** se hace `OPTIONS /api/pipeline/runs` con `Origin: https://atacante.com`
- **THEN** la respuesta NO contiene header `Access-Control-Allow-Origin`
