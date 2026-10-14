# pos-entity-monitor-ui

Frontend MVP read-only para la trazabilidad end-to-end de la pipeline de `pos-entity-monitor` (consume `/api/pipeline/**`).

> **Scope**: dashboard de runs, detalle de run con diagrama de pipeline (React Flow), detalle de item, explorador de eventos. Sin autenticación (perímetro cubierto por infra). Sin mutaciones (API read-only).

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

| Variable                    | Default                 | Descripción                                                                   |
| --------------------------- | ----------------------- | ----------------------------------------------------------------------------- |
| `VITE_API_BASE_URL`         | `http://localhost:8081` | URL base del backend (sin trailing slash). Se concatena `/api/pipeline/**`.   |
| `VITE_POLLING_INTERVAL_MS`  | `5000`                  | Intervalo de polling para dashboard + detalle de run. `0` desactiva polling.  |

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
