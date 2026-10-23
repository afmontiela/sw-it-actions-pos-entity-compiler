# Design

## Context

El monorepo ya tiene 3 módulos consolidados:
- **`entity-compiler/`** (Spring Boot 4.1, Java 21, puerto 8080): CLI + REST para convertir CSVs/DATs/TXTs a XMLs listos para Enactor. Expone `GET /api/convert` (lista entidades vía bean names del `Map<String, EntityService>`) y `POST /api/convert/{entity}` (body = contenido, `?post=true` opcional para postear a Enactor). 7 entidades registradas vía `@Bean public EntityService <nombre>(...)`: `user`, `store`, `exchangerate`, `commercialhierarchy`, `letters`, `employee`, `subbrand`. Cero CORS configurado hoy; cero autenticación (misma política que el monitor — perímetro protegido por red).
- **`pos-entity-monitor/`** (Spring Boot 4.1, Java 21, puerto 8081): servicio de monitoreo del pipeline Pub/Sub + REST + WebSocket para el UI. Arquitectura hex-by-feature (ingestion/query/probing/realtime + shared/). CORS ya está disponible via `MONITOR_API_CORS_ORIGINS`.
- **`pos-entity-monitor-ui/`** (React 18 + Vite 5 + Tailwind v4 + Redux Toolkit + RTK Query + React Flow + Framer Motion, puerto 5173 dev): consumidor del monitor. Tema actual "friendly dashboard" (violet `#6c5ce7` + light `#f4f5fa` + accent-pink `#f06c9b`). Tokens semánticos vía `@theme` en `src/index.css` (Tailwind v4 CSS-first — gotcha documentado: `tailwind.config.ts` NO manda, todo el theming vive en `index.css`).

**Pain point que esta propuesta atiende**: el entity-compiler no tiene UI humano. Operadores no técnicos del equipo retail no pueden hacer ingestas manuales — tienen que usar REST client o terminal. El monitor-ui existe pero cubre solo monitoreo, no ingesta. Ambos son del mismo dominio y tiene sentido unificarlos en un portal con 2 secciones.

**Decisiones ya tomadas por el usuario antes del design** (vía `AskQuestion` en el `/opsx-propose`):
- Rediseñar TODO el tema del UI con la paleta Liverpool (replace_all).
- UI llama directo al compiler con CORS (direct_cors; no backend proxy).
- MVP solo file-upload (file_only_mvp; sin formularios manuales por entidad).
- Fire-and-forget sin persistencia (no_history_fire_forget; sin historial en Mongo/localStorage).

## Goals / Non-Goals

**Goals:**

- Habilitar ingesta manual humana para las 7 entidades del entity-compiler desde un UI del browser, sin REST client.
- Unificar el portal: una página root con 2 cards hero para elegir entre Ingesta Manual y Monitoreo.
- Alinear la identidad visual con la marca Liverpool (burgundy burgundy + glassmorphism dark theme).
- Preservar retrocompat de deep-links del monitor existente al menos 1 release (`/runs/:cid` sigue funcionando mediante redirect a `/monitoring/runs/:cid`).
- Mantener la convención de theming establecida (tokens semánticos vía `@theme`, cero hex hardcoded en componentes).
- Mantener zero cambios en el shape de los endpoints del compiler (`GET /api/convert`, `POST /api/convert/{entity}`) y del monitor — solo se añaden headers CORS.
- Fail-safe por defecto en el compiler: `ENTITY_COMPILER_CORS_ORIGINS=""` default = CORS off = comportamiento idéntico al legacy (los tests existentes no asumen headers CORS).
- Discoverability dinámica de entidades: el UI consume `GET /api/convert` en runtime; añadir una nueva entidad al compiler NO requiere tocar el UI.

**Non-Goals:**

