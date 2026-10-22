# pos-entity-monitor-ui

Frontend MVP read-only para la trazabilidad end-to-end de la pipeline de `pos-entity-monitor` (consume `/api/pipeline/**`).

> **Scope**: dashboard de runs, detalle de run con diagrama de pipeline (React Flow), detalle de item, explorador de eventos, **detalle de evento con payload crudo** (JSON/XML pretty-printed + botones de copiar/descargar). Sin autenticación (perímetro cubierto por infra). Sin mutaciones (API read-only).

## Stack

- **Vite 5** + **React 18** + **TypeScript 5**
- **Tailwind CSS v4** (paleta Liverpool declarada como tokens — ver `tailwind.config.ts`)
- **Redux Toolkit** + **RTK Query** (state + data-fetching + polling)
- **React Router v6** (SPA client-side)
- **React Flow 11** (diagrama interactivo de pipeline)
- **Framer Motion 11** (animaciones, respetando `prefers-reduced-motion`)
- **Vitest 2** (unit tests de funciones puras)

### Paleta de colores — Dashboard friendly (violet + light + pink accent)

Theming inspirado en el patrón "friendly dashboard" moderno: **sidebar violeta** + fondo claro + cards blancas con sombra suave + 1 accent coral/pink para el card de énfasis máximo. Nunca hardcodear hex en componentes.

| Token             | Hex / rgba                       | Rol                                                                   |
| ----------------- | -------------------------------- | --------------------------------------------------------------------- |
| `primary`         | `#6c5ce7`                        | Violet brand — sidebar, CTAs, nav activo, iconos destacados           |
| `background`      | `#f4f5fa`                        | Fondo base de página (gris-violeta muy claro)                         |
| `foreground`      | `#2d2c4f`                        | Texto principal (azul-marino oscuro, WCAG AAA sobre bg)               |
| `border-contrast` | `#e3e5ee` + variantes soft/strong| Divisor light default, strong `rgba(108,92,231,0.22)`                 |
| `accent-pink`     | `#f06c9b`                        | 1 card hero coral para énfasis máximo (p.ej. "Status" en RunDetail)   |

Escalas extendidas en `tailwind.config.ts`:

- `primary.{50,100,200,…,900}` — eje completo violet para hover, soft fills, gradientes.
- `background.{raised,sunken,overlay,alt}` — superficies con jerarquía (`#ffffff` card, `#eceef5` sunken para tracks/inputs).
- `foreground.{muted,subtle,onPrimary}` — niveles de énfasis + texto sobre primary/accent.
- `accent-pink.{light,deep,soft}` — variantes del coral para hero-pink card.
- `status.{success,warning,danger,info}` — tonos saturados que contrastan contra el fondo claro.

Sombras **suaves** (no neon):

- `shadow-soft`, `shadow-card`, `shadow-glass` — para cards blancas (drop violet-tinted muy sutil).
- `shadow-lift`, `shadow-hero`, `shadow-hero-pink` — para hero cards con lift violeta/coral.
- `shadow-lift-{success,warning,danger,info}` — para KPI tiles con lift tintado del status.

Las variables CSS derivadas (`--color-primary`, `--gradient-primary`, `--gradient-accent-pink`, `--shadow-lift`, `--shadow-hero`) viven en `src/index.css` y son el ÚNICO lugar donde se referencian los hex base para componer rgba/alpha que librerías de 3rd-party (React Flow edges, SVG dinámico) exigen inline.

### Patrón de layout

El layout es dashboard clásico: **sidebar lateral violeta** (ancho fijo 80px, íconos redondeados con pill animada en el activo) + **topbar** sutil con título + **main** con cards blancas sobre fondo claro. Las vistas de detalle (`RunDetail`, `ItemDetail`) usan `Card variant="hero"` (gradiente violet) como contenedor superior, y 4 KPI tiles blancas con círculos de icono violet como fila secundaria.

## Requisitos

- Node **>= 20** (ver `package.json` → `engines`).
- npm **>= 10** (viene con Node 20+).
- Backend `pos-entity-monitor` corriendo en `http://localhost:8081` (o el host configurado en `VITE_API_BASE_URL`).

