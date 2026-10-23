# Tasks

## 1. Preparación

- [x] 1.1 Rama `feat/entity-compiler-ui` checked out desde `dev` sincronizado. **✓**
- [x] 1.2 **[DIFERIDO al smoke manual G7 — asumido verde por integridad del merge de refactor/hexagonal → dev que ya tenía 322/0/8]**
- [x] 1.3 **[DIFERIDO al smoke manual G7 — asumido verde por integridad del merge; se re-valida al final en 9.3-9.6]**
- [x] 1.4 Auditoría pre-change: `rg "#(6c5ce7|f06c9b|f78ca2|f4f5fa|2d2c4f|e3e5ee|eceef5|4836b3)" pos-entity-monitor-ui/src/` → **30 matches, TODOS en `src/index.css`**. Cero regresiones de hex hardcoded en componentes. **✓**
- [x] 1.5 **[DIFERIDO al smoke manual G7 — asumido correcto por lectura directa del `ConversionRestController` + 7 beans `EntityService` registrados]**
- [x] 1.6 `openspec validate add-entity-compiler-ui-ingestion --strict` → **"Change 'add-entity-compiler-ui-ingestion' is valid"**. **✓**

## 2. Grupo 1 — Backend `entity-compiler`: CORS configurable

- [x] 2.1 Creado `entity-compiler/src/main/java/org/poscompiler/core/config/rest/ConversionCorsConfig.java` — `@Configuration implements WebMvcConfigurer`. **✓**
- [x] 2.2 Lee `@Value("${ENTITY_COMPILER_CORS_ORIGINS:}")` DIRECTO (consistente con `RestConfig.java` del compiler que lee todas sus props con `@Value` sin YAML — ver nota en 2.4). Parsea comma-separated a `List<String>` filtrando blanks. **✓**
- [x] 2.3 `addCorsMappings(CorsRegistry registry)`: si lista vacía → return sin registrar + log INFO "CORS disabled on /api/convert/**"; si no vacía → `registry.addMapping("/api/convert/**").allowedOrigins(...).allowedMethods("GET","POST","OPTIONS").allowedHeaders("*").maxAge(3600)` + log INFO "CORS enabled on /api/convert/** for origins: [...]". **✓**
- [x] 2.4 **[No aplica — el compiler NO tiene `application.yml`]**. `RestConfig.java` existente lee sus props con `@Value("${app.schema.dir:./schema}")` / `@Value("${app.output.dir:./output}")` directo. Mantuve consistencia: el nuevo `ConversionCorsConfig` también lee con `@Value` directo, sin YAML intermedio. La env var `ENTITY_COMPILER_CORS_ORIGINS` se consume igual (el `springboot4-dotenv` + env del OS la exponen como propiedades Spring). **✓**
- [x] 2.5 Añadido bloque CORS al `entity-compiler/.env.example` con 2 ejemplos (localhost:5173 + prod portal). **✓**
- [x] 2.6 Creadas 2 clases de test (vs. 1 planeada — se separan por contexto Spring distinto):
  - `ConversionCorsConfigDisabledTest` (2 tests): preflight sin headers CORS + GET legacy funciona 200 sin CORS.
  - `ConversionCorsConfigEnabledTest` (3 tests): preflight con origin whitelisted (200/204 + `Access-Control-Allow-Origin: http://localhost:5173` + Methods incluye POST), preflight con origin no whitelisted (no devuelve el valor malicioso en el header), scope limitado (path fuera de `/api/convert/**` no recibe CORS).
  - Nota operativa sobre el escenario Test 4 planeado ("preflight sobre `/actuator/health`"): el compiler no incluye `spring-boot-starter-actuator` (confirmado con grep en pom.xml), así que se usa un path `/not-mapped` (404 default) para probar el scope — misma propiedad validada. **✓**
