# Design

## Context

Ver `proposal.md` — Why. El contexto técnico relevante para este design:

- **Backend ya existe y es estable**: 5 endpoints `/api/pipeline/**` del `pos-entity-monitor` (archived change `add-monitor-pipeline-rest-api`), con contratos documentados en `openspec/specs/pos-entity-monitor/spec.md` (requirements 14–23) y en `pos-entity-monitor/REST_API_SMOKE.md`. El UI es un consumidor puro — no se cambia nada del backend.
- **Monorepo Maven**: la raíz tiene un parent `pom.xml` con 2 módulos Java. Añadir un módulo Node es un patrón nuevo para este repo; se aisla deliberadamente del build Maven para evitar que un contribuidor sin Node pueda seguir buildeando el backend.
- **Perímetro de seguridad**: `AGENTS.md` lo documenta — endpoints `/api/pipeline/**` son abiertos por diseño; infra protege via VPN/reverse-proxy/firewall. Mismo criterio aplica al UI: sin auth en este MVP.
- **CORS**: ya soportado por el backend via `MONITOR_API_CORS_ORIGINS`. En dev local se exporta `http://localhost:5173` (Vite default) antes de arrancar el jar del monitor.

## Goals / Non-Goals

### Goals

- Entregar un MVP read-only usable por un operador de negocio en < 1 semana de dev.
- Que el stack elegido sea idiomático y mainstream (React 18 + TypeScript + Vite + Tailwind + Redux Toolkit), para que onboarding sea trivial.
- Diagrama de pipeline interactivo que haga la trazabilidad visualmente obvia (vs leer JSON).
- Aislamiento total del build Maven: `mvn clean package` no debe tocar Node ni fallar si Node no está instalado.
- Deploy standalone del `dist/` — portable a Nginx, GCS bucket, Cloud Run, S3, Vercel, etc.

### Non-Goals

- Autenticación / autorización. Follow-up explícito (`add-monitor-ui-auth`).
- Internacionalización (i18n). MVP es español hardcoded; follow-up si se requiere EN.
- Tests E2E (Playwright/Cypress). MVP sólo tendrá unit tests opcionales de componentes puros; smoke manual con el backend.
- WebSocket / SSE para actualizaciones real-time. Polling con RTK Query es suficiente para el MVP y no requiere cambios al backend.
- Admin UI / mutaciones (crear/editar/borrar runs). La API es read-only por diseño.
- Dashboards analíticos agregados (counters globales, timeline 24h, heatmap). Scope postergado por decisión del usuario.
- Mobile-native. Target: desktop/tablet; responsive degradation para mobile pero no primera clase.
- Mono-tool orchestration (Nx, Turborepo). Overkill para 1 módulo Node en un monorepo Java.
- Bundling del `dist/` dentro del fat-jar del monitor. Opción considerada en la pregunta inicial; descartada por el usuario a favor de deployment standalone.

## Decisions

### 1. Build tool: Vite 5 (no Next.js, no CRA)

**Elegimos Vite 5.**

**Alternativas consideradas**:
- **Next.js**: features de SSR/SSG innecesarias para un dashboard interno; añade complejidad (file-based routing, server components, API routes) que no explotamos; aumenta el tamaño del bundle y el footprint de dependencias.
- **Create React App**: deprecado oficialmente desde 2023; sin HMR moderno; builds lentos.
- **Vite**: dev-server instantáneo (ESM nativo), HMR < 50ms, build con Rollup, config mínima, soporta TS/JSX/Tailwind out-of-the-box. Es el default de facto para SPAs React modernas.

**Trade-off**: perdemos SSR (pero no lo necesitamos; es un dashboard interno autenticado por perímetro, no una landing SEO).

### 2. Language: TypeScript (no JavaScript puro)

**Elegimos TypeScript 5.**

El usuario pidió "React JS + ...". El "JS" se interpreta como "ecosistema JavaScript" (vs otro ecosistema como Flutter/Angular), no como "sin TypeScript". Para un MVP que consume una API tipada (DTOs del backend), TypeScript:
- Elimina una clase entera de bugs (nombres de campos equivocados, nulls no manejados).
- Permite generar/mantener tipos derivados de los DTOs del backend sin ambigüedad.
- Es el default moderno para React (todo tutorial, lib, y plantilla usa TS).
- Costo marginal cero en un proyecto greenfield.

**Trade-off**: contribuidores que sólo saben JS tienen una curva de aprendizaje inicial; mitigado por el uso de "TS liviano" (sin tipos avanzados, sin generics complicados).