## Development

> El UI depende de que el backend tenga CORS habilitado para el origen del dev-server.

1. **Arranca el backend con CORS para dev**:

   En `pos-entity-monitor/` (o donde corras el jar), exporta antes de arrancar:

   ```powershell
   $env:MONITOR_API_CORS_ORIGINS = "http://localhost:5173"
   java -jar target/pos-entity-monitor-0.1.0-SNAPSHOT.jar
   ```

   (bash equivalente: `export MONITOR_API_CORS_ORIGINS=http://localhost:5173`)

2. **Instala dependencias** (una sola vez):

   ```bash
   npm install
   ```

3. **Opcional**: copia `.env.example` → `.env` si necesitas overridear `VITE_API_BASE_URL` o `VITE_POLLING_INTERVAL_MS`.

4. **Arranca el dev-server**:

   ```bash
   npm run dev
   ```

   Abre `http://localhost:5173`. HMR activo.

## Build

```bash
npm run build        # genera dist/ listo para servir
npm run preview      # sirve el dist/ en http://localhost:5173 para smoke local
```

El `build` incluye `tsc --noEmit` como pre-step: fallos de tipos bloquean el build.

## Tests

```bash
npm test             # ejecuta vitest (unit tests de funciones puras)
npm run test:watch   # modo watch
```

Hoy sólo tenemos tests unitarios de `computeStageStatus` (función pura que deriva el estado visual de las 4 stages del pipeline). Componentes se validan por `type-check` + smoke manual.

## Variables de entorno

Todas usan el prefijo `VITE_*` (requisito de Vite para exponerlas al bundle).

| Variable                                | Default                 | Descripción                                                                                                                                            |
| --------------------------------------- | ----------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `VITE_API_BASE_URL`                     | `http://localhost:8081` | URL base del backend (sin trailing slash). Se concatena `/api/pipeline/**`.                                                                            |
| `VITE_POLLING_INTERVAL_MS`              | `5000`                  | Intervalo de polling de **fallback** para dashboard + detalle de run. Sólo se usa cuando el canal WS está caído > `VITE_REALTIME_FALLBACK_THRESHOLD_MS`. `0` desactiva incluso el fallback.  |
| `VITE_REALTIME_WS_URL`                  | derivado de `VITE_API_BASE_URL` | URL del endpoint WebSocket. Si está vacío/ausente, se deriva (`http`→`ws`, `https`→`wss`, append `/ws/pipeline`). Útil para WS en sub-dominio distinto.             |
| `VITE_REALTIME_FALLBACK_THRESHOLD_MS`   | `10000`                 | Ventana de gracia tras un disconnect antes de activar polling. Un hiccup momentáneo (<10s) no castiga al user.                                        |

## Realtime (WebSocket)

Change `add-monitor-realtime-websocket`: la UI mantiene un canal WebSocket a `/ws/pipeline` para que los cambios en el backend lleguen sin esperar al polling. El canal es **señal de invalidación**, no DTO — cada frame dispara un `apiSlice.util.invalidateTags([...])` y RTK Query re-fetchea los endpoints afectados. REST sigue siendo la fuente de verdad.

### Modelo mental

- **WS conectado** → polling de dashboard + detalle de run queda en `0` (desactivado). Updates llegan en < 500ms.
- **WS caído, ventana de gracia (≤10s)** → polling sigue en `0`; chip del topbar muestra "reconectando". Un restart del backend no castiga al usuario.
- **WS caído, gracia expirada** → chip muestra "polling"; `pollingInterval` vuelve a `VITE_POLLING_INTERVAL_MS` (default 5s). La UI sigue funcionando con un hop extra de latencia.
- **WS reconectado** → chip vuelve a "en vivo"; polling se desactiva al vuelo (sin remount).

### Env vars

Ver tabla de arriba — `VITE_REALTIME_WS_URL` + `VITE_REALTIME_FALLBACK_THRESHOLD_MS`. En dev local no hace falta tocar nada: la URL se deriva automáticamente de `VITE_API_BASE_URL`.