- Formularios manuales por entidad (modeling the 15 columns of user CSV, 20 fields of store DAT, etc.) — follow-up explícito.
- Historial persistido de ingestas manuales (ni Mongo del monitor, ni localStorage del browser). Fire-and-forget.
- Autenticación del UI (preserva política actual: perímetro protegido por red).
- Validación client-side profunda del contenido del archivo (contar columnas, parsear CSV, etc.) — el backend es la source of truth; validamos solo que haya archivo seleccionado.
- Preview del XML antes de enviar (el XML sólo existe post-ingesta, en el response del compiler).
- Progress bar granular durante la ingesta (el compiler no streama; es request/response atómico).
- Bulk upload (múltiples archivos a la vez) — follow-up.
- Modo claro / toggle de theme — el nuevo tema es exclusivamente dark glassmorphism (como establece la paleta Liverpool).
- Rediseño de los componentes de `features/pipeline/*` que no sea repintar con nuevos tokens (p.ej. el `PipelineDiagram` conserva su layout de React Flow; solo cambian colores de nodos/edges).
- Añadir una nueva entidad al compiler (p.ej. "prices" que mencionaste) — el compiler expone lo que tiene; la UI es agnóstica. Añadir una entidad es una propuesta separada.
- Internacionalización (i18n) — el UI sigue siendo español-único como está hoy.
- Soporte para múltiples instancias del compiler (load balancing) — el UI apunta a un único `VITE_ENTITY_COMPILER_URL`.

## Decisions

### D1 — UI llama directo al compiler (no backend proxy)

**Problema**: El UI (`:5173` dev / dominio prod) necesita hablar con el compiler (`:8080`). Opciones: (A) direct browser → compiler con CORS; (B) proxy en el monitor backend (`POST /api/compile/{entity}` que delegue).

**Decisión** (user: `direct_cors`): **Direct browser → compiler**, añadir CORS allow-list al compiler.

**Razonamiento**:
- Cero código nuevo en el monitor backend. El monitor es un servicio de monitoreo; no tiene por qué saber que existe un UI de ingesta.
- Simetría clara: UI apunta a 2 orígenes distintos (`:8081` monitor + `:8080` compiler), ambos con CORS allow-list configurable. Mismo patrón.
- Operador configura 2 env vars (`MONITOR_API_CORS_ORIGINS` + `ENTITY_COMPILER_CORS_ORIGINS`), ambas idénticas en dev (`http://localhost:5173`). En prod puede divergir si los orígenes del UI difieren.
- Alternativa (B) proxy en monitor: introduciría acoplamiento monitor ↔ compiler que hoy no existe, duplicaría el shape de los endpoints en el monitor, y requeriría que el monitor conozca la URL del compiler (otra env var). Más código, más coupling, cero ganancia.

**Trade-off**: Si en el futuro el compiler se mueve a una red interna no accesible desde el browser (p.ej. VPC privada), hay que reconsiderar y añadir el proxy. Documentado como follow-up.

### D2 — CORS off por default en el compiler (preserva legacy)

**Problema**: Introducir CORS en el compiler es feature nueva. ¿Qué pasa con operadores que arrancan el jar sin la nueva env var?

**Decisión**: Default `ENTITY_COMPILER_CORS_ORIGINS=""` = **CORS off** (zero mapping registrado). Comportamiento idéntico al legacy pre-change.

**Implementación**:
```java
@Configuration
public class ConversionCorsConfig implements WebMvcConfigurer {
    private final List<String> allowedOrigins;

    public ConversionCorsConfig(@Value("${app.cors.origins:}") String origins) {
        this.allowedOrigins = origins.isBlank()
                ? List.of()
                : Arrays.stream(origins.split(",")).map(String::trim).filter(s -> !s.isBlank()).toList();
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        if (allowedOrigins.isEmpty()) return;  // CORS off
        registry.addMapping("/api/convert/**")
                .allowedOrigins(allowedOrigins.toArray(new String[0]))
                .allowedMethods("GET", "POST", "OPTIONS")
                .allowedHeaders("*")
                .maxAge(3600);
    }
}
```

- Scope `/api/convert/**` **deliberado** — NO toca `/actuator/**` ni `/error` ni futuros endpoints. Si en el futuro otro endpoint necesita CORS, cada uno declara el suyo.
- Métodos permitidos: `GET` (listar entidades), `POST` (ingestar), `OPTIONS` (preflight). No `PUT`/`DELETE`/`PATCH` — el compiler no los expone.
- `maxAge(3600)` — cachea el preflight 1 hora; evita que cada POST dispare un OPTIONS.

**Alternativas descartadas**:
- Default `*` (wildcard any origin) — INSEGURO; abre el compiler a cualquier dominio.
- Default `http://localhost:5173` hardcoded — bueno para dev pero rompe en prod si no se setea.

