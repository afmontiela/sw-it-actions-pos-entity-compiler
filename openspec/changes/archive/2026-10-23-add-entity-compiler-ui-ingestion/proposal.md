# Proposal

## Why

Hoy el `entity-compiler` expone su funcionalidad por 2 canales: (1) CLI (`java -jar ... -Dentity=<X> <in> <xsd> <out>`) y (2) REST (`GET /api/convert` + `POST /api/convert/{entity}` en `:8080`). Ambos requieren usar un REST client o la terminal — no hay interfaz humana. El operador que necesita subir un XML de `exchangerate` o `letters` tiene que:

1. Localizar el archivo CSV/DAT de input.
2. Abrir Postman/Insomnia/`curl`.
3. Recordar el nombre exacto de la entidad (`exchangerate` vs. `exchangeRate` vs. `exchange-rate`).
4. Hacer el POST con `Content-Type: text/plain` + `--data-binary @file`.
5. Opcionalmente añadir `?post=true` para disparar el POST a Enactor.
6. Inspeccionar la respuesta XML en el REST client y descargarla si quiere archivarla.

Para operadores no técnicos del equipo retail, el flujo es inviable. Las ingestas manuales son necesarias cuando: (a) un archivo falló en el pipeline Pub/Sub y hay que re-ingestarlo manualmente, (b) hay un fix de datos puntual que no justifica subir a GCS, (c) un ambiente de dev/QA necesita cargar fixtures sin pasar por GCS Pub/Sub real.

Al mismo tiempo, el `pos-entity-monitor-ui` existente cubre el **monitoreo** pero no la **ingesta**. Son 2 flujos distintos del mismo dominio (configuración POS en Enactor) y tiene sentido unificarlos en un solo portal con 2 secciones diferenciadas.

Este change añade:
- **Una nueva sección en el UI** (`/ingestion`) con una card por entidad soportada, cada una con un formulario simple de file-upload que llama directo al compiler.
- **Una página root** (`/`) con 2 cards hero que llevan a cada sección (Ingesta Manual + Monitoreo).
- **Un rediseño completo del tema visual** con la paleta Liverpool burgundy (`#752458`) + glassmorphism dark, reemplazando el actual "friendly violet dashboard" para alinear con la identidad de marca Liverpool.
- **CORS allow-list configurable en el entity-compiler** para que el UI (origin distinto, `:5173` dev / dominio prod) pueda llamar directo al endpoint `:8080` sin bloqueos del browser.

Scope deliberadamente conservador: solo file-upload (drag & drop + validación básica de extensión), no formularios manuales por entidad (follow-up). Fire-and-forget: no se persiste historial de ingestas manuales en Mongo. El operador ve el XML generado inline + lo puede descargar + opcionalmente dispara el POST a Enactor con un toggle.

## What Changes

**1. Nueva ruta raíz `/` → `HomePage` con 2 cards hero**

Hoy `/` redirige al `RunsDashboard`. Pasará a renderizar una página con 2 cards grandes estilo "portal":
- **Card "Ingesta Manual"** → `/ingestion`. Icono + descripción breve + CTA.
- **Card "Monitoreo"** → `/monitoring`. Icono + descripción + CTA.

Las rutas actuales del monitor (`/`, `/runs/:cid`, `/items/:fileName`, `/events`, `/events/:eventId`) se rebasean bajo `/monitoring/*`:
- `/` → `HomePage` (nuevo)
- `/monitoring` → `RunsDashboard` (renombrado desde `/`)
- `/monitoring/runs/:cid` → `RunDetail`
- `/monitoring/items/:fileName` → `ItemDetail`
- `/monitoring/events` → `EventsExplorer`
- `/monitoring/events/:eventId` → `EventDetail`

Un redirect from `/runs/:cid` → `/monitoring/runs/:cid` (y similares) mantiene retrocompatibilidad de deep-links durante al menos 1 release.

**2. Nueva sección `/ingestion` — listado de entidades**

Nueva vista `IngestionLandingPage`:
- Al montar, dispatch de `useGetSupportedEntitiesQuery()` → `GET http://<compiler>/api/convert` → devuelve `Set<String>` (hoy 7 entradas: `user`, `store`, `exchangerate`, `commercialhierarchy`, `letters`, `employee`, `subbrand` — descubierto en runtime, no hardcoded).
- Renderiza una card por entidad. Cada card tiene: nombre de la entidad, formato esperado (CSV / DAT / TXT), un ícono visual, y un CTA "Ingestar".
- La card lleva a `/ingestion/{entity}`.
- Si el compiler no responde (red caída, servicio apagado), muestra un `ErrorBanner` + botón "Reintentar" via el patrón `useGlobalErrorToast` ya existente.

