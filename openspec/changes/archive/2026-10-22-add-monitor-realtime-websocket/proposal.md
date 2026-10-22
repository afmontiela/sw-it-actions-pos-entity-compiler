# Proposal

## Why

La UI del monitor hoy refresca su estado con **polling por HTTP** (RTK Query `pollingInterval=5000ms` en `RunsDashboard` y `RunDetail`): cada ventana abierta hace 1 GET cada 5 segundos a `/api/pipeline/runs` + 1 GET al detalle del run abierto. Eso produce tres problemas concretos:

1. **Latencia perceptible de hasta 5s** para ver cambios (status transiciones DISPATCHED→IN_PROGRESS→COMPLETED, incremento de `counters.parsed`, nuevos items). Mientras la ingesta pasa en segundos reales, el operador espera el próximo tick para enterarse.
2. **Carga constante al backend aunque nada cambie**. 12 requests/minuto por tab abierto, independientemente de si hubo o no actividad en Pub/Sub. En un incidente con N operadores vigilando, N × 12 req/min contra Mongo sin ningún resultado nuevo.
3. **La frase "polling automático cada 5s" aparece hardcodeada en el hero de `RunsDashboard`** — el usuario ve y espera ese comportamiento. Pero `ItemDetail` NO polea hoy (quien abra el detalle de un item en estado `PARSED_PENDING` tiene que refrescar manualmente para ver la transición a `ACCEPTED`), creando una experiencia inconsistente entre pantallas.

El patrón correcto para esto es **push desde el servidor**: el monitor ya tiene el momento exacto en que el estado cambia — es el instante en que un handler de Pub/Sub termina de escribir a Mongo. En vez de que N clientes consulten "¿cambió algo?" cada 5s, el servidor avisa "cambió X" en el instante exacto en que escribió X.

## What Changes

- **Backend (`pos-entity-monitor`)**:
  - Nueva dependencia Maven: `spring-boot-starter-websocket` (versión gestionada por el BOM Boot 4.1).
  - Nuevo endpoint WebSocket: `GET /ws/pipeline` (raw WebSocket, **sin STOMP ni SockJS**). Cliente se conecta, servidor envía frames `TextMessage` JSON. Protocolo simple cliente→servidor para `subscribe`/`unsubscribe` por tipo de topic.
  - Nuevo bus de eventos interno `PipelineChangeBroadcaster` que `PipelineRunService` llama **inmediatamente después de cada escritura exitosa a Mongo** con el shape:
    - `{"type":"run.updated","correlationId":"<id>","updatedAt":"<iso-utc>"}`
    - `{"type":"item.updated","fileName":"<name>","correlationId":"<id>","updatedAt":"<iso-utc>"}`
    - `{"type":"run.created","correlationId":"<id>","updatedAt":"<iso-utc>"}` (primera vez que aparece el `_id`)
  - El payload **nunca** incluye el documento completo — solo la señal "este agregado cambió, re-fetchea si te interesa". Esto evita duplicar serialización, mantiene el WS liviano y preserva el REST como fuente única de verdad del shape.
  - El broadcast es **in-process** (lista de `WebSocketSession`s en memoria). Documentado como limitación conocida: hoy el monitor corre en un único proceso. Multi-instancia requiere sticky sessions o un bus externo (Redis/Pub/Sub) — se trata en design como "future work", NO se implementa aquí.
  - Nueva env var `MONITOR_WS_ENABLED` (default `true`); permite apagar el feature por operación sin recompilar. Si está `false`, el endpoint `/ws/pipeline` responde `404` y los handlers Pub/Sub NO publican al bus (zero overhead).
  - `MONITOR_API_CORS_ORIGINS` NO aplica al WebSocket (CORS es solo para XHR/fetch); en su lugar se añade validación de `Origin` del handshake WS con la **misma lista** (reutilizando `PipelineRestProperties.corsOrigins`). Si la lista está vacía, se permite cualquier origin (mismo comportamiento permisivo que hoy tiene el REST — infra protege el perímetro).