### D3 — Discoverability dinámica de entidades (NO hardcodear la lista en el UI)

**Problema**: El UI necesita mostrar una card por entidad. ¿Hardcoda la lista (`['user', 'store', 'exchangerate', ...]`) o la pide al compiler?

**Decisión**: **Pedir al compiler** vía `GET /api/convert`. El endpoint ya existe y devuelve `Set<String>` con los bean names.

**Razonamiento**:
- Añadir una entidad nueva al compiler (nuevo `@Bean public EntityService prices(...)`) NO requiere tocar el UI. Beneficio directo del design original del compiler (`Map<String, EntityService>` keyed by bean name).
- Si el compiler está apagado, el UI muestra un `ErrorBanner` con "No se pudo contactar al compilador" + "Reintentar", en vez de mostrar una lista estática que podría estar desalineada.
- Mapping entidad → metadata (nombre humano, formato esperado, icono): se hace en una tabla client-side (`ENTITY_METADATA`) por entidad conocida. Entidades devueltas por el compiler que no estén en la tabla se renderizan con metadata default ("Entidad desconocida" + icon genérico) — degradación graceful.

**Alternativa descartada**: Hardcodear la lista + metadata completa en el UI — rompe desacople; cada nueva entidad en el compiler obligaría a un release del UI.

### D4 — Rediseño del tema: `@theme` CSS-first en `index.css`

**Problema**: Reemplazar la paleta friendly violet con Liverpool burgundy + glassmorphism dark. ¿Dónde vive la configuración?

**Decisión**: Rewrite completo del bloque `@theme { ... }` en `src/index.css` + utilities derivadas (gradientes como clases) + variables CSS para librerías 3rd-party. El `tailwind.config.ts` queda como stub con solo `content: [...]` + comentario de advertencia (gotcha de Tailwind v4 — CSS-first config, el config JS se ignora silenciosamente para theming).

**Tokens semánticos propuestos** (lista completa):

```css
@theme {
  /* Marca Liverpool */
  --color-primary: #752458;
  --color-primary-dark: #501239;
  --color-primary-light: #9E3A79;
  --color-accent-orange: #E94B35;
  --color-shaded-magenta: #8C2B6A;
  /* Escalas 50..900 derivadas para gradient stops */
  --color-primary-50: ...;
  /* ... */

  /* Backgrounds glassmorphism dark */
  --color-background: #0F0E13;
  --color-background-raised: #1E1A27;      /* cards */
  --color-background-sunken: #0B0A10;      /* inputs / progress tracks */
  --color-background-gradient-start: #0F0E13;
  --color-background-gradient-end: #1B1822;
  --color-background-overlay: rgba(15, 14, 19, 0.72);  /* modals */

  /* Bordes glass */
  --color-border-contrast: #382E47;
  --color-border-contrast-soft: rgba(56, 46, 71, 0.4);
  --color-border-contrast-strong: rgba(158, 58, 121, 0.6);  /* burgundy-tinted */

  /* Status (adaptados dark) */
  --color-status-success: #34C759;
  --color-status-warning: #FF9F0A;
  --color-status-danger:  #FF453A;
  --color-status-info:    #0A84FF;

  /* Tipografía */
  --color-foreground:         #F4F4F6;
  --color-foreground-muted:   #A19EAB;
  --color-foreground-subtle:  #747080;
  --color-foreground-onPrimary: #FFFFFF;  /* texto sobre primary */

  /* Shadows adaptadas al dark (menos pronunciadas, con glow burgundy sutil) */
  --shadow-soft:    0 4px 12px rgba(0, 0, 0, 0.3);
  --shadow-card:    0 8px 24px rgba(0, 0, 0, 0.4);
  --shadow-glass:   0 8px 32px rgba(0, 0, 0, 0.5);  /* glassmorphism */
  --shadow-lift:    0 12px 32px rgba(117, 36, 88, 0.25);  /* burgundy glow */
  --shadow-hero:    0 20px 60px rgba(80, 18, 57, 0.4);
  --shadow-hero-orange: 0 20px 60px rgba(233, 75, 53, 0.3);
}

@layer utilities {
  .bg-gradient-primary {
    background: linear-gradient(135deg, #752458 0%, #8C2B6A 100%);
  }
  .bg-gradient-shell {
    background: linear-gradient(180deg, #0F0E13 0%, #1B1822 100%);
  }
  .bg-gradient-accent-orange {
    background: linear-gradient(135deg, #E94B35 0%, #FF6B4A 100%);
  }
  .bg-gradient-card-glass {
    background: linear-gradient(135deg, rgba(30, 26, 39, 0.9) 0%, rgba(30, 26, 39, 0.6) 100%);
    backdrop-filter: blur(16px);
    -webkit-backdrop-filter: blur(16px);
  }
}
```

