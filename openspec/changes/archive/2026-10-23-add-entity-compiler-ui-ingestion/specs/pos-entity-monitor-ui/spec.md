# Spec Delta

## ADDED Requirements

### Requirement: La ruta raíz `/` SHALL renderizar una página hub con 2 cards hero

El UI SHALL responder la ruta `/` con una página `HomePage` que contiene exactamente 2 cards hero: una llamada "Ingesta Manual" que navega a `/ingestion`, y otra llamada "Monitoreo" que navega a `/monitoring`. Cada card SHALL tener título, descripción breve de 1 línea, un icono visual distintivo, y un CTA clickeable. La página SHALL ser accesible sin autenticación.

#### Scenario: Usuario abre la raíz del UI
- **WHEN** usuario abre `http://localhost:5173/`
- **THEN** el UI renderiza la `HomePage` con 2 cards visibles
- **AND** una card dice "Ingesta Manual" con descripción referente a cargar archivos manualmente
- **AND** la otra dice "Monitoreo" con descripción referente a observar el pipeline en vivo

#### Scenario: Click en card de Ingesta Manual
- **WHEN** usuario hace click en la card "Ingesta Manual" desde `/`
- **THEN** el router navega a `/ingestion`

#### Scenario: Click en card de Monitoreo
- **WHEN** usuario hace click en la card "Monitoreo" desde `/`
- **THEN** el router navega a `/monitoring`

### Requirement: Las rutas de monitoreo SHALL migrar a `/monitoring/*` con redirects de retrocompat

El UI SHALL re-exponer las rutas del dashboard de monitoreo bajo el prefijo `/monitoring/*`. Los paths viejos (`/`, `/runs/:cid`, `/items/:fileName`, `/events`, `/events/:eventId`) SHALL seguir funcionando mediante redirects explícitos a sus equivalentes nuevos, con status equivalente a `history.replace` (no `push`) para no acumular entradas en el back-stack.

#### Scenario: Deep-link viejo a run detail
- **WHEN** usuario abre `http://localhost:5173/runs/abc-123-xyz`
- **THEN** el router redirige a `http://localhost:5173/monitoring/runs/abc-123-xyz`
- **AND** `RunDetail` se renderiza con el `correlationId=abc-123-xyz`
- **AND** el back del browser desde la nueva URL vuelve a lo que estaba antes de la URL vieja (no al deep-link viejo)

#### Scenario: Deep-link viejo a item detail
- **WHEN** usuario abre `http://localhost:5173/items/exchangeRate-abc.xml`
- **THEN** el router redirige a `http://localhost:5173/monitoring/items/exchangeRate-abc.xml`
- **AND** `ItemDetail` se renderiza correctamente (el regex `:fileName` acepta puntos)

#### Scenario: Deep-link viejo a events explorer
- **WHEN** usuario abre `http://localhost:5173/events?correlationId=abc`
- **THEN** el router redirige a `http://localhost:5173/monitoring/events?correlationId=abc`
- **AND** el query param `correlationId` se preserva

#### Scenario: Deep-link viejo a event detail
- **WHEN** usuario abre `http://localhost:5173/events/60f8c2a3b4d5e6f7a8b9c0d1`
- **THEN** el router redirige a `http://localhost:5173/monitoring/events/60f8c2a3b4d5e6f7a8b9c0d1`
- **AND** `EventDetail` se renderiza con el `eventId`

### Requirement: La ruta `/ingestion` SHALL listar entidades dinámicamente del entity-compiler

El UI SHALL responder la ruta `/ingestion` con una página `IngestionLandingPage` que al montar consulta `GET {VITE_ENTITY_COMPILER_URL}/api/convert` para descubrir las entidades disponibles. SHALL renderizar una card clickeable por cada entidad devuelta. SHALL NO hardcodear la lista. Si el compiler no responde o devuelve error, SHALL mostrar un `ErrorBanner` con botón "Reintentar". Añadir una entidad nueva al compiler NO SHALL requerir cambios en el UI.

#### Scenario: Compiler responde con 7 entidades
- **WHEN** usuario navega a `/ingestion`
- **AND** el compiler responde `GET /api/convert` con `["user","store","exchangerate","commercialhierarchy","letters","employee","subbrand"]`
- **THEN** el UI renderiza 7 cards, una por entidad
- **AND** cada card tiene el nombre de la entidad, el formato esperado (CSV/DAT), y es clickeable

#### Scenario: Compiler apagado o inalcanzable
- **WHEN** usuario navega a `/ingestion`
- **AND** el fetch a `GET /api/convert` falla con error de red o CORS
- **THEN** el UI muestra un `ErrorBanner` con mensaje "No se pudo contactar al compilador"
- **AND** hay un botón "Reintentar" que re-dispara el fetch

