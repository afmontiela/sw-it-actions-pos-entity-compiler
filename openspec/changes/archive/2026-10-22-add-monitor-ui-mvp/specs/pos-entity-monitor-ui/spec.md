# Spec Delta

## Purpose

Frontend MVP read-only que materializa la trazabilidad de la pipeline del `pos-entity-monitor` consumiendo su REST API. Expone a operadores de negocio un dashboard de runs, detalle de run con diagrama de pipeline, detalle de item, y explorador de eventos — accesibles vía browser sin credenciales adicionales (perímetro de infra).

## ADDED Requirements

### Requirement: Scaffolding del módulo frontend standalone

El sistema SHALL incluir un nuevo módulo `pos-entity-monitor-ui/` en la raíz del monorepo, hermano de `entity-compiler/` y `pos-entity-monitor/`, con su propio `package.json`. El módulo SHALL ser independiente del build Maven (no referenciado en el `pom.xml` raíz) y buildeable con un comando Node estándar (`npm run build`) que produzca estáticos listos para servirse (`dist/`).

#### Scenario: El build Maven no incluye ni requiere el módulo UI
- **WHEN** se ejecuta `mvn clean package` desde la raíz del monorepo
- **THEN** el build termina con éxito sin necesidad de Node, npm, ni archivos de `pos-entity-monitor-ui/`
- **AND** el fat-jar `pos-entity-monitor/target/pos-entity-monitor-*.jar` NO contiene archivos del módulo UI

#### Scenario: El build del UI es independiente del backend
- **WHEN** se ejecuta `npm install` seguido de `npm run build` desde `pos-entity-monitor-ui/`
- **THEN** el comando termina con exit 0 sin necesidad de Java, Maven, ni ningún artefacto del backend
- **AND** genera un directorio `pos-entity-monitor-ui/dist/` con al menos un `index.html` y assets JS/CSS

#### Scenario: Node 20+ requerido
- **WHEN** se intenta correr `npm install` con Node 18.x o anterior
- **THEN** el comando falla o advierte, y el `package.json` declara `"engines": { "node": ">=20" }` para hacer el requerimiento explícito

### Requirement: Dashboard paginado de runs

El sistema SHALL exponer una pantalla raíz (`/`) que consume `GET /api/pipeline/runs` y muestra una tabla paginada de runs con las columnas mínimas: `correlationId`, `entity`, `status`, `counters.parsed/expectedItems`, `lastEventAt`. SHALL ofrecer controles para filtrar por `status` (dropdown con los 6 valores válidos), `entity` (input), rango de fechas (`from`/`to`), y navegar entre páginas respetando el envelope `{items, totalCount, page, pageSize}` que devuelve la API.

#### Scenario: Carga inicial muestra la primera página
- **WHEN** el usuario abre la ruta `/` con la UI apuntando a un backend con N > 50 runs
- **THEN** la tabla muestra como máximo 50 filas (pageSize default)
- **AND** el footer de paginación muestra `page=0`, `totalCount=N`, y botones para avanzar/retroceder

#### Scenario: Filtro por status actualiza la query
- **WHEN** el usuario selecciona `COMPLETED` en el dropdown de status
- **THEN** la UI dispara `GET /api/pipeline/runs?status=COMPLETED&page=0&pageSize=50`
- **AND** la tabla se re-renderiza con los resultados filtrados

#### Scenario: Clic en una fila navega al detalle
- **WHEN** el usuario hace clic en una fila de la tabla cuyo `correlationId` es `34f50155-abc`
- **THEN** el router navega a `/runs/34f50155-abc`

#### Scenario: La UI maneja 400 del backend por parámetro inválido
- **WHEN** la UI dispara una request con un parámetro mal construido y el backend responde `400 {error, message, path}`
- **THEN** la UI muestra un banner de error con el `message` del backend, sin crashear ni mostrar un stacktrace de JavaScript

#### Scenario: Estado vacío
- **WHEN** la respuesta tiene `items=[]` y `totalCount=0`
- **THEN** la tabla muestra un empty-state ilustrativo (p.ej. "No hay runs que coincidan con los filtros") en lugar de una tabla vacía

### Requirement: Detalle de run con diagrama de pipeline

