# Spec Delta

## MODIFIED Requirements

### Requirement: El monitor arranca con configuración GCP válida y expone health

El módulo `liverflow-backend` SHALL ser una aplicación Spring Boot 4.1 que arranca con `@SpringBootApplication` (`org.poscompiler.liverflow.LiverFlowApplication`), escucha en el puerto configurado (por defecto `8081`) y expone `GET /actuator/health`. Al arrancar SHALL fallar fast si falta cualquiera de las variables requeridas por el `application.yml` actual: `GCP_PROJECT_ID`, `GOOGLE_APPLICATION_CREDENTIALS`, `GCS_UPLOAD_SUBSCRIPTION_ID`, `ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID`, `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID`, `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID` o `MONGODB_URI`.

#### Scenario: Arranque con configuración completa
- **WHEN** se ejecuta `java -jar liverflow-backend/target/liverflow-backend-<version>.jar` con `GCP_PROJECT_ID`, `GOOGLE_APPLICATION_CREDENTIALS`, `GCS_UPLOAD_SUBSCRIPTION_ID`, `ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID`, `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID`, `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID` y `MONGODB_URI` seteadas y resolubles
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

### Requirement: Configuración declarativa en application.yml

El registro de listeners SHALL vivir completamente en `application.yml` bajo la raíz `monitor.pubsub.listeners.*`. El framework SHALL soportar que cada entrada reciba su `subscription-id` por placeholder de variable de entorno (p.ej. `${GCS_UPLOAD_SUBSCRIPTION_ID}`) para no comitear nombres de suscripciones productivas al repositorio.

#### Scenario: Configuración por defecto en application.yml
- **WHEN** se inspecciona `liverflow-backend/src/main/resources/application.yml`
- **THEN** contiene exactamente las entradas `monitor.pubsub.listeners.gcs-upload` (`subscription-id: ${GCS_UPLOAD_SUBSCRIPTION_ID}`, `handler: gcsUploadEventHandler`), `monitor.pubsub.listeners.orchestrator-exrates` (`subscription-id: ${ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID}`, `handler: exratesOrchestratorEventHandler`), `monitor.pubsub.listeners.worker-messaging-request` (`subscription-id: ${WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID}`, `handler: workerMessagingRequestEventHandler`) y `monitor.pubsub.listeners.worker-messaging-response` (`subscription-id: ${WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID}`, `handler: workerMessagingResponseEventHandler`)
- **AND** no contiene literalmente el nombre de ninguna suscripción productiva
- **AND** no contiene entradas obsoletas (`worker-messaging`, `worker-parser-exrates-result`, `worker-parser-exrates`)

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
