# Proposal

## Why

La fase 1 del monitor dejó cerradas las cañerías para escuchar eventos de GCP Pub/Sub a través de un framework reutilizable (`PubSubMessageHandler` + registro declarativo en `application.yml`). Falta ejercitar ese framework más allá del único handler que existe hoy (`gcs-upload`) para validar que el patrón escala a eventos operativos de los workers productivos. Esta fase añade dos nuevos listeners concretos — uno para el worker que parsea entidades (empezando por `exrates` como piloto) y uno para el worker que envía mensajes salientes — manteniéndolos en modo "log-only" para cerrar las cañerías antes de meterles lógica de negocio en fases posteriores.

## What Changes

- Añadir listener `worker-parser-exrates` que loguea a INFO los eventos publicados por el worker-parser cuando procesa la entidad `exrates`. Primer piloto; los demás parsers (prices, stores, letters, etc.) se añadirán en fases posteriores siguiendo el mismo patrón.
- Añadir listener `worker-messaging` que loguea a INFO la notificación publicada por el worker que envía mensajes salientes (una sola suscripción, un solo handler, sin discriminar sent/failed/retried a nivel de suscripción).
- Añadir dos nuevas variables de entorno requeridas al fail-fast de arranque: `WORKER_PARSER_EXRATES_SUBSCRIPTION_ID` y `WORKER_MESSAGING_SUBSCRIPTION_ID`.
- Añadir dos entradas nuevas bajo `monitor.pubsub.listeners.*` en `application.yml`, con placeholders de entorno (sin nombres productivos comiteados).
- Reorganizar el package layout del módulo introduciendo `events/worker/parser/` y `events/worker/messaging/` para agrupar handlers por "origen del evento" (filestorage queda intacto en `events/filestorage/`).
- Actualizar `.env.example`, `AGENTS.md` y tests unitarios para cubrir los dos nuevos handlers + el nuevo contrato de arranque (fail-fast sobre las 5 env vars en lugar de 3).

Sin cambios al framework reutilizable (`org.poscompiler.monitor.pubsub.*`): el valor del change es demostrar que el framework de la fase 1 soporta nuevos listeners sin tocar su código.

## Capabilities

### New Capabilities

Ninguna. Esta fase extiende la capability existente.

### Modified Capabilities

- `pos-entity-monitor`: añade dos nuevos requirements (un listener concreto por worker), modifica el requirement de arranque + fail-fast para incluir las dos nuevas env vars, y modifica el requirement de configuración declarativa para reflejar el nuevo contenido mínimo de `application.yml`.

## Impact

- **Código** (`pos-entity-monitor/src/main/java/org/poscompiler/monitor/`): dos clases nuevas (`events/worker/parser/ExratesParserEventHandler`, `events/worker/messaging/WorkerMessagingEventHandler`), ambos `@Component` que implementan `PubSubMessageHandler` y sólo loguean a INFO. Cero cambios en `pubsub/*` (framework intacto).
- **Config**: `pos-entity-monitor/src/main/resources/application.yml` gana dos entradas bajo `monitor.pubsub.listeners.*`. `pos-entity-monitor/.env.example` gana dos vars documentadas.
- **Tests**: dos nuevas suites estilo `GcsUploadEventHandlerTest` (log capture con `ListAppender<ILoggingEvent>` de Logback). `MonitorApplicationTests` se actualiza para pasar valores de las dos nuevas env vars en `properties` (de lo contrario el contexto no arranca por fail-fast).
- **Build/deps**: ninguno. El starter `spring-cloud-gcp-starter-pubsub:8.2.2` y el BOM `spring-cloud-gcp-dependencies:8.2.2` ya están en el pom raíz desde la fase 1; no se tocan versiones ni se añaden deps.
- **Docs**: `AGENTS.md` secciones `## pos-entity-monitor`, `## Required .env > pos-entity-monitor`, `## Architecture (pos-entity-monitor)` y `## Testing` se actualizan para listar las 5 env vars y los 3 handlers concretos.
- **Operaciones**: antes de ejecutar el monitor en un entorno dado, las dos suscripciones productivas (`worker-parser-exrates` y `worker-messaging`) deben existir en GCP con binding al tópico que publica cada worker y con `roles/pubsub.subscriber` otorgado al service-account que levanta el `GOOGLE_APPLICATION_CREDENTIALS`. Esto queda fuera de este change (ownership de infraestructura).
- **entity-compiler**: sin impacto. Esta fase sólo toca `pos-entity-monitor`.
