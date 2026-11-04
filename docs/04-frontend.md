# 4. Arquitectura del Frontend (`liverflow-ui`)

## 4.1 Stack y Estructura General

El frontend de LiverFlow (`liverflow-ui`) es una aplicación de página única (*Single Page Application*) desarrollada con **React 18**, **TypeScript 5**, **Vite**, **Tailwind CSS v4**, **Redux Toolkit (RTK Query)** y **React Flow (`@xyflow/react`)**, ejecutándose por defecto en el puerto **`5173`**.

La arquitectura del proyecto sigue una organización modular basada en características (*feature-sliced*):

```mermaid
%%{init: {
  'theme': 'base',
  'themeVariables': {
    'fontSize': '20px',
    'fontFamily': 'Segoe UI, Roboto, Helvetica, Arial, sans-serif',
    'lineColor': '#475569'
  },
  'flowchart': {
    'nodeSpacing': 50,
    'rankSpacing': 65,
    'padding': 22,
    'curve': 'basis'
  }
}}%%
flowchart TB
    APP["🖥️ AppShell + React Router (routes.tsx)"]

    STORE["🧠 Redux Store (apiSlice + compilerApiSlice + realtimeSlice + externalHealthSlice + toastSlice)"]
    WS_HOOK["⚡ useRealtimeInvalidation (WebSocket /ws/pipeline + Reconnect Backoff)"]

    PAGES["📊 Vistas Funcionales (HomePage, DomainDetail, RunsDashboard, RunDetail, ItemDetail, DlqDashboard, EventsExplorer, Ingestion)"]
    FLOW["🕸️ PipelineDiagram (Grafo Interactivo React Flow + StageNode + ExternalEndpointNode)"]

    APP ==> PAGES
    PAGES ==> FLOW
    PAGES <==>|"Hooks RTK Query + Polling Fallback"| STORE
    WS_HOOK ==>|"Invalida tags Run / Item y actualiza Salud"| STORE

    classDef shell fill:#0f172a,stroke:#334155,stroke-width:3px,color:#ffffff,font-weight:bold;
    classDef state fill:#2563eb,stroke:#1e3a8a,stroke-width:3px,color:#ffffff,font-weight:bold;
    classDef ws fill:#831843,stroke:#500724,stroke-width:3px,color:#ffffff,font-weight:bold;
    classDef view fill:#059669,stroke:#064e3b,stroke-width:3px,color:#ffffff,font-weight:bold;

    class APP shell;
    class STORE state;
    class WS_HOOK ws;
    class PAGES,FLOW view;
```

### Directorios Principales (`liverflow-ui/src`)
- **`app/`**: Configuración central del store de Redux (`store.ts`), enrutador declarativo (`routes.tsx`), layout maestro con navegación y migas de pan (`AppShell.tsx`), página de inicio (`HomePage.tsx`), detalle de dominio (`DomainDetailPage.tsx`) y catálogo de dominios (`domains.ts`).
- **`api/`**: Clientes HTTP basados en RTK Query (`apiSlice.ts` hacia `:8081/api/pipeline` y `compilerApiSlice.ts` hacia `:8080/api/convert`), definiciones de tipos TypeScript (`types.ts`), protocolo WebSocket (`realtime.ts`) y estrategia de *polling* (`polling.ts`).
- **`features/`**: Módulos funcionales autocontenidos:
  - `runs/`: `RunsDashboard.tsx`, `RunsFilters.tsx`, `RunDetail.tsx`.
  - `items/`: `ItemDetail.tsx` (incluye visor bajo demanda de XML de `priceBatches` y tabla de precios por SKU de `prices`).
  - `events/`: `EventsExplorer.tsx`, `EventsFilters.tsx`, `EventsTable.tsx`, `EventDetail.tsx`.
  - `dlq/`: `DlqDashboard.tsx` (bandeja de mensajes muertos con filtro de estado y republicación en un clic).
  - `realtime/`: `realtimeSlice.ts`, `useRealtimeInvalidation.ts`.
  - `externalHealth/`: `externalHealthSlice.ts`, `domainHealth.ts`.
  - `ingestion/`: `IngestionLandingPage.tsx`, `EntityIngestionPage.tsx` y componentes (`FileDropZone.tsx`, `ManualEntryGrid.tsx`, `IngestionResult.tsx`).
  - `toast/`: Sistema global de notificaciones de error y reintentos (`toastSlice.ts`, `useGlobalErrorToast.ts`, `retryRegistry.ts`).