El sistema SHALL exponer una pantalla `/runs/:correlationId` que consume `GET /api/pipeline/runs/{correlationId}` y renderiza la pipeline como un diagrama interactivo con 4 nodos conectados en secuencia: `GCS Upload` → `Orchestrator` → `Worker Messaging Request` → `Worker Messaging Response`. Cada nodo SHALL mostrar visualmente su estado (p.ej. pendiente/activo/completado/error) derivado del `status` del run, los `counters` y los timestamps correspondientes (`uploadedAt`, `dispatchedAt`, `lastEventAt`, `completedAt`). Debajo del diagrama, SHALL mostrar la lista paginada de items del run obtenida vía `GET /api/pipeline/runs/{correlationId}/items`.

#### Scenario: Run completado muestra los 4 nodos verdes
- **WHEN** el usuario navega a `/runs/<cid>` donde el run tiene `status=COMPLETED`, `counters.parsed == counters.expectedItems` y `completedAt` no nulo
- **THEN** los 4 nodos del diagrama se renderizan en estado "completado" (color de éxito, sin animación de pulso)
- **AND** cada nodo muestra su timestamp correspondiente y un contador cuando aplica

#### Scenario: Run en progreso muestra la stage activa animada
- **WHEN** el usuario navega a `/runs/<cid>` donde el run tiene `status=IN_PROGRESS` y `counters.parsed < counters.expectedItems`
- **THEN** los nodos anteriores a la stage activa se renderizan como "completado"
- **AND** la stage activa (`Worker Messaging Request`) muestra una animación de pulso o progreso visual que la diferencia de las demás

#### Scenario: Run STALLED muestra la stage detenida en estado de alerta
- **WHEN** el usuario navega a `/runs/<cid>` donde el run tiene `status=STALLED`
- **THEN** la stage detenida se renderiza con el color de alerta de la paleta
- **AND** la UI muestra el timestamp del último evento (`lastEventAt`) de forma prominente

#### Scenario: 404 del backend muestra not-found
- **WHEN** el usuario navega a `/runs/no-existe` y el backend responde `404 {error:"NOT_FOUND", message:"PipelineRun not found: ...", path:...}`
- **THEN** la UI muestra una pantalla not-found con un link de regreso al dashboard
- **AND** NO muestra un stacktrace de JavaScript ni el raw del response

#### Scenario: El diagrama es responsivo
- **WHEN** el usuario abre `/runs/<cid>` en una ventana de ancho < 768px
- **THEN** el diagrama se re-acomoda (vertical o con zoom-to-fit) para ser legible sin scroll horizontal

### Requirement: Detalle de item por fileName

El sistema SHALL exponer una pantalla `/items/:fileName` que consume `GET /api/pipeline/items/{fileName}` y muestra el XML parseado (`parsed.data` como tabla key/value), la lista de responses recibidas (con sus timestamps y status), y un link navegable al run padre (`/runs/:correlationId`). El routing SHALL preservar extensiones de archivo (p.ej. `.xml`) en el path variable sin truncarlas.

#### Scenario: Item con fileName terminado en .xml se resuelve correctamente
- **WHEN** el usuario navega a `/items/exchangeRate-6ace620f04695a1dd1dedfed.xml`
- **THEN** el router captura el `fileName` completo (incluyendo `.xml`) y dispara `GET /api/pipeline/items/exchangeRate-6ace620f04695a1dd1dedfed.xml`
- **AND** si el backend responde `200`, la UI muestra el detalle con todos los campos de `parsed.data`

#### Scenario: Item con 0 responses muestra estado pendiente
- **WHEN** el item tiene `status=PARSED` y `responses=[]`
- **THEN** la sección de responses muestra un empty-state explicando que aún no se ha recibido respuesta
- **AND** el campo de status se renderiza con el color correspondiente a "pendiente" en la paleta

#### Scenario: Navegación al run padre
- **WHEN** el usuario hace clic en el link "ver run padre" del detalle de item
- **THEN** el router navega a `/runs/{correlationId}` donde `correlationId` viene del campo del item

### Requirement: Explorador filtrable de eventos

El sistema SHALL exponer una pantalla `/events` que consume `GET /api/pipeline/events`. SHALL exigir que el usuario proporcione **al menos uno** de los filtros (`correlationId`, `listener`, `stage`) antes de disparar la query, consistente con el requerimiento del backend. SHALL mostrar los eventos resultantes ordenados por `publishTime asc` con las columnas: `publishTime`, `listener`, `stage`, `messageId`, acción para expandir el `payloadRaw` y `attributes`.

#### Scenario: La UI no dispara requests sin filtro
- **WHEN** el usuario abre `/events` por primera vez y aún no ha proporcionado ningún filtro
- **THEN** la UI muestra un formulario de filtros y un mensaje "Introduce al menos un filtro para explorar eventos", y NO dispara ninguna request a la API
- **AND** así se evita el `400` innecesario del backend

