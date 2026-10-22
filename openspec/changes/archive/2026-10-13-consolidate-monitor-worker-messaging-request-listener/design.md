# Design

## Context

Al final de la fase 2+ el monitor tenía 5 listeners declarados en `application.yml` + `.env.example`:

- `gcs-upload`
- `orchestrator-exrates`
- `worker-parser-exrates-result`
- `worker-messaging`
- `worker-messaging-response`

Dos de ellos (`worker-parser-exrates-result` y `worker-messaging`) terminaron apuntados a Pub/Sub subscriptions sobre el **mismo tópico** (el output de los parsers). Se detectó observando los logs reales de un run end-to-end: ambos handlers imprimían el mismo `messageId`, los mismos atributos (`x-correlation-id`, `x-file-name`, `x-module-name`) y el mismo XML. Lo documentan los chats de debugging previos. Esto se originó porque en la fase 2 el listener `worker-messaging` se concibió "agnóstico al tipo de evento (sent/failed/retried)" asumiendo que el worker publicaría eventos propios de telemetría, pero en producción resultó que lo que publica es el XML consumido como entrada por el messaging-worker — exactamente el mismo tópico que ya observaba el listener de resultado del parser.

Peor: en una corrida, para no "duplicar logs", el operador apuntó `WORKER_MESSAGING_SUBSCRIPTION_ID` a la **misma subscription** productiva del messaging-worker. Pub/Sub reparte mensajes entre consumidores de la misma subscription, así que 3 de 5 XMLs quedaron ACK-eados por el monitor y **no se enviaron a Enactor**. Este incidente motiva una regla operativa explícita que se documenta en `AGENTS.md` y se refleja en un escenario del spec.

Por el otro lado, el naming `worker-parser-<entity>-result` sugería "un listener por entidad en la salida del parser". En la realidad, todos los parsers publican a **un único tópico** (es la entrada del messaging-worker). Mantener el nombre con `<entity>` adentro arrastraría a replicar 1 listener por entidad para cubrir una capability que es naturalmente agnóstica.

## Goals / Non-Goals

**Goals:**
- Eliminar el listener duplicado (`worker-messaging`) sin romper la observabilidad del canal.
- Renombrar el listener que queda para que su nombre refleje qué tópico observa realmente (`worker-messaging-request`): el canal **request** del messaging-worker, par simétrico de `worker-messaging-response`.
- Ubicar el handler en el mismo package que su par response (`events/worker/messaging/`).
- Documentar en `AGENTS.md` la regla "una suscripción dedicada al monitor por listener" para que no vuelva a suceder el incidente de robar mensajes al worker.
- Hacer explícito en la convención: **sólo el orchestator es per-entity**; el messaging request/response es compartido.

**Non-Goals:**
- Introducir parseo tipado, correlación o persistencia (siguen fuera de scope — vienen en fases posteriores con Mongo + REST + UI).
- Tocar el framework `pubsub/*` o los otros handlers (`gcs-upload`, `orchestrator-exrates`, `worker-messaging-response`).
- Cambiar la convención del orchestator (`orchestrator-<entity>` + `ORCHESTRATOR_<ENTITY>_SUBSCRIPTION_ID`) — sigue siendo per-entity.
- Añadir validación de "esta subscription NO es la del worker productivo" en código. Es responsabilidad operativa (nombre de la subscription + revisión de infra); el spec lo declara como configuración incorrecta pero el fail-fast de Pub/Sub no tiene cómo distinguirlo.

## Decisions

### D1. Consolidar en un solo listener, no mantener dos.

**Decisión**: Eliminar `WorkerMessagingEventHandler` y renombrar `ExratesParserResultEventHandler` → `WorkerMessagingRequestEventHandler`, en lugar de mantener los dos handlers (uno por "rol lógico").

**Alternativa considerada**: Mantener ambos, cada uno con su propia subscription dedicada, para preservar la "doble vista" (un log se emite dos veces: desde el POV del output del parser y desde el POV del input del messaging-worker).

**Rationale**:
- La "doble vista" no aporta información nueva — es exactamente el mismo mensaje con los mismos atributos.
- Pagar en infra (2 subscriptions sobre el mismo tópico) y en logs (2x volumen) por cero valor.
- El naming `worker-messaging-request` ya transmite que es "la entrada del messaging-worker" sin necesidad de un handler aparte que lo observe "desde el otro lado".

### D2. Nombre `worker-messaging-request`, no `worker-parser-result` o similar.

**Decisión**: El listener se llama `worker-messaging-request`.

**Alternativas consideradas**:
- `worker-parser-result` (sin `<entity>`): dejar claro que es la salida de **cualquier** parser. **Rechazado** porque pierde el paralelismo con `worker-messaging-response` (son el mismo canal lógico, request/response).
- `worker-messaging-input`: más literal (input del messaging-worker). **Rechazado** porque `request`/`response` es el par estándar en messaging y ya se usa en `worker-messaging-response`.
- Mantener `worker-parser-exrates-result`: discutido en el proposal, rechazado por el gotcha de replicar por entidad.

