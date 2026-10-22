# Design

## Context

Después del archive de `add-monitor-worker-listeners` el monitor tiene 3 listeners concretos: `gcs-upload` (fase 1), `worker-parser-exrates` y `worker-messaging` (fase 2). El framework `org.poscompiler.monitor.pubsub.*` sigue intacto y validado como genérico — ya es la segunda fase que añade handlers sin tocarlo. Ver `proposal.md` para la motivación de este change.

Esta fase cierra la mitad del circuito que faltaba: hoy escuchamos las notificaciones del worker-messaging cuando envía, pero no la respuesta del API al que ese worker envía. El API publica sus respuestas/ACKs a un tópico que infra ya tiene identificado (dominio invertido estilo `comerciounificado.serviciosretail.monitor.messaging.resp`); infra crea la suscripción productiva sobre ese tópico y nos pasa el nombre por env var.

Framework, dependencias, BOM, fail-fast policy, contrato ACK/NACK y shutdown ya existen y NO se tocan.

## Goals / Non-Goals

**Goals:**
- Observabilidad end-to-end del flujo request→response de worker-messaging (hoy sólo tenemos la mitad del request-side; falta la response-side del API upstream).
- Mantener contrato log-only consistente con los 3 handlers existentes — este es el handler número 4 bajo el mismo patrón.
- Demostrar por tercera vez consecutiva que el patrón "añadir listener sin tocar framework" escala sin fricción (cero líneas tocadas en `pubsub/*` ni en los otros 3 handlers).
- Mantener fail-fast estricto: si falta la nueva env var, el monitor NO arranca (igual trato que las 5 vars existentes).
- Mantener "placeholders-only" en `application.yml`.

**Non-Goals:**
- Correlacionar la respuesta del API con el request original del worker (requiere estado + schema conocido del payload, no está dentro de este change).
- Parsear el payload a un POJO tipado.
- Discriminar tipos de respuesta (success/error/timeout) a nivel de suscripción. Si en el futuro se requiere, se hace en el handler leyendo `attributes`, no creando subs separadas.
- Añadir dependencias nuevas, cambiar versión del starter o del BOM, tocar el pom raíz.
- Modificar el framework (`pubsub/*`) ni los 3 handlers existentes.
- Resolver el gotcha pendiente del `## Purpose` stale en el main spec de `pos-entity-monitor` (sigue mencionando "fase 1" solamente); ese arreglo manual queda fuera de este change.

## Decisions

### D1 — Package: hermano directo de `WorkerMessagingEventHandler`

El handler nuevo vive en `events/worker/messaging/WorkerMessagingResponseEventHandler.java`, al lado de `WorkerMessagingEventHandler`. Ambos pertenecen al dominio "mensajería saliente" del POS productivo, aunque uno escuche al worker y el otro al API upstream — mantenerlos juntos facilita leer el circuito completo abriendo un solo directorio.

**Alternativas descartadas**:
- `events/api/messaging/MessagingResponseEventHandler.java` — introducir una categoría nueva `events/api/*` para "respuestas de APIs externos". Más puro semánticamente (el emisor del evento es el API, no el worker), pero fragmenta el dominio messaging y abre una nueva taxonomía para un solo archivo. Si en el futuro aparecen muchos handlers de respuestas de APIs externos reconsideramos.
- Sub-paquete `events/worker/messaging/response/` — over-nesting para un solo archivo; `events/worker/messaging/` sólo tiene 2 clases, no justifica otro nivel.

### D2 — Un solo listener (vs separar por tipo de respuesta)

El API publica a UN tópico y las respuestas pueden traer `status=OK`, `status=ERROR`, timeouts, etc. En este change no discriminamos a nivel de suscripción. Si en el futuro infra decide publicar success/error a tópicos separados, se añaden nuevos listeners con el mismo patrón; mientras tanto, todo cae en el mismo handler log-only.

**Rationale**: mismo razonamiento que D3 del change previo (worker-messaging como listener único). Separar en N subs tempranamente complica ownership de infra sin beneficio para un handler log-only.

### D3 — Naming (env var, listener, bean, clase)

Siguiendo la convención documentada en `AGENTS.md` (sección "Convención de naming (fase 2+)"):