### 3. State management: Redux Toolkit + RTK Query (no plain Redux, no Zustand)

**Elegimos Redux Toolkit (RTK) + RTK Query.**

El usuario pidió "Redux". Opciones:
- **Plain Redux**: boilerplate masivo (actions, reducers, thunks); nadie escribe plain Redux en 2026.
- **Zustand / Jotai**: liviano, pero no satisface el pedido explícito del usuario de "Redux".
- **RTK**: oficial del equipo de Redux; reduce 80% del boilerplate; incluye `createSlice`, `createAsyncThunk`, `createApi` (RTK Query).
- **RTK Query**: capa de data-fetching sobre RTK. Resuelve nativamente: caching por endpoint, invalidación por tags, dedupe de requests, polling (`pollingInterval`), refetch on focus / on reconnect, loading/error states.

Combinación RTK + RTK Query cubre 100% de nuestras necesidades de state + data-fetching con cero libs adicionales (no se necesita axios, swr, react-query, etc.).

**Trade-off**: RTK Query tiene una curva de aprendizaje inicial (patrón "define endpoints en un API slice"); se compensa con menos código total y features que caerían fuera del MVP si usáramos fetch manual (p.ej. polling, dedupe).

### 4. Routing: React Router v6 (no file-based)

**Elegimos React Router v6.**

- Estándar de facto para SPAs React.
- Soporte nativo para dynamic segments con regex (`:fileName(.+)` para preservar `.xml`).
- Soporte para nested routes, loaders (si evolucionamos).
- No file-based: Vite + React Router mantienen el routing explícito en código (`routes.tsx`) — fácil de auditar.

### 5. Styling: Tailwind CSS v4 (no CSS modules, no styled-components)

**Elegimos Tailwind CSS v4.**

El usuario pidió "Tailwind". V4 (lanzado 2024/2025):
- Nuevo engine en Rust, builds mucho más rápidos.
- Soporte nativo para theming con CSS variables (ideal para paleta Liverpool).
- Compatible con Vite out-of-the-box via `@tailwindcss/vite`.

**Alternativas consideradas y descartadas**:
- **CSS modules**: funciona, pero verboso para un dashboard con muchos componentes.
- **styled-components / emotion**: runtime overhead; peor DX en TypeScript que Tailwind.
- **shadcn/ui**: considerado para componentes complejos (modals, dropdowns, etc.). **Decisión**: lo evaluamos durante implementación por componente; para el MVP preferimos componentes custom simples con Tailwind + Framer Motion para controlar la estética futurista. Si aparece un componente complejo (p.ej. combobox con búsqueda), copiamos la variante shadcn correspondiente y la customizamos con la paleta.

**Theming**: 4 colores declarados como tokens Tailwind en `tailwind.config.js`:
```
colors: {
  primary: { DEFAULT: '#e10098' },
  foreground: { DEFAULT: '#333333' },
  background: { DEFAULT: '#ffffff' },
  'border-contrast': { DEFAULT: '#000000' },
}
```
Nunca hardcodear hex en componentes — siempre vía `bg-primary`, `text-foreground`, etc.

### 6. Diagrama de pipeline: React Flow 11 (no D3, no Mermaid, no custom SVG)

**Elegimos React Flow 11.**

El usuario pidió "librerías de diagramas". Alternativas:
- **D3**: muy bajo nivel; requiere escribir el layout, los event handlers, el drag, etc. Overkill para 4 nodos secuenciales.
- **Mermaid**: diagramas de texto declarativos (grafo string → SVG). Útil para docs estáticos; pésimo para interactividad y theming custom.
- **Cytoscape.js**: potente para grafos grandes y análisis; overkill para un pipeline lineal.
- **React Flow**: específicamente diseñado para flujos lineales/DAG en React. Nodos custom como componentes React (podemos renderizar un card con status, counters, animación de pulso con Framer Motion). Edges configurables. Layouts automáticos (dagre). Zoom/pan built-in.

**Mapping backend → React Flow**:
- 4 nodos fijos: `GCS Upload`, `Orchestrator`, `Worker Messaging Request`, `Worker Messaging Response`. IDs estáticos.
- Cada nodo deriva su estado del documento `PipelineRun`:
  - `GCS Upload`: completado si `source.gcsMessageId` presente; muestra `source.bucket`, `source.objectId`, `uploadedAt`.
  - `Orchestrator`: completado si `dispatchedAt` presente; muestra `dispatchedAt`.
  - `Worker Messaging Request`: activo si `counters.parsed < counters.expectedItems`; completado si `counters.parsed == counters.expectedItems`; muestra `counters.parsed/expectedItems` + `chunks[].length`.
  - `Worker Messaging Response`: activo si `counters.responded < counters.parsed`; completado si `counters.responded == counters.parsed`; muestra `counters.responded/accepted`.