- **`components/`**:
  - `pipeline/`: `PipelineDiagram.tsx`, `StageNode.tsx`, `ExternalEndpointNode.tsx`.
  - `ui/`: `StatusBadge.tsx`, `CodeBlock.tsx`, `Pagination.tsx`, `Skeleton.tsx`, `EmptyState.tsx`, `ErrorBanner.tsx`, `ToastContainer.tsx`, `DomainCard.tsx`, `LiveRefetchMountBoundary.tsx`.

---

## 4.2 Organización de Páginas y Rutas (`routes.tsx`)

Todas las vistas se renderizan dentro de `AppShell`, que provee la barra superior institucional, el indicador en vivo de conexión (`En vivo` vía WebSocket vs. `Polling`), las migas de pan (*breadcrumbs*) dinámicas y el contenedor de notificaciones (*toasts*).

| Ruta URL | Componente Principal | Propósito y Funcionalidades Clave |
| :--- | :--- | :--- |
| `/` | `HomePage` | **Catálogo de Dominios de Comercio Unificado**: Muestra tarjetas de dominio (`DomainCard`). El dominio **Catálogo Core (`core-catalog`)** está activo y muestra contadores agregados en vivo (`En curso`, `Completadas`, `Fallidas`, `Total`) más el semáforo de salud de Enactor. Incluye acceso directo a la ingesta manual (`/ingestion`). |
| `/domains/:domainId` | `DomainDetailPage` | **Vista Unificada de Dominio**: Organiza el monitoreo de las entidades del dominio (`prices`, `exrates`) en 3 pestañas integradas: **Corridas**, **Eventos** y **DLQ**, con selector rápido de entidad. |
| `/monitoring` | `RunsDashboard` | **Dashboard Global de Corridas**: Tabla paginada de todas las corridas (`pipelineRuns`) con filtros por estado (`UPLOADED`, `DISPATCHED`, `IN_PROGRESS`, `COMPLETED`, `PARTIAL`, `STALLED`), entidad y rango de fechas (`from`/`to`). |
| `/monitoring/runs/:correlationId` | `RunDetail` | **Detalle de Corrida y Grafo del Pipeline**: Muestra la cabecera con metadatos del archivo en GCS (`bucket`, `objectId`, `size`, `md5Hash`), tarjetas de contadores (`Esperados`, `Parseados`, `Respondidos`, `Aceptados`, `DLQ`), el **grafo interactivo en React Flow**, tabla de bloques (`chunks[]`) y la tabla paginada de ítems/lotes XML de la corrida. |
| `/monitoring/runs/:correlationId/items/:fileName` | `ItemDetail` | **Detalle de Ítem / Lote XML**: Muestra los metadatos del XML parseado, el historial de respuestas de Enactor (`responses[]`), el botón **"Ver XML del batch"** (que consulta `priceBatches` bajo demanda con opciones de copiar y descargar) y, para lotes de `prices`, la tabla comparativa de precios por SKU en los canales **`epl`** y **`eplf`**. |
| `/monitoring/items/:fileName` | `ItemDetail` | Acceso directo a un ítem por nombre de archivo cuando se navega sin `correlationId` en la ruta. |
| `/monitoring/events` | `EventsExplorer` | **Explorador de Eventos Crudos**: Permite buscar en `pipelineEvents` combinando filtros obligatorios (`correlationId`, `listener` o `stage`) y rango de fechas. |
| `/monitoring/events/:eventId` | `EventDetail` | **Inspección de Evento y Diagnóstico DLQ**: Muestra todos los atributos de Pub/Sub, el payload crudo formateado (`CodeBlock` con resaltado, copia y descarga) y, si `stage === 'DLQ'`, renderiza la tarjeta **`DlqEventDiagnosticsCard`** con el conteo de intentos de entrega, suscripción origen y botón de **Republicar mensaje**. |
| `/monitoring/dlq` | `DlqDashboard` | **Bandeja Dedicada de Dead-Letter Queue**: Filtra eventos con `stage=DLQ`, permite segmentar por estado en cliente (`Todos`, `Pendientes`, `Republicados`), muestra el badge de intentos (`CloudPubSubDeadLetterSourceDeliveryCount`) y permite republicar directamente desde la fila o ir al diagnóstico completo. |
| `/ingestion` | `IngestionLandingPage` | **Catálogo de Ingesta Manual Directa**: Tarjetas para las 5 entidades soportadas por `entity-compiler` (`user`, `store`, `exchangerate`, `commercialhierarchy`, `letters`). |
| `/ingestion/:entity` | `EntityIngestionPage` | **Estación de Carga Manual / Contingencia**: Permite subir un archivo (`.csv`/`.dat`/`.txt`) mediante *drag-and-drop* (`FileDropZone`) o capturar registros en una grilla editable (`ManualEntryGrid`), compilar a XML validado contra XSD y opcionalmente enviarlo por HTTP POST directo a Enactor (`?post=true`). |