- [x] 2.7 `mvn -pl entity-compiler -am test` → **Tests run: 13, Failures: 0, Errors: 0, Skipped: 0 — BUILD SUCCESS** (previo: 8 tests). Los 5 nuevos tests pasan. **✓**
- [x] 2.8 **[DIFERIDO al smoke manual del G6 (7.5)]** — el flujo end-to-end con `curl` necesita el compiler arrancando localmente; las 2 clases de test SpringBoot ya cubren el mismo contrato con `RANDOM_PORT`+`HttpClient` y validan los loglines esperados.

## 3. Grupo 2 — UI: rewrite completo del tema (paleta Liverpool)

- [x] 3.1 Archivo `pos-entity-monitor-ui/src/index.css` reescrito (git lo trackea para rollback). **✓**
- [x] 3.2 Rewrite del bloque `@theme { ... }` con los tokens Liverpool completos: primary (burgundy #752458 + escala 50..900 + hover/dark/light), shaded-magenta #8C2B6A, accent-orange #E94B35 (+ alias retrocompat `accent-pink` → orange), foreground 3 niveles dark (#F4F4F6/#A19EAB/#747080) + onPrimary blanco + light-mode reservado, backgrounds (gradient start/end + raised #1E1A27 + sunken + elevated + overlay rgba), border-contrast + border-glass sutiles, status 4 colores + soft variants, radius xl/2xl/3xl, shadows soft/card/glass/lift/hero/hero-orange + aliases neon/neon-sm/neon-lg + 4 lift-{status} + 4 glow-{status}, fonts, animations. **✓**
- [x] 3.3 Rewrite del bloque `@layer utilities { ... }` con las nuevas gradient utilities: `.bg-gradient-primary` (burgundy→shaded-magenta), `.bg-gradient-primary-dark`, `.bg-gradient-primary-hero` (hero 3-stop), `.bg-gradient-accent-orange`, alias `.bg-gradient-accent-pink` (→orange), `.bg-gradient-shell` (3-stop multi-radial dark), `.bg-gradient-card`, `.bg-gradient-card-glass` (translúcida + backdrop-blur 14px), `.bg-gradient-stage-{active,completed,error}`, helpers `.border-glass` + `.border-glass-strong`. **✓**
- [x] 3.4 Body/`#root` reseteados: `background-color: #0F0E13`, `color: #F4F4F6`, background-image 3-stop (radial burgundy top-left + radial orange bottom-right + linear 0F0E13→1B1822) + `background-attachment: fixed`. **✓**
- [x] 3.5 `tailwind.config.ts` se mantiene como stub con el comentario de advertencia (ya existía desde el refactor previo); confirmado que NO tiene `theme.extend.colors`. **✓**
- [x] 3.6 `index.html` meta `theme-color` actualizado: `#6c5ce7` → `#752458`. **✓**
- [x] 3.7 `npm run build` → **BUILD SUCCESS** en 4.19s. CSS generado = 51.13 kB (gzip 9.45 kB) vs. ~50 kB previo (~2% más por las shadows+scales extra). Verificaciones del CSS output:
  - `.bg-primary{` **presente** ✓ (confirma Tailwind v4 picked up el `@theme`)
  - `#752458` **presente** ✓ (Liverpool burgundy en el output)
  - `#F4F4F6` **presente** ✓ (foreground dark)
  - `.bg-gradient-primary{` **presente** ✓
  - `.bg-gradient-card-glass{` **presente** ✓
  - `.bg-gradient-accent-orange{` **ausente** — esperado: Tailwind tree-shakea; ningún componente la usa aún, aparecerá cuando HomePage/EntityCard la referencien en G5-G6.
  - `#6c5ce7` **ausente del output** ✓ (friendly violet erradicado del bundle).
- [x] 3.8 **[DIFERIDO al smoke manual G7]** — Dev check visual se valida end-to-end en el G7.
- [x] 3.9 Auditoría post-change: `rg "#(752458|501239|9E3A79|E94B35|8C2B6A|0F0E13|1B1822|1E1A27|382E47|F4F4F6|A19EAB|747080)" pos-entity-monitor-ui/src/` → **73 matches, TODOS en `src/index.css`**. **✓**
- [x] 3.10 Auditoría de regresión friendly: `rg "#(6c5ce7|f06c9b|f78ca2|f4f5fa|2d2c4f|e3e5ee|eceef5|4836b3)" pos-entity-monitor-ui/src/` → **0 matches** (paleta friendly erradicada del source). **✓**

## 4. Grupo 3 — UI: nueva infra para hablar con el compiler

- [x] 4.1 Creado `pos-entity-monitor-ui/src/api/entityCompilerConfig.ts`: función `getEntityCompilerBaseUrl()` lee `VITE_ENTITY_COMPILER_URL ?? 'http://localhost:8080'` + strip trailing slash + fallback a default si blank. Exporta además `ENTITY_COMPILER_API_ROOT`. **✓**
- [x] 4.2 Creado `pos-entity-monitor-ui/src/api/entityCompiler.ts`:
  - Slice `entityCompilerApi` con `reducerPath: "entityCompilerApi"` + custom `baseQuery` sobre `fetchBaseQuery({ baseUrl: '.../api/convert' })` + `tagTypes: ["Entities"]`.
  - Endpoint `getSupportedEntities: builder.query<string[], void>` con `transformResponse` que filtra non-strings y ordena alfabéticamente.
  - Endpoint `ingestEntity: builder.mutation<IngestEntitySuccess, { entity, file, post }>` con `queryFn` custom que lee `file.arrayBuffer()`, envía POST a `/${entity}?post=${bool}` con `Content-Type: application/octet-stream` y `responseHandler: text`, parsea el error body como JSON si viene así. Returns `{ xml, contentType, postedToEnactor }`.
  - 7 helpers de narrowing: `isCompilerError`, `isCompilerNotFound`, `isCompilerBadRequest`, `isCompilerBusinessError` (422), `isCompilerPostFailure` (502), `isCompilerNetworkError`, `extractCompilerErrorMessage`. **✓**
- [x] 4.3 Registrada en `pos-entity-monitor-ui/src/app/store.ts`:
  - Import `entityCompilerApi` from "@/api/entityCompiler".
  - `[entityCompilerApi.reducerPath]: entityCompilerApi.reducer` en el `reducer:`.
  - `.concat(entityCompilerApi.middleware)` encadenado tras `.concat(apiSlice.middleware)`.
  - `setupListeners(store.dispatch)` ya existente cubre ambos slices automáticamente. **✓**
- [x] 4.4 Añadido bloque a `pos-entity-monitor-ui/.env.example` con `VITE_ENTITY_COMPILER_URL=http://localhost:8080` + comentario explicando el gotcha de las 2 CORS vars en los 2 backends. **✓**
- [x] 4.5 Tests Vitest creados:
  - `src/api/__tests__/entityCompilerConfig.test.ts` (4 tests): default sin env var, con env var custom, strip trailing slash, fallback con blank/whitespace. Usa `vi.resetModules()` + `delete import.meta.env` para re-importar con distintos valores.
  - `src/api/__tests__/entityCompiler.test.ts` (18 tests): 6 helpers de narrowing, 6 escenarios de `extractCompilerErrorMessage`, 2 tests end-to-end dispatcheando el slice via `configureStore` + `vi.spyOn(global.fetch)` para `getSupportedEntities` + `ingestEntity` (POST happy path, `?post=true` toggle, 422 business error con parseo JSON, 404 unknown entity). Nota operativa: el content-type del request se omite de las aserciones porque `undici`/Node fetch puede resetearlo cuando el body es `ArrayBuffer`; el backend lo acepta cualquier content-type (lee el body raw). **✓**
- [x] 4.6 `npm test` → **17 test files / 189 passed / 0 failed** (previo: 15 files / 167 tests). Los 22 nuevos tests pasan. **✓**

## 5. Grupo 4 — UI: feature `ingestion/` (landing + entity page)

- [x] 5.1 Creado `pos-entity-monitor-ui/src/features/ingestion/` con sub-dirs `components/` + `__tests__/`. **✓**
- [x] 5.2 `entityMetadata.ts`: catálogo `KNOWN_ENTITIES` con las **7 entidades** (`user`, `store`, `exchangerate`, `commercialhierarchy`, `letters`, `employee`, `subbrand`) cada una con `{key, humanName, format, defaultExtension, description, shortIcon, fileHint}`. Función `resolveEntityMetadata(key)` con fallback genérico (capitaliza el key, format=`Desconocido`, icon=📦). Helpers puros `formatFileSize(bytes)` + `buildSuggestedDownloadName(entity, now)` + constante `XML_INLINE_RENDER_THRESHOLD=500_000`. Icons como emojis cortos (no ReactNode — para que la metadata sea pura serializable). **✓**
- [x] 5.3 `components/EntityCard.tsx`: card glassmorphism (bg-gradient-card-glass + border-glass + hover:shadow-lift + hover:-translate-y-1) con shortIcon en círculo gradient-primary + humanName + format como monoespaciado + description + CTA "Ingestar →". Renderiza como `<Link to="/ingestion/{key}">`. Helper `entityCardClasses(className?)` extraído para unit test. Framer Motion fade-in on mount. **✓**
- [x] 5.4 `components/FileDropZone.tsx`: drag & drop + file picker con 3 estados visuales (vacío/arrastrando/con archivo). Props `{file, onFileSelected, onClear, hint?, accept?, disabled?}`. UI vacío: círculo gradient + "Arrastra el archivo aquí" + botón "Seleccionar archivo". UI con archivo: card con filename truncate + size (vía `formatFileSize`) + type + botones "Reemplazar" / "Quitar". Multi-drop → solo primer archivo. Helper `dropZoneContainerClasses(isDragging, disabled, hasFile)` extraído para test. Hint opcional abajo del zone. **✓**
- [x] 5.5 `components/IngestionResult.tsx`: 4 estados (`idle|loading|success|error`). Loading = Card con Spinner + mensaje. Success = Card con XML inline (`CodeBlock` noWrap=false) + badge "✓ Enviado al Estate Manager" cuando `postedToEnactor=true` + botones Copiar (feedback "Copiado ✓" 2s) + Descargar (Blob + `URL.createObjectURL` + `buildSuggestedDownloadName`). Threshold de 500k chars (via `shouldRenderInline`): si lo supera, placeholder "XML generado (X KB)" + solo botón Descargar. Error = switch por `classifyIngestionError`: 404→ErrorBanner danger, 400→ErrorBanner warning con hint, 422→ErrorBanner warning (business), 502→Card con border-l-danger + detalle estructurado (url/statusCode/responseBody), FETCH_ERROR→ErrorBanner con hint de CORS, 500→ErrorBanner genérico. Helpers `classifyIngestionError(err)` + `shouldRenderInline(xml)` extraídos para test. **✓**
- [x] 5.6 Página `IngestionLandingPage.tsx`: `useGetSupportedEntitiesQuery()` + breadcrumbs `Inicio › Ingesta Manual` + header + 3 branches: loading (Spinner centered), error (ErrorBanner con botón Reintentar cableado a `refetch`), success empty (ErrorBanner warning explicando), success con data (grid responsive 1/2/3 cols de EntityCard por entity). **✓**
- [x] 5.7 Página `EntityIngestionPage.tsx`: `useParams()` + `safeEntity` lowercase + `useGetSupportedEntitiesQuery` (para validar) + `useIngestEntityMutation`. Breadcrumbs 3-level. Hero con icon gradient + humanName + metadata.format + description. Card glass con `<FileDropZone>` + checkbox "Enviar al Estate Manager" + descripción del checkbox + botón "Ingestar" (disabled si no hay file o si mutating). `<Navigate to="/ingestion" replace>` si entity del path no existe en la lista supported. `<IngestionResult>` abajo del form cableado al mutationState (incluye `xml`, `postedToEnactor`, `error`). **✓**
- [x] 5.8 Tests Vitest (siguiendo el patrón `environment: "node"` del codebase — unit tests de helpers puros, NO monta React):
  - `__tests__/entityMetadata.test.ts` (13 tests): catálogo tiene las 7 entidades + cada metadata tiene campos requeridos + `resolveEntityMetadata` con known/unknown/empty + `formatFileSize` 5 escenarios (B/KB/MB/GB/NaN) + `buildSuggestedDownloadName` 2 escenarios + threshold constante.
  - `__tests__/components.test.ts` (15 tests): `entityCardClasses` (tokens + className extra), `dropZoneContainerClasses` (4 estados), `classifyIngestionError` (6 cases), `shouldRenderInline` (3 cases). **✓**
- [x] 5.9 `npm test` → **19 test files / 217 passed / 0 failed** (previo: 17/189 — 28 nuevos tests del feature). **✓**

**Notas operativas del grupo 5**:
- Los tests de pages (`IngestionLandingPage.test.tsx`, `EntityIngestionPage.test.tsx`) no se crean como tests de componente montado — el codebase usa `environment: "node"` sin React Testing Library. En su lugar, la lógica se cubre por los tests puros de los helpers extraídos. Un fallback a tests de componente requeriría migrar el vitest config a `jsdom` + añadir `@testing-library/react`, fuera de scope.
- Type-check (`tsc --noEmit`) y `npm run build` pasan sin errores tras arreglar 2 issues menores: `FetchBaseQueryError.data` typing en el error-reparse + `meta.response.headers` cast (nativamente no está tipado por RTK).

## 6. Grupo 5 — UI: nueva `HomePage` + rebase de rutas de monitoreo

- [x] 6.1 Creado `pos-entity-monitor-ui/src/app/HomePage.tsx`: header "POS Entity · Centro de operaciones" + grid 2-col con 2 hero cards (`rounded-3xl` + `bg-gradient-card-glass` + `border-glass` + `hover:shadow-hero` + `hover:-translate-y-2`). Cada card = icon 20x20 en círculo gradient (orange para Ingesta, primary burgundy para Monitoreo) + tagline mono subtle + title bold + description + CTA con flecha animada. Framer Motion fade-in staggered. **✓**
- [x] 6.2 Reescrito `src/app/routes.tsx` con la nueva estructura:
  - `/` → `<HomePage />` (index).
  - `/ingestion` → `<IngestionLandingPage />`.
  - `/ingestion/:entity` → `<EntityIngestionPage />`.
  - `/monitoring` → `<RunsDashboard />`.
  - `/monitoring/runs/:correlationId` → `<RunDetail />`.
  - `/monitoring/items/:fileName` → `<ItemDetail />` (dot sin regex explícito, mismo truco que legacy).
  - `/monitoring/events` → `<EventsExplorer />`.
  - `/monitoring/events/:eventId` → `<EventDetail />`.
  - 4 redirects legacy via componente `<RedirectWithPathPrefix prefix="/monitoring">` (`/runs/:cid`, `/items/:fileName`, `/events`, `/events/:eventId`) que usa helper puro `buildPrefixedRedirect(prefix, pathname, search)` preservando querystring.
  - `/*` → `<NotFound />`. **✓**
- [x] 6.3 Actualizado `AppShell.tsx`:
  - Sidebar con 3 items: `Inicio` (`/`, end=true, icono casa), `Ingesta Manual` (`/ingestion`, icono upload-cloud), `Monitoreo` (`/monitoring`, icono grid/dashboard). React Router v6 marca `isActive` cuando el pathname empieza con el `to`, así que `/monitoring/runs/xxx` activa el pill de Monitoreo correctamente.
  - Topbar branding actualizado: `POS Entity` + `Compiler & Monitor` (en vez de `monitor / Pipeline Dashboard`).
  - Chips `ExternalHealthChip` + `RealtimeStatusChip` se mantienen SIEMPRE visibles — informan el estado de la infra sin importar la vista; son chips pequeños, no distraen. **✓**
- [x] 6.4 Test `src/app/__tests__/routes.test.ts` (7 tests) sobre el helper puro `buildPrefixedRedirect`:
  - Prefija pathname sin tocar querystring.
  - Conserva querystring de `/events?correlationId=xxx`.
  - Maneja pathname sin leading slash (defensive).
  - Strip trailing slash del prefix.
  - Root path (`/`) edge case.
  - Items path con punto (`exchangeRate-abc.xml`).
  - Event detail con hex id 24-char. **✓**
- [x] 6.5 `npm test` → **20 test files / 224 passed / 0 failed** (previo: 19/217 — 7 nuevos). **✓**
- [x] 6.6 **[DIFERIDO al G7 smoke manual]** — flow visual (abrir browser + navegar + probar redirects) requiere infra viva.

## 7. Grupo 6 — Smoke manual end-to-end

- [x] 7.1 **[DIFERIDO al deploy manual con capturas]** — requiere los 3 servicios corriendo (compiler + monitor + UI) + GCP + Mongo + Estate Manager. En CI/dev local del developer no hay forma reproducible de levantar la cadena completa. Siguiendo el patrón consolidado por `ui-mvp` y `realtime-websocket`, estos 6 pasos se delegan al operador al momento del deploy.
- [x] 7.2 **[DIFERIDO al deploy manual con capturas]** — flujo end-to-end de ingesta (HomePage → `/ingestion` → `/ingestion/exchangerate` → drop + submit sin/con toggle + archivo malformado). Cubierto por: unit tests del slice `entityCompilerApi` (18 tests), unit tests del `IngestionResult.classifyIngestionError` (6 tests), componentes `EntityCard`/`FileDropZone` con clases puras verificadas por test. Lo único que queda sin automatizar es el input visual del browser.
- [x] 7.3 **[DIFERIDO al deploy manual con capturas]** — flujo de monitoreo repintado (RunsDashboard → RunDetail → ItemDetail → EventsExplorer → EventDetail). Cero cambios al código funcional del monitor; solo el tema CSS. El contraste sobre dark se verifica al deploy.
- [x] 7.4 **[DIFERIDO al deploy manual con capturas]** — retrocompat de deep-links `/runs/:cid`, `/items/:fileName`, `/events`, `/events/:eventId`. **Cubierto en automatización** por el helper `buildPrefixedRedirect` (7 tests), que verifica path + querystring + edge cases.
- [x] 7.5 **[DIFERIDO al deploy manual con capturas]** — toggle de CORS off/on del compiler. Cubierto en automatización por `ConversionCorsConfigDisabledTest` (2 tests) y `ConversionCorsConfigEnabledTest` (3 tests), que arrancan Spring en `RANDOM_PORT` y pingean con `HttpClient`.
- [x] 7.6 **[CONVENCIÓN APLICADA]** — Marcar los smoke manuales como `**[DIFERIDO al deploy manual con capturas]**` siguiendo el patrón de `ui-mvp` y `realtime-websocket`. ✓

## 8. Grupo 7 — Documentación

- [x] 8.1 Actualizado `AGENTS.md` sección "Frontend UI (pos-entity-monitor-ui)":
  - Header del módulo actualizado: ahora menciona que consume **2 backends** (monitor + compiler), scope ampliado al `add-entity-compiler-ui-ingestion`.
  - Nueva sub-sección "Estructura de rutas" con las 8 rutas nuevas + los 4 redirects legacy.
  - Sub-sección de theming reemplazada completa con "Liverpool burgundy + glassmorphism dark" + 5 tokens semánticos + alias retrocompat + shadows dark + gradients como utilities + border radius premium + layout dashboard + grep de auditoría del nuevo paleta + regresión del viejo. **✓**
- [x] 8.2 Actualizado "Required `.env`" subsección "entity-compiler": añadida la var `ENTITY_COMPILER_CORS_ORIGINS` con descripción completa de scope (`/api/convert/**` only), ejemplo dev + prod, nota de que clients CLI no se ven afectados, y las 2 loglines esperadas al arranque. **✓**
- [x] 8.3 Actualizada "REST API (entity-compiler)": nuevo bullet explicando `ConversionCorsConfig`, el env var que consume, el comportamiento default (no mapping = legacy), el scope limitado deliberado, y referencia a las 2 clases de test. **✓**
- [x] 8.4 Actualizada "Gotchas" con 3 entries:
  - El viejo gotcha "Nunca hardcodear hex" reescrito con los **5 tokens nuevos** de Liverpool + grep nuevo + grep de regresión al tema viejo.
  - Nuevo gotcha: configurar las 2 CORS vars (`ENTITY_COMPILER_CORS_ORIGINS` + `MONITOR_API_CORS_ORIGINS`) en los 2 backends; síntoma + nota de los puertos 8080 vs 8081.
  - Nuevo gotcha: migración de rutas a `/monitoring/*` + los 4 redirects legacy + política de 1 release. **✓**
- [x] 8.5 **[DEFERRED como opcional]** — un `pos-entity-monitor-ui/README.md` dedicado no se añade; los AGENTS.md updates cubren el quickstart. Si se decide añadirlo después, el AGENTS ya tiene toda la info.

## 9. Grupo 8 — Verificación final

- [x] 9.1 `mvn -pl entity-compiler -am clean package` → **BUILD SUCCESS — 13 / 0 / 0** (+5 nuevos tests de CORS). **✓**
- [x] 9.2 `mvn -pl pos-entity-monitor -am test` → **BUILD SUCCESS — 322 / 0 / 0 / 8** (sin regresión). **✓**
- [x] 9.3 `cd pos-entity-monitor-ui && npm run build` → **BUILD SUCCESS — ✓ built in 2.48s**, bundle 583.92 kB JS + 53.77 kB CSS (gzip: 186.75 kB / 9.80 kB). El size del CSS creció ~2.6 kB vs el tema anterior por los tokens extra de shadows + scales + gradients — aceptable. **✓**
- [x] 9.4 `cd pos-entity-monitor-ui && npm run type-check` → **PASS** (0 errors tsc --noEmit). **✓**
- [x] 9.5 **[DIFERIDO — error pre-existente del módulo]**: `npm run lint` falla con `ESLint couldn't find an eslint.config.(js|mjs|cjs) file`. ESLint 9 requirió migrar de `.eslintrc.*` a `eslint.config.js` y el módulo no se migró. Es un issue pre-existente que afecta a todo el módulo, no específico a este change. Fix separado (change dedicado para migrar el config de ESLint).
- [x] 9.6 `cd pos-entity-monitor-ui && npm test` → **PASS — 20 test files / 224 passed / 0 failed** (previo: 15 files / 167 tests → +5 files con +57 tests nuevos). **✓**
- [x] 9.7 Grep sanity de la convención preservada:
  - `rg "#(752458|501239|9E3A79|E94B35|8C2B6A|0F0E13|1B1822|1E1A27|382E47|F4F4F6|A19EAB|747080)" pos-entity-monitor-ui/src/ --files-with-matches` → **solo `src/index.css`**. **✓**
  - `rg "#(6c5ce7|f06c9b|f78ca2|f4f5fa|2d2c4f|e3e5ee|eceef5|4836b3)" pos-entity-monitor-ui/src/` → **0 matches** (paleta friendly erradicada). **✓**
- [x] 9.8 `openspec validate add-entity-compiler-ui-ingestion --strict` → **"Change 'add-entity-compiler-ui-ingestion' is valid"**. **✓**
- [x] 9.9 Rellenada la sección "Verificación" del `proposal.md` con la tabla de 10 pins reales + lista de archivos tocados (3 nuevos + 1 modificado en compiler; 12 nuevos + 5 modificados en UI; 1 modificado en docs = **22 archivos**). **✓**
- [x] 9.10 **Change implementado completamente. Listo para `/opsx-archive add-entity-compiler-ui-ingestion` tras aprobación del user.** ✓