**3. Nueva vista `/ingestion/{entity}` — formulario de ingesta por entidad**

Nueva vista `EntityIngestionPage`:
- Breadcrumbs: `Inicio › Ingesta Manual › <Entidad>`.
- **Zona de drop + file picker**: acepta archivo (sin restricción estricta de extensión en MVP; validación es cosmética — el backend es la source of truth). Al soltar un archivo, muestra nombre + tamaño + extensión + un botón "Reemplazar".
- **Toggle "Enviar al Estate Manager después de generar"**: checkbox default-off. Si está `on`, el POST al compiler incluye `?post=true` y el UI muestra el status del upstream.
- **Botón "Ingestar"**: dispatch `useIngestEntityMutation({ entity, file, post })` → `POST http://<compiler>/api/convert/{entity}?post=<bool>` con `Content-Type: application/octet-stream` + body = `ArrayBuffer` del archivo.
- **Zona de resultado** (post-request):
  - **Éxito (200 OK, body = XML string)**: muestra el XML con `CodeBlock` + botón "Copiar" + botón "Descargar `.xml`". Si `?post=true` fue true, muestra badge "✓ Enviado al Estate Manager" (status del upstream se infiere del 200 OK; si falló, backend devuelve 502).
  - **422 Unprocessable Entity** (datos inválidos — `InvalidUserDataException` / `InvalidCsvFileException`): muestra el mensaje de error en un banner tipo "warning" ("Los datos del archivo no son válidos: ...").
  - **502 Bad Gateway** (POST a Enactor falló): muestra el JSON de error devuelto por el compiler (`{error, message, url, statusCode, responseBody, cause, detail}`) formateado en un card tipo "danger".
  - **404 Not Found** (entidad desconocida): no debería pasar si el UI listó la entidad por GET /api/convert, pero manejar defensivamente con un redirect a `/ingestion`.
  - **500 / network error**: Toast global via el patrón existente + botón "Reintentar".
- **El UI nunca procesa el XML del lado del cliente** — se trata como string opaco (byte-exact lo que devuelve el compiler).

**4. Rediseño completo del tema visual — paleta Liverpool burgundy + glassmorphism dark**

Reemplaza el tema actual "friendly dashboard" (`primary` `#6c5ce7`, `background` `#f4f5fa`, `accent-pink` `#f06c9b`) con la paleta Liverpool definida en `paleta_colores.md`:

- **Colores de marca**:
  - `primary` `#752458` (Liverpool Burgundy — identidad primaria, CTAs, sidebar activo)
  - `primary-dark` `#501239` (estados pressed/hover sombreados)
  - `primary-light` `#9E3A79` (resaltados, bordes activos)
  - `accent-orange` `#E94B35` (CTAs secundarios, acentos)
  - `shaded-magenta` `#8C2B6A` (gradientes, tonos medios)
- **Fondos (glassmorphism dark)**:
  - `background-gradient-start` `#0F0E13` + `background-gradient-end` `#1B1822` (fondo general con gradiente)
  - `surface` `#1E1A27` (cards)
  - `surface-border` `#382E47` (bordes translúcidos tipo cristal)
  - Backdrop-blur + opacidad reducida en elementos tipo card para efecto glassmorphism
- **Status (adaptados al dark theme)**:
  - `success` `#34C759`, `warning` `#FF9F0A`, `danger` `#FF453A`, `info` `#0A84FF`
- **Tipografía**:
  - `text-primary` `#F4F4F6` (texto principal sobre dark)
  - `text-secondary` `#A19EAB` (descripciones, labels)
  - `text-muted` `#747080` (hints, deshabilitados)

**Aplicación**: Todas las vistas existentes del monitor (`AppShell`, `RunsDashboard`, `RunDetail`, `ItemDetail`, `EventsExplorer`, `EventDetail`, `NotFound`) se repintan con los nuevos tokens. El sidebar violet actual se convierte en Liverpool burgundy. Las cards blancas pasan a surface oscura con borde translúcido. Los hero cards usan gradientes burgundy. El accent-pink se reemplaza con accent-orange para los énfasis. Todos los `shadow-*` de la paleta friendly se recrean para el tema dark (menos pronunciados sobre fondo oscuro). Los chips de status (`RealtimeStatusChip`, `ExternalHealthChip`) mantienen su contrato visual pero con tokens dark-adaptados.

