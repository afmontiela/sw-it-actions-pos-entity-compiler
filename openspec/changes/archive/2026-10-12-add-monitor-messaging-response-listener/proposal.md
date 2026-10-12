# Proposal

## Why

El change `add-monitor-worker-listeners` dejó al monitor escuchando las notificaciones que el worker-messaging publica cuando envía mensajes salientes (una sola sub, log-only). Falta la otra mitad del circuito: el API al que ese worker envía los mensajes publica su respuesta/ACK en un tópico aparte, y hoy el monitor no la observa. Sin ese listener, cuando algo salga mal en el API no tenemos trazabilidad end-to-end request→response en los logs del monitor — sólo vemos lo que el worker reportó haber hecho.

Esta fase añade exactamente un listener nuevo para esa respuesta, manteniendo el mismo contrato log-only de todos los handlers existentes. Infra ya tiene identificado el tópico upstream (dominio invertido estilo `comerciounificado.serviciosretail.monitor.messaging.resp`) y creará la suscripción productiva correspondiente; nosotros sólo consumimos su nombre vía env var.

## What Changes

- Añadir listener `worker-messaging-response` que loguea a INFO cada mensaje publicado por el API al que el worker-messaging envía (una sola suscripción, un solo handler, mismo patrón log-only que `WorkerMessagingEventHandler`).
- Añadir una nueva variable de entorno requerida al fail-fast de arranque: `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID`.
- Añadir una entrada nueva bajo `monitor.pubsub.listeners.*` en `application.yml` con placeholder de entorno (sin nombres productivos comiteados).
- Nuevo handler bajo `events/worker/messaging/` (hermano directo de `WorkerMessagingEventHandler`), siguiendo la convención del change previo "agrupación por origen del evento".
- Actualizar `.env.example`, `AGENTS.md`, `MonitorApplicationTests` (añadir la nueva var al `properties = {...}`), y crear la suite de test unitaria del nuevo handler.

Sin cambios al framework reutilizable (`org.poscompiler.monitor.pubsub.*`) ni a los otros 3 handlers existentes. Es la cuarta aplicación del patrón "añadir listener sin tocar framework" documentado en `AGENTS.md`.

## Capabilities

### New Capabilities

Ninguna. Esta fase extiende la capability existente.

### Modified Capabilities

- `pos-entity-monitor`: añade un requirement nuevo (listener concreto para la respuesta del API de messaging), modifica el requirement de arranque + fail-fast para incluir la nueva env var, y modifica el requirement de configuración declarativa para reflejar la nueva entrada en `application.yml`.

## Impact

- **Código** (`pos-entity-monitor/src/main/java/org/poscompiler/monitor/`): una clase nueva (`events/worker/messaging/WorkerMessagingResponseEventHandler`), `@Component` que implementa `PubSubMessageHandler` y sólo loguea a INFO. Cero cambios en `pubsub/*`, en `events/filestorage/*`, en `events/worker/parser/*` o en el existente `WorkerMessagingEventHandler`.
- **Config**: `pos-entity-monitor/src/main/resources/application.yml` gana una entrada bajo `monitor.pubsub.listeners.*`. `pos-entity-monitor/.env.example` gana una var documentada.
- **Tests**: una nueva suite estilo `WorkerMessagingEventHandlerTest` (log capture con `ListAppender<ILoggingEvent>` de Logback). `MonitorApplicationTests` se actualiza para pasar valor sintético de la nueva env var en `properties`; sin esto el contexto no arranca (fail-fast).
- **Build/deps**: ninguno. El starter `spring-cloud-gcp-starter-pubsub:8.2.2` y el BOM ya están desde fase 1; no se tocan versiones ni se añaden deps.
- **Docs**: `AGENTS.md` secciones `## pos-entity-monitor` (lista de 5 → 6 env vars + lista de 3 → 4 handlers concretos), `## Required .env > pos-entity-monitor`, `## Architecture (pos-entity-monitor)` (añadir handler nuevo con listener name/env var/bean name) y `## Testing` (6 → 7 suites) se actualizan.
- **Operaciones**: antes de desplegar, infra debe tener creada la suscripción productiva sobre el tópico de respuestas del API de messaging, con `roles/pubsub.subscriber` otorgado al service-account del `GOOGLE_APPLICATION_CREDENTIALS` del monitor. Esto queda fuera de este change (ownership de infraestructura).
- **entity-compiler**: sin impacto. Esta fase sólo toca `pos-entity-monitor`.