#### Scenario: Filtro por listener dispara la query
- **WHEN** el usuario selecciona `listener=gcs-upload` y rango `from=hoy 00:00Z`
- **THEN** la UI dispara `GET /api/pipeline/events?listener=gcs-upload&from=<iso>` y renderiza los resultados

#### Scenario: Expandir un evento muestra payload y attributes
- **WHEN** el usuario hace clic en una fila para expandirla
- **THEN** la UI muestra el `payloadRaw` (incluyendo el formato `0x<hex>` cuando aplique) y el map `attributes` en un bloque legible, sin modificar el contenido

### Requirement: Polling automático configurable

El sistema SHALL refrescar automáticamente los datos de las pantallas de dashboard y detalle de run invocando los endpoints `GET /api/pipeline/runs` y `GET /api/pipeline/runs/{correlationId}` a intervalos regulares. El intervalo SHALL ser configurable por variable de entorno de build (`VITE_POLLING_INTERVAL_MS`, default `5000`). SHALL permitir desactivar el polling (`VITE_POLLING_INTERVAL_MS=0`) para entornos de debugging. SHALL cancelar el polling cuando el componente se desmonta o la pestaña del browser pierde visibilidad.

#### Scenario: El dashboard se actualiza cada 5 segundos por default
- **WHEN** el usuario está en `/` con la UI buildeada sin override de `VITE_POLLING_INTERVAL_MS`
- **THEN** la UI dispara una nueva request a `/api/pipeline/runs` cada 5 segundos aproximadamente
- **AND** la actualización NO causa un re-render que haga parpadear la tabla visiblemente

#### Scenario: Polling desactivado
- **WHEN** la UI fue buildeada con `VITE_POLLING_INTERVAL_MS=0`
- **THEN** el dashboard carga una sola vez al montar y NO dispara requests periódicas

#### Scenario: Polling se pausa con la pestaña oculta
- **WHEN** el usuario cambia a otra pestaña del browser y la pestaña del dashboard queda oculta por > 30 segundos
- **THEN** las requests periódicas se pausan mientras la pestaña está oculta y se reanudan al volver

### Requirement: Theming "friendly dashboard" (violet + light + accent pink)

El sistema SHALL aplicar un tema "friendly dashboard" moderno — paleta violet brand sobre fondo claro con 1 accent coral/pink para el card de énfasis máximo. Los 4 tokens semánticos SHALL ser: `primary` = `#6c5ce7` (violet brand — sidebar, CTAs, nav activo, iconos destacados), `background` = `#f4f5fa` (fondo base gris-violeta muy claro), `foreground` = `#2d2c4f` (texto azul-marino oscuro, WCAG AAA contra el bg), `border-contrast` = `#e3e5ee` (divisor light default). Un 5º token `accent-pink` = `#f06c9b` SHALL existir reservado para 1 solo card de énfasis máximo por pantalla (patrón hero coral del dashboard de referencia). SHALL exponer escalas extendidas `primary.50`–`primary.900`, `accent-pink.{light,deep,soft}`, variantes de superficie (`background.raised` = `#ffffff` cards, `background.sunken` = `#eceef5` tracks/inputs), y niveles de texto (`foreground.{muted,subtle,onPrimary}`) sobre el mismo eje para jerarquizar sin salir de la paleta. SHALL asegurar contraste WCAG AA mínimo para texto principal y status indicators sobre el fondo claro.

#### Scenario: El primario violet se usa para CTAs y la sidebar
- **WHEN** se renderiza cualquier botón primario (p.ej. "Aplicar filtros", "Ver run padre")
- **THEN** el color de fondo del botón usa el gradiente violet (`gradient-primary`, de `#6c5ce7` a `#4836b3`) con texto `foreground.onPrimary` (`#ffffff`), cumpliendo WCAG AA (contraste ≥ 4.5:1)
- **AND** el botón tiene un lift sombra suave (`shadow-lift`), NO un glow neon brillante
- **AND** la sidebar lateral usa `gradient-primary-dark` como fondo con íconos claros, matcheando el patrón de dashboard friendly

#### Scenario: El fondo base es claro, no oscuro
- **WHEN** se inspecciona el `background-color` computado del `body`
- **THEN** el valor es `#f4f5fa` (gris-violeta muy claro, no `#ffffff` puro ni ninguna variante dark)
- **AND** el fondo tiene un glow radial violeta MUY sutil en la esquina superior izquierda, sin grids ni patrones oscuros