- **Env var**: `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID`. Parte de la familia `WORKER_MESSAGING_*`. Patrón: `WORKER_<CATEGORY>_[<SPECIFIER>_]SUBSCRIPTION_ID` donde `CATEGORY=MESSAGING` y `SPECIFIER=RESPONSE`.
- **Listener name** (clave en `application.yml`): `worker-messaging-response`.
- **Bean name**: `workerMessagingResponseEventHandler`.
- **Clase**: `WorkerMessagingResponseEventHandler`.
- **Logline prefix**: `worker-messaging-response event:` (distinto de `worker-messaging event:` del otro handler para que grep los diferencie trivialmente).

### D4 — Extender la capability `pos-entity-monitor` existente

Mismo patrón que change previo. Delta spec contra `openspec/specs/pos-entity-monitor/spec.md` con 2 MODIFIED (arranque fail-fast, config declarativa) + 1 ADDED (listener nuevo). No creamos capability nueva — el módulo no cambió, el framework no cambió, el contrato ACK/NACK no cambió.

### D5 — Log-only, igual que los 3 handlers existentes

Nada de parseo, correlación, persistencia o REST. Cerrar cañerías es el objetivo; parseo real queda para una fase posterior cuando el schema del payload del API esté estabilizado y haya consumidor downstream real.

### D6 — Framework `pubsub/*` queda INTACTO

Cero cambios en `PubSubMessageHandler`, `PubSubIncomingMessage`, `PubSubListenersProperties`, `PubSubListenerRegistrar`, `PubSubAutoConfiguration`. Tercera demostración consecutiva de que el framework del fase 1 escala sin fricción. Si algo del framework no soporta un caso nuevo, es señal de reabrir fase 1 — no de hacerlo aquí.

## Risks / Trade-offs

- [Confusión semántica entre `worker-messaging` (publica el worker) y `worker-messaging-response` (publica el API)] → **Mitigación**: logline prefix distinto (`worker-messaging event:` vs `worker-messaging-response event:`), handler + env var con nombres explícitos; en `AGENTS.md` dejamos claro que uno es "lo que el worker publica cuando envía" y el otro es "lo que el API responde al worker".
- [El payload del API puede ser grande y ruidoso si viene con `status=ERROR` que incluye stacktrace] → **Mitigación**: nivel INFO es ajustable por categoría en `application.yml` si llega a molestar; truncado inteligente de payloads largos es responsabilidad del framework (no se toca aquí) y se evaluaría en una fase futura si hace falta.
- [Añadir una sexta env var sube la fricción operativa] → **Mitigación**: pattern ya consistente, documentado en `.env.example` y `AGENTS.md`; cualquier gestor de secretos (direnv, 1Password, GCP Secret Manager, Workload Identity) lo absorbe sin drama.
- [Si el nombre literal del tópico upstream (`comerciounificado.serviciosretail.monitor.messaging.resp`) cambia en el futuro sin aviso] → **Mitigación**: ya resuelto por el patrón de env vars; el nombre de la sub (y, transitivamente, del tópico) se cambia sin recompilar. El AGENTS.md señala que el nombre del tópico upstream es coordinado con infra y no se comitea literal al repo.
- [Gotcha del change previo repetido: `MonitorApplicationTests` cada vez necesita más entries en `properties = {...}` conforme crece el número de listeners] → **Mitigación**: documentado como parte del contrato observable; a partir de ~8 vars reconsideramos un `@TestPropertySource` compartido o un helper. Hoy pasamos de 4 a 5 entries, sigue manejable.

## Migration Plan

1. **Pre-despliegue (infra)**: crear la suscripción productiva sobre el tópico upstream (nombre coordinado por infra; el repo nunca lo lleva literal) y otorgar `roles/pubsub.subscriber` al service-account del `GOOGLE_APPLICATION_CREDENTIALS` del monitor.
2. **Despliegue**: setear `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID` en el entorno destino y desplegar la nueva versión del JAR. Si cualquiera de las 6 vars falta, el monitor NO arranca (fail-fast).
3. **Verificación**: `GET /actuator/health` → 200 UP; logs incluyen 4 líneas `Started listener name=... subscriptionId=...` (una por listener); publicar un mensaje de prueba al tópico upstream y verificar la línea INFO `worker-messaging-response event: ...` en los logs.
4. **Rollback**: redesplegar la versión anterior. No hay cambios de framework, dependencias o infraestructura compartida; sólo queda la nueva sub en GCP sin consumidor (inocuo — se expira según `message retention duration`).

## Open Questions

Ninguna que bloquee specs, approach o breakdown de tareas. El nombre literal de la sub productiva lo decide infra y se inyecta por env var — su valor no afecta ningún artefacto de este change.
