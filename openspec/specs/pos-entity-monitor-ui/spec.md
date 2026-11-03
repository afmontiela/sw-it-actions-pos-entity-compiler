# liverflow-ui Specification

## Purpose

Define el comportamiento observable del dashboard web (`liverflow-ui`) que consume la API REST y el canal WebSocket del servicio `liverflow-backend` para visualizar en tiempo real el estado de los pipelines de ingesta (runs, items, eventos crudos) y la salud de los endpoints HTTP externos de los que depende el flujo (hoy Estate Manager). El UI es un consumidor puro — no muta estado del backend, no autentica usuarios, y degrada gracefully a polling REST cuando el canal WebSocket no está disponible.

## Requirements

### Requirement: Suscripción automática al topic `external-health` desde el `AppShell`

El UI SHALL suscribirse automáticamente al topic `external-health` del canal WebSocket del monitor en el mismo lugar donde ya se suscribe a `runs` y `items` (hoy `AppShell` vía `useRealtimeInvalidation`). La suscripción SHALL ocurrir exactamente una vez por sesión del navegador. El UI SHALL procesar los frames `external-health.snapshot` (recibido inmediatamente al suscribirse) y `external-health.changed` (recibidos cuando el servidor detecta transiciones) manteniendo un state global que las vistas pueden consultar.

#### Scenario: Cliente abre el dashboard
- **WHEN** un usuario abre `http://ui/<cualquier-ruta>` por primera vez en la sesión del navegador
- **THEN** el `AppShell` monta el hook de suscripción
- **AND** el canal WS envía `{"type":"subscribe","topic":"external-health"}` al servidor
- **AND** el UI recibe un frame `external-health.snapshot` y lo aplica al state

#### Scenario: Snapshot con estado inicial
- **WHEN** el servidor envía `{"type":"external-health.snapshot","endpoints":[{"name":"estate-manager","status":"UP","lastCheckedAt":"2026-10-15T10:00:00Z","changedAt":"2026-10-15T09:30:00Z"}]}`
- **THEN** el state del UI queda con `endpoints["estate-manager"] = {status: "UP", lastCheckedAt: ..., changedAt: ...}`

#### Scenario: Transición entrante
- **WHEN** el servidor envía `{"type":"external-health.changed","name":"estate-manager","status":"DOWN","changedAt":"2026-10-15T10:05:00Z","lastCheckedAt":"2026-10-15T10:05:00Z"}` después del snapshot inicial
- **THEN** el state del UI actualiza `endpoints["estate-manager"].status` a `"DOWN"` y `changedAt` al nuevo valor
- **AND** el chip del topbar y el nodo del `PipelineDiagram` reflejan el cambio sin requerir refresh de la página

#### Scenario: Snapshot vacío
- **WHEN** el servidor envía `{"type":"external-health.snapshot","endpoints":[]}` (backend sin endpoints configurados)
- **THEN** el state del UI queda con `endpoints = {}`
- **AND** el chip del topbar NO se renderiza (no hay nada que mostrar) o se renderiza oculto; la vista del `PipelineDiagram` tampoco muestra ningún nodo externo adicional

### Requirement: Nuevo nodo "Estate Manager" en el `PipelineDiagram`

El componente `PipelineDiagram` SHALL incluir, después del nodo `response`, un nuevo nodo visual por cada endpoint externo registrado en el state global de health (hoy solo `estate-manager`). El edge entre `response` y este nuevo nodo SHALL ser visualmente distinguible del resto (edge dashed) para comunicar que es un destino externo y no un paso de la pipeline Pub/Sub. El color del nodo SHALL mapear directamente al status: verde para `UP`, rojo para `DOWN`, gris neutral para `UNKNOWN`.

#### Scenario: Estate Manager UP
- **WHEN** el state tiene `endpoints["estate-manager"] = {status: "UP", ...}`
- **THEN** el `PipelineDiagram` renderiza un nodo etiquetado "Estate Manager" después de `response`
- **AND** el nodo tiene fondo/borde verde (token `status-success`)
- **AND** el edge entre `response` y `estate-manager` es dashed

#### Scenario: Estate Manager DOWN
- **WHEN** el state tiene `endpoints["estate-manager"] = {status: "DOWN", ...}`
- **THEN** el nodo tiene fondo/borde rojo (token `status-danger`)
- **AND** una label visual en el nodo indica "DOWN" explícitamente (texto, no solo color — a11y)
- **AND** el tooltip al hover muestra `lastCheckedAt` relativo (p.ej. "hace 25s")

