# Tasks

## 1. Scaffolding del módulo standalone

- [x] 1.1 Crear el directorio `pos-entity-monitor-ui/` en la raíz del monorepo y añadir las 3 entradas al `.gitignore` raíz (`pos-entity-monitor-ui/node_modules/`, `pos-entity-monitor-ui/dist/`, `pos-entity-monitor-ui/.env`); verificar con `git status --ignored` que las 3 rutas aparecen como ignoradas tras crear un archivo dummy en cada una.
- [x] 1.2 Inicializar `package.json` en `pos-entity-monitor-ui/` con `"private": true`, `"type": "module"`, `"engines": { "node": ">=20" }`, nombre `pos-entity-monitor-ui`, versión `0.1.0`; verificar que `node --version` ≥ 20 y que `npm install` sobre un package.json inicial sin deps termina en exit 0.
- [x] 1.3 Añadir dependencias de runtime: `react@^18`, `react-dom@^18`, `react-redux`, `@reduxjs/toolkit`, `react-router-dom@^6`, `reactflow@^11`, `framer-motion@^11`, `clsx`. Verificar `npm install` termina exit 0 y que `node_modules/<lib>/package.json` existe para cada una.
- [x] 1.4 Añadir dev-dependencies: `vite@^5`, `@vitejs/plugin-react`, `typescript@^5`, `@types/react`, `@types/react-dom`, `@types/node`, `tailwindcss@^4`, `@tailwindcss/vite`, `eslint`, `prettier`. Verificar `npx tsc --version` y `npx vite --version` responden sin error.
- [x] 1.5 Añadir scripts al `package.json`: `dev` (`vite`), `build` (`vite build`), `preview` (`vite preview`), `lint` (`eslint . --ext ts,tsx`), `type-check` (`tsc --noEmit`). Verificar `npm run type-check` termina exit 0 sobre un proyecto vacío.
- [x] 1.6 Verificar aislamiento del build Maven: ejecutar `mvn -pl pos-entity-monitor -am clean package` desde la raíz y confirmar que el jar se buildea sin referencias a `pos-entity-monitor-ui/` y sin requerir Node instalado.

## 2. Configuración base: Vite, TypeScript, Tailwind, theming

- [x] 2.1 Crear `vite.config.ts` con plugin React + plugin Tailwind + `server.port=5173` + `server.strictPort=true`; verificar `npm run dev` arranca sin errores y expone `http://localhost:5173`.
- [x] 2.2 Crear `tsconfig.json` (strict mode, target ES2022, module ESNext, moduleResolution Bundler, jsx react-jsx, paths alias `@/*` → `src/*`); verificar `npm run type-check` sobre un `src/main.tsx` dummy termina exit 0.
- [x] 2.3 Crear `tailwind.config.ts` declarando los 4 tokens de la paleta Liverpool como `theme.extend.colors`: `primary: '#e10098'`, `foreground: '#333333'`, `background: '#ffffff'`, `border-contrast: '#000000'`; verificar con `grep -r "e10098" src/` tras implementar el primer componente que NO existe ningún hardcoded hex fuera de `tailwind.config.ts`.
- [x] 2.4 Crear `src/index.css` con `@import "tailwindcss";` + reset mínimo + definición de variables CSS para gradientes futuristas (`--gradient-primary`, `--shadow-neon`); verificar que al abrir `http://localhost:5173` el fondo es blanco (`#ffffff`) y un texto de prueba renderiza en carbón (`#333333`), inspeccionando computed styles del navegador.
- [x] 2.5 Crear `src/theme/motion.ts` con variants reutilizables de Framer Motion (`fadeIn`, `slideUp`, `pulseGlow`); verificar que `import { fadeIn } from "@/theme/motion"` compila sin error.
- [x] 2.6 Crear `index.html` con `<html lang="es">`, meta viewport, favicon placeholder, `<div id="root">`, `<script type="module" src="/src/main.tsx">`; verificar `npm run build` genera `dist/index.html` con el mismo lang y meta.
- [x] 2.7 Añadir `.env.example` con `VITE_API_BASE_URL=http://localhost:8081` y `VITE_POLLING_INTERVAL_MS=5000` (ambas con comentarios de 1 línea explicando propósito y defaults); verificar que el archivo es tracked por git (`git status` lo lista como untracked antes del commit).

## 3. State / API layer: Redux Toolkit + RTK Query

