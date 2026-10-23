# Spec Delta

## MODIFIED Requirements

### Requirement: El monitor arranca con configuración GCP válida y expone health

El módulo `pos-entity-monitor` SHALL ser una aplicación Spring Boot 4.1 que arranca con `@SpringBootApplication`, escucha en el puerto configurado (por defecto `8081`) y expone `GET /actuator/health`. Al arrancar SHALL fallar fast si falta cualquiera de las variables requeridas: `GCP_PROJECT_ID`, `GOOGLE_APPLICATION_CREDENTIALS`, `GCS_UPLOAD_SUBSCRIPTION_ID`, `WORKER_PARSER_EXRATES_SUBSCRIPTION_ID`, o `WORKER_MESSAGING_SUBSCRIPTION_ID`.

#### Scenario: Arranque con configuración completa
- **WHEN** se ejecuta `java -jar pos-entity-monitor/target/pos-entity-monitor-<version>.jar` con `GCP_PROJECT_ID`, `GOOGLE_APPLICATION_CREDENTIALS`, `GCS_UPLOAD_SUBSCRIPTION_ID`, `WORKER_PARSER_EXRATES_SUBSCRIPTION_ID` y `WORKER_MESSAGING_SUBSCRIPTION_ID` seteadas y resolubles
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

#### Scenario: Falta WORKER_PARSER_EXRATES_SUBSCRIPTION_ID
- **WHEN** se arranca el monitor sin `WORKER_PARSER_EXRATES_SUBSCRIPTION_ID`
- **THEN** Spring falla al arrancar con un mensaje de error que menciona la suscripción faltante (ya sea por nombre de la variable o por el path `monitor.pubsub.listeners.worker-parser-exrates.subscription-id`)
- **AND** el proceso termina con exit code distinto de 0

#### Scenario: Falta WORKER_MESSAGING_SUBSCRIPTION_ID
- **WHEN** se arranca el monitor sin `WORKER_MESSAGING_SUBSCRIPTION_ID`
- **THEN** Spring falla al arrancar con un mensaje de error que menciona la suscripción faltante (ya sea por nombre de la variable o por el path `monitor.pubsub.listeners.worker-messaging.subscription-id`)
- **AND** el proceso termina con exit code distinto de 0

#### Scenario: Credenciales GCP inválidas
- **WHEN** se arranca el monitor con `GOOGLE_APPLICATION_CREDENTIALS` apuntando a un archivo inexistente o inválido
- **THEN** el arranque falla con un error que identifica la ruta de credenciales o un `IOException` de carga de ADC
- **AND** el proceso termina con exit code distinto de 0

### Requirement: Configuración declarativa en application.yml

El registro de listeners SHALL vivir completamente en `application.yml` bajo la raíz `monitor.pubsub.listeners.*`. El framework SHALL soportar que cada entrada reciba su `subscription-id` por placeholder de variable de entorno (p.ej. `${GCS_UPLOAD_SUBSCRIPTION_ID}`) para no comitear nombres de suscripciones productivas al repositorio.

#### Scenario: Configuración por defecto en application.yml
- **WHEN** se inspecciona `pos-entity-monitor/src/main/resources/application.yml`
- **THEN** contiene al menos las entradas `monitor.pubsub.listeners.gcs-upload` (`subscription-id: ${GCS_UPLOAD_SUBSCRIPTION_ID}`, `handler: gcsUploadEventHandler`), `monitor.pubsub.listeners.worker-parser-exrates` (`subscription-id: ${WORKER_PARSER_EXRATES_SUBSCRIPTION_ID}`, `handler: exratesParserEventHandler`) y `monitor.pubsub.listeners.worker-messaging` (`subscription-id: ${WORKER_MESSAGING_SUBSCRIPTION_ID}`, `handler: workerMessagingEventHandler`)
- **AND** no contiene literalmente el nombre de ninguna suscripción productiva

## ADDED Requirements

### Requirement: Listener de worker-parser para la entidad `exrates`

El módulo SHALL incluir un handler registrado bajo el nombre `worker-parser-exrates` cuyo `subscription-id` se lee de la variable de entorno `WORKER_PARSER_EXRATES_SUBSCRIPTION_ID`. Al recibir un mensaje SHALL registrar en el log a nivel INFO el `messageId`, el `publishTime`, los atributos y el payload decodificado como UTF-8. SHALL NO parsear el payload a ningún modelo tipado, SHALL NO persistir ni correlacionar con otras entidades, SHALL NO exponer el evento por REST.

#### Scenario: Log de un mensaje recibido
- **WHEN** llega un mensaje a la suscripción `WORKER_PARSER_EXRATES_SUBSCRIPTION_ID` con un payload cualquiera y atributos arbitrarios
- **THEN** el log del monitor contiene una línea a nivel INFO que incluye el `messageId`, el `publishTime`, los atributos y el payload decodificado como UTF-8
- **AND** el mensaje es ACK-eado inmediatamente después del log

#### Scenario: Mensaje con payload no-UTF-8
- **WHEN** llega un mensaje a la suscripción `WORKER_PARSER_EXRATES_SUBSCRIPTION_ID` cuyo payload no se puede decodificar como UTF-8 válido
- **THEN** el handler loguea una línea INFO con el payload como representación hex (sin lanzar excepción) y hace ACK
- **AND** el suscriptor sigue vivo

### Requirement: Listener de worker-messaging para notificaciones del worker de mensajería saliente

El módulo SHALL incluir un handler registrado bajo el nombre `worker-messaging` cuyo `subscription-id` se lee de la variable de entorno `WORKER_MESSAGING_SUBSCRIPTION_ID`. La suscripción recibe una notificación por cada evento publicado por el worker que envía mensajes salientes (sin discriminar sent/failed/retried a nivel de suscripción). Al recibir un mensaje SHALL registrar en el log a nivel INFO el `messageId`, el `publishTime`, los atributos y el payload decodificado como UTF-8. SHALL NO interpretar el payload ni disparar lógica downstream.

#### Scenario: Log de una notificación recibida
- **WHEN** llega un mensaje a la suscripción `WORKER_MESSAGING_SUBSCRIPTION_ID` con un payload cualquiera y atributos arbitrarios (p.ej. `eventType=sent|failed|retried` u otros)
- **THEN** el log del monitor contiene una línea a nivel INFO que incluye el `messageId`, el `publishTime`, los atributos y el payload decodificado como UTF-8
- **AND** el mensaje es ACK-eado inmediatamente después del log

#### Scenario: Mensaje con payload no-UTF-8
- **WHEN** llega un mensaje a la suscripción `WORKER_MESSAGING_SUBSCRIPTION_ID` cuyo payload no se puede decodificar como UTF-8 válido
- **THEN** el handler loguea una línea INFO con el payload como representación hex (sin lanzar excepción) y hace ACK
- **AND** el suscriptor sigue vivo
