# Spec Delta: pos-entity-monitor-ui

## MODIFIED Requirements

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

## ADDED Requirements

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