**Reglas de uso** (preservan la convención ya establecida):
- Zero hex hardcoded en componentes. Usar `bg-primary`, `text-foreground`, `bg-background-raised`, `shadow-hero`, etc.
- Las clases de utilidad `bg-gradient-*` consumen las variables CSS, no hex literales.
- Librerías 3rd-party que requieren color inline (React Flow edges, SVG dinámico) usan `var(--color-primary)` o `var(--color-status-success)`, no el hex literal.
- Auditoría: `rg "#(752458|501239|9E3A79|E94B35|8C2B6A|0F0E13|1B1822|1E1A27|382E47|F4F4F6|A19EAB|747080)" pos-entity-monitor-ui/src/` solo matchea `src/index.css`. Cualquier otro match es una regresión.
- Para efecto glassmorphism en cards: añadir `backdrop-blur-md bg-background-raised/80 border border-border-contrast-soft`.

**Compatibilidad**: todas las vistas existentes usan tokens semánticos (`bg-primary`, `text-foreground`, `shadow-lift`, etc.) — se repintan automáticamente al cambiar `index.css`. Zero cambios de código en los componentes del monitor.

### D5 — Estructura de rutas: 3-nivel + redirects de retrocompat

**Problema**: Hoy el UI tiene rutas top-level (`/`, `/runs/:cid`, `/items/:fileName`, `/events`, `/events/:eventId`). Al añadir `/ingestion/*`, ¿cómo se reorganiza para que la raíz sea el portal nuevo?

**Decisión**:
```
/                              → HomePage (nueva — 2 cards hero)
/monitoring                    → RunsDashboard (rebase desde /)
/monitoring/runs/:cid          → RunDetail (rebase desde /runs/:cid)
/monitoring/items/:fileName    → ItemDetail (rebase desde /items/:fileName)
/monitoring/events             → EventsExplorer (rebase desde /events)
/monitoring/events/:eventId    → EventDetail (rebase desde /events/:eventId)

/ingestion                     → IngestionLandingPage (nueva — cards por entidad)
/ingestion/:entity             → EntityIngestionPage (nueva)

/runs/:cid                     → <Navigate to="/monitoring/runs/:cid" replace />  (retrocompat)
/items/:fileName               → <Navigate to="/monitoring/items/:fileName" replace />
/events                        → <Navigate to="/monitoring/events" replace />
/events/:eventId               → <Navigate to="/monitoring/events/:eventId" replace />
```

**Razonamiento**:
- La raíz `/` ahora es un portal — tiene sentido semántico.
- Los deep-links guardados por operadores (p.ej. en Slack/email) siguen funcionando gracias a los redirects explícitos.
- Scope de los redirects: 4 rutas top-level actuales → sus equivalentes `/monitoring/*`. Mantener al menos 1 release antes de evaluar remover.
- Alternativa descartada: dejar los runs/items/events en el root (`/runs/:cid` siguen al top-level). Rechazado — mezcla jerarquías ("Ingesta" en una página, "Monitoreo" en el root) y confunde la navegación.

### D6 — Request/response del compiler es contrato existente — zero cambios

**Problema**: ¿El UI dicta algún cambio en el shape del compiler?

**Decisión**: **NO**. El UI consume los endpoints tal como existen:
- `GET /api/convert` → `Set<String>` (JSON array). Status 200.
- `POST /api/convert/{entity}?post={bool}`:
  - Body: `application/octet-stream` o `text/plain`, raw bytes del archivo.
  - Response 200: `application/xml`, el XML generado.
  - Response 400: body vacío + status; (si body vacío ⇒ el UI muestra un error).
  - Response 404: entidad desconocida (defensivo — UI nunca debería generar un path con entidad no listada por `GET /api/convert`).
  - Response 422: `InvalidUserDataException` / `InvalidCsvFileException` — el body es un string con el mensaje humano (hoy; el compiler los mapea vía su exception handler).
  - Response 502: `XmlPostException` (`?post=true` falló contra Enactor). Body = JSON `{error, message, url, statusCode, responseBody, cause, detail}`.
  - Response 500: error no esperado. Toast genérico.