#### Scenario: Las cards son blancas con sombra suave
- **WHEN** se renderiza un `Card variant="default"`
- **THEN** el background es `#ffffff` (`background.raised`), el borde es `border-contrast-soft`, la sombra es `shadow-card` (drop violet-tinted sutil, NO neon glow)
- **AND** el border-radius es `rounded-2xl` (20px) para un look amigable

#### Scenario: El accent coral se usa como hero destacado único
- **WHEN** se renderiza un `Card variant="heroPink"` (p.ej. el card "Status" de `RunDetail` cuando el run está en progreso)
- **THEN** usa el gradiente `gradient-accent-pink` (de `#f78ca2` a `#f06c9b`) con texto `foreground.onPrimary` y sombra `shadow-hero-pink`
- **AND** se usa UN solo card de este tipo por pantalla para preservar la jerarquía visual

#### Scenario: La sidebar lateral reemplaza la top-nav
- **WHEN** el usuario accede a cualquier ruta del UI
- **THEN** el layout tiene una sidebar violet fija a la izquierda (ancho 80px) con íconos SVG inline y un pill animado (`layoutId="sidebar-pill"`) marcando la ruta activa
- **AND** el topbar principal tiene branding sutil (sin nav items, que viven en la sidebar)

#### Scenario: El texto principal es un tono azul-marino oscuro
- **WHEN** se renderiza texto de lectura (párrafos, celdas de tabla, labels) sobre el fondo base
- **THEN** el color computado del texto es `#2d2c4f` (`foreground`)
- **AND** el contraste contra `#f4f5fa` cumple WCAG AAA (≥ 7:1)

#### Scenario: Los 5 tokens están definidos como fuente única
- **WHEN** se inspecciona `tailwind.config.ts`
- **THEN** los 5 colores (`#6c5ce7`, `#f4f5fa`, `#2d2c4f`, `#e3e5ee`, `#f06c9b`) están declarados como tokens con nombres semánticos (`primary`, `background`, `foreground`, `border-contrast`, `accent-pink`) con escalas extendidas derivadas del mismo eje
- **AND** NO hay hex hardcodeados en componentes (`src/**/*.{ts,tsx}` fuera de `src/index.css` y `tailwind.config.ts`)

#### Scenario: Las superficies tienen jerarquía visual sin salir de la paleta
- **WHEN** se renderizan múltiples contenedores superpuestos (page bg, card, hero card, código embebido, progress track)
- **THEN** cada capa usa un tono distinto del mismo eje (`background` base, `background.raised` para cards, `background.sunken` para tracks/inputs, `gradient-primary` para hero violeta, `gradient-accent-pink` para hero coral)
- **AND** la jerarquía es visible pero amigable, con bordes suaves y sombras drop violet-tinted, sin contrastes abruptos

### Requirement: Animaciones y estética futurista

El sistema SHALL incorporar micro-animaciones (fade-ins, slide-ins, pulsos sobre elementos activos del diagrama de pipeline) y recursos visuales con estética futurista (p.ej. gradientes sutiles entre primario y carbón, bordes finos neon, glassmorphism en cards). Las animaciones SHALL respetar la preferencia `prefers-reduced-motion` del sistema operativo del usuario.

#### Scenario: Transiciones de página son animadas
- **WHEN** el usuario navega entre pantallas (dashboard ↔ detalle)
- **THEN** la transición incluye una animación corta (< 400ms) de fade o slide, no un cambio instantáneo

#### Scenario: Respeto a prefers-reduced-motion
- **WHEN** el sistema operativo del usuario tiene `prefers-reduced-motion: reduce`
- **THEN** las animaciones no esenciales se desactivan o se reducen a transiciones instantáneas, manteniendo la funcionalidad intacta

### Requirement: Manejo de errores HTTP del lado cliente

El sistema SHALL interpretar las 3 clases de respuestas de error del backend (`400`, `404`, `500` con shape `{error, message, path}`) y mostrarlas al usuario de forma legible. SHALL distinguir visualmente entre error recuperable (p.ej. filtro inválido → banner inline), not-found (pantalla dedicada), y error del servidor (toast/banner con opción de reintentar). SHALL NO exponer stacktraces, nombres de clases Java, ni raw JSON de error al usuario final.

#### Scenario: 400 muestra el mensaje del backend
- **WHEN** la UI recibe `400 {error:"BAD_REQUEST", message:"Invalid value for parameter 'pageSize': 'abc'", path:...}`
- **THEN** se muestra un banner inline con el texto del `message`, mantenieno visible el formulario para corregir el input

