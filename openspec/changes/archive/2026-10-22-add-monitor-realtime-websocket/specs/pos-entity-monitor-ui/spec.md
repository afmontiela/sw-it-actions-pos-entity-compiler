# Spec Delta

## ADDED Requirements

### Requirement: Conexión WebSocket única con reconexión automática exponential-backoff

El sistema SHALL mantener **una sola** conexión WebSocket al endpoint `/ws/pipeline` del monitor, compartida por toda la aplicación (singleton de nivel app). La URL del WebSocket SHALL leerse de la env var `VITE_REALTIME_WS_URL`; cuando ausente, SHALL derivarse de `VITE_API_BASE_URL` reemplazando el esquema `http(s)` por `ws(s)` y añadiendo el path `/ws/pipeline`. Cuando la conexión se cierra o falla, el sistema SHALL reintentar la conexión con backoff exponencial comenzando en 1s y duplicando hasta un cap de 30s. El sistema SHALL cerrar explícitamente el socket cuando la pestaña del navegador se oculta por más de 60s para liberar recursos del servidor, y re-abrirlo cuando vuelve a tomar foco.

#### Scenario: Primera carga abre una sola conexión
- **WHEN** el usuario abre la UI por primera vez (dashboard o cualquier ruta) y el backend expone `/ws/pipeline`
- **THEN** el navegador abre exactamente 1 conexión WebSocket a la URL derivada
- **AND** navegar entre rutas de la app NO abre conexiones adicionales (la misma sesión se reutiliza)

#### Scenario: URL explícita del env sobre-escribe la derivada
- **WHEN** `VITE_API_BASE_URL=https://api.example.com` y `VITE_REALTIME_WS_URL=wss://realtime.example.com/sockets`
- **THEN** el cliente conecta a `wss://realtime.example.com/sockets` (y no a `wss://api.example.com/ws/pipeline`)

#### Scenario: Reconexión con backoff tras caída
- **WHEN** la conexión se cierra inesperadamente (código de cierre != 1000) o falla el handshake
- **THEN** el cliente reintenta tras 1s; si falla, tras 2s; luego 4s, 8s, 16s, 30s, 30s, ... hasta reconectar
- **AND** cada intento fallido loguea un WARN con el intento número y el delay

#### Scenario: Pestaña oculta cierra la conexión transitoriamente
- **WHEN** la pestaña queda oculta (`document.visibilityState === "hidden"`) por más de 60s
- **THEN** el cliente cierra el socket con código 1000
- **AND** cuando la pestaña vuelve a tomar foco, el cliente abre una nueva conexión y re-envía sus `subscribe`s pendientes

#### Scenario: Backend sin WebSocket (feature flag off o pre-cambio)
- **WHEN** el backend responde `HTTP 404` al handshake del WebSocket (p.ej. `MONITOR_WS_ENABLED=false`)
- **THEN** el cliente intenta reconectar siguiendo el backoff, loguea WARN sin spamear la consola, y el fallback de polling (definido en otro requirement) toma el control
- **AND** la UI NO muestra un modal de error bloqueante

### Requirement: Invalidación automática de tags RTK Query al recibir eventos

El sistema SHALL mapear cada tipo de evento recibido por el WebSocket al conjunto de tags RTK Query que deben invalidarse para disparar un refetch automático en los componentes montados: `run.created` SHALL invalidar `{type:"Run", id:"LIST"}` (para que `useGetRunsQuery` refetchee el listado); `run.updated` SHALL invalidar `{type:"Run", id:"LIST"}` **y** `{type:"Run", id:correlationId}` (para que tanto el dashboard como el detalle refetcheen); `item.updated` SHALL invalidar `{type:"RunItems", id:correlationId}` **y** `{type:"Item", id:fileName}` (para refetchear la tabla de items y el detalle del item si está abierto). La invalidación SHALL dispararse SOLO si el topic correspondiente tiene al menos un hook montado (RTK Query ya es consciente de qué queries tienen suscriptores activos; no hay refetch si nadie escucha).