**Implicación**: el UI no requiere ningún cambio en el compiler más allá del CORS. Toda la lógica de "¿qué pasa si el POST a Enactor falla?" ya está implementada en `XmlPoster` + handlers.

### D7 — RTK Query vs. fetch raw para el compiler

**Problema**: El UI usa RTK Query para el monitor. ¿Usamos lo mismo para el compiler, o un fetch raw?

**Decisión**: **RTK Query**, nuevo slice `entityCompilerApi`.

**Razonamiento**:
- Consistencia con el patrón existente. Los developers ya conocen el patrón.
- `useGetSupportedEntitiesQuery()` + `useIngestEntityMutation()` dan hooks tipados automáticos con cache / loading state / error handling via el envelope `useGlobalErrorToast` que ya existe.
- RTK Query maneja bien la respuesta `application/xml` como `string` (configurable con `responseHandler: 'text'`).
- Mutation (POST con body = ArrayBuffer del File) es soportada nativamente.

**Shape de la slice**:
```ts
export const entityCompilerApi = createApi({
  reducerPath: 'entityCompilerApi',
  baseQuery: fetchBaseQuery({ baseUrl: getEntityCompilerBaseUrl() }),
  endpoints: (builder) => ({
    getSupportedEntities: builder.query<string[], void>({
      query: () => '/api/convert',
    }),
    ingestEntity: builder.mutation<string, { entity: string; file: File; post: boolean }>({
      queryFn: async ({ entity, file, post }, _api, _extra, baseQuery) => {
        const buffer = await file.arrayBuffer();
        const result = await baseQuery({
          url: `/api/convert/${entity}?post=${post}`,
          method: 'POST',
          body: buffer,
          headers: { 'Content-Type': 'application/octet-stream' },
          responseHandler: 'text',
        });
        return result.data
          ? { data: result.data as string }
          : { error: result.error as FetchBaseQueryError };
      },
    }),
  }),
});
```

### D8 — Zero autenticación — alineado con el monitor

**Problema**: ¿Autenticar la ingesta manual? Un operador no técnico puede ingestar datos a Enactor por accidente.

**Decisión**: **NO** — alineado con la política del monitor (sin auth; perímetro protegido por red).

**Razonamiento**:
- Introducir auth es un change grande que afecta TODO el UI (login flow, token storage, session management, logout, etc.) + backend (JWT validation en 2 servicios distintos). Fuera del scope de "habilitar ingesta manual".
- El toggle "Enviar al Estate Manager" default-off es la guard against accidente — un operador tiene que explícitamente marcar el checkbox antes de enviar a Enactor. El default-off (genera XML pero no postea) ya es safe-by-default.
- Si en el futuro se requiere auth, es un follow-up `add-monitor-api-auth` que ya quedó documentado como pendiente en el change `add-monitor-pipeline-rest-api` del monitor.

### D9 — No persistir ingestas manuales — alineado con la decisión del usuario (`no_history_fire_forget`)

**Problema**: ¿Guardar un log de ingestas manuales en Mongo del monitor para visualizarlo en la pestaña de monitoreo?

**Decisión**: **NO** — fire-and-forget.

**Razonamiento**:
- Ingestas manuales NO atraviesan el pipeline del monitor (GCS → orchestrator → parser → messaging). Son un flujo paralelo que va directo al compiler → opcionalmente a Enactor.
- Persistir en Mongo requiere: nueva colección `manualIngestions`, nuevo endpoint REST `/api/manual-ingestions` en el monitor, nuevo listener que escuche al compiler (pub/sub? webhook? hoy el compiler no emite nada), lógica de retención/limpieza. Scope grande.
- localStorage es volátil (se pierde con incognito o clear cache) y de scope por browser — operadores pueden ver cosas distintas según en qué máquina estén.
- El UI MUESTRA el resultado inmediato de la ingesta — el operador puede descargar el XML + ver si llegó a Enactor. El valor de un "historial" post-hecho es marginal cuando el feedback inmediato ya está.
- Si en el futuro se materializa la necesidad de auditar ingestas manuales (compliance, debugging), es un follow-up con scope propio.

