# Proposal

## Why

Hoy la trazabilidad end-to-end de la pipeline (`gcs-upload` → `orchestrator-exrates` → `worker-messaging-request` → `worker-messaging-response`) sólo es observable vía:

1. Logs de los 4 listeners (requiere acceso al pod/VM del monitor).
2. 5 endpoints REST crudos recién expuestos (`add-monitor-pipeline-rest-api`) — útiles para scripts/CLI, pero no para operadores de negocio.
3. Consultas directas a MongoDB (requiere credenciales de Atlas + conocer el schema).

Ninguna de estas 3 vías es accesible al equipo de operaciones de negocio ni sirve para debugging rápido durante incidentes. Necesitamos una UI mínima que materialice la trazabilidad por `correlationId`, muestre el estado de la pipeline como un diagrama (no como JSON crudo), y pueda abrirse desde un browser sin credenciales adicionales (el perímetro ya lo cubre infra via VPN/reverse-proxy, igual que la API).

## What Changes

- Nuevo módulo `pos-entity-monitor-ui/` en el monorepo (hermano de `entity-compiler/` y `pos-entity-monitor/`), **fuera del build Maven** — tiene su propio `package.json`, se buildéa con Vite y produce estáticos (`dist/`) para servirse standalone (Nginx / GCS bucket / Cloud Run).
- 4 pantallas read-only consumiendo `/api/pipeline/**`:
  - **Dashboard de runs** (`/`): tabla paginada con filtros (status, entity, rango de fechas) sobre `GET /api/pipeline/runs`.
  - **Detalle de run** (`/runs/:correlationId`): diagrama interactivo de la pipeline (4 nodos conectados: GCS Upload → Orchestrator → Worker Messaging Request → Response) con contadores, timestamps y status visual; abajo, lista de items del run (`GET /api/pipeline/runs/{correlationId}/items`).
  - **Detalle de item** (`/items/:fileName`): shape del XML parseado + lista de responses + timeline de eventos relacionados.
  - **Explorador de eventos** (`/events`): listado filtrable (correlationId / listener / stage) sobre `GET /api/pipeline/events` con el filtro obligatorio ya enforced por la API.
- Diagrama interactivo del pipeline con **React Flow** (nodos custom con status, contadores en vivo, animaciones de pulso cuando la stage está activa) + micro-animaciones con **Framer Motion**.
- Theming con paleta corporativa Liverpool (primario `#e10098`, carbón `#333333`, blanco `#ffffff`, negro `#000000`) + estética "futurista": gradientes sutiles, bordes neon, glassmorphism, transiciones suaves.
- Refresco automático con polling configurable (default 5s) via **RTK Query** `pollingInterval` — no se añade WebSocket/SSE al backend en este scope.
- Sin autenticación (consistente con la decisión arquitectónica del `add-monitor-pipeline-rest-api`); auth es follow-up.
- `.env.example` + `README.md` del módulo UI con instrucciones de dev (`npm run dev` → proxy a `http://localhost:8081`) y build (`npm run build` → `dist/`).

## Capabilities

### New Capabilities

- `pos-entity-monitor-ui`: Frontend MVP read-only que materializa la trazabilidad de la pipeline consumiendo la REST API del monitor. Cubre routing, pantallas, diagrama de pipeline, filtros, paginación, polling, theming corporativo y manejo de errores HTTP del lado cliente. Durable como capability porque toda evolución futura de la UI (nuevas pantallas de analytics, nuevas visualizaciones, soporte a nuevas entidades) vivirá bajo este mismo contrato.

### Modified Capabilities

Ninguna. El requirement existente `CORS configurable por env var` del spec `pos-entity-monitor` ya cubre el caso: en dev se exporta `MONITOR_API_CORS_ORIGINS=http://localhost:5173` (origen de Vite dev-server), en prod se exporta el origen real del deployment estático. No se cambia código ni behavior del backend; es sólo convención documentada en `AGENTS.md`.

## Impact

- **Nuevo módulo** `pos-entity-monitor-ui/`: ~15 archivos de código fuente (Vite config, Tailwind config, store Redux, 4 vistas, componentes compartidos, slice RTK Query), `package.json` con dependencias Node (React 18, TypeScript, Vite, Tailwind v4, Redux Toolkit + RTK Query, React Router v6, React Flow, Framer Motion), `.env.example`, `README.md`.
- **`.gitignore`** raíz: añadir `pos-entity-monitor-ui/node_modules/`, `pos-entity-monitor-ui/dist/`, `pos-entity-monitor-ui/.env`.
- **`AGENTS.md`**: nueva sección "Frontend UI (pos-entity-monitor-ui)" documentando stack, convenciones de build, cómo correr dev-server, dónde vive el theme, y gotchas (CORS en dev vs prod, variables `VITE_*`, Node 20+ requerido).
- **CORS del backend**: documentar el flujo dev → en dev local se exporta `MONITOR_API_CORS_ORIGINS=http://localhost:5173`; en prod se setea el origen real del deployment estático. **No se cambia código ni spec del monitor** — el requirement `CORS configurable por env var` ya existente aplica tal cual.
- **Build / CI**: cero cambios al `pom.xml` raíz. El build del UI es independiente (`npm run build`), no bloquea `mvn package`. Se documenta en `AGENTS.md` que un deploy del UI requiere `node 20+` y es independiente del release del jar del monitor.
- **Dependencias Node (nuevas)**: `react@18`, `react-dom@18`, `typescript@5`, `vite@5`, `@vitejs/plugin-react`, `tailwindcss@4`, `@reduxjs/toolkit`, `react-redux`, `react-router-dom@6`, `reactflow@11`, `framer-motion@11`, `clsx`. Dev-deps: `@types/*`, `eslint`, `prettier`. **No** se añade: librería de testing E2E (follow-up), i18n (follow-up), auth (follow-up explícito).
- **No afecta** los endpoints REST, el schema Mongo, la configuración Pub/Sub, ni los contratos existentes del compiler. Es un consumidor puro de la API.
- **Sin BREAKING changes.**