**Toda la convención ya establecida se mantiene**: zero hex hardcoded en componentes, tokens semánticos vía `@theme` en `src/index.css` (gotcha de Tailwind v4 ya documentado), auditoría con `rg` sobre los nuevos valores base solo matchea `src/index.css`.

**5. Nueva env var `VITE_ENTITY_COMPILER_URL`**

- Default: `http://localhost:8080`.
- Prod/staging: configurado via Vite build-time.
- Se añade a `.env.example` del UI.
- Nueva RTK Query slice `entityCompilerApi` en `src/api/entityCompiler.ts` que lee de `VITE_ENTITY_COMPILER_URL`.
- Se añade un helper `getEntityCompilerBaseUrl()` análogo al `getApiBaseUrl()` existente.

**6. Nuevo endpoint CORS configurable en entity-compiler**

Actualmente el entity-compiler no tiene CORS configurado — el browser bloquea cualquier request del UI (`:5173` → `:8080`). Se añade el mismo patrón que el monitor usa:

- Nueva env var `ENTITY_COMPILER_CORS_ORIGINS` (default `""` — CORS off, backward-compatible).
- Nuevo `@Configuration ConversionCorsConfig implements WebMvcConfigurer` scoped a `/api/convert/**` (NO toca `/actuator/**` ni `/error`). Métodos permitidos: `GET`, `POST`, `OPTIONS`.
- Lista comma-separated.
- Se añade a `.env.example` del compiler.

Dev loop: `ENTITY_COMPILER_CORS_ORIGINS=http://localhost:5173` + `MONITOR_API_CORS_ORIGINS=http://localhost:5173` ANTES de arrancar los 2 jars. Mismo gotcha de siempre, ahora cubre 2 puertos backend.

**7. Nuevos packages del UI**

```
pos-entity-monitor-ui/src/
├── app/
│   ├── routes.tsx                           ← actualizar: nuevas rutas /ingestion/*, rebase /monitoring/*
│   └── layouts/
│       ├── AppShell.tsx                     ← actualizar: nueva paleta + nav con 2 secciones
│       └── HomePage.tsx                     ← NUEVO: landing con 2 cards hero
├── features/
│   └── ingestion/
│       ├── IngestionLandingPage.tsx         ← NUEVO
│       ├── EntityIngestionPage.tsx          ← NUEVO
│       ├── components/
│       │   ├── EntityCard.tsx               ← NUEVO
│       │   ├── FileDropZone.tsx             ← NUEVO
│       │   └── IngestionResult.tsx          ← NUEVO
│       └── hooks/
│           └── useIngestEntity.ts           ← NUEVO: envelope sobre entityCompilerApi mutation
├── api/
│   ├── entityCompiler.ts                    ← NUEVO: RTK Query slice
│   └── entityCompilerConfig.ts              ← NUEVO: lee VITE_ENTITY_COMPILER_URL
└── index.css                                ← rewrite completo del bloque @theme con paleta Liverpool
```

Cero cambios en: `features/pipeline/*` (vistas del monitor existentes), `api/pipeline.ts`, `api/realtime.ts`, `features/realtime/*`, `features/external-health/*` — solo se repintan con los nuevos tokens.

## Capabilities

### New Capabilities

- `entity-compiler`: Capability nueva que captura el behavior observable del REST API del módulo `entity-compiler/`. Hoy el módulo tiene REST pero no spec. Esta propuesta añade el requirement de CORS configurable + documenta los contratos ya existentes (`GET /api/convert`, `POST /api/convert/{entity}`, códigos de respuesta) para que el UI tenga un contrato explícito contra el que programar.

### Modified Capabilities

- `pos-entity-monitor-ui`: Añade 3 nuevos requirements (nueva root hub con 2 cards hero + rebase de rutas de monitoreo bajo `/monitoring`, nueva sección `/ingestion/*` para ingesta manual, rediseño del tema visual con paleta Liverpool burgundy + glassmorphism dark). Zero cambios a los requirements existentes de monitoreo/realtime/external-health (solo se repintan visualmente).