#### Scenario: 404 muestra pantalla not-found
- **WHEN** la UI recibe `404 {error:"NOT_FOUND", message:"PipelineRun not found: correlationId=xyz", path:...}` en una vista de detalle
- **THEN** se renderiza una pantalla not-found con el `message` del backend y un link para volver al dashboard

#### Scenario: 500 muestra toast con opción de reintentar
- **WHEN** la UI recibe `500 {error:"INTERNAL_ERROR", message:<msg genérico>, path:...}`
- **THEN** se muestra un toast de error con el `message` del backend y un botón "Reintentar" que vuelve a disparar la última request fallida

#### Scenario: Error de red (CORS, backend caído)
- **WHEN** la UI dispara una request y el fetch falla con un error de red (CORS bloqueado, backend no responde)
- **THEN** se muestra un toast genérico "No se pudo contactar al monitor" sin exponer detalles técnicos
- **AND** la UI NO se queda en estado de loading infinito

### Requirement: Routing con React Router v6

El sistema SHALL definir las rutas de la aplicación con React Router v6 (SPA client-side) en 4 rutas públicas: `/` (dashboard de runs), `/runs/:correlationId` (detalle de run), `/items/:fileName` (detalle de item, con el regex que preserve la extensión), `/events` (explorador). SHALL definir una ruta catch-all `*` que muestre una pantalla 404 cuando el path no coincida con ninguna de las anteriores.

#### Scenario: Deep-link directo a un detalle
- **WHEN** el usuario abre directamente la URL `http://<host>/runs/34f50155-abc` en una pestaña nueva
- **THEN** la UI resuelve la ruta, dispara la query y renderiza el detalle sin pasar primero por el dashboard

#### Scenario: Path no reconocido muestra 404 de UI
- **WHEN** el usuario navega a una ruta como `/basura/no-definida`
- **THEN** se muestra una pantalla 404 de la UI con un link para volver al dashboard

#### Scenario: Browser back/forward funcionan
- **WHEN** el usuario navega dashboard → detalle → items → dashboard y luego usa el botón "atrás" del browser
- **THEN** el historial de rutas se preserva correctamente y la UI re-renderiza cada paso

### Requirement: Configuración de API endpoint por entorno

El sistema SHALL leer la URL base del backend en tiempo de build desde la variable de entorno `VITE_API_BASE_URL` (default `http://localhost:8081` para dev). SHALL concatenar los paths `/api/pipeline/**` sobre esa base para construir todas las requests. SHALL incluir un archivo `.env.example` con los valores por defecto y comentarios de cada variable.

#### Scenario: Dev local usa localhost:8081
- **WHEN** no se setea `VITE_API_BASE_URL` y se corre `npm run dev`
- **THEN** las requests se dirigen a `http://localhost:8081/api/pipeline/**`

#### Scenario: Prod usa el host configurado
- **WHEN** se buildea con `VITE_API_BASE_URL=https://monitor.liverpool.com.mx` y se despliega el `dist/`
- **THEN** todas las requests van a `https://monitor.liverpool.com.mx/api/pipeline/**`

#### Scenario: .env.example está presente
- **WHEN** se clona el repo y se abre `pos-entity-monitor-ui/.env.example`
- **THEN** el archivo lista `VITE_API_BASE_URL`, `VITE_POLLING_INTERVAL_MS`, y cualquier otra variable `VITE_*` relevante, con comentarios y valores de ejemplo

### Requirement: Documentación operativa del módulo UI

El sistema SHALL incluir un `README.md` en `pos-entity-monitor-ui/` con instrucciones de setup (requisitos de Node, `npm install`), dev (`npm run dev` + proxy / CORS requerido), build (`npm run build`), deploy (opciones Nginx / GCS bucket / Cloud Run estático), y troubleshooting (CORS bloqueado, backend no responde). `AGENTS.md` SHALL incluir una sección "Frontend UI (pos-entity-monitor-ui)" con stack, convenciones, y gotchas específicos.

#### Scenario: README cubre dev workflow
- **WHEN** un contribuidor nuevo abre `pos-entity-monitor-ui/README.md`
- **THEN** encuentra los pasos exactos para correr el UI contra un backend local, incluyendo el valor exacto a exportar en `MONITOR_API_CORS_ORIGINS` del backend

#### Scenario: AGENTS.md menciona el módulo
- **WHEN** un agente futuro lee `AGENTS.md`
- **THEN** encuentra una sección dedicada al módulo UI que explica cómo encaja en el monorepo, por qué está fuera del build Maven, y los gotchas comunes
