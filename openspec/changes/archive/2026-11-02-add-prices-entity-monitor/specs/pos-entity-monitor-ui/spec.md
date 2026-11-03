# Spec Delta

## ADDED Requirements

### Requirement: Visualización de lotes de precios, SKUs individuales y XML on-demand en `ItemDetail`

Cuando el usuario inspecciona un ítem de lote (`parsed.data.isBatch == true`, p.ej. `price-batch-0-0.xml` de la entidad `prices`), `ItemDetail` SHALL mostrar el conteo de SKUs (`skuCount`), la tabla de precios individuales por SKU (`epl` y `eplf` con su `priceCents`, `currencyId`, `revision`, `startDate`, `endDate` y `publicationInfo`) obtenida de `GET /api/pipeline/runs/{correlationId}/items/{fileName}/skus`, y un botón para cargar bajo demanda el XML del lote desde `GET /api/pipeline/runs/{correlationId}/items/{fileName}/xml`.

#### Scenario: Renderizado de lote de precios con desglose de SKUs
- **WHEN** el usuario navega a `/monitoring/runs/230ce167-abc/items/price-batch-0-0.xml`
- **THEN** `ItemDetail` muestra el resumen del lote (`skuCount: 3`, lista de SKUs)
- **AND** consulta `GET /api/pipeline/runs/230ce167-abc/items/price-batch-0-0.xml/skus` y renderiza cada SKU con sus precios `epl` y `eplf`

#### Scenario: Carga bajo demanda del XML crudo del lote desde `priceBatches`
- **WHEN** el usuario hace click en `"Ver XML del batch"` dentro de `ItemDetail` de un lote de precios
- **THEN** el UI consulta `GET /api/pipeline/runs/{correlationId}/items/{fileName}/xml` y muestra el `xmlContent` devuelto en un bloque de código con opción de copiar

## MODIFIED Requirements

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