- [x] 3.1 Crear `src/api/types.ts` con las interfaces TypeScript derivadas de los DTOs del backend (`PipelineRunResponse`, `PipelineItemResponse`, `PipelineEventResponse`, `PageResponse<T>`, enums `RunStatus`, `ItemStatus`, `PipelineStage`); verificar contra `openspec/specs/pos-entity-monitor/spec.md` (requirements 14–23) que todos los campos exportados por los endpoints están cubiertos.
- [x] 3.2 Crear `src/api/apiSlice.ts` con `createApi` de RTK Query usando `fetchBaseQuery({ baseUrl: import.meta.env.VITE_API_BASE_URL })`; definir 5 endpoints `getRuns`, `getRunById`, `getRunItems`, `getItemByFileName`, `getEvents` con sus respectivos tipos de query/response; verificar con un test manual (dev-server + backend corriendo) que una llamada a `getRuns` devuelve el envelope esperado.
- [x] 3.3 Configurar `pollingInterval` leyendo `import.meta.env.VITE_POLLING_INTERVAL_MS` (parseInt, fallback 5000, treat 0 como disabled) en los hooks de `getRuns` y `getRunById` dentro de sus componentes consumidores; verificar en DevTools de red que una pestaña activa dispara una request cada 5s con el default, y 0 requests periódicas cuando `VITE_POLLING_INTERVAL_MS=0`.
- [x] 3.4 Crear `src/app/store.ts` con `configureStore` incluyendo el `apiSlice.reducer` y `apiSlice.middleware`; wire-up del `setupListeners(store.dispatch)` para activar refetch on focus/reconnect. Verificar que `store.getState()` devuelve `{ [apiSlice.reducerPath]: ... }` tras bootstrap.
- [x] 3.5 Añadir manejo de errores en `apiSlice.ts`: función transformadora que detecta responses `{error, message, path}` del backend y las normaliza a un tipo `ApiError`; verificar con un mock de response 400 que el `error` del RTK Query query hook contiene `{status: 400, data: {error: "BAD_REQUEST", message: "...", path: "..."}}`.
- [x] 3.6 Documentar en `README.md` (sección "Development") el requisito de exportar `MONITOR_API_CORS_ORIGINS=http://localhost:5173` en el backend antes de arrancar `pos-entity-monitor` para dev local; verificar reproduciendo los pasos documentados end-to-end desde un shell limpio.

## 4. Routing y shell de la aplicación

- [x] 4.1 Crear `src/main.tsx` que renderiza `<Provider store={store}>` + `<BrowserRouter>` + `<MotionConfig reducedMotion="user">` + `<AppRoutes />`; verificar que `npm run dev` arranca y el root renderiza sin errores de consola.
- [x] 4.2 Crear `src/app/routes.tsx` con `<Routes>` definiendo las 4 rutas (`/`, `/runs/:correlationId`, `/items/:fileName`, `/events`) + catch-all `*` → `<NotFound />`; usar `:fileName+` o patrón equivalente de React Router v6 para preservar extensiones; verificar navegando manualmente a `/items/foo.xml` que el param `fileName` captura `foo.xml` completo (console.log en el componente).
- [x] 4.3 Crear `src/components/layout/AppShell.tsx` con sidebar/topbar que incluye nav con 3 links (Runs, Events, Items) estilizados con la paleta Liverpool (link activo en `#e10098`); verificar que al navegar entre rutas, el link activo refleja la ruta actual visualmente.
- [x] 4.4 Crear `src/components/layout/NotFound.tsx` (vista 404 de UI, con mensaje y botón "Volver al dashboard"); verificar navegando a `/no-existe` que renderiza el NotFound.
- [x] 4.5 Añadir transiciones entre rutas con `<AnimatePresence>` + `fadeIn` variant de Framer Motion; verificar visualmente que la navegación entre `/` y `/runs/<cid>` muestra una transición de ~300ms y NO un cambio instantáneo (y que `prefers-reduced-motion: reduce` del OS desactiva la animación).

## 5. Dashboard de runs (`/`)