#### Scenario: Estate Manager UNKNOWN
- **WHEN** el state tiene `endpoints["estate-manager"] = {status: "UNKNOWN", ...}` (aún no hubo primer probe o la entrada se registró con URL vacía)
- **THEN** el nodo tiene fondo/borde gris neutral
- **AND** una label visual en el nodo indica "? sin datos"

#### Scenario: Sin endpoints registrados en el backend
- **WHEN** el state tiene `endpoints = {}` (backend arrancó sin configurar ninguno)
- **THEN** el `PipelineDiagram` NO renderiza ningún nodo externo adicional ni ningún edge adicional
- **AND** el diagrama se ve idéntico a su versión antes de este change (4 nodos: gcs, orchestrator, parser, response)

### Requirement: Nuevo chip de health externo en el topbar

El `AppShell` SHALL renderizar en el topbar, al lado del `RealtimeStatusChip` existente, un nuevo chip `ExternalHealthChip` que resume el estado agregado de los endpoints externos. Cuando hay exactamente 1 endpoint, el chip muestra su nombre + status (p.ej. "Estate Manager: UP"). Cuando hay N endpoints registrados, el chip resume como "N/M arriba" con hover para ver el detalle por endpoint. Cuando no hay endpoints registrados, el chip NO SHALL renderizarse.

#### Scenario: 1 endpoint UP
- **WHEN** el state tiene `endpoints["estate-manager"] = {status: "UP", ...}`
- **THEN** el chip del topbar muestra "Estate Manager: UP" con fondo/borde verde
- **AND** `aria-label` del chip es `"Estate Manager está en línea"`

#### Scenario: 1 endpoint DOWN
- **WHEN** el state tiene `endpoints["estate-manager"] = {status: "DOWN", ...}`
- **THEN** el chip del topbar muestra "Estate Manager: DOWN" con fondo/borde rojo
- **AND** el punto indicador del chip tiene animación `animate-pulse` (respetando `prefers-reduced-motion`)
- **AND** `aria-label` del chip es `"Estate Manager caído desde <changedAt relativo>"`

#### Scenario: 1 endpoint UNKNOWN
- **WHEN** el state tiene `endpoints["estate-manager"] = {status: "UNKNOWN", ...}`
- **THEN** el chip del topbar muestra "Estate Manager: ?" con fondo/borde gris
- **AND** `aria-label` indica `"Estate Manager — sin datos aún"`

#### Scenario: N endpoints registrados (futuro, 2+)
- **WHEN** el state tiene 3 endpoints registrados con statuses `UP`, `UP`, `DOWN`
- **THEN** el chip del topbar muestra "2/3 arriba" con fondo/borde rojo (porque al menos uno está DOWN)
- **AND** hover del chip revela una lista con las 3 entradas y su status individual

#### Scenario: Sin endpoints
- **WHEN** el state tiene `endpoints = {}` (backend arrancó sin configurar ninguno)
- **THEN** el chip NO se renderiza (ningún espacio reservado en el topbar)

### Requirement: Fallback de UI al último estado conocido cuando el canal WS está caído

Cuando el canal WS está desconectado (chip `RealtimeStatusChip` en estado `polling` o `reconnecting`), el UI SHALL seguir mostrando el ÚLTIMO estado conocido del health externo (del snapshot o la última transición recibida), con un indicador visual sutil de que la info está "stale". El UI NO SHALL hacer polling REST para refrescar el health externo — ese transporte NO existe en esta fase por diseño.

#### Scenario: WS caído con estado previo UP
- **WHEN** el usuario tenía el chip "Estate Manager: UP" y el canal WS se cae (`RealtimeStatusChip` muestra `polling`)
- **THEN** el chip de Estate Manager sigue mostrando "UP" pero con opacidad reducida (p.ej. 60%)
- **AND** el tooltip del chip indica "Última verificación hace Xs (sin canal en tiempo real)"
- **AND** NO se hace ninguna request REST al backend para refrescar este status

#### Scenario: WS se reconecta
- **WHEN** el canal WS se recupera y el chip `RealtimeStatusChip` vuelve a `en vivo`
- **THEN** el UI recibe el snapshot inicial del nuevo subscribe
- **AND** el chip de Estate Manager vuelve a opacidad normal y refleja el nuevo estado
- **AND** si el estado real cambió mientras el WS estaba caído, la diferencia se visualiza al vuelo

