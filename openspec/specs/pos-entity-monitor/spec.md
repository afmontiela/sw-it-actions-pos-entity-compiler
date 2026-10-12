# pos-entity-monitor Specification

## Purpose

Define el comportamiento del servicio de monitoreo (`pos-entity-monitor`) del sistema productivo externo. En su fase 1 el servicio consume eventos operativos publicados en GCP Pub/Sub a través de una abstracción genérica reutilizable, cuya primera suscripción concreta observa los uploads a un bucket de GCP y los registra en el log.

## Requirements

### Requirement: El monitor arranca con configuración GCP válida y expone health

El módulo `pos-entity-monitor` SHALL ser una aplicación Spring Boot 4.1 que arranca con `@SpringBootApplication`, escucha en el puerto configurado (por defecto `8081`) y expone `GET /actuator/health`. Al arrancar SHALL fallar fast si falta cualquiera de las variables requeridas: `GCP_PROJECT_ID`, `GOOGLE_APPLICATION_CREDENTIALS`, `GCS_UPLOAD_SUBSCRIPTION_ID`, `WORKER_PARSER_EXRATES_SUBSCRIPTION_ID`, `WORKER_MESSAGING_SUBSCRIPTION_ID`, o `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID`.

#### Scenario: Arranque con configuración completa
- **WHEN** se ejecuta `java -jar pos-entity-monitor/target/pos-entity-monitor-<version>.jar` con `GCP_PROJECT_ID`, `GOOGLE_APPLICATION_CREDENTIALS`, `GCS_UPLOAD_SUBSCRIPTION_ID`, `WORKER_PARSER_EXRATES_SUBSCRIPTION_ID`, `WORKER_MESSAGING_SUBSCRIPTION_ID` y `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID` seteadas y resolubles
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

#### Scenario: Falta WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID
- **WHEN** se arranca el monitor sin `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID`
- **THEN** Spring falla al arrancar con un mensaje de error que menciona la suscripción faltante (ya sea por nombre de la variable o por el path `monitor.pubsub.listeners.worker-messaging-response.subscription-id`)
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
- **THEN** contiene al menos las entradas `monitor.pubsub.listeners.gcs-upload` (`subscription-id: ${GCS_UPLOAD_SUBSCRIPTION_ID}`, `handler: gcsUploadEventHandler`), `monitor.pubsub.listeners.worker-parser-exrates` (`subscription-id: ${WORKER_PARSER_EXRATES_SUBSCRIPTION_ID}`, `handler: exratesParserEventHandler`), `monitor.pubsub.listeners.worker-messaging` (`subscription-id: ${WORKER_MESSAGING_SUBSCRIPTION_ID}`, `handler: workerMessagingEventHandler`) y `monitor.pubsub.listeners.worker-messaging-response` (`subscription-id: ${WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID}`, `handler: workerMessagingResponseEventHandler`)
- **AND** no contiene literalmente el nombre de ninguna suscripción productiva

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