#### Scenario: Entidad desconocida al UI
- **WHEN** el compiler responde con una entidad no listada en el metadata local del UI (p.ej. `"newEntity"`)
- **THEN** el UI renderiza una card con metadata default (nombre `newEntity`, formato "Desconocido", icon genérico)
- **AND** la card sigue siendo clickeable — lleva a `/ingestion/newEntity`

#### Scenario: Click en card de entidad
- **WHEN** usuario hace click en la card de `"exchangerate"` desde `/ingestion`
- **THEN** el router navega a `/ingestion/exchangerate`

### Requirement: La ruta `/ingestion/:entity` SHALL permitir subir un archivo y ver el XML generado

El UI SHALL responder la ruta `/ingestion/:entity` con una página `EntityIngestionPage` que permite al usuario cargar un archivo (vía drag & drop o file picker), opcionalmente activar un toggle "Enviar al Estate Manager después de generar" (equivalente a `?post=true`), y disparar la ingesta al compiler. El resultado SHALL mostrarse inline: XML generado + botón "Copiar" + botón "Descargar `.xml`" en caso de éxito; mensaje de error contextualizado en caso de falla (422 datos inválidos, 502 post a Enactor falló, red/500 genérico).

#### Scenario: Ingesta exitosa sin envío a Enactor
- **WHEN** usuario navega a `/ingestion/exchangerate`
- **AND** suelta un archivo `.dat` válido de exchangerate en la drop zone
- **AND** el toggle "Enviar al Estate Manager" está `off` (default)
- **AND** hace click en "Ingestar"
- **THEN** el UI hace `POST {VITE_ENTITY_COMPILER_URL}/api/convert/exchangerate?post=false` con body = ArrayBuffer del archivo
- **AND** al recibir `200 OK` con XML, muestra el XML en un `CodeBlock`
- **AND** muestra un botón "Copiar" (feedback "Copiado ✓" por 2s al click)
- **AND** muestra un botón "Descargar" (descarga el XML como `.xml` file)

#### Scenario: Ingesta exitosa con envío a Enactor
- **WHEN** usuario sube un archivo válido con el toggle "Enviar al Estate Manager" en `on`
- **AND** hace click en "Ingestar"
- **AND** el compiler responde `200 OK` (lo que implica que el POST upstream a Enactor también fue exitoso)
- **THEN** además del XML + botones, el UI muestra un badge "✓ Enviado al Estate Manager"

#### Scenario: Datos inválidos (422)
- **WHEN** usuario sube un archivo malformado (p.ej. CSV de user con 14 columnas en vez de 15)
- **AND** el compiler responde `422 Unprocessable Entity` con mensaje de error en body
- **THEN** el UI muestra un banner tipo "warning" con el mensaje humano del error
- **AND** NO muestra XML (porque no se generó)
- **AND** NO limpia el archivo seleccionado (el user puede corregir y re-intentar)

#### Scenario: Post a Enactor falló (502)
- **WHEN** usuario sube un archivo con el toggle "Enviar al Estate Manager" en `on`
- **AND** el compiler responde `502 Bad Gateway` con body JSON `{error, message, url, statusCode: 401, responseBody: "...", cause, detail}`
- **THEN** el UI muestra el XML generado (sí se compiló)
- **AND** adicionalmente muestra un card tipo "danger" con el detalle estructurado del error del POST (status 401, URL que falló, body de error de Enactor)

#### Scenario: Entidad desconocida (404)
- **WHEN** usuario navega a `/ingestion/nonexistent`
- **AND** sube un archivo e intenta ingestar
- **AND** el compiler responde `404 Not Found`
- **THEN** el UI redirige a `/ingestion` con un Toast "Entidad no soportada por el compilador"

#### Scenario: Red o 500 genérico
- **WHEN** el fetch al compiler falla con `TypeError: Failed to fetch` o status 500
- **THEN** el UI dispara el Toast global del `useGlobalErrorToast` con botón "Reintentar"

#### Scenario: Breadcrumbs navegables
- **WHEN** usuario está en `/ingestion/exchangerate`
- **THEN** los breadcrumbs muestran "Inicio › Ingesta Manual › Exchangerate"
- **AND** click en "Inicio" navega a `/`
- **AND** click en "Ingesta Manual" navega a `/ingestion`

### Requirement: El tema visual SHALL reemplazarse por la paleta Liverpool burgundy con glassmorphism dark