#### Scenario: Dashboard abierto, llega `run.updated`
- **WHEN** el usuario tiene `/` abierto (dashboard de runs) y el WS entrega `{"type":"run.updated","correlationId":"X","updatedAt":"..."}`
- **THEN** `useGetRunsQuery(...)` refetchea su página actual y re-renderiza la tabla con los valores nuevos
- **AND** el chip "actualizando" aparece brevemente mientras el refetch ocurre

#### Scenario: Detalle de run abierto, llega `item.updated` de ese run
- **WHEN** el usuario tiene `/runs/X` abierto y el WS entrega `{"type":"item.updated","fileName":"abc.xml","correlationId":"X","updatedAt":"..."}`
- **THEN** `useGetRunItemsQuery({correlationId:"X", ...})` refetchea la página actual de items
- **AND** el `useGetRunByIdQuery("X")` NO refetchea (porque la tag `Run:X` no se invalida con `item.updated`); solo lo haría si llegara también un `run.updated`

#### Scenario: Detalle de item abierto, llega `item.updated` de ese item
- **WHEN** el usuario tiene `/items/abc.xml` abierto y el WS entrega `{"type":"item.updated","fileName":"abc.xml",...}`
- **THEN** `useGetItemByFileNameQuery("abc.xml")` refetchea y la UI muestra el nuevo `status` / `responses[]` sin que el usuario tenga que recargar

#### Scenario: Evento para un item que nadie mira NO genera trabajo
- **WHEN** el usuario tiene `/events/<id>` abierto (ruta de detalle de evento) y llega `{"type":"item.updated","fileName":"abc.xml",...}`
- **THEN** la UI NO dispara ningún refetch (la tag `Item:abc.xml` no está siendo observada por ningún hook montado)
- **AND** la memoria y la red del cliente NO se consumen por eventos de agregados que nadie está viendo

### Requirement: Fallback automático a polling cuando el WebSocket está desconectado

El sistema SHALL mantener un estado global `wsConnected: boolean` derivado del estado del socket. Los hooks de RTK Query que hoy usan `pollingOptions()` SHALL leer este estado para determinar su `pollingInterval` en runtime: `0` (polling desactivado) cuando `wsConnected == true`, y `VITE_POLLING_INTERVAL_MS` (default 5000ms) cuando `wsConnected == false`. La transición SHALL hacerse con una ventana de gracia de `VITE_REALTIME_FALLBACK_THRESHOLD_MS` (default 10000ms) tras la pérdida de conexión para evitar flapping (si el socket se re-abre dentro de la ventana, el polling nunca se activa). Las vistas afectadas SHALL ser las mismas que polean hoy: `RunsDashboard` y `RunDetail` (incluyendo su tabla interna de items).

#### Scenario: WS conectado desactiva el polling
- **WHEN** el usuario abre `/` y la conexión WS está activa (`wsConnected == true`)
- **THEN** `useGetRunsQuery(...)` tiene `pollingInterval=0` (no dispara refetches periódicos)
- **AND** los refetches ocurren exclusivamente por eventos entrantes del WS o navegación

#### Scenario: WS desconectado activa el polling tras la ventana de gracia
- **WHEN** la conexión WS se cae y permanece caída por más de `VITE_REALTIME_FALLBACK_THRESHOLD_MS` (default 10s)
- **THEN** `useGetRunsQuery(...)` empieza a refetchear cada `VITE_POLLING_INTERVAL_MS` (default 5000ms) exactamente como lo hace hoy
- **AND** el chip del topbar refleja el modo "polling"

#### Scenario: WS reconectado dentro de la ventana no activa polling
- **WHEN** el WS se cae y se re-abre con éxito dentro de los 10s de la ventana de gracia
- **THEN** `pollingInterval` nunca cambia a > 0
- **AND** no hay refetches extra (ni por polling ni por el reconnect — solo por los eventos entrantes posteriores)