---

## 4.3 Gestión de Estado y Sincronización en Tiempo Real

El estado global en `app/store.ts` combina dos APIs de RTK Query y tres slices de estado local:

1. **`apiSlice` (`/api/pipeline`)**: Gestiona la caché reactiva de corridas, ítems, XML de lotes, SKUs, eventos y dominios mediante *tags* (`Run`, `RunList`, `Item`, `ItemList`, `Event`, `EventList`, `DomainList`).
2. **`compilerApiSlice` (`/api/convert`)**: Gestiona la consulta de entidades disponibles y la mutación `convertEntity` hacia `entity-compiler`.
3. **`realtimeSlice`**: Almacena si la conexión WebSocket está activa (`connected: boolean`) y el número de intento de reconexión (`reconnectAttempt`).
4. **`externalHealthSlice`**: Almacena el mapa de salud de sistemas externos (`endpoints['estate-manager']` con `status: 'UP' | 'DOWN' | 'UNKNOWN'`, `lastCheckedAt`, `changedAt`).
5. **`toastSlice`**: Cola de notificaciones emergentes para errores de red o confirmaciones operativas.

### Mecanismo Híbrido: WebSocket Push + Fallback Automático a Polling REST

El hook `useRealtimeInvalidation` (`features/realtime/useRealtimeInvalidation.ts`), montado en la raíz de `AppShell`, implementa una estrategia de alta disponibilidad para mantener la pantalla siempre actualizada:

