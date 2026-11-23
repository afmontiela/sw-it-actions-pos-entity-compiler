# 5. liverflow-ui

Aplicación web en React 18 + TypeScript 5, construida con Vite 5. Corre en `http://localhost:5173` en desarrollo y se publica como archivos estáticos (`dist/`). No forma parte del build de Maven: no necesita Java, y Maven no necesita Node.

Habla con dos servicios:

- **liverflow-backend** (`VITE_API_BASE_URL`, por defecto `:8081`): REST `/api/pipeline/**` y WebSocket `/ws/pipeline`. Es la parte de monitoreo.
- **entity-compiler** (`VITE_ENTITY_COMPILER_URL`): `/api/convert/**`. Es la parte de ingesta manual. Ojo: el valor por defecto es `:8080`, pero el compiler escucha en `:8087` ([detalle](06-entity-compiler.md#problemas-conocidos)).

## Librerías

| Uso | Librería |
| :--- | :--- |
| Estado y llamadas HTTP | Redux Toolkit + RTK Query |
| Rutas | React Router 6 |
| Diagrama del pipeline | React Flow 11 |
| Animaciones | Framer Motion 11 |
| Estilos | Tailwind CSS 4 (configurado en CSS, ver abajo) |
| Pruebas | Vitest 2 |

## Estructura

```text
src/
  main.tsx            arranque: Provider de Redux, Router, MotionConfig
  index.css           tema completo de Tailwind (@theme) y utilidades
  app/                store, rutas, Home y página de dominio
  api/                clientes RTK Query, WebSocket, polling, tipos del API
  components/
    layout/           AppShell (sidebar + topbar), chips de estado, NotFound
    pipeline/         PipelineDiagram y sus nodos
    ui/               Button, Card, Table, Badge, CodeBlock, Pagination, Toast…
  features/
    runs/             tablero de corridas, detalle, eventos de workers
    items/            detalle de ítem o lote
    events/           explorador y detalle de eventos
    dlq/              tablero de mensajes en DLQ
    ingestion/        ingesta manual al compiler
    realtime/         estado de la conexión WebSocket e invalidación
    externalHealth/   estado de Estate Manager
    toast/            avisos globales de error
  utils/              cálculo de etapas, carriles de chunks y lotes, formato
  theme/motion.ts     variantes de animación compartidas
```

## Pantallas

| Ruta | Componente | Qué muestra |
| :--- | :--- | :--- |
| `/` | `HomePage` | Una tarjeta por dominio (hoy "Servicios Retail"). |
| `/domains/:domainId` | `DomainDetailPage` | Accesos a Ingesta Manual y Monitoreo del dominio. |
| `/ingestion` | `IngestionLandingPage` | Una tarjeta por entidad que soporta el compiler. |
| `/ingestion/:entity` | `EntityIngestionPage` | Subir archivo o capturar a mano, convertir y, opcionalmente, enviar a Estate Manager. |
| `/monitoring` | `RunsDashboard` | Corridas con filtros por estado, entidad y fechas. |
| `/monitoring/runs/:correlationId` | `RunDetail` | Diagrama del pipeline, origen, cifra control, chunks, telemetría, persistencia e ítems. |
| `/monitoring/runs/:correlationId/worker-events` | `RunWorkerEventsPage` | Todos los eventos de telemetría (`#telemetry`) y persistencia (`#persistence`) de la corrida, paginados. |
| `/monitoring/runs/:correlationId/items/:fileName` | `ItemDetail` | Un XML o lote: resumen, XML del lote, precios por SKU, respuestas. |
| `/monitoring/items/:fileName` | `ItemDetail` | Igual, sin contexto de corrida. |
| `/monitoring/events` | `EventsExplorer` | Búsqueda de eventos por corrida, listener, etapa o fechas. |
| `/monitoring/events/:eventId` | `EventDetail` | Un mensaje Pub/Sub con su payload original; copiar y descargar. |
| `/monitoring/dlq` | `DlqDashboard` | Mensajes en DLQ, filtro por estado de reenvío y botón para reenviar. |

Las rutas viejas sin `/monitoring` (`/runs/...`, `/items/...`, `/events...`, `/dlq`) redirigen a las nuevas conservando la query string.

Para nombres de archivo con punto basta `:fileName`. **No uses `:fileName+`**: React Router 6 no lo entiende, la ruta deja de coincidir y se muestra NotFound sin ningún error.

## Cómo obtiene los datos

### REST con RTK Query

`api/apiSlice.ts` define el cliente del monitor con las etiquetas de caché `Run`, `RunItems`, `Item`, `Events`, `Event`. Cada consulta declara qué etiquetas provee; al invalidar una etiqueta, RTK Query vuelve a pedir sólo las consultas afectadas.

`api/entityCompiler.ts` es un segundo cliente, separado, para el compiler (`getSupportedEntities`, `ingestEntity`). Agrega el header `Authorization` si `VITE_ENTITY_COMPILER_AUTH_TOKEN` tiene valor.

### WebSocket para enterarse de cambios

```mermaid
sequenceDiagram
    participant B as liverflow-backend
    participant WS as api/realtime.ts
    participant H as useRealtimeInvalidation
    participant Q as RTK Query
    participant V as Pantalla

    WS->>B: subscribe runs, items, external-health
    B-->>WS: run.updated (correlationId abc)
    WS->>H: frame
    H->>Q: invalidateTags(Run LIST, Run abc)
    Q->>B: GET /api/pipeline/runs/abc
    B-->>Q: corrida actualizada
    Q-->>V: re-render
```

- `api/realtime.ts` mantiene **una sola conexión** para toda la app. Reconecta con espera creciente (1 s hasta 30 s) y cierra el socket si la pestaña lleva 60 s oculta.
- `features/realtime/useRealtimeInvalidation.ts` se monta una vez en `AppShell` y traduce cada aviso a una invalidación:

| Aviso | Qué se vuelve a pedir |
| :--- | :--- |
| `run.created` | Lista de corridas |
| `run.updated` | Lista de corridas y esa corrida |
| `item.updated` | Ítems de esa corrida y ese ítem |
| `external-health.snapshot` / `.changed` | Nada; actualiza `externalHealthSlice` directamente |

Las pantallas no saben que existe el WebSocket; sólo usan sus consultas RTK Query.

### Polling como respaldo

Si el WebSocket lleva más de `VITE_REALTIME_FALLBACK_THRESHOLD_MS` (10 s) desconectado, las vistas que usan `useRealtimeAwarePollingOptions()` empiezan a consultar cada `VITE_POLLING_INTERVAL_MS` (5 s). Al reconectar, el polling se apaga. El chip del topbar muestra el modo actual: "en vivo", "reconectando" o "polling".

### Errores

| Error | Cómo se muestra |
| :--- | :--- |
| 400 | `ErrorBanner` en la propia vista |
| 404 | Pantalla `NotFound` |
| 500, red, timeout | `Toast` global con botón "Reintentar" (`useGlobalErrorToast`) |

## El diagrama del pipeline

`components/pipeline/PipelineDiagram.tsx` dibuja la corrida con React Flow:

```text
GCS → Orchestrator → [Worker Parser: Telemetry → Persistence → Request] → Estate Manager → Response
```

- El estado de cada nodo (`pending`, `active`, `completed`, `error`, `skipped`) lo calcula `utils/computeStageStatus.ts` a partir de la corrida y sus ítems.
- Si la corrida tiene varios chunks, el worker se dibuja como **un carril por chunk** (`utils/chunkLanes.ts`). En precios, cada lote tiene su carril de Request/Response (`utils/batchLanes.ts`, `utils/batchAck.ts`).
- Estate Manager aparece entre Request y Response con su estado de salud. Si está DOWN, el nodo Response se marca "bloqueado".
- El alto del lienzo se ajusta a la proporción del grafo (`fittedCanvasHeight`, máximo 720 px).

Toda la lógica de cálculo está en funciones puras de `utils/` con pruebas propias. Para cambiar cómo se interpreta una etapa, empieza por ahí, no por el componente.

## Estilos: Tailwind 4 y el tema

**Todo el tema vive en `src/index.css`**, dentro de `@theme { ... }`. Tailwind 4 **ignora sin avisar** el `theme.extend` de `tailwind.config.ts`; si agregas colores ahí, no se generan y la UI se ve sin estilos. Ese archivo sólo tiene `content`.

Tema "Liverpool burgundy, oscuro con efecto vidrio":

| Token | Valor | Uso |
| :--- | :--- | :--- |
| `primary` | `#752458` | Sidebar, botones principales, marca |
| `background` | `#0F0E13` | Fondo |
| `foreground` | `#F4F4F6` | Texto |
| `border-contrast` | `#382E47` | Bordes |
| `accent-orange` | `#E94B35` | Acción secundaria, sección de ingesta |

Reglas:

- En componentes usa clases (`bg-primary`, `text-foreground`, `bg-background-raised`, `border-glass`, `bg-gradient-primary`), **nunca colores hex**.
- Si una librería exige un color en línea (bordes de React Flow, SVG), usa `var(--color-primary)`, `var(--color-status-success)`, etc.
- Para comprobarlo, esta búsqueda sólo debe encontrar `src/index.css`:

  ```bash
  rg "#(752458|501239|9E3A79|E94B35|8C2B6A|0F0E13|1B1822|1E1A27|382E47|F4F4F6|A19EAB|747080)" liverflow-ui/src/
  ```

Las animaciones respetan `prefers-reduced-motion` mediante `<MotionConfig reducedMotion="user">` y una media query en `index.css`.

## Comandos

Desde `liverflow-ui/`:

```bash
npm install          # primera vez
npm run dev          # http://localhost:5173
npm test             # vitest
npm run type-check   # tsc --noEmit
npm run lint
npm run build        # type-check + dist/
```

Variables: copia `.env.example` a `.env`. Detalle en [Entorno local](08-entorno-local.md#liverflow-ui).

> Las variables `VITE_*` se incrustan en el JavaScript al compilar. `VITE_ENTITY_COMPILER_AUTH_TOKEN` queda visible para cualquiera que abra el bundle; es aceptable sólo porque la herramienta es interna y está detrás de VPN.
