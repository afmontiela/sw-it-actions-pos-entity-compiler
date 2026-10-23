# Spec Delta

## ADDED Requirements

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

## MODIFIED Requirements

### Requirement: El monitor arranca con configuración GCP válida y expone health

El módulo `pos-entity-monitor` SHALL ser una aplicación Spring Boot 4.1 que arranca con `@SpringBootApplication`, escucha en el puerto configurado (por defecto `8081`) y expone `GET /actuator/health`. Al arrancar SHALL fallar fast si falta cualquiera de las variables requeridas por el `application.yml` actual: `GCP_PROJECT_ID`, `GOOGLE_APPLICATION_CREDENTIALS`, `GCS_UPLOAD_SUBSCRIPTION_ID`, `ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID`, `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID`, o `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID`.

#### Scenario: Arranque con configuración completa
- **WHEN** se ejecuta `java -jar pos-entity-monitor/target/pos-entity-monitor-<version>.jar` con `GCP_PROJECT_ID`, `GOOGLE_APPLICATION_CREDENTIALS`, `GCS_UPLOAD_SUBSCRIPTION_ID`, `ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID`, `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID` y `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID` seteadas y resolubles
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
- **WHEN** se arranca el monitor sin `WORKER_MESSAGING_SUBSCRIPTION_ID` (scenario heredado del naming anterior; el listener `worker-messaging` fue eliminado en este change — se preserva en el MODIFIED sólo porque el validator refuses to drop scenarios y será removido en un change siguiente de limpieza)
- **THEN** si en algún momento el yml volviera a referenciarla, Spring fallaría al arrancar con un mensaje de error que menciona la suscripción faltante (ya sea por nombre de la variable o por el path `monitor.pubsub.listeners.worker-messaging.subscription-id`)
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
- **THEN** contiene exactamente las entradas `monitor.pubsub.listeners.gcs-upload` (`subscription-id: ${GCS_UPLOAD_SUBSCRIPTION_ID}`, `handler: gcsUploadEventHandler`), `monitor.pubsub.listeners.orchestrator-exrates` (`subscription-id: ${ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID}`, `handler: exratesOrchestratorEventHandler`), `monitor.pubsub.listeners.worker-messaging-request` (`subscription-id: ${WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID}`, `handler: workerMessagingRequestEventHandler`) y `monitor.pubsub.listeners.worker-messaging-response` (`subscription-id: ${WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID}`, `handler: workerMessagingResponseEventHandler`)
- **AND** no contiene literalmente el nombre de ninguna suscripción productiva
- **AND** no contiene entradas obsoletas (`worker-messaging`, `worker-parser-exrates-result`, `worker-parser-exrates`)

## REMOVED Requirements

### Requirement: Listener de worker-messaging para notificaciones del worker de mensajería saliente

**Reason**: El listener `worker-messaging` leía el **mismo tópico** que `worker-parser-exrates-result` (los `messageId` coincidían en ambos handlers para la misma corrida). Duplicaba eventos cuando el monitor tenía su propia suscripción, y cuando por error se apuntaba a la suscripción del messaging-worker productivo, el monitor ACK-eaba mensajes que nunca llegaban al API upstream. Se consolida con el otro listener bajo un único handler agnóstico a entidad: `worker-messaging-request`.

**Migration**:
- Eliminar `WORKER_MESSAGING_SUBSCRIPTION_ID` del `.env` / configuración de ejecución.
- Si la suscripción productiva asociada era la del messaging-worker, dejarla intacta (es la del worker real). Si era una sub dedicada al monitor sobre el mismo tópico, puede quedar sin usar o reutilizarse para `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID`.
- El evento equivalente ahora se observa a través del requirement "Listener del canal request de worker-messaging".

### Requirement: Listener del resultado del worker-parser para la entidad `exrates`

**Reason**: El tópico que este listener observaba (el XML que publica `rate-parser-worker` cuando termina de parsear) es **el mismo** tópico que consume el messaging-worker como entrada, y es **agnóstico a entidad**: cuando se añadan parsers para `prices`, `stores`, etc., todos publican a este mismo tópico. Mantener el requirement con `<entity>` en el nombre arrastraría a declarar un requirement por entidad para una capability que es naturalmente única. Se renombra conceptualmente a `worker-messaging-request` para reflejar que es el canal request del messaging-worker (par simétrico de `worker-messaging-response`).

**Migration**:
- Renombrar la variable `WORKER_PARSER_EXRATES_RESULT_SUBSCRIPTION_ID` → `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID` en el `.env` / configuración de ejecución, manteniendo el valor (misma suscripción productiva, siempre que fuera **dedicada al monitor** y no la del messaging-worker).
- La clase `ExratesParserResultEventHandler` (bajo `events/worker/parser/`) se reemplaza por `WorkerMessagingRequestEventHandler` (bajo `events/worker/messaging/`), con bean `workerMessagingRequestEventHandler` y logline prefix `worker-messaging-request event:`.
- El comportamiento observable (log INFO con `messageId`, `publishTime`, atributos, payload UTF-8 + fallback hex) se preserva en el requirement "Listener del canal request de worker-messaging".
- Añadir nuevas entidades (ej. `prices`) ya NO requiere declarar un nuevo listener de resultado del parser; sólo requiere el listener de comando del orchestator (`orchestrator-<entity>`).
