# Proposal

## Why

Hoy el monitor sabe cuándo un archivo entra al bucket GCS (`gcs-upload`), cuándo el worker-parser **termina** de parsear (`worker-parser-exrates`), cuándo el worker-messaging envía outbound (`worker-messaging`) y cuándo el API upstream responde (`worker-messaging-response`). Falta el eslabón entre GCS y el parser: **el comando que el orchestator publica para disparar al worker-parser de la entidad correcta**. Sin ese listener, un parse que nunca arranca es indistinguible — en el log — de un parse que arrancó y aún no termina.

Además, el nombre actual del listener del parser (`worker-parser-exrates`) es ambiguo: no distingue entre "lo que entra al parser" vs "lo que sale del parser". Al añadir el canal de entrada, ese nombre deja de ser aceptable como atajo y se vuelve activamente engañoso.

## What Changes

- **ADDED** nuevo listener `orchestrator-exrates` sobre la suscripción `${ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID}` — captura el comando que el orchestator publica para disparar al worker-parser de `exrates`. Log-only, mismo contrato que los 4 handlers existentes.
  - Clase `ExratesOrchestratorEventHandler` (bean `exratesOrchestratorEventHandler`) bajo nuevo package `org.poscompiler.monitor.events.orchestrator`.
  - Logline: `orchestrator-exrates event: messageId=... publishTime=... attributes={...} payloadUtf8=...`.
  - Nombre del tópico upstream: coordinado con infra, NO documentado literal en el repo (sólo el nombre de la suscripción vive en el entorno vía env var).
- **BREAKING RENAME** del listener existente para desambiguar la dirección del evento:
  - Listener `worker-parser-exrates` → `worker-parser-exrates-result`
  - Env var `WORKER_PARSER_EXRATES_SUBSCRIPTION_ID` → `WORKER_PARSER_EXRATES_RESULT_SUBSCRIPTION_ID`
  - Clase `ExratesParserEventHandler` → `ExratesParserResultEventHandler`
  - Bean `exratesParserEventHandler` → `exratesParserResultEventHandler`
  - Logline prefix `worker-parser-exrates event:` → `worker-parser-exrates-result event:`
  - Semánticamente queda explícito: captura el **resultado** del parser cuando termina, no el comando que lo dispara.
  - Rompe el `.env` local y el entorno productivo: hay que renombrar la variable (misma suscripción, otro nombre).
- Nueva convención simétrica para parsers (se extiende mecánicamente a `prices`, `stores`, `letters`, `commercialhierarchy`, etc. en fases futuras):
  - `orchestrator-<entity>` + env var `ORCHESTRATOR_<ENTITY>_SUBSCRIPTION_ID` = comando que entra al parser
  - `worker-parser-<entity>-result` + env var `WORKER_PARSER_<ENTITY>_RESULT_SUBSCRIPTION_ID` = resultado que sale del parser
- Actualizar `application.yml`, `.env.example`, `MonitorApplicationTests`, nueva suite de test para el handler nuevo, renombrar el test suite del handler renombrado, y actualizar `AGENTS.md` para reflejar la convención y los 5 listeners resultantes.
- Framework (`org.poscompiler.monitor.pubsub.*`) **no cambia** — los 3 handlers no renombrados (`gcs-upload`, `worker-messaging`, `worker-messaging-response`) **no cambian**.

## Capabilities

### New Capabilities
<!-- Ninguna. Esta propuesta extiende y renombra elementos de una capability existente. -->

### Modified Capabilities
- `pos-entity-monitor`: añade un listener nuevo (comando orchestator→parser para la entidad `exrates`), renombra el listener existente del resultado del parser para desambiguar la dirección del evento, y refuerza la convención por-entidad en ambos sentidos (entrada y salida del parser).

## Impact

- **Código afectado** (sólo `pos-entity-monitor`):
  - Nuevo: `src/main/java/org/poscompiler/monitor/events/orchestrator/ExratesOrchestratorEventHandler.java` + `src/test/.../ExratesOrchestratorEventHandlerTest.java`.
  - Renombrado: `events/worker/parser/ExratesParserEventHandler.java` → `events/worker/parser/ExratesParserResultEventHandler.java` + su test suite.
  - Actualizado: `src/main/resources/application.yml` (1 entrada nueva + 1 rename), `.env.example` (1 var nueva + 1 rename), `src/test/.../MonitorApplicationTests.java` (properties + Javadoc), `AGENTS.md` (handlers, env vars, logs esperados, convención documentada en la sección de patrón).
- **APIs**: ninguna. El monitor sigue log-only, sin REST ni persistencia.
- **Dependencias (`pom.xml`)**: ninguna.
- **Framework (`pubsub/*`)**: cero cambios.
- **Entity-compiler**: cero cambios.
- **Breaking change local**:
  - El operador que corre el monitor debe renombrar `WORKER_PARSER_EXRATES_SUBSCRIPTION_ID` → `WORKER_PARSER_EXRATES_RESULT_SUBSCRIPTION_ID` en su `.env` (misma suscripción productiva, nuevo nombre de la variable).
  - El operador debe añadir `ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID` apuntando a la nueva suscripción que infra creará sobre el tópico de comandos del orchestator para `exrates`.
  - Si falta cualquiera de las dos, el monitor muere al arranque con `Could not resolve placeholder` (comportamiento intencional, fail-fast).
- **Infra**: debe crear/exponer la suscripción productiva sobre el tópico de comandos del orchestator para `exrates` y pasarnos su nombre. También debe decidir si la suscripción productiva del resultado del parser (hoy ligada a `WORKER_PARSER_EXRATES_SUBSCRIPTION_ID`) requiere migración o simple reconfiguración del nombre de la env var.