### Dev loop

1. Backend arrancado con `MONITOR_API_CORS_ORIGINS=http://localhost:5173` **Y** `MONITOR_WS_ENABLED=true` (default). La misma var CORS gobierna el handshake WS, así que un olvido rompe tanto REST como WS con el mismo error.
2. UI arrancada con `npm run dev`.
3. DevTools → **Network → WS** debe mostrar 1 conexión a `ws://localhost:8081/ws/pipeline` con estado `101 Switching Protocols` y 2 frames `subscribe` enviados (`runs` + `items`).
4. Publicar un mensaje a GCS (o cualquier operación que atraviese la pipeline) → en < 1s se ve el nuevo run / item actualizado en el UI, sin esperar polling.

### Testearlo rápido con `wscat`

```bash
# Instalar una sola vez: npm install -g wscat
wscat -c ws://localhost:8081/ws/pipeline
> {"type":"subscribe","topic":"runs"}
# El prompt se queda silencioso hasta que llega un evento del backend.
```

### Troubleshooting

- **El chip del topbar siempre dice "polling"** → WS no se puede abrir. Revisa:
  - `MONITOR_WS_ENABLED=true` en el backend (log al arranque: `WebSocket endpoint enabled on /ws/pipeline`).
  - `MONITOR_API_CORS_ORIGINS` incluye el origen del UI (sin esto el handshake devuelve 403).
  - El proxy / reverse-proxy entre UI y backend soporta `Upgrade: websocket`. Nginx: `proxy_set_header Upgrade $http_upgrade; proxy_set_header Connection "upgrade";`. CDN sin WS support → poner el WS en sub-dominio sin la CDN.
- **El chip queda en "reconectando" indefinidamente** → la URL de WS deriva mal. Revisa `VITE_REALTIME_WS_URL` o la base en `VITE_API_BASE_URL`.
- **La UI no se actualiza aunque el chip dice "en vivo"** → el frame llega pero la invalidación no dispara el refetch. Revisa en Redux DevTools que las acciones `api/invalidateTags` ocurran cuando se publica un evento al backend.

### Opt-out

Para deshabilitar WS en producción (fallback total a polling): `MONITOR_WS_ENABLED=false` en el backend. El endpoint responde `HTTP 404`; el UI cae a polling tras los 10s de gracia; el chip del topbar queda en "polling" permanentemente.

## External health

Change `add-monitor-estate-manager-healthcheck`: la UI muestra el estado de disponibilidad de los endpoints HTTP externos (hoy sólo Estate Manager; mañana cualquier servicio registrado bajo `monitor.external-health.endpoints.*` del backend) sin hacer polling adicional desde el browser. El backend hace los probes y publica los resultados por el canal WebSocket existente usando un 3er topic `external-health`.

### Modelo mental

- **Backend arranca con URL configurada** (`ESTATE_MANAGER_HEALTH_URL` set) → cada 30s hace un `HEAD`/`GET` al endpoint. UP = respondió HTTP (cualquier status 1xx-5xx). DOWN = fallo de red (timeout, DNS, SSL). UNKNOWN = bootstrap, antes del primer probe.
- **UI se conecta al WS y hace `subscribe` a `external-health`** → recibe inmediatamente un `external-health.snapshot` con el estado actual de todos los endpoints registrados.
- **Un endpoint transita UP↔DOWN** → el backend envía un frame `external-health.changed` por el canal. UP→UP y DOWN→DOWN se deduplican (no envían frames). El bootstrap UNKNOWN→UP|DOWN tampoco emite frame — solo transiciones "reales" generan ruido.
- **UI consume frames** → `externalHealthSlice` actualiza el map `name → status`. Dos componentes leen del slice:
  - **`ExternalHealthChip`** en el topbar: muestra "Estate Manager: UP" verde, "Estate Manager: DOWN" rojo con pulso, "Estate Manager: ?" gris. Con N endpoints muestra "X/N arriba". Si el WS está caído, el chip se queda con opacity 60% + tooltip indicando "canal en tiempo real reconectando/polling".
  - **Nodo "Estate Manager" en el `PipelineDiagram` INLINE** entre `Worker — Parser` (Request) y `Worker — Response`, formando la cadena `… → parser → Estate Manager → response`. Esto refleja la realidad del flujo: el messaging-worker toma el XML del parser, llama a EM, EM responde, y la respuesta vuelve al `response` listener vía Pub/Sub. Los edges parser→EM y EM→response son **dashed** (indica "pasa por partner externo"), coloreados por status del endpoint — rojo pulsante cuando DOWN. **Cuando EM está DOWN, el nodo `response` renderiza un badge "⚠ bloqueado" en la esquina superior derecha + override del borde a `warning`**, señalando al operador que `response` se va a quedar "en progreso" indefinidamente (porque sin EM no llegan replies al topic `worker-messaging-response`). Si no hay endpoints externos registrados, el diagrama queda idéntico a su versión 4-stage (`parser → response` directo, sin dashed).

