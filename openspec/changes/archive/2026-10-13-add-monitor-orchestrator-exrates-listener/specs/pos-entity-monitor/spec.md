# Spec Delta

## MODIFIED Requirements

### Requirement: El monitor arranca con configuración GCP válida y expone health

El módulo `pos-entity-monitor` SHALL ser una aplicación Spring Boot 4.1 que arranca con `@SpringBootApplication`, escucha en el puerto configurado (por defecto `8081`) y expone `GET /actuator/health`. Al arrancar SHALL fallar fast si falta cualquiera de las variables requeridas: `GCP_PROJECT_ID`, `GOOGLE_APPLICATION_CREDENTIALS`, `GCS_UPLOAD_SUBSCRIPTION_ID`, `ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID`, `WORKER_PARSER_EXRATES_RESULT_SUBSCRIPTION_ID`, `WORKER_MESSAGING_SUBSCRIPTION_ID`, o `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID`.

#### Scenario: Arranque con configuración completa
- **WHEN** se ejecuta `java -jar pos-entity-monitor/target/pos-entity-monitor-<version>.jar` con `GCP_PROJECT_ID`, `GOOGLE_APPLICATION_CREDENTIALS`, `GCS_UPLOAD_SUBSCRIPTION_ID`, `ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID`, `WORKER_PARSER_EXRATES_RESULT_SUBSCRIPTION_ID`, `WORKER_MESSAGING_SUBSCRIPTION_ID` y `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID` seteadas y resolubles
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
- **WHEN** se arranca el monitor sin `WORKER_PARSER_EXRATES_SUBSCRIPTION_ID` (scenario heredado del naming anterior; obsoleto una vez que `application.yml` deja de referenciar esta variable — ver `WORKER_PARSER_EXRATES_RESULT_SUBSCRIPTION_ID` abajo; se mantiene en este MODIFIED para preservar historia y será removido en un change siguiente de limpieza)
- **THEN** Spring falla al arrancar con un mensaje de error que menciona la suscripción faltante (ya sea por nombre de la variable o por el path `monitor.pubsub.listeners.worker-parser-exrates.subscription-id`)
- **AND** el proceso termina con exit code distinto de 0

#### Scenario: Falta WORKER_PARSER_EXRATES_RESULT_SUBSCRIPTION_ID
- **WHEN** se arranca el monitor sin `WORKER_PARSER_EXRATES_RESULT_SUBSCRIPTION_ID`
- **THEN** Spring falla al arrancar con un mensaje de error que menciona la suscripción faltante (ya sea por nombre de la variable o por el path `monitor.pubsub.listeners.worker-parser-exrates-result.subscription-id`)
- **AND** el proceso termina con exit code distinto de 0

#### Scenario: Falta WORKER_MESSAGING_SUBSCRIPTION_ID
- **WHEN** se arranca el monitor sin `WORKER_MESSAGING_SUBSCRIPTION_ID`
- **THEN** Spring falla al arrancar con un mensaje de error que menciona la suscripción faltante (ya sea por nombre de la variable o por el path `monitor.pubsub.listeners.worker-messaging.subscription-id`)
- **AND** el proceso termina con exit code distinto de 0

#### Scenario: Falta WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID
- **WHEN** se arranca el monitor sin `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID`
- **THEN** Spring falla al arrancar con un mensaje de error que menciona la suscripción faltante (ya sea por nombre de la variable o por el path `monitor.pubsub.listeners.worker-messaging-response.subscription-id`)
- **AND** el proceso termina con exit code distinto de 0

#### Scenario: Credenciales GCP inválidas
- **WHEN** se arranca el monitor con `GOOGLE_APPLICATION_CREDENTIALS` apuntando a un archivo inexistente o inválido
- **THEN** el arranque falla con un error que identifica la ruta de credenciales o un `IOException` de carga de ADC
- **AND** el proceso termina con exit code distinto de 0

### Requirement: Configuración declarativa en application.yml

El registro de listeners SHALL vivir completamente en `application.yml` bajo la raíz `monitor.pubsub.listeners.*`. El framework SHALL soportar que cada entrada reciba su `subscription-id` por placeholder de variable de entorno (p.ej. `${GCS_UPLOAD_SUBSCRIPTION_ID}`) para no comitear nombres de suscripciones productivas al repositorio.