**Rationale**: `request`/`response` como marcador explícito de dirección es el patrón ya establecido en el proyecto (`worker-messaging-response`). Mantenerlo da naming simétrico (`request` ↔ `response`), ubicación simétrica (ambos handlers bajo `events/worker/messaging/`), y queda obvio que son el par del mismo canal.

### D3. Añadir el escenario "la subscription NO es compartida con el worker" al spec.

**Decisión**: Incluir un `#### Scenario` en el nuevo requirement que documenta la configuración incorrecta (apuntar a la subscription productiva) y la correcta (subscription dedicada al monitor).

**Alternativa considerada**: Dejarlo sólo en `AGENTS.md` sin reflejarlo en el spec.

**Rationale**: El spec es el contrato de observable behavior; una configuración incorrecta tan específica como "el monitor roba mensajes al worker" merece aparecer como escenario para que un cambio futuro no borre la regla accidentalmente. No requiere código para enforcement (es una regla operativa), pero sí requiere documentación auditada.

### D4. Modificar los dos requirements existentes "contaminados" por los nombres viejos.

**Decisión**: MODIFIED del requirement "El monitor arranca..." (quitar las vars obsoletas y actualizar la nueva) y MODIFIED del requirement "Configuración declarativa..." (quitar las entradas obsoletas del yml).

**Alternativa considerada**: Dejar los scenarios obsoletos (p.ej. "Falta WORKER_MESSAGING_SUBSCRIPTION_ID") como "deprecated pero presentes" para preservar historia.

**Rationale**: El spec es el estado deseado del sistema, no un changelog. Los scenarios obsoletos confunden al que lo lea después y no aportan: la historia vive en los changes archivados (`archive/2026-10-13-add-monitor-orchestrator-exrates-listener/`).

### D5. REMOVED + ADDED en vez de un sólo RENAMED.

**Decisión**: Para el listener del parser-result, usar REMOVED del requirement viejo + ADDED del nuevo (en vez de un `## RENAMED` con FROM/TO).

**Alternativa considerada**: `## RENAMED Requirements` con FROM: "Listener del resultado del worker-parser para la entidad exrates" / TO: "Listener del canal request de worker-messaging".

**Rationale**: El RENAMED es "name changes only" según el schema. Aquí cambia el nombre, el enunciado (ahora menciona otra env var y es explícitamente agnóstico a entidad) y los scenarios (nuevo scenario de "subscription no compartida"). REMOVED + ADDED es más fiel a lo que realmente pasó: una capability se retira (porque el framing per-entity era incorrecto) y una capability nueva ocupa su lugar.

## Risks / Trade-offs

- [Operador no renombra la var en su entorno de ejecución] → fail-fast: `Could not resolve placeholder 'WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID'` al arranque. No pasa desapercibido.
- [Operador deja `WORKER_MESSAGING_SUBSCRIPTION_ID` seteada después del rename] → inofensivo: ya no se lee, pero genera ruido en configuración. Mitigado documentando "elimínala" en la Migration del REMOVED.
- [Infra todavía tiene creada la subscription vieja del listener eliminado] → también inofensivo: queda sin consumidores. Puede eliminarse cuando infra la limpie.
- [Añadir una entidad nueva (prices) por error pide volver a crear un listener `worker-parser-prices-result`] → mitigado por la nueva convención documentada en el proposal + `AGENTS.md`: sólo el orchestator es per-entity.

## Migration Plan

1. **Antes del deploy**: coordinar con infra que exista una suscripción **dedicada al monitor** sobre el tópico de salida de los parsers. Si la que servía a `WORKER_PARSER_EXRATES_RESULT_SUBSCRIPTION_ID` ya era dedicada, se reutiliza con el nuevo nombre; si era la del messaging-worker, hay que crear una nueva.
2. **Deploy del código**: aplica los cambios de código (ya realizados en esta sesión), build y test (`mvn -pl pos-entity-monitor -am test`).
3. **Actualizar el entorno del operador** (IntelliJ run config / `.env` manual):
   - Eliminar `WORKER_MESSAGING_SUBSCRIPTION_ID`.
   - Renombrar `WORKER_PARSER_EXRATES_RESULT_SUBSCRIPTION_ID` → `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID` apuntando a la subscription dedicada acordada en (1).
4. **Smoke-test**: arrancar el monitor, verificar 4 líneas `Started listener name=...` (gcs-upload, orchestrator-exrates, worker-messaging-request, worker-messaging-response), `/actuator/health` → `UP`.
5. **Rollback**: si algo falla, revertir el commit y restaurar las dos variables viejas con sus subscriptions. El rollback no requiere intervención de infra siempre que las subs viejas no se hayan eliminado.