El UI SHALL migrar el tema visual completo (anteriormente "friendly dashboard" violet claro) a la paleta Liverpool burgundy con glassmorphism dark. Los tokens semánticos SHALL vivir exclusivamente en el bloque `@theme` de `src/index.css` (Tailwind v4 CSS-first). Componentes SHALL seguir usando tokens semánticos (`bg-primary`, `text-foreground`, `shadow-lift`, etc.) y NO SHALL hardcodear hex. El fondo general SHALL ser un gradiente dark (`#0F0E13` → `#1B1822`). Las cards SHALL usar fondo surface oscuro (`#1E1A27`) con borde translúcido (`#382E47`) y efecto backdrop-blur para glassmorphism. Los CTAs primarios SHALL usar el Liverpool burgundy (`#752458`). Los acentos secundarios SHALL usar accent-orange (`#E94B35`). El texto principal SHALL ser `#F4F4F6` sobre dark.

#### Scenario: Fondo general con gradiente burgundy dark
- **WHEN** usuario abre cualquier página del UI
- **THEN** el body/root tiene un gradiente dark de `#0F0E13` (top) a `#1B1822` (bottom)
- **AND** todas las vistas se renderizan sobre ese fondo

#### Scenario: CTA primario con color Liverpool
- **WHEN** usuario ve un botón primario en cualquier vista (p.ej. "Ingestar", "Reintentar", link activo del sidebar)
- **THEN** el botón tiene fondo `#752458` (Liverpool Burgundy)
- **AND** el texto del botón es `#FFFFFF`
- **AND** el hover usa `#501239` (burgundy dark)

#### Scenario: Cards con glassmorphism
- **WHEN** usuario ve una card (hero, KPI tile, run row, item row, etc.)
- **THEN** la card tiene fondo surface oscuro (`#1E1A27`) con opacidad ~90%
- **AND** borde translúcido `rgba(56, 46, 71, 0.4)` o similar
- **AND** `backdrop-filter: blur(16px)` aplicado para efecto cristal (en navegadores que lo soportan)

#### Scenario: Texto principal con contraste WCAG AA
- **WHEN** usuario lee texto principal (títulos, body) sobre fondo dark
- **THEN** el color del texto es `#F4F4F6`
- **AND** el ratio de contraste contra el fondo `#0F0E13` cumple WCAG AA (ratio ≥ 4.5:1)

#### Scenario: Status chips mantienen semántica cromática
- **WHEN** un chip de status indica `success`, `warning`, `danger`, o `info`
- **THEN** usa los colores `#34C759`, `#FF9F0A`, `#FF453A`, `#0A84FF` respectivamente (adaptados para contraste sobre dark)
- **AND** la relación cromática semántica se preserva (verde=éxito, rojo=error, etc.)

#### Scenario: Convención de tokens semánticos preservada
- **WHEN** developer ejecuta `rg "#(752458|501239|9E3A79|E94B35|8C2B6A|0F0E13|1B1822|1E1A27|382E47|F4F4F6|A19EAB|747080)" pos-entity-monitor-ui/src/`
- **THEN** solo matchea en `src/index.css`
- **AND** cualquier otro match es considerado una regresión arquitectónica

#### Scenario: Vistas existentes del monitor se repintan sin cambio funcional
- **WHEN** usuario navega a `/monitoring`, `/monitoring/runs/:cid`, `/monitoring/items/:fileName`, `/monitoring/events`, `/monitoring/events/:eventId`
- **THEN** las vistas se renderizan con el nuevo tema aplicado (dark + burgundy)
- **AND** zero cambios de layout o estructura de componentes
- **AND** los chips de realtime, external-health, y status siguen funcionando con las mismas semánticas

### Requirement: El UI SHALL leer la URL del entity-compiler desde una env var dedicada

El UI SHALL leer la URL base del entity-compiler desde la variable de entorno `VITE_ENTITY_COMPILER_URL`. El default SHALL ser `http://localhost:8080`. La variable SHALL ser independiente de `VITE_API_BASE_URL` (que apunta al monitor). SHALL estar documentada en `.env.example`. Fetch al compiler usarán esta URL base.

#### Scenario: Default sin configurar
- **WHEN** el UI arranca sin `VITE_ENTITY_COMPILER_URL` definida
- **THEN** la URL base resolvada es `http://localhost:8080`
- **AND** `GET /api/convert` va a `http://localhost:8080/api/convert`

#### Scenario: Env var configurada en build time
- **WHEN** se buildea el UI con `VITE_ENTITY_COMPILER_URL=https://compiler.liverpool.com.mx`
- **THEN** fetchs del UI van a `https://compiler.liverpool.com.mx/api/convert/*`

#### Scenario: Independencia de VITE_API_BASE_URL
- **WHEN** `VITE_API_BASE_URL=http://localhost:8081` y `VITE_ENTITY_COMPILER_URL=http://localhost:8080`
- **THEN** fetchs al monitor usan `:8081`
- **AND** fetchs al compiler usan `:8080`
- **AND** cambiar una variable NO SHALL afectar los fetchs de la otra