### Env vars del backend (relacionadas)

| Variable                              | Default    | Descripción                                                                                      |
| ------------------------------------- | ---------- | ------------------------------------------------------------------------------------------------ |
| `ESTATE_MANAGER_HEALTH_URL`           | *(vacío)*  | URL del endpoint a probar. Vacío = probing deshabilitado para Estate Manager (chip oculto).      |
| `ESTATE_MANAGER_HEALTH_INTERVAL_MS`   | `30000`    | Intervalo entre probes.                                                                          |
| `ESTATE_MANAGER_HEALTH_TIMEOUT_MS`    | `5000`     | Timeout HTTP individual (connect + read). Vencido → DOWN.                                        |
| `MONITOR_WS_ENABLED`                  | `true`     | Flag maestro. `false` deshabilita el prober del backend Y el canal WS — chip queda oculto.      |

El UI **no tiene env vars propias para esta feature** — se activa/desactiva implícitamente según lo que el backend publique.

### Troubleshooting

- **El chip "Estate Manager" no aparece aunque el backend está arriba** → el backend no tiene `ESTATE_MANAGER_HEALTH_URL` configurada, o el WS no se abrió (chip de realtime en "polling"/"reconectando"). Revisa los logs del backend al arranque: debe haber una línea `External health endpoint 'estate-manager' probing https://... every 30000ms`.
- **El chip aparece con opacity 60% + tooltip "canal en tiempo real reconectando"** → el status del endpoint sigue siendo el último snapshot recibido, pero no hay garantía de que esté fresco. El tooltip explica el por qué. Cuando el WS vuelve a conectar, el próximo snapshot refresca el estado inmediatamente.
- **El nodo del diagrama tiene borde rojo pero el chip del topbar dice UP** → race condition imposible en estado estacionario; probablemente estás viendo un frame `.changed` desactualizado. Un refresh del navegador fuerza un nuevo snapshot al reconectar.

## Deploy

El `dist/` resultante es estático (HTML + JS + CSS). Opciones:

- **Nginx container**: `COPY dist/ /usr/share/nginx/html/` + fallback a `/index.html` para rutas SPA.
- **GCS bucket + Cloud CDN**: upload del `dist/`; configurar `index.html` como main + error document.
- **Cloud Run** con imagen Nginx.

En cualquier caso, actualizar `MONITOR_API_CORS_ORIGINS` del backend prod para incluir el origen productivo del UI.

## Troubleshooting

- **CORS bloqueado** (`Access-Control-Allow-Origin missing`): el backend no tiene configurado el origen del UI. Setea `MONITOR_API_CORS_ORIGINS=http://localhost:5173` (dev) o el host prod.
- **Backend no responde** (`FETCH_ERROR` en la UI, toast "No se pudo contactar al monitor"): verifica `curl http://localhost:8081/actuator/health` responde `{"status":"UP"}`.
- **`npm install` falla por version de Node**: `node --version` debe ser >= 20. Si no, actualizar (nvm, scoop, choco, etc.).
- **`npm run build` falla con error TS**: correr `npm run type-check` para ver el error aislado del paso de Vite.