- Edges: 3 edges secuenciales con animación cuando la stage destino está activa.

### 7. Animations: Framer Motion 11 (no CSS keyframes puros)

**Elegimos Framer Motion 11.**

El usuario pidió "animaciones". Framer Motion:
- API declarativa en React (`<motion.div animate={...} transition={...} />`).
- Transiciones de layout automáticas (`layout` prop) — ideal para animar la tabla cuando se re-ordena.
- Spring physics realistas.
- `AnimatePresence` para animar unmount (p.ej. transiciones de ruta).
- Respeta `prefers-reduced-motion` automáticamente con el flag `reducedMotion: "user"` en el provider.

Alternativa: CSS keyframes puros — más verboso, menos integrable con React state, pero menor bundle. **Trade-off**: Framer Motion añade ~40KB gzipped; aceptable para un dashboard interno.

### 8. HTTP client: fetch nativo (sin axios)

**Decisión**: RTK Query usa `fetch` por default. No se añade axios.

- Un navegador moderno siempre tiene `fetch`.
- Elimina una dependencia transitiva.
- RTK Query maneja retries/transforms/errors sin necesidad de un cliente HTTP separado.

### 9. Theming "futurista" — detalle visual

El usuario pidió "animaciones y colores tipo futuristas" con la paleta Liverpool. Aproximación:
- **Primario `#e10098`** como acento neon: botones primarios, bordes activos (p.ej. nodo del pipeline en estado "activo" tiene borde `box-shadow: 0 0 12px #e10098`), underline de link activo del nav.
- **Carbón `#333333`** para fondo de contenedores "oscuros" opcionales (modales, tooltips, el fondo del canvas de React Flow) — con texto en `#ffffff` para contraste.
- **Blanco `#ffffff`** como fondo base del app shell y cards.
- **Negro `#000000`** sólo para bordes finos de 1px y acentos de alto contraste.
- **Gradientes sutiles** `linear-gradient(135deg, #e10098 0%, #a30070 100%)` para headers de card y hovers.
- **Glassmorphism** opcional en cards del dashboard: `backdrop-blur-sm bg-white/80 border border-black/10`.
- **Animación de pulso**: nodos activos del pipeline tienen una animación de `box-shadow` que respira entre `0 0 0 #e10098` y `0 0 16px #e10098` cada 2s.
- **Transiciones de ruta**: `AnimatePresence` con fade + slide-up de 300ms entre vistas.

### 10. Project layout

```
pos-entity-monitor-ui/
├── package.json
├── vite.config.ts
├── tailwind.config.ts
├── tsconfig.json
├── .env.example
├── README.md
├── .gitignore          (node_modules, dist, .env)
├── index.html
├── src/
│   ├── main.tsx        (bootstrap, Provider, Router)
│   ├── app/
│   │   ├── store.ts    (RTK configureStore)
│   │   └── routes.tsx  (React Router v6 config)
│   ├── api/
│   │   ├── apiSlice.ts (RTK Query createApi, baseQuery, endpoints)
│   │   └── types.ts    (TypeScript types derivados de los DTOs)
│   ├── theme/
│   │   ├── tokens.ts
│   │   └── motion.ts   (variants de Framer Motion reutilizables)
│   ├── components/
│   │   ├── layout/     (AppShell, TopBar, Container)
│   │   ├── ui/         (Button, Card, Table, Badge, EmptyState, ErrorBanner, Toast)
│   │   └── pipeline/   (PipelineDiagram, StageNode, StageEdge)
│   ├── features/
│   │   ├── runs/       (RunsDashboard, RunDetail, hooks)
│   │   ├── items/      (ItemDetail, hooks)
│   │   └── events/     (EventsExplorer, hooks)
│   └── utils/          (formatTimestamp, computeStageStatus)
└── public/             (favicon, static assets)
```

### 11. Dev workflow

- **Backend corriendo** en `localhost:8081` (ver `AGENTS.md` del monitor).
- **CORS del backend habilitado**: `MONITOR_API_CORS_ORIGINS=http://localhost:5173` antes de `java -jar ...`.
- **UI dev**: desde `pos-entity-monitor-ui/`, `npm install` una vez, luego `npm run dev` → Vite abre `http://localhost:5173` con HMR.
- **Build prod**: `npm run build` → `dist/` listo para servir.
- **Variable `VITE_API_BASE_URL`**: en dev default `http://localhost:8081`; en prod se setea al host real al momento de buildear.