### D10 — Repintar vs. rediseñar las vistas existentes

**Problema**: ¿Las vistas del monitor existentes (`RunsDashboard`, `RunDetail`, etc.) solo se repintan con el nuevo tema, o se rediseñan?

**Decisión**: **Solo repintar**. Zero cambios de layout, zero cambios de estructura de componentes.

**Razonamiento**:
- Las vistas ya existen, están probadas, y los operadores están familiarizados con ellas. Rediseñar aumenta scope sin ganancia obvia.
- Al usar tokens semánticos (`bg-primary`, `text-foreground`, etc.), el repintado es mecánico: cambia `index.css` + todas las vistas automáticamente usan los nuevos colores.
- Los componentes que mezclan colores (p.ej. hero cards con gradientes) usan las nuevas utilities `bg-gradient-primary`, `bg-gradient-accent-orange`. El contrato semántico se preserva.
- Si en el futuro se identifica una vista que no funciona bien en dark theme (p.ej. contraste bajo), se abre un follow-up específico.

**Excepción**: componentes que asumen "fondo claro" implícitamente (p.ej. un `shadow` muy pronunciado hecho para destacar sobre blanco) se ajustan en el bloque `@theme` para que `shadow-lift` + variants rindan bien en dark. No se tocan los componentes.

## Risks / Trade-offs

### R1 — Rewrite completo del tema afecta todas las vistas existentes

**Riesgo**: Cambiar `index.css` repinta ~15 vistas del monitor. Si alguna tiene un color accidentalmente hardcoded (contra la convención), ese valor queda roto en dark.

**Mitigación**:
- Auditoría pre-change: `rg "#(6c5ce7|f06c9b|f78ca2|f4f5fa|2d2c4f|e3e5ee|eceef5|4836b3)" pos-entity-monitor-ui/src/` debe matchear solo `src/index.css`. Si hay match en un componente, se corrige antes de cambiar la paleta.
- Smoke manual post-change: abrir las 7 vistas (home + 2 ingestion + 5 monitoring) y confirmar que texto es legible, botones son clickeables, chips tienen contraste. Se difiere al PR como un check manual (análogo a los smoke tests de `ui-mvp` y `realtime-websocket`).
- Hex-grep de regresión: `rg "#(6c5ce7|f06c9b|...)" pos-entity-monitor-ui/src/` debe devolver 0 matches post-change (los valores friendly ya no existen).

### R2 — CORS misconfig rompe silenciosamente el UI

**Riesgo**: Operador olvida `ENTITY_COMPILER_CORS_ORIGINS=http://localhost:5173` → UI intenta llamar al compiler → browser bloquea con "No 'Access-Control-Allow-Origin' header" → user ve "No se pudo contactar al compilador" sin pista del CORS.

**Mitigación**:
- Gotcha explícito en AGENTS.md (sección "Gotchas") análogo al existente para `MONITOR_API_CORS_ORIGINS`.
- Dev-loop en el README/AGENTS: exportar las 2 vars (`MONITOR_API_CORS_ORIGINS` + `ENTITY_COMPILER_CORS_ORIGINS`) ANTES de arrancar los 2 jars.
- Error-handling en el UI: si el fetch del compiler falla con `TypeError: Failed to fetch` (síntoma típico de CORS), mostrar un Toast adicional "Verifica que ENTITY_COMPILER_CORS_ORIGINS incluya el origen del UI" — opcional, cosmético. Debate: puede ser demasiado específico. Default: solo logear a consola, mostrar el error genérico "No se pudo contactar al compilador".

### R3 — El rebase de rutas rompe deep-links no cubiertos por redirects

**Riesgo**: Si un operador tiene bookmark en `/runs/abc123` y los redirects fallan por un bug, cae a `NotFound`.

**Mitigación**:
- Tests Vitest explícitos: para cada ruta old (`/runs/:cid`, `/items/:fileName`, `/events`, `/events/:eventId`), hacer `render` del router y verificar que `history.location.pathname` termina en `/monitoring/<...>`.
- Smoke manual post-deploy: abrir las 4 URLs top-level viejas y confirmar que redirect funciona.
- Alternativa descartada: dejar las rutas top-level viejas duplicadas con las nuevas (sin redirect). Rechazado — crea 2 fuentes de verdad para la misma vista.