### Requirement: La ruta raíz `/` SHALL renderizar una página hub con 2 cards hero

El UI SHALL responder la ruta `/` con una página `HomePage` que presenta el **Dashboard de Dominios** de Comercio Unificado, renderizando una card clicable por cada dominio configurado (actualmente "Servicios Retail"). Cada card de dominio SHALL mostrar el ícono, identificador, nombre y descripción del dominio junto con el CTA `"Abrir dominio"`, y al hacer click SHALL navegar a la página específica del dominio (`/domains/:domainId`). La página SHALL ser accesible sin autenticación.

#### Scenario: Usuario abre la raíz del UI
- **WHEN** usuario abre `http://localhost:5173/`
- **THEN** el UI renderiza la `HomePage` con la card clicable del dominio `"Servicios Retail"`
- **AND** la card enlaza hacia `/domains/servicios-retail`

#### Scenario: Click en card de Ingesta Manual
- **WHEN** usuario hace click en la card `"Ingesta Manual"` dentro de la vista del dominio (`/domains/servicios-retail`)
- **THEN** el router navega a `/ingestion`

#### Scenario: Click en card de Monitoreo
- **WHEN** usuario hace click en la card `"Monitoreo"` dentro de la vista del dominio (`/domains/servicios-retail`)
- **THEN** el router navega a `/monitoring`

### Requirement: Las rutas de monitoreo SHALL migrar a `/monitoring/*` con redirects de retrocompat

El UI SHALL re-exponer las rutas del dashboard de monitoreo bajo el prefijo `/monitoring/*`, incluyendo la ruta canónica por corrida e ítem `/monitoring/runs/:correlationId/items/:fileName` para direccionar sin ambigüedad nombres de lote repetidos entre corridas (p.ej. `price-batch-0-0.xml`). Los paths viejos (`/`, `/runs/:cid`, `/items/:fileName`, `/events`, `/events/:eventId`) y `/monitoring/items/:fileName` SHALL seguir funcionando mediante redirects o resolución retrocompatible, con status equivalente a `history.replace` (no `push`) para no acumular entradas en el back-stack.

#### Scenario: Deep-link viejo a run detail
- **WHEN** usuario abre `http://localhost:5173/runs/abc-123-xyz`
- **THEN** el router redirige a `http://localhost:5173/monitoring/runs/abc-123-xyz`
- **AND** `RunDetail` se renderiza con el `correlationId=abc-123-xyz`
- **AND** el back del browser desde la nueva URL vuelve a lo que estaba antes de la URL vieja (no al deep-link viejo)

#### Scenario: Navegación desde RunDetail a un lote con ruta por corrida
- **WHEN** usuario hace click en el lote `price-batch-0-0.xml` dentro de `RunDetail` de la corrida `230ce167-abc`
- **THEN** el router navega a `/monitoring/runs/230ce167-abc/items/price-batch-0-0.xml`
- **AND** `ItemDetail` consulta el ítem usando tanto `correlationId` como `fileName`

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
- **WHEN** developer ejecuta `rg "#(752458|501239|9E3A79|E94B35|8C2B6A|0F0E13|1B1822|1E1A27|382E47|F4F4F6|A19EAB|747080)" liverflow-ui/src/`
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

### Requirement: Identidad visual y marca LiverFlow en el frontend

El frontend (`liverflow-ui`) SHALL presentar la marca **LiverFlow** en el título del documento HTML (`index.html`), en el encabezado y pie del `AppShell`, en el encabezado principal de `HomePage` (`/`) sobre el dashboard de dominios, y en los breadcrumbs/eyebrows de `RunsDashboard` y `EventsExplorer`, sin alterar las rutas de navegación.

#### Scenario: Título y encabezados muestran LiverFlow
- **WHEN** el usuario carga la aplicación web en cualquier ruta
- **THEN** `<title>` del documento es `LiverFlow`
- **AND** el encabezado del `AppShell` muestra `LiverFlow`
- **AND** el pie de página del `AppShell` referencia `liverflow-ui`

#### Scenario: HomePage identifica LiverFlow y preserva entity-compiler
- **WHEN** el usuario visita la ruta raíz `/`
- **THEN** el eyebrow principal muestra `LiverFlow`
- **AND** el dashboard renderiza la card del dominio `Servicios Retail` haciendo referencia a `entity-compiler` en su descripción

### Requirement: Página específica por dominio en `/domains/:domainId`