- **Frontend (`pos-entity-monitor-ui`)**:
  - Nuevo helper `src/api/realtime.ts` que gestiona una **única conexión WebSocket global** (singleton) al endpoint `/ws/pipeline`, con reconexión automática exponencial-backoff (1s, 2s, 4s, 8s, cap 30s).
  - Nuevo slice (o hook) `useRealtimeInvalidation()` que:
    1. Al montarse, suscribe al socket por tipo (`run.*`, `item.*`).
    2. Cuando llega un mensaje, llama `dispatch(apiSlice.util.invalidateTags([...]))` con la tag correspondiente — p.ej. `{type: "Run", id: correlationId}` para `run.updated`, lo que dispara automáticamente el refetch de RTK Query en cualquier componente que use `useGetRunByIdQuery(correlationId)` o `useGetRunsQuery(...)`.
  - **Fallback a polling automático**: `pollingOptions()` sigue existiendo y los componentes lo siguen consumiendo. La diferencia: cuando el WS está **conectado**, el `pollingInterval` del hook se setea a `0` (desactivado) dinámicamente; cuando el WS está **desconectado por más de `thresholdMs`** (default 10s), el `pollingInterval` vuelve al valor de `VITE_POLLING_INTERVAL_MS`. El operador no nota nada — si el WS funciona, cero polling; si falla, polling como hoy. El indicador de estado (chip "actualizando" del hero) se mantiene idéntico; se añade un sutil chip de estado de conexión ("● en vivo" / "○ polling") en el topbar para transparencia.
  - Nueva env var `VITE_REALTIME_WS_URL` (default: deriva de `VITE_API_BASE_URL` reemplazando `http(s)://` → `ws(s)://` y añadiendo `/ws/pipeline`). Permite overridear si el WS vive en un host distinto detrás de un proxy raro.
  - Nueva env var `VITE_REALTIME_FALLBACK_THRESHOLD_MS` (default `10000`).
  - Scope de las vistas que usan realtime: **paridad con polling actual** — `RunsDashboard` + `RunDetail` (incluyendo su tabla interna de items). `ItemDetail`, `EventsExplorer` y `EventDetail` NO se tocan en este change (siguen tal cual: `ItemDetail` sin polling, `EventsExplorer` sin polling, `EventDetail` sin polling e inmutable por diseño).
  - Actualización del texto del hero `RunsDashboard`: "Polling automático cada 5s" → "Actualizaciones en vivo" (cuando WS conectado) / "Polling automático cada 5s" (cuando en fallback).

## Capabilities

### New Capabilities

Ninguna. "Actualizaciones en vivo" es una extensión del canal de notificaciones de ambos specs existentes, no una capacidad separada — vive sobre el mismo contrato de documentos Mongo / mismo REST / mismas rutas UI, solo cambia el mecanismo por el que el frontend se entera de cambios.

### Modified Capabilities

- `pos-entity-monitor`: se añaden requirements para (a) el nuevo endpoint WebSocket `/ws/pipeline` con su protocolo de subscribe/unsubscribe, (b) el broadcast de eventos `run.updated` / `item.updated` / `run.created` emitidos por `PipelineRunService` tras cada escritura exitosa, (c) la env var `MONITOR_WS_ENABLED` que gate-ea el feature completo, (d) la validación de `Origin` del handshake WS reutilizando `MONITOR_API_CORS_ORIGINS`.
- `pos-entity-monitor-ui`: se añaden requirements para (a) la conexión WebSocket única con reconexión exponential-backoff, (b) la invalidación automática de tags RTK Query cuando llegan eventos de cambio, (c) el fallback automático a polling cuando el WS está desconectado por más de un threshold configurable, (d) el indicador de estado de conexión visible en el topbar, (e) las dos nuevas env vars del cliente.

## Impact

- **Nuevas dependencias**:
  - Maven (`pos-entity-monitor`): `spring-boot-starter-websocket` (gestionada por BOM Boot 4.1; incluye `tomcat-embed-websocket` y la API JSR-356). Cero libs de tercero adicionales — el cliente del frontend usa `WebSocket` nativo del browser.
  - Node (`pos-entity-monitor-ui`): **cero**. El cliente WS es nativo del navegador (`globalThis.WebSocket`); nada de `stompjs` ni `socket.io-client`.