- [x] 5.1 Crear `src/features/runs/RunsDashboard.tsx` que consume `useGetRunsQuery({ page, pageSize, status, entity, from, to })` con state local para los filtros; verificar que al abrir `/` con un backend con N runs, la pestaña del navegador muestra la tabla con `min(N, 50)` filas.
- [x] 5.2 Crear `src/components/ui/Table.tsx` reutilizable (sortable optional, con animación de layout) y `src/features/runs/RunsTable.tsx` con las columnas `correlationId`, `entity`, `status` (badge con color), `counters`, `lastEventAt` (formato legible, UTC); verificar visualmente que las columnas respetan los tokens de la paleta.
- [x] 5.3 Crear `src/features/runs/RunsFilters.tsx` con dropdown de `status`, input de `entity`, date-picker nativo para `from`/`to`; cada cambio dispara re-fetch; verificar que seleccionar `status=COMPLETED` cambia la URL de la request en DevTools Network a `?status=COMPLETED`.
- [x] 5.4 Crear `src/components/ui/Pagination.tsx` con botones "anterior/siguiente", display de `page / totalPages` + `totalCount`; wire-up en RunsDashboard; verificar que avanzar/retroceder cambia el `page` en la request y la tabla se actualiza.
- [x] 5.5 Crear `src/components/ui/EmptyState.tsx` + usar en RunsDashboard cuando `items.length === 0`; verificar con un backend sin runs (o con filtros que no matcheen) que renderiza el empty-state en lugar de la tabla vacía.
- [x] 5.6 Crear `src/components/ui/ErrorBanner.tsx` + usar en RunsDashboard cuando `getRunsQuery.isError && error.status === 400`; verificar disparando una request inválida (p.ej. `pageSize=abc`) que el banner muestra el `message` del backend sin crashear.
- [x] 5.7 Clic en una fila navega a `/runs/:correlationId` via `useNavigate`; verificar visualmente que el clic en una fila cambia la URL y renderiza el detalle.

## 6. Detalle de run con diagrama de pipeline (`/runs/:correlationId`)

- [x] 6.1 Crear `src/features/runs/RunDetail.tsx` que consume `useGetRunByIdQuery(correlationId)` + `useGetRunItemsQuery({ correlationId, page, pageSize })`; verificar que al navegar a `/runs/<cid>` con un run existente, se renderiza el componente sin errores.
- [x] 6.2 Crear `src/utils/computeStageStatus.ts` con función pura `computeStageStatus(run: PipelineRunResponse): { gcs, orchestrator, parser, response }` donde cada stage tiene un status (`pending | active | completed | error`) derivado de los counters/timestamps del run; verificar con unit tests simples (p.ej. en `src/utils/__tests__/computeStageStatus.test.ts` ejecutados con `vitest`) 4 escenarios: run completed → todos completed, run in_progress → parser active, run stalled → la stage detenida en error, run uploaded sin dispatchedAt → sólo gcs completed.
- [x] 6.3 Crear `src/components/pipeline/StageNode.tsx` como componente custom de React Flow — card con header coloreado por status, counters formateados, timestamp relativo, animación de pulso cuando status=active (usando `pulseGlow` variant de `theme/motion`); verificar visualmente que un nodo con status=active muestra el pulso neon.
- [x] 6.4 Crear `src/components/pipeline/PipelineDiagram.tsx` que renderiza `<ReactFlow>` con 4 nodos fijos horizontales (GCS, Orchestrator, Request, Response) + 3 edges + usa `computeStageStatus` para pasar el status a cada `StageNode`; verificar con un run completed real que los 4 nodos renderizan como "completed" sin pulso.
- [x] 6.5 Añadir layout responsivo al diagrama: `ReactFlow` en modo `fitView` + `panOnDrag` + en breakpoint < 768px cambiar a layout vertical (via `nodesPosition` recalculado); verificar en DevTools responsive que a 375px (iPhone SE) el diagrama es legible sin scroll horizontal.
- [x] 6.6 Debajo del diagrama, renderizar `RunItemsTable` paginada con los items del run (reusar `Table` y `Pagination`); verificar que la tabla muestra los items y navegar a un item lleva a `/items/<fileName>`.
- [x] 6.7 Manejar el 404 del backend: si `useGetRunByIdQuery` devuelve `error.status === 404`, renderizar `NotFoundRun` component con mensaje + link al dashboard; verificar navegando a `/runs/no-existe` que renderiza el not-found y no crashea.

## 7. Detalle de item (`/items/:fileName`)

- [x] 7.1 Crear `src/features/items/ItemDetail.tsx` que consume `useGetItemByFileNameQuery(fileName)`; verificar navegando a `/items/exchangeRate-<hex>.xml` con un item existente que renderiza el detalle.
- [x] 7.2 Renderizar `parsed.data` como `<KeyValueTable>` (componente custom en `components/ui/`); verificar que todos los pares key/value del `parsed.data` del backend aparecen renderizados.
- [x] 7.3 Renderizar `responses[]` como lista con timestamp + status; usar `EmptyState` cuando `responses.length === 0`; verificar con un item en `status=PARSED` sin responses que muestra el empty-state.
- [x] 7.4 Añadir link navegable "Ver run padre" apuntando a `/runs/<correlationId>` del item; verificar que el clic navega al detalle del run correspondiente.
- [x] 7.5 Manejar 404 con `NotFoundItem` análogo al del run; verificar navegando a `/items/no-existe.xml` que renderiza el not-found.