#### Scenario: Configuración por defecto en application.yml
- **WHEN** se inspecciona `pos-entity-monitor/src/main/resources/application.yml`
- **THEN** contiene al menos las entradas `monitor.pubsub.listeners.gcs-upload` (`subscription-id: ${GCS_UPLOAD_SUBSCRIPTION_ID}`, `handler: gcsUploadEventHandler`), `monitor.pubsub.listeners.orchestrator-exrates` (`subscription-id: ${ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID}`, `handler: exratesOrchestratorEventHandler`), `monitor.pubsub.listeners.worker-parser-exrates-result` (`subscription-id: ${WORKER_PARSER_EXRATES_RESULT_SUBSCRIPTION_ID}`, `handler: exratesParserResultEventHandler`), `monitor.pubsub.listeners.worker-messaging` (`subscription-id: ${WORKER_MESSAGING_SUBSCRIPTION_ID}`, `handler: workerMessagingEventHandler`) y `monitor.pubsub.listeners.worker-messaging-response` (`subscription-id: ${WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID}`, `handler: workerMessagingResponseEventHandler`)
- **AND** no contiene literalmente el nombre de ninguna suscripción productiva

## REMOVED Requirements

### Requirement: Listener de worker-parser para la entidad `exrates`

**Reason**: El nombre era ambiguo — no distinguía si el listener capturaba el input del parser (comando que lo dispara) o el output (resultado al terminar). Al añadir el canal de entrada (`orchestrator-exrates`) ese atajo se vuelve activamente engañoso. Se reemplaza por un requirement con nombre explícito que indique dirección del evento.

**Migration**: Reemplazado por "Listener del resultado del worker-parser para la entidad `exrates`" (ver `## ADDED Requirements`). Para operadores del monitor: renombrar la variable `WORKER_PARSER_EXRATES_SUBSCRIPTION_ID` → `WORKER_PARSER_EXRATES_RESULT_SUBSCRIPTION_ID` en el entorno (misma suscripción productiva, nuevo nombre de la variable). Para desarrolladores: la clase `ExratesParserEventHandler` se renombra a `ExratesParserResultEventHandler`, el bean `exratesParserEventHandler` a `exratesParserResultEventHandler`, y el prefijo de logline `worker-parser-exrates event:` a `worker-parser-exrates-result event:`.

## ADDED Requirements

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

### Requirement: Listener del resultado del worker-parser para la entidad `exrates`

El módulo SHALL incluir un handler registrado bajo el nombre `worker-parser-exrates-result` cuyo `subscription-id` se lee de la variable de entorno `WORKER_PARSER_EXRATES_RESULT_SUBSCRIPTION_ID`. La suscripción consume las notificaciones que el worker-parser publica cuando **termina** de parsear un archivo de la entidad `exrates` (el output del parser; par simétrico de `orchestrator-exrates` que captura el input). Al recibir un mensaje SHALL registrar en el log a nivel INFO el `messageId`, el `publishTime`, los atributos y el payload decodificado como UTF-8. SHALL NO parsear el payload a un modelo tipado, SHALL NO persistir ni correlacionar con otras entidades, SHALL NO exponer el evento por REST.

#### Scenario: Log de un resultado recibido
- **WHEN** llega un mensaje a la suscripción `WORKER_PARSER_EXRATES_RESULT_SUBSCRIPTION_ID` con un payload cualquiera y atributos arbitrarios (p.ej. `status=OK|ERROR`, `rowsParsed=...` u otros definidos por el worker-parser)
- **THEN** el log del monitor contiene una línea a nivel INFO que incluye el `messageId`, el `publishTime`, los atributos y el payload decodificado como UTF-8
- **AND** el mensaje es ACK-eado inmediatamente después del log

#### Scenario: Mensaje con payload no-UTF-8
- **WHEN** llega un mensaje a la suscripción `WORKER_PARSER_EXRATES_RESULT_SUBSCRIPTION_ID` cuyo payload no se puede decodificar como UTF-8 válido
- **THEN** el handler loguea una línea INFO con el payload como representación hex (sin lanzar excepción) y hace ACK
- **AND** el suscriptor sigue vivo