- **Backend**:
  - Nuevo paquete `org.poscompiler.monitor.ws` con 3-4 clases: `PipelineWebSocketHandler` (extiende `TextWebSocketHandler`), `WebSocketConfig` (`@EnableWebSocket` + registra el handler en `/ws/pipeline`), `PipelineChangeBroadcaster` (`@Component` con lista thread-safe de sesiones + método `broadcast(ChangeEvent)`), y `PipelineChangeEvent` (record DTO).
  - `PipelineRunService`: inyectar `PipelineChangeBroadcaster` y llamar `broadcaster.runUpdated(correlationId, now)` / `broadcaster.itemUpdated(fileName, correlationId, now)` después de cada upsert exitoso. **El broadcast se hace al final del método**, de modo que si Mongo falla y lanza, no se emite el evento (el handler Pub/Sub va a NACK y reentregar — el evento se emitirá cuando la escritura por fin tenga éxito).
  - Nuevo `PipelineWsProperties` (`@ConfigurationProperties("monitor.ws")`) con `enabled: boolean` (default true), reutilizando `corsOrigins` de `PipelineRestProperties` para la validación de handshake.
  - Nuevos tests: `PipelineChangeBroadcasterTest` (fan-out a múltiples sesiones + skip de sesiones cerradas), `PipelineWebSocketHandlerTest` (subscribe/unsubscribe + rechazo de mensaje mal formado), test de integración ligero levantando el server con `RANDOM_PORT` + cliente JDK `HttpClient` para probar el handshake end-to-end, extensión de `PipelineRunServiceTest` (o `PipelineMongoIntegrationTest`) para verificar que cada upsert dispara el broadcast correspondiente (con `PipelineChangeBroadcaster` mockeado).
- **Frontend**:
  - Nuevo archivo `src/api/realtime.ts` (singleton del WebSocket + logic de reconexión + exposición de un hook).
  - Nuevo hook `useRealtimeInvalidation()` consumido una sola vez en `AppShell` (o `App.tsx`) — se monta a nivel app, no por página, porque la conexión WS es global.
  - Modificación de `pollingOptions()`: ahora acepta parámetro opcional `wsConnected: boolean` o lee del state de un `realtimeSlice` para devolver `pollingInterval: 0` cuando conectado. Alternativa evaluada en design: dejar `pollingOptions()` quieto y meter la lógica dentro de cada `useGetXxxQuery` call site.
  - Nuevo componente `src/components/layout/RealtimeStatusChip.tsx` (12 líneas; punto verde "en vivo" o círculo vacío "polling" en el topbar).
  - Nuevos tests Vitest: `realtime.test.ts` (reconexión + fan-out de eventos + fallback a polling), tests existentes de `RunsDashboard` / `RunDetail` extendidos para cubrir el modo WS.
- **Sin BREAKING changes**:
  - El REST sigue intacto — todos los `GET /api/pipeline/**` siguen devolviendo exactamente el mismo shape. El WS solo complementa.
  - Si `MONITOR_WS_ENABLED=false` o el browser no soporta WebSockets (edge case extinto en 2026, pero el fallback cubre), la UI vuelve a comportarse exactamente como hoy (polling cada 5s).
  - El `.env.example` del UI añade 2 vars nuevas con defaults sensatos; cambios aditivos.
- **Scaling**:
  - El broadcast es in-process. En multi-instancia (que **no es el caso hoy** del monitor — corre como un único jar), un operador conectado al pod A no recibiría eventos escritos por el pod B.
  - Esta limitación se documenta en el `AGENTS.md` y en el design como "future work" — el fix natural es un `MessageBroker` interno con 2 impls (`InProcess`, `Pubsub` o `Redis`) elegido por env var, pero NO entra en este change para mantener scope compacto.
  - El actual deployment GCE con 1 instancia convive bien con el patrón in-process; si en el futuro se activa autoscaling, se vuelve a abrir una propuesta OpenSpec para el `MessageBroker` externalizado.
- **Operación**:
  - Nueva env var backend: `MONITOR_WS_ENABLED` (opcional, default `true`).
  - Nueva infra consideración: el reverse-proxy (Nginx / GCP LB) debe permitir `Upgrade: websocket` sobre `/ws/pipeline`. Documentado en `README.md` del backend como requisito de deployment.
  - Nuevas env vars frontend: `VITE_REALTIME_WS_URL`, `VITE_REALTIME_FALLBACK_THRESHOLD_MS` (ambas opcionales con defaults; sin romper `.env` existentes).