### R4 — El compiler devuelve XML grande (MB) — el UI se congela al renderizarlo

**Riesgo**: Un `exchangerate` con 50k rows puede generar un XML de varios MB. Renderizarlo en un `CodeBlock` syntax-highlighted puede congelar el browser.

**Mitigación**:
- Threshold en el `CodeBlock`: si el XML supera N KB (p.ej. 500 KB), mostrar un placeholder "XML generado (X KB) — descarga para ver el contenido" + solo botón de descarga, no render inline.
- El botón de descarga siempre está disponible, así que el valor del inline-render es cosmético.
- Alternativa: streaming / windowing. Over-engineering para MVP; se difiere a un follow-up si el pain se materializa.

### R5 — Dependencia implícita entre monitor-ui y entity-compiler (sin orquestación)

**Riesgo**: El UI depende de 2 servicios backend corriendo (monitor + compiler). Si solo uno está arriba, el UI muestra errores parciales.

**Mitigación**:
- Fallo graceful: la sección Monitoreo depende solo del monitor; la sección Ingesta solo del compiler. Un servicio apagado afecta solo su sección.
- En la `HomePage`, las 2 cards hero no hacen check de salud al mount — se renderizan siempre. El check de salud ocurre al navegar a la sección respectiva (al mount de `IngestionLandingPage` o `RunsDashboard`).
- Documentar en AGENTS.md: "El UI es un consumidor de 2 servicios independientes. Cada sección degrada por su cuenta."

### R6 — El `GET /api/convert` del compiler no está documentado en spec hoy

**Riesgo**: El UI depende de que `GET /api/convert` devuelva `Set<String>`. Si en el futuro alguien cambia el shape sin aviso (p.ej. a `List<EntityMetadata>`), el UI rompe.

**Mitigación**:
- Esta propuesta crea la capability nueva `entity-compiler` con spec. El shape del endpoint queda documentado como requirement.
- Tests de contract en el compiler side: `ConversionRestControllerTest` ya existe pero solo cubre `exchangerate`. Añadir un test de `GET /api/convert` que valide el shape (debería devolver un `Set<String>` con `size >= 1`).

### Trade-off: Scope reducido vs. UX completa

El MVP file-only cubre el 80% del caso de uso real (operador tiene un archivo y lo quiere ingestar) pero deja fuera el caso "operador quiere crear 1 letter de prueba sin tener que hacer un .dat". Los forms manuales están explícitamente diferidos a un follow-up. Es un trade-off deliberado para mantener el scope manejable y shippear la primera versión.

### Trade-off: Fire-and-forget vs. auditabilidad

El NO persistir historial de ingestas manuales acelera el development pero sacrifica la trazabilidad (quién ingestó qué, cuándo). Si auditoría/compliance se vuelve requisito, es un follow-up con scope propio (persistir en Mongo + nueva vista en Monitoreo + endpoint REST + posiblemente auth).

## Follow-ups

- **Formularios manuales por entidad**: para cada entidad, modelar un form con los N campos requeridos + validación client-side + preview del CSV/DAT que se construiría. Permite ingestar sin tener un archivo. Scope: 7 forms distintos; alto esfuerzo.
- **Historial de ingestas manuales**: colección nueva en Mongo del monitor + endpoint REST + vista en Monitoreo. Requiere diseño sobre si auditar inputs (puede ser PII) y retención.
- **Bulk upload**: múltiples archivos a la vez (p.ej. 10 archivos de exchangerate en 1 drop). Scope: UI + queue de requests al compiler.
- **Autenticación**: `add-monitor-api-auth` (y simétrico `add-compiler-api-auth`). Requiere diseño del stack de auth corporativo.
- **i18n (English)**: UI es solo español hoy; si el equipo retail suma miembros angloparlantes, extraer strings a un `i18n/*.json`.
- **Modo claro / theme toggle**: hoy el nuevo tema es dark-only. Si operadores piden light mode, derivar la paleta Liverpool para claro (ver sección "Modo Claro" de `paleta_colores.md` que ya lo contempla).
- **CORS preflight caching con tokens dinámicos**: hoy `maxAge(3600)` fijo. Si en el futuro se añaden tokens de auth con rotación, considerar `maxAge` menor.