## Impact

- **Código afectado en `pos-entity-monitor-ui/src/`**:
  - **~15 archivos nuevos**: `HomePage.tsx`, `IngestionLandingPage.tsx`, `EntityIngestionPage.tsx`, 3 componentes de ingestion, 1 hook, 2 api files, + tests Vitest asociados.
  - **~1 archivo con rewrite completo**: `src/index.css` (bloque `@theme` + utilities derivadas con la nueva paleta).
  - **~5-7 archivos modificados**: `routes.tsx` (nuevas rutas + redirects de retrocompat), `AppShell.tsx` (nueva paleta aplicada + nav con sección "Ingesta"), `tailwind.config.ts` (stub que delega a `index.css`), posiblemente `index.html` (meta theme-color).
  - **~0 archivos eliminados**.
  - **Vistas existentes del monitor**: zero cambios de código funcional, se repintan automáticamente al cambiar `index.css` (todas usan tokens semánticos — gracias al refactor del tema anterior).

- **Código afectado en `entity-compiler/src/main/java/`**:
  - **~1-2 archivos nuevos**: `ConversionCorsConfig.java` + `ConversionCorsProperties.java` (si se usa `@ConfigurationProperties`) bajo `org.poscompiler.core.config.rest`.
  - **~2 archivos modificados**: `application.yml` (nuevo bloque `app.cors.origins`), `.env.example` (nueva var `ENTITY_COMPILER_CORS_ORIGINS`).

- **AGENTS.md**:
  - Nueva sub-sección "Frontend UI — Ingesta Manual" bajo la sección existente "Frontend UI (pos-entity-monitor-ui)".
  - Actualizar sección "entity-compiler" para documentar la nueva env var `ENTITY_COMPILER_CORS_ORIGINS` + el patrón CORS compartido con el monitor.
  - Actualizar sección "REST API (entity-compiler)" si cambia algún shape de response (NO cambia — solo se añade CORS headers).

- **APIs externas**: cero cambios en el shape de los endpoints del compiler (`GET /api/convert`, `POST /api/convert/{entity}`) ni del monitor (`/api/pipeline/**`, `/ws/pipeline`). Solo se añaden headers CORS cuando el request viene del origin whitelisted.

- **Dependencias Maven**: cero bumps. El compiler ya tiene Spring Web (viene con `spring-boot-starter-web`) que trae todo el soporte CORS necesario.

- **Dependencias npm**: cero bumps esperados. Todo se construye con lo que ya hay: React 18, Vite 5, Tailwind v4, Redux Toolkit, RTK Query, React Router v6, Framer Motion 11.

- **Env vars nuevas**:
  - UI: `VITE_ENTITY_COMPILER_URL` (default `http://localhost:8080`).
  - Compiler: `ENTITY_COMPILER_CORS_ORIGINS` (default `""`, backward-compatible).

- **Build**:
  - `mvn -pl entity-compiler -am clean package` sigue en verde — zero regresión de tests (los tests existentes no asumen CORS off; CORS off por default sigue el comportamiento histórico).
  - `cd pos-entity-monitor-ui && npm run build` sigue en verde + nuevas rutas incluidas en el bundle.
  - `cd pos-entity-monitor-ui && npm test` incluye tests Vitest nuevos para los componentes de ingestion.

- **Riesgos mitigados** (ver `design.md`):
  - El rediseño del tema afecta toda vista existente — mitigado porque todas usan tokens semánticos (zero hex hardcoded); el rewrite de `index.css` repinta mecánicamente.
  - CORS en el compiler es feature nueva — mitigado con default `""` (off) que preserva el comportamiento legacy exacto.
  - El UI llama a 2 orígenes backend distintos (`:8081` monitor + `:8080` compiler) — el operador debe configurar CORS en los 2. Documentado en gotchas de AGENTS.md.
  - El rebase de rutas `/` → `/monitoring` rompe deep-links guardados — mitigado con redirects explícitos durante al menos 1 release.

## Verificación

Pins del estado post-apply (2026-10-22):