#### Scenario: Vistas no afectadas no cambian
- **WHEN** el usuario navega a `/events`, `/events/<id>`, o `/items/<fileName>`
- **THEN** el comportamiento de esos hooks es idéntico al actual (sin polling, sin realtime); el estado `wsConnected` no afecta su `pollingInterval`
- **AND** el single-shot `useGetEventByIdQuery` sigue sin re-fetchear nunca después del primer mount

### Requirement: Indicador visible del estado de conexión realtime

El sistema SHALL exponer en el topbar (o un punto fijo del `AppShell`) un indicador compacto que muestre el estado actual: un punto verde con texto "en vivo" cuando `wsConnected == true`, o un círculo vacío con texto "polling" cuando `wsConnected == false` y la ventana de gracia ya expiró. El indicador SHALL ser accesible (ARIA label describiendo el modo) y respetar `prefers-reduced-motion` (sin animaciones de pulso cuando el usuario pide motion reducido).

#### Scenario: Modo "en vivo"
- **WHEN** la conexión WS está activa
- **THEN** el topbar muestra un punto `bg-status-success` seguido del texto "en vivo"
- **AND** el elemento tiene `aria-label="Actualizaciones en vivo activas"` o equivalente

#### Scenario: Modo "polling"
- **WHEN** la conexión WS lleva desconectada más del threshold de fallback
- **THEN** el topbar muestra un círculo vacío (border, sin fill) seguido del texto "polling"
- **AND** el elemento tiene `aria-label="Actualizaciones por consulta periódica"`

#### Scenario: Transición intermedia dentro de la ventana de gracia
- **WHEN** el WS se cae pero la ventana de gracia aún no expira
- **THEN** el indicador puede mostrar el estado anterior ("en vivo") o un estado "reconectando" transitorio, pero NO salta inmediatamente a "polling"

#### Scenario: Hero del `RunsDashboard` refleja el modo
- **WHEN** la UI está en modo "en vivo"
- **THEN** el texto del hero del dashboard dice "Actualizaciones en vivo" (en vez del actual "Polling automático cada 5s")
- **AND** cuando el modo cambia a "polling", el texto cambia a "Polling automático cada 5s"

### Requirement: Nuevas variables de entorno del cliente

El `.env.example` del módulo UI SHALL documentar dos variables adicionales: `VITE_REALTIME_WS_URL` (opcional, string, default: derivada de `VITE_API_BASE_URL`) y `VITE_REALTIME_FALLBACK_THRESHOLD_MS` (opcional, entero, default `10000`). Las variables SHALL leerse al bootstrap y validarse: un valor no numérico de `VITE_REALTIME_FALLBACK_THRESHOLD_MS` SHALL loguear un WARN y caer al default. Los defaults SHALL garantizar que el feature funciona sin tocar `.env` en entorno dev local.

#### Scenario: Sin env vars configuradas
- **WHEN** el usuario arranca `npm run dev` sin un `.env` que mencione `VITE_REALTIME_*`
- **THEN** el cliente conecta al WS derivado de `VITE_API_BASE_URL` (default `http://localhost:8081` → `ws://localhost:8081/ws/pipeline`)
- **AND** el threshold de fallback es 10000ms

#### Scenario: Threshold no numérico
- **WHEN** `.env` contiene `VITE_REALTIME_FALLBACK_THRESHOLD_MS=abc`
- **THEN** la consola muestra un WARN citando la var y el default usado (10000ms)
- **AND** el valor efectivo es 10000ms

#### Scenario: URL explícita
- **WHEN** `.env` contiene `VITE_REALTIME_WS_URL=wss://monitor.prod.example.com/ws/pipeline`
- **THEN** el cliente conecta exactamente a esa URL independientemente de `VITE_API_BASE_URL`
