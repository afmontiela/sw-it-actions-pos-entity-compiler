# pos-entity-monitor-ui Specification

## Purpose

Define el comportamiento observable del dashboard web (`pos-entity-monitor-ui`) que consume la API REST y el canal WebSocket del servicio `pos-entity-monitor` para visualizar en tiempo real el estado de los pipelines de ingesta (runs, items, eventos crudos) y la salud de los endpoints HTTP externos de los que depende el flujo (hoy Estate Manager). El UI es un consumidor puro — no muta estado del backend, no autentica usuarios, y degrada gracefully a polling REST cuando el canal WebSocket no está disponible.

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