| Verificación | Resultado | Comando |
|---|---|---|
| Compiler clean package | **BUILD SUCCESS — 13 / 0 / 0 / 0** (previo: 8 tests; +5 nuevos de CORS) | `mvn -pl entity-compiler -am clean package` |
| Monitor tests (sin tocar) | **BUILD SUCCESS — 322 / 0 / 0 / 8** (sin regresión, change no toca el monitor) | `mvn -pl pos-entity-monitor -am test` |
| UI build | **BUILD SUCCESS — ✓ built in 2.48s**, bundle 583.92 kB JS + 53.77 kB CSS gzip-186.75 kB / 9.80 kB | `npm run build` |
| UI type-check | **PASS — 0 errors tsc --noEmit** | `npm run type-check` |
| UI lint | **[DIFERIDO — error pre-existente de ESLint 9]**: módulo no tiene `eslint.config.js` migrado desde `.eslintrc`. Issue del módulo, no de este change. | `npm run lint` |
| UI tests | **PASS — 20 test files / 224 passed / 0 failed** (previo: 15 files / 167 tests → +5 files con +57 tests nuevos: entityCompilerConfig(4) + entityCompiler(18) + entityMetadata(13) + ingestion components(15) + routes(7)) | `npm test` |
| Grep sanity: nuevos tokens Liverpool | **PASS — 73 matches, SOLO en `src/index.css`** | `rg "#(752458\|501239\|9E3A79\|E94B35\|8C2B6A\|0F0E13\|1B1822\|1E1A27\|382E47\|F4F4F6\|A19EAB\|747080)" pos-entity-monitor-ui/src/` |
| Grep regresión: friendly viejo | **PASS — 0 matches** (paleta friendly erradicada por completo) | `rg "#(6c5ce7\|f06c9b\|f78ca2\|f4f5fa\|2d2c4f\|e3e5ee\|eceef5\|4836b3)" pos-entity-monitor-ui/src/` |
| openspec validate --strict | **PASS — "Change 'add-entity-compiler-ui-ingestion' is valid"** | `openspec validate add-entity-compiler-ui-ingestion --strict` |

### Archivos tocados

**entity-compiler** (3 archivos nuevos + 1 modificado):
- `src/main/java/org/poscompiler/core/config/rest/ConversionCorsConfig.java` (NUEVO) — 64 líneas, `@Configuration implements WebMvcConfigurer`.
- `src/test/java/org/poscompiler/core/config/rest/ConversionCorsConfigDisabledTest.java` (NUEVO) — 2 tests.
- `src/test/java/org/poscompiler/core/config/rest/ConversionCorsConfigEnabledTest.java` (NUEVO) — 3 tests.
- `.env.example` (MODIFICADO) — bloque CORS añadido con 2 ejemplos.

**pos-entity-monitor-ui** (12 archivos nuevos + 5 modificados):

Nuevos (12):
- `src/api/entityCompilerConfig.ts`
- `src/api/entityCompiler.ts`
- `src/api/__tests__/entityCompilerConfig.test.ts`
- `src/api/__tests__/entityCompiler.test.ts`
- `src/app/HomePage.tsx`
- `src/app/__tests__/routes.test.ts`
- `src/features/ingestion/entityMetadata.ts`
- `src/features/ingestion/IngestionLandingPage.tsx`
- `src/features/ingestion/EntityIngestionPage.tsx`
- `src/features/ingestion/components/EntityCard.tsx`
- `src/features/ingestion/components/FileDropZone.tsx`
- `src/features/ingestion/components/IngestionResult.tsx`
- `src/features/ingestion/__tests__/entityMetadata.test.ts`
- `src/features/ingestion/__tests__/components.test.ts`

Modificados (5):
- `src/index.css` — rewrite completo (`@theme` + `@layer utilities` + body + `:root` CSS vars + scrollbar + focus-visible) con tokens Liverpool burgundy + glassmorphism dark.
- `src/app/store.ts` — registrada `entityCompilerApi` como 2do slice RTK Query.
- `src/app/routes.tsx` — rebase a `/monitoring/*` + 4 redirects legacy + HomePage + 2 nuevas rutas `/ingestion/*`.
- `src/components/layout/AppShell.tsx` — sidebar con 3 items (Home + Ingesta + Monitoreo) + branding actualizado del topbar.
- `index.html` — meta theme-color `#6c5ce7` → `#752458`.
- `.env.example` — nueva var `VITE_ENTITY_COMPILER_URL`.

**Documentación** (1 archivo modificado):
- `AGENTS.md` — 4 secciones actualizadas (entity-compiler env, REST API compiler, Frontend UI con nuevos rutas + nuevo theming completo, Gotchas con 3 nuevas entries).
