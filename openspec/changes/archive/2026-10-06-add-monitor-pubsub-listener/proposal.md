# Proposal

## Why

El monitor hoy es un esqueleto Spring Boot vacío (ver `openspec/specs/monorepo-build/spec.md`, requisito "pos-entity-monitor existe como esqueleto Spring Boot vacío"). Para arrancar su fase 1 de monitoreo necesitamos consumir eventos operativos del sistema productivo que ya se publican en GCP Pub/Sub. El primer caso de uso es ver cada vez que se sube un archivo a un bucket de GCP (ya hay un tópico y una suscripción configurados por GCS Notifications). Como esto va a ser un patrón recurrente (habrá más suscripciones por tipo de evento o por entidad en fases posteriores), vale la pena construir una abstracción genérica reusable desde ya y no hardcodear cada listener.

## What Changes

- Añadir al módulo `pos-entity-monitor` una **abstracción genérica de listeners de Pub/Sub**: una interfaz funcional `PubSubMessageHandler` y un registro autoconfigurado por `application.yml` del tipo `monitor.pubsub.listeners.<name>: {subscription-id, handler}` donde `handler` es el nombre de un bean que implementa la interfaz. Al arrancar, el monitor crea un suscriptor por cada entrada del registro.
- Añadir un **primer listener concreto**, `GcsUploadEventHandler`, que escucha la suscripción compartida de "upload a bucket" y **loguea el mensaje por SLF4J INFO** (payload decodificado como UTF-8 + atributos del mensaje). Hace ACK tras loguear; en caso de excepción no capturada, NACK para que Pub/Sub reintente conforme a la política de la suscripción.
- Añadir dependencia `spring-cloud-gcp-starter-pubsub` (y su BOM `spring-cloud-gcp-dependencies` en el parent-pom como `dependencyManagement`) **sólo** al módulo `pos-entity-monitor`. **BREAKING (deps del monitor)**: el monitor deja de ser cero-dependencias-de-dominio.
- Nuevas variables de entorno **requeridas** para que el monitor arranque: `GCP_PROJECT_ID`, `GOOGLE_APPLICATION_CREDENTIALS` (ruta a service-account JSON vía Application Default Credentials), y `GCS_UPLOAD_SUBSCRIPTION_ID` (la suscripción Pub/Sub que ya existe para los uploads al bucket). Si falta cualquiera, el arranque de Spring falla fast con un mensaje que nombra la variable ausente. Nuevo `pos-entity-monitor/.env.example` con los tres keys documentados.
- **BREAKING (contrato de arranque)**: antes el monitor arrancaba sin ninguna variable de entorno; ahora requiere las tres de arriba. Esto se refleja también en los tests (`MonitorApplicationTests` necesita setearlas via `@DynamicPropertySource` o `@TestPropertySource`, o un perfil de test que apunte a un emulador de Pub/Sub / mocks).
- Actualizar el requisito "pos-entity-monitor existe como esqueleto Spring Boot vacío" de `monorepo-build`: el módulo ya no es "esqueleto vacío sin dependencias de dominio"; sigue siendo una aplicación Spring Boot válida que arranca independiente del compiler, pero su funcionalidad interna pasa a vivir bajo la nueva capability `pos-entity-monitor`.
- Actualizar `AGENTS.md` (sección pos-entity-monitor) con las nuevas env vars, el patrón de registro de listeners y el comando de arranque esperado.

## Capabilities

### New Capabilities
- `pos-entity-monitor`: Comportamientos del servicio de monitoreo del sistema productivo externo. En esta propuesta se establecen los primeros: una abstracción genérica para consumir mensajes de GCP Pub/Sub, su configuración declarativa, el requisito de credenciales GCP al arrancar, y un primer listener concreto para eventos de upload a bucket GCS que loguea cada mensaje recibido.

### Modified Capabilities
- `monorepo-build`: El requisito "pos-entity-monitor existe como esqueleto Spring Boot vacío" se modifica. Las cláusulas de "sólo contiene `@SpringBootApplication`", "SHALL NO declarar dependencias de dominio" y "SHALL NO contener lógica funcional de monitoreo" se retiran, porque dejan de ser verdad al introducir la funcionalidad de Pub/Sub. El requisito pasa a garantizar sólo las propiedades de nivel build/runtime del módulo: es una app Spring Boot 4.1 válida con `main`, arranca con config válida y expone `/actuator/health`. La funcionalidad de dominio se delega a la nueva capability `pos-entity-monitor`.

## Impact

- **Deps nuevas** (sólo `pos-entity-monitor/pom.xml`): `com.google.cloud:spring-cloud-gcp-starter-pubsub`. En el parent-pom (`pom.xml` raíz) se añade un `<dependencyManagement>` que importa el BOM `com.google.cloud:spring-cloud-gcp-dependencies` (versión alineada con Spring Boot 4.1) para que todos los módulos puedan referirse a sus artefactos sin pin de versión. Validar disponibilidad en Artifactory antes de implementar; fallback documentado en el design.
- **Config**: nuevo `pos-entity-monitor/application.yml` extendido con `spring.cloud.gcp.project-id: ${GCP_PROJECT_ID}` y la sección `monitor.pubsub.listeners.*`. `GOOGLE_APPLICATION_CREDENTIALS` lo consume el SDK de Google directamente (no hace falta exponerlo como property).
- **Env vars nuevas**: `GCP_PROJECT_ID`, `GOOGLE_APPLICATION_CREDENTIALS`, `GCS_UPLOAD_SUBSCRIPTION_ID`. Documentadas en `AGENTS.md` y en un nuevo `pos-entity-monitor/.env.example` (gitignored en runtime, el `.env` real).
- **Tests**: `MonitorApplicationTests` tiene que pasar las tres vars al contexto de test. Opción recomendada (ver design): proveerlas vía `@DynamicPropertySource` con valores dummy + un `@Primary` mock del `PubSubSubscriberTemplate` para que no intente abrir conexión real.
- **Comportamiento observable**: al arrancar con config válida, el monitor loguea una línea INFO por cada mensaje recibido en la suscripción de GCS uploads (payload UTF-8 + atributos del mensaje). Sin cambios en los endpoints HTTP existentes (`/actuator/health` sigue respondiendo UP).
- **Fuera de alcance**: parseo específico del payload GCS (bucket, nombre de archivo, event type), correlación con entidades del compiler, persistencia de eventos, REST API para la UI, UI React, autenticación, deployment, Dockerfiles, emulador local de Pub/Sub en el repo. Se abordarán en propuestas posteriores. Esta propuesta sólo entrega la cañería: generic listener + primera suscripción + log.