```mermaid
%%{init: {
  'theme': 'base',
  'themeVariables': {
    'fontSize': '20px',
    'fontFamily': 'Segoe UI, Roboto, Helvetica, Arial, sans-serif',
    'lineColor': '#475569'
  },
  'flowchart': {
    'nodeSpacing': 50,
    'rankSpacing': 65,
    'padding': 22,
    'curve': 'basis'
  }
}}%%
flowchart TB
    WS_CONN["🔌 Conecta a ws://.../ws/pipeline y suscribe a 'runs', 'items' y 'external-health'"]

    OPEN["🟢 WebSocket Conectado (connected = true, Polling REST = 0 ms / APAGADO)"]
    EVENT["⚡ Llega evento: run.created | run.updated | item.updated | external-health.*"]
    DEBOUNCE["⏱️ Debounce de 200ms (Agrupa ráfagas de eventos en una sola invalidación)"]
    REFETCH["🔄 RTK Query invalida tags específicos y refresca solo la vista activa"]

    CLOSE["🟠 WebSocket Desconectado (connected = false)"]
    POLL["🔁 Activa Fallback: Polling REST automático cada 15,000 ms (usePollingInterval)"]
    BACKOFF["📈 Reconexión con Backoff Exponencial (1s -> 2s -> 4s -> 8s -> máx 30s)"]

    WS_CONN ==>|"onopen"| OPEN
    OPEN ==> EVENT ==> DEBOUNCE ==> REFETCH
    WS_CONN ==>|"onclose / onerror"| CLOSE
    CLOSE ==> POLL
    CLOSE ==> BACKOFF ==> WS_CONN

    classDef ok fill:#059669,stroke:#064e3b,stroke-width:3px,color:#ffffff,font-weight:bold;
    classDef action fill:#2563eb,stroke:#1e3a8a,stroke-width:3px,color:#ffffff,font-weight:bold;
    classDef warn fill:#d97706,stroke:#78350f,stroke-width:3px,color:#ffffff,font-weight:bold;

    class WS_CONN,OPEN ok;
    class EVENT,DEBOUNCE,REFETCH action;
    class CLOSE,POLL,BACKOFF warn;
```

- **Optimización anti-tormenta (*Debounce* de `200 ms`)**: Cuando un parser emite decenas de lotes en pocos milisegundos, `useRealtimeInvalidation` acumula los identificadores recibidos en un `Set` durante `200 ms` y despacha una única llamada a `apiSlice.util.invalidateTags(...)`, evitando saturar el navegador y el backend con peticiones HTTP redundantes.
- **Fallback transparente (`usePollingInterval` en `api/polling.ts`)**: Mientras `state.realtime.connected === true`, el intervalo de *polling* de todos los hooks RTK Query es **`0` (deshabilitado)**. En el instante en que el WebSocket cae (o si en el backend se configuró `MONITOR_WS_ENABLED=false`), `usePollingInterval()` retorna **`15,000 ms`**, conmutando automáticamente toda la interfaz a *polling* REST periódico sin intervención del usuario.

---

## 4.4 Visualización Interactiva del Pipeline (`PipelineDiagram.tsx`)

En la vista de detalle de corrida (`RunDetail.tsx`), el componente `PipelineDiagram` utiliza **React Flow (`@xyflow/react`)** para renderizar un grafo dirigido de izquierda a derecha con 4 nodos de etapa (`StageNode`) y un nodo hijo embebido (`ExternalEndpointNode`) dentro de la etapa final:

1. **Nodo 1 — `GCS Upload`**: Muestra el archivo recibido (`bucket/objectId`), tamaño en bytes y fecha `uploadedAt`.
2. **Nodo 2 — `Orchestrator`**: Muestra el estado del despacho, cantidad de bloques (`chunks.length / totalChunkCount`), `dispatchedAt` y si existen eventos desviados a `DLQ` (`counters.dlq`).
3. **Nodo 3 — `Parser (XML)`**: Muestra el conteo de documentos/lotes XML generados (`counters.parsed` vs `counters.expectedItems`).
4. **Nodo 4 — `Messaging / Enactor`**: Muestra las respuestas recibidas (`counters.responded`), el total de registros aceptados por Enactor (`counters.accepted`) e incrusta en su interior el componente **`ExternalEndpointNode`**, el cual refleja en tiempo real si el servidor **Estate Manager** está `UP` (verde) o `DOWN` (rojo) según el tópico WebSocket `external-health`.

La función pura `computeStageStatuses(run)` (`utils/computeStageStatus.ts`) calcula dinámicamente el estado visual de cada nodo (`completed`, `in_progress`, `warning`, `failed`, `pending`), coloreando los bordes, íconos y animando las aristas (`animated: true`) cuando una etapa está procesando datos en vivo.