### 12. Deployment

El `dist/` resultante es un bundle estático (HTML + JS + CSS + assets). Portable a:
- **Nginx**: `COPY dist/ /usr/share/nginx/html/` + config para fallback a `index.html` (SPA routing).
- **GCS bucket + Cloud CDN**: upload del `dist/`, bucket público, Cloud CDN delante.
- **Cloud Run con Nginx**: imagen con nginx base + copy del `dist/`.
- **Vercel / Netlify** (si eventualmente): deploy automático desde el monorepo con build command `cd pos-entity-monitor-ui && npm run build`.

Decisión concreta de deployment productivo queda fuera de scope del MVP; cualquiera de las opciones es viable.

## Risks / Trade-offs

- **Riesgo**: El polling cada 5s multiplicado por N operadores puede saturar la API en entornos con pocos runs. **Mitigación**: el default es un trade-off razonable; se puede subir a 15s o 30s via `VITE_POLLING_INTERVAL_MS` sin cambios de código; RTK Query dedupea requests entre componentes de la misma pestaña.
- **Riesgo**: Un operador deja la pestaña abierta y causa polling continuo durante días. **Mitigación**: RTK Query + visibility API pausan el polling cuando la pestaña queda oculta (requirement explícito del spec).
- **Riesgo**: Un cambio al DTO del backend puede romper silenciosamente el UI si los tipos TypeScript no se regeneran. **Mitigación**: los types viven en `src/api/types.ts` y se mantienen manualmente alineados con los DTOs (archivo pequeño, revisado en code review). Follow-up: generar automáticamente desde OpenAPI (ver `add-monitor-pipeline-openapi` marcador en el change anterior).
- **Riesgo**: Tailwind v4 es relativamente nuevo (lanzado 2024/2025); algún breaking change futuro puede exigir migración. **Mitigación**: pinned major version en `package.json`; Tailwind históricamente mantiene retrocompatibilidad en minors.
- **Riesgo**: React Flow bundle size (~90KB gzipped). **Mitigación**: aceptable para un dashboard interno; se puede lazy-load la vista de detalle de run para que no cargue en la landing.
- **Riesgo**: Contribuidor sólo-Java intenta `mvn clean package` y falla por módulo `pos-entity-monitor-ui/` sin Node. **Mitigación**: módulo deliberadamente fuera del `pom.xml` raíz; `AGENTS.md` lo documenta explícitamente. Verificado por el escenario del spec.
- **Riesgo**: `prefers-reduced-motion` no respetado en algún componente custom. **Mitigación**: usar siempre el helper `useReducedMotion()` de Framer Motion y el `MotionConfig reducedMotion="user"` global.
- **Riesgo**: CORS en producción si el UI y el backend están en hosts distintos. **Mitigación**: documentado en `AGENTS.md`; `MONITOR_API_CORS_ORIGINS` debe incluir el origen productivo del UI; alternativa (reverse-proxy que sirva ambos en el mismo origen) también viable y documentada.

## Migration Plan

No aplica — es greenfield (nuevo módulo, no reemplaza nada existente).

**Primer deploy** (manual, fuera de scope del MVP):
1. Buildear el `dist/`: `cd pos-entity-monitor-ui && VITE_API_BASE_URL=https://monitor.prod.liverpool.com.mx npm run build`.
2. Subir `dist/` a GCS bucket (o similar).
3. Añadir el origen del UI a `MONITOR_API_CORS_ORIGINS` del monitor en prod y reiniciar el jar.
4. Validar el flujo end-to-end (dashboard → detalle de run → diagrama → detalle de item).

**Rollback**: borrar el bucket público o revertir el deploy del `dist/`. El backend sigue siendo accesible via cURL / scripts (requirement `/api/pipeline/**` sin cambios).

## Open Questions

1. **Imagen de deployment productivo**: ¿GCS bucket, Nginx container, o Cloud Run?
   - **Diferible**: elegir al momento del primer deploy; cualquiera sirve estáticos sin cambios de código.
2. **Branding exacto**: ¿se usará el logo de Liverpool en el header? Si sí, ¿quién provee el SVG?
   - **Diferible**: la UI arranca con el nombre textual "Monitor Pipeline"; swap a logo es un cambio cosmético.
3. **Error de red persistente — retry policy**: ¿cuántos retries automáticos antes de mostrar el toast?
   - **Diferible**: RTK Query por default no reintenta; usar el valor default; evaluar si se necesita después del primer uso real.