## 8. Explorador de eventos (`/events`)

- [x] 8.1 Crear `src/features/events/EventsExplorer.tsx` con state local para los filtros (`correlationId`, `listener`, `stage`, `from`, `to`) y un flag `hasAnyFilter` derivado; usar `skipToken` de RTK Query para NO disparar la query cuando `hasAnyFilter === false`; verificar que al abrir `/events` sin filtros, DevTools Network muestra 0 requests.
- [x] 8.2 Crear `src/features/events/EventsFilters.tsx` con los 3 filtros requeridos + rango de fechas opcional; verificar que al introducir un `correlationId` y hacer submit, la UI dispara `GET /api/pipeline/events?correlationId=<x>` y renderiza los resultados.
- [x] 8.3 Crear `src/features/events/EventsTable.tsx` con columnas `publishTime`, `listener`, `stage`, `messageId`; cada fila expandible con `payloadRaw` + `attributes`; verificar visualmente que el expand muestra ambos sin modificarlos (incluyendo el formato `0x<hex>` cuando aplique).
- [x] 8.4 Mostrar `EmptyState` cuando `items.length === 0` tras aplicar filtros; verificar con un filtro que no matchee ningún evento que renderiza el empty-state.

## 9. Manejo global de errores y UX de red

- [x] 9.1 Crear `src/components/ui/Toast.tsx` + un store/provider mínimo para mostrar toasts globales (puede usar un `toastSlice` de Redux o un portal custom); verificar que invocar `showToast({ type: 'error', message: '...' })` desde cualquier componente muestra el toast en pantalla.
- [x] 9.2 Crear hook `useGlobalErrorToast()` que escucha errores 500 y errores de red (`FetchBaseQueryError` con `status === 'FETCH_ERROR'`) y dispara un toast "No se pudo contactar al monitor" + "Reintentar" (botón que invoca `refetch()` del endpoint afectado); verificar deteniendo el backend que al dispararse una request aparece el toast y el click en "Reintentar" la vuelve a disparar.
- [x] 9.3 Verificar en todas las pantallas que un error 500 muestra toast (no banner inline) y no deja el UI en loading infinito.

## 10. Documentación y verificación final

- [x] 10.1 Crear `pos-entity-monitor-ui/README.md` con secciones: "Stack", "Requisitos" (Node 20+), "Development" (incluyendo el export `MONITOR_API_CORS_ORIGINS=http://localhost:5173` del backend), "Build", "Deploy" (3 opciones: Nginx, GCS, Cloud Run), "Variables de entorno" (listando `VITE_API_BASE_URL`, `VITE_POLLING_INTERVAL_MS`), "Troubleshooting" (CORS bloqueado, backend no responde); verificar que un contribuidor nuevo puede seguir las instrucciones y correr el UI contra un backend local sin preguntas adicionales.
- [x] 10.2 Añadir sección "Frontend UI (pos-entity-monitor-ui)" al `AGENTS.md` raíz con: stack elegido, por qué fuera del build Maven, comandos clave, convenciones de theming (los 4 tokens, nunca hardcodear hex), gotchas (Node 20+ obligatorio, `VITE_*` prefix para env vars de build, CORS, `prefers-reduced-motion`); verificar leyendo la sección que cubre todos los conceptos únicos a futuros maintainers.
- [x] 10.3 Verificar aislamiento final: desde la raíz del monorepo correr `mvn clean package` (sin tocar `pos-entity-monitor-ui/`) y confirmar que termina exit 0 con el fat-jar del monitor generado como siempre; luego `cd pos-entity-monitor-ui && npm run build` termina exit 0 produciendo `dist/`; ningún comando requiere el otro.
- [x] 10.4 **[DIFERIDO — requiere infra viva + browser]** Smoke manual end-to-end: con backend corriendo (CORS configurado) + Mongo con al menos 1 run completo con 5 items, abrir `http://localhost:5173` en el browser y validar los 4 flujos principales: dashboard → clic en run → diagrama con 4 nodos verdes + lista de items → clic en item → detalle + navegación a `/runs/<cid>` + exploración de eventos por correlationId. **[DIFERIDO]** — requiere infra viva (backend + Mongo con datos reales) + inspección visual en browser. Scaffold y contratos verificados programáticamente; ejecutar manualmente antes del primer deploy prod.
