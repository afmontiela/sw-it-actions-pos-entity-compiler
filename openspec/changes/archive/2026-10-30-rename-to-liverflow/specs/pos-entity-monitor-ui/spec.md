# Spec Delta

## ADDED Requirements

### Requirement: Identidad visual y marca LiverFlow en el frontend

El frontend (`liverflow-ui`) SHALL presentar la marca **LiverFlow** en el título del documento HTML (`index.html`), en el encabezado y pie del `AppShell`, en el encabezado y subtítulo de la tarjeta de monitoreo en `HomePage`, y en los breadcrumbs/eyebrows de `RunsDashboard` y `EventsExplorer`, sin alterar las rutas de navegación ni la referencia a `entity-compiler` en la tarjeta de ingesta manual.

#### Scenario: Título y encabezados muestran LiverFlow
- **WHEN** el usuario carga la aplicación web en cualquier ruta
- **THEN** `<title>` del documento es `LiverFlow`
- **AND** el encabezado del `AppShell` muestra `LiverFlow`
- **AND** el pie de página del `AppShell` referencia `liverflow-ui`

#### Scenario: HomePage identifica LiverFlow y preserva entity-compiler
- **WHEN** el usuario visita la ruta raíz `/`
- **THEN** el eyebrow principal muestra `LiverFlow`
- **AND** la card de "Monitoreo" muestra el subtítulo `liverflow-backend`
- **AND** la card de "Ingesta Manual" conserva el subtítulo `entity-compiler`

## MODIFIED Requirements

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
