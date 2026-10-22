# Proposal

## Why

Al probar el pipeline exrates end-to-end con logs reales descubrimos dos problemas:

1. El listener `worker-messaging` y el listener `worker-parser-exrates-result` consumían el **mismo tópico** (el XML que publica `rate-parser-worker`). Lo confirman los `messageId` idénticos en ambos handlers para la misma corrida. Mantenerlos por separado era un piloto obsoleto de la fase anterior.
2. Peor aún: en una corrida apuntamos `WORKER_MESSAGING_SUBSCRIPTION_ID` a la suscripción productiva del messaging-worker (no a una sub propia del monitor). Pub/Sub repartió los mensajes entre el monitor y el worker real, y los que ACK-eó el monitor **nunca llegaron a Enactor** (3 de 5 tipos de cambio quedaron sin respuesta ni envío). El naming `worker-messaging` + `WORKER_MESSAGING_SUBSCRIPTION_ID` no sugería que fuera un tópico de todas las entidades y favoreció esa confusión.

Además, el naming `worker-parser-<entity>-result` sugiere **un listener por entidad** cuando en realidad el tópico de salida del parser es compartido entre todas las entidades (hoy exrates, mañana prices, stores, ...). Mantener el nombre con `<entity>` dentro arrastraría a replicar listeners innecesarios en fases siguientes.

## What Changes

- **BREAKING REMOVED** del listener `worker-messaging`:
  - Clase `WorkerMessagingEventHandler` + su test (`WorkerMessagingEventHandlerTest`).
  - Entrada `worker-messaging` en `application.yml`.
  - Variable `WORKER_MESSAGING_SUBSCRIPTION_ID` del `.env.example` y de `MonitorApplicationTests`.
  - El scenario `Falta WORKER_MESSAGING_SUBSCRIPTION_ID` del spec.
- **BREAKING RENAMED** del listener `worker-parser-exrates-result` → `worker-messaging-request` (mismo tópico; nombre que refleja que es la **entrada** del messaging-worker y es compartido entre entidades):
  - Variable `WORKER_PARSER_EXRATES_RESULT_SUBSCRIPTION_ID` → `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID`.
  - Clase/package `events/worker/parser/ExratesParserResultEventHandler` → `events/worker/messaging/WorkerMessagingRequestEventHandler` (queda hermano de `WorkerMessagingResponseEventHandler`, par request/response en el mismo paquete).
  - Bean `exratesParserResultEventHandler` → `workerMessagingRequestEventHandler`.
  - Logline prefix `worker-parser-exrates-result event:` → `worker-messaging-request event:`.
  - El package `events/worker/parser/` queda vacío y se elimina.
- **MODIFIED** regla operativa en `AGENTS.md`: el monitor requiere **siempre** una suscripción dedicada por listener. Nunca se reutiliza la de un worker productivo (robo de mensajes), ni se comparte una suscripción entre dos listeners del monitor (reparto entre consumidores).
- **MODIFIED** convención por-entidad: sólo el **comando** del orchestator es per-entity (`orchestrator-<entity>` + `ORCHESTRATOR_<ENTITY>_SUBSCRIPTION_ID`). La entrada y la respuesta del messaging-worker son **únicas, agnósticas a entidad** (`worker-messaging-request` / `worker-messaging-response`). Añadir una entidad nueva (ej. prices) implica un solo listener nuevo (`orchestrator-prices`), no cuatro.
- Framework (`org.poscompiler.monitor.pubsub.*`), handler `gcs-upload`, handler `orchestrator-exrates`, handler `worker-messaging-response`, y el `entity-compiler` NO cambian.

Resultado: 4 listeners activos en el monitor (`gcs-upload`, `orchestrator-exrates`, `worker-messaging-request`, `worker-messaging-response`), 6 variables de entorno requeridas (bajada de 7).

## Capabilities

### New Capabilities
<!-- Ninguna. Esta propuesta consolida y renombra elementos de una capability existente. -->

### Modified Capabilities
- `pos-entity-monitor`: elimina el listener `worker-messaging` (duplicado del tópico y con riesgo de robar mensajes al worker productivo), renombra el listener `worker-parser-exrates-result` a `worker-messaging-request` para reflejar que es el canal request (shared) del messaging-worker, y actualiza la convención por-entidad para dejar explícito que sólo el orchestator es per-entity.

## Impact

- **Código afectado** (sólo `pos-entity-monitor`):
  - **Eliminado**: `src/main/java/.../events/worker/messaging/WorkerMessagingEventHandler.java` + su test.
  - **Movido + renombrado**: `src/main/java/.../events/worker/parser/ExratesParserResultEventHandler.java` → `src/main/java/.../events/worker/messaging/WorkerMessagingRequestEventHandler.java` (+ test movido y reescrito con payload XML real). El package `events/worker/parser/` queda vacío.
  - **Actualizado**: `src/main/resources/application.yml` (1 entrada removida + 1 renombrada), `.env.example` (1 var removida + 1 renombrada, con nueva glosa sobre sub dedicada), `src/test/.../MonitorApplicationTests.java` (properties + Javadoc + conteo de listeners), javadoc de `ExratesOrchestratorEventHandler` y de `WorkerMessagingResponseEventHandler`, `AGENTS.md` completo (handlers, env vars, logs esperados, convención, gotchas).
- **APIs**: ninguna. El monitor sigue log-only.
- **Dependencias (`pom.xml`)**: ninguna.
- **Framework (`pubsub/*`)**: cero cambios.
- **Entity-compiler**: cero cambios.
- **Breaking change local**:
  - El operador debe eliminar `WORKER_MESSAGING_SUBSCRIPTION_ID` de su `.env` / configuración de ejecución (ya no se lee; si queda, es inofensivo pero confuso).
  - El operador debe renombrar `WORKER_PARSER_EXRATES_RESULT_SUBSCRIPTION_ID` → `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID`, apuntando a una **suscripción dedicada al monitor** sobre el tópico de salida de los parsers (NUNCA la del messaging-worker productivo).
  - Si falta la variable renombrada, el monitor muere al arranque con `Could not resolve placeholder` (fail-fast, intencional).
- **Infra**: debe garantizar que existe una suscripción exclusiva del monitor sobre el tópico de salida de los parsers (puede ser la misma que antes servía a `WORKER_PARSER_EXRATES_RESULT_SUBSCRIPTION_ID`, siempre que no la compartiera el worker). Si la que usaba el monitor era la del messaging-worker, infra debe crear una nueva y proveer su nombre.
