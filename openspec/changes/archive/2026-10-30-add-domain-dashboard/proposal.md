# Proposal: add-domain-dashboard

## Why

La pantalla principal de LiverFlow (`/`) hoy muestra dos tarjetas estáticas ("Ingesta Manual" y "Monitoreo") que obligan al operador a entrar primero al listado de runs para saber si el ecosistema está saludable o si hay corridas atoradas/con error. A medida que Comercio Unificado incorpora nuevos dominios operativos más allá de **Servicios Retail** (por ejemplo, un futuro dominio **Tenders**), el operador necesita una vista ejecutiva en `/` donde cada card represente un **dominio completo** con su estado de salud agregado (`UP` / `DOWN` / `UNKNOWN`) y sus contadores de runs en tiempo real (`en curso`, `OK`, `con error`), sin acoplar la estructura de la UI a un único dominio fijo.

## What Changes

- **Catálogo declarativo de dominios en `liverflow-backend`**:
  - Configurar bajo `monitor.domains.*` en `application.yml` la definición de dominios de Comercio Unificado (nombre visible, descripción, lista de entidades asociadas `entities`, lista de endpoints de salud externa `endpoints`, y flag `default-domain` para asociar runs legacy o sin entidad mapeada).
  - Incluir por defecto el dominio `servicios-retail` ("Servicios Retail") agrupando las entidades de `entity-compiler` (`exrates`, `exchangerate`, `user`, `store`, `commercialhierarchy`, `letters`, `employee`, `subbrand`) y el endpoint externo `estate-manager`.
- **Asociación retrocompatible de runs a dominios y agregación en MongoDB**:
  - Asociar cada `PipelineRun` a su dominio mediante el catálogo declarativo (`entity` → `domainId`, con fallback al dominio marcado como default `servicios-retail` cuando `entity` es `null` o no coincide con otro dominio), **sin modificar ni romper** el schema Mongo existente (`pipelineRuns`) ni requerir migración de documentos ya persistidos.
  - Calcular los contadores de runs por estado (`inProgress`, `completed`, `failed`) mediante una consulta agregada en MongoDB sobre `pipelineRuns`, evitando contadores en memoria que puedan desincronizarse tras reinicios o reordenamientos.
- **Nuevo endpoint REST aditivo `GET /api/pipeline/domains`**:
  - Exponer en `liverflow-backend` el listado de dominios configurados junto con sus metadatos (`id`, `name`, `description`, `entities`, `endpoints`) y sus contadores agregados de runs (`inProgress`, `completed`, `failed`, `total`), preservando intactos todos los endpoints REST y wire-formats WebSocket existentes.
- **Dashboard de Cards de Dominio en la ruta `/` de `liverflow-ui`**:
  - Transformar `HomePage` (`/`) en un dashboard dinámico de cards de dominio alimentado por `GET /api/pipeline/domains` y el estado de salud externa en Redux (`externalHealthSlice`).
  - Mostrar en cada card:
    1. **Salud agregada del dominio** (`UP` / `DOWN` / `UNKNOWN`) calculada a partir de los endpoints externos asociados al dominio en el canal WebSocket `external-health`.
    2. **Contadores de runs por estado**: `en curso` (`UPLOADED`, `DISPATCHED`, `IN_PROGRESS`), `OK` (`COMPLETED`) y `con error` (`PARTIAL`, `STALLED`).
    3. Acciones directas hacia el monitoreo de runs (`/monitoring`) e ingesta manual (`/ingestion`).
  - Actualizar los contadores en tiempo real reutilizando los eventos WebSocket existentes (`run.created` y `run.updated` en el topic `runs`) mediante invalidación de tags RTK Query + fallback a polling REST cuando `MONITOR_WS_ENABLED=false` o el WebSocket está desconectado.

## Capabilities

### New Capabilities

*(Ninguna — se extienden las capacidades existentes del backend y frontend de LiverFlow).*

### Modified Capabilities

- `pos-entity-monitor`: Añade configuración declarativa de dominios (`monitor.domains.*`), agregación MongoDB de contadores de runs por dominio/estado compatible con documentos existentes, y el nuevo endpoint aditivo `GET /api/pipeline/domains`.
- `pos-entity-monitor-ui`: Modifica la vista raíz `/` (`HomePage`) para renderizar el dashboard dinámico de cards por dominio con salud agregada (`UP` / `DOWN` / `UNKNOWN`) y contadores de runs en tiempo real (`en curso`, `OK`, `con error`) sincronizados vía WebSocket y polling fallback.

## Impact

- **Backend (`liverflow-backend`)**:
  - `src/main/resources/application.yml`: nueva sección declarativa `monitor.domains.servicios-retail`.
  - `shared/core` y `query/`: modelo de resumen de dominio, puerto de lectura agregada en `PipelineRunRepositoryPort` (implementado en `MongoPipelineRunRepositoryAdapter`), servicio de consulta y controlador REST `GET /api/pipeline/domains` respetando los tests de frontera hexagonal (`CoreNoFrameworkImportsTest`, `ApplicationFrameworkWhitelistTest`, `QueryFeatureBoundaryTest`).
- **Frontend (`liverflow-ui`)**:
  - `src/api/types.ts` y `src/api/apiSlice.ts`: tipos `DomainSummaryDto` y query `getDomains` con tag `"DomainSummary"` (invalidado en `useRealtimeInvalidation` al recibir `run.created` / `run.updated`).
  - `src/features/externalHealth/`: selector/helper puro de agregación de salud por dominio (`aggregateDomainHealth`).
  - `src/app/HomePage.tsx`: reemplazo de las cards estáticas por el grid de `DomainCard`s más acceso rápido a herramientas del dominio.
- **Invariantes preservadas**:
  - Schema Mongo (`pipelineEvents`, `pipelineRuns`, `pipelineItems`) 100% compatible hacia atrás.
  - Los 6 endpoints REST existentes y los 5 wire-formats de WebSocket permanecen sin cambios.
  - Sin autenticación en `/api/pipeline/**`.
  - `MONITOR_WS_ENABLED=false` sigue deshabilitando WebSocket y el prober externo juntos.