El UI SHALL responder la ruta `/domains/:domainId` con una página `DomainDetailPage` que muestra el encabezado del dominio seleccionado, un enlace para volver al dashboard de dominios (`/`), y las 2 cards hero operativas del dominio: `"Ingesta Manual"` (que navega a `/ingestion`) y `"Monitoreo"` (que navega a `/monitoring`). Si el `:domainId` solicitado no existe en el catálogo de dominios, el UI SHALL renderizar la vista `<NotFound />` (`404`).

#### Scenario: Navegación al dominio Servicios Retail
- **WHEN** el usuario hace click en la card de `"Servicios Retail"` en `/` o navega directamente a `/domains/servicios-retail`
- **THEN** el UI renderiza `DomainDetailPage` con el encabezado `"Servicios Retail"`, el enlace `"Volver a dominios"` hacia `/` y las 2 cards hero `"Ingesta Manual"` (`/ingestion`) y `"Monitoreo"` (`/monitoring`)

#### Scenario: Navegación a un dominio inexistente
- **WHEN** el usuario navega a `/domains/inexistente`
- **THEN** el UI renderiza el componente `<NotFound />` (`404`)

### Requirement: Función de agregación de salud por dominio (`aggregateDomainHealth`)

El UI SHALL proveer una función pura `aggregateDomainHealth(endpointNames, endpointsMap, hasReceivedSnapshot)` que calcula la salud agregada de un dominio (`UP`, `DOWN` o `UNKNOWN`) cruzando la lista `endpoints` del dominio con el estado global de `externalHealth`: es `DOWN` si al menos un endpoint del dominio está en `DOWN`; es `UNKNOWN` si aún no se recibió el snapshot inicial, si el dominio no tiene endpoints asociados, o si ninguno está `DOWN` y al menos uno está `UNKNOWN` o ausente; y es `UP` únicamente cuando todos los endpoints del dominio están en `UP`.

#### Scenario: Todos los endpoints del dominio están UP
- **WHEN** el dominio `"servicios-retail"` declara `endpoints: ["estate-manager"]` y el state de `externalHealth` tiene `estate-manager = UP` con `hasReceivedSnapshot = true`
- **THEN** `aggregateDomainHealth` retorna `UP`

#### Scenario: Al menos un endpoint del dominio está DOWN
- **WHEN** un dominio declara `endpoints: ["estate-manager", "secondary-api"]` y sus estados son `UP` y `DOWN` respectivamente
- **THEN** `aggregateDomainHealth` retorna `DOWN`

#### Scenario: Algún endpoint está UNKNOWN y ninguno está DOWN
- **WHEN** un dominio declara `endpoints: ["estate-manager"]` y el endpoint está en `UNKNOWN` (o aún no llegó `external-health.snapshot`)
- **THEN** `aggregateDomainHealth` retorna `UNKNOWN`

### Requirement: Visualización de lotes de precios, SKUs individuales y XML on-demand en `ItemDetail`

Cuando el usuario inspecciona un ítem de lote (`parsed.data.isBatch == true`, p.ej. `price-batch-0-0.xml` de la entidad `prices`), `ItemDetail` SHALL mostrar el conteo de SKUs (`skuCount`), la tabla de precios individuales por SKU (`epl` y `eplf` con su `priceCents`, `currencyId`, `revision`, `startDate`, `endDate` y `publicationInfo`) obtenida de `GET /api/pipeline/runs/{correlationId}/items/{fileName}/skus`, y un botón para cargar bajo demanda el XML del lote desde `GET /api/pipeline/runs/{correlationId}/items/{fileName}/xml`.

#### Scenario: Renderizado de lote de precios con desglose de SKUs
- **WHEN** el usuario navega a `/monitoring/runs/230ce167-abc/items/price-batch-0-0.xml`
- **THEN** `ItemDetail` muestra el resumen del lote (`skuCount: 3`, lista de SKUs)
- **AND** consulta `GET /api/pipeline/runs/230ce167-abc/items/price-batch-0-0.xml/skus` y renderiza cada SKU con sus precios `epl` y `eplf`

#### Scenario: Carga bajo demanda del XML crudo del lote desde `priceBatches`
- **WHEN** el usuario hace click en `"Ver XML del batch"` dentro de `ItemDetail` de un lote de precios
- **THEN** el UI consulta `GET /api/pipeline/runs/{correlationId}/items/{fileName}/xml` y muestra el `xmlContent` devuelto en un bloque de código con opción de copiar
