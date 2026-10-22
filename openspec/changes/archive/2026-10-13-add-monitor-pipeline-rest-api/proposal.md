# Proposal

## Why

El `pos-entity-monitor` ya persiste en Mongo los eventos del pipeline (`pipelineEvents`), los runs agregados por `correlationId` (`pipelineRuns`) y los items parseados por XML (`pipelineItems`), pero la única forma de inspeccionar esos datos hoy es `mongosh`. Para habilitar un dashboard web que pinte la trazabilidad end-to-end (`gcs-upload` → `orchestrator` → `worker-messaging-request` → `worker-messaging-response`) de las entidades ingestadas, necesitamos exponer las 3 colecciones por una API HTTP consumible desde un frontend futuro.

## What Changes

- **ADD** una capa REST `/api/pipeline/**` en el mismo módulo `pos-entity-monitor` (puerto `8081`, misma JVM que los listeners de Pub/Sub) que expone las 3 colecciones existentes en modo **read-only**:
  - `GET /api/pipeline/runs` — listado paginado con filtros `?status=`, `?entity=`, `?from=`, `?to=` (rango de `lastEventAt`), ordenamiento por `lastEventAt desc` por defecto.
  - `GET /api/pipeline/runs/{correlationId}` — detalle del run (documento completo de `pipelineRuns`).
  - `GET /api/pipeline/runs/{correlationId}/items` — listado de `pipelineItems` cuyo `correlationId` coincide (paginado, filtrable por `?status=`).
  - `GET /api/pipeline/items/{fileName}` — detalle de un item (documento completo de `pipelineItems`).
  - `GET /api/pipeline/events` — listado paginado filtrable por `?correlationId=`, `?listener=`, `?stage=` (útil para debugging; evita exponerla sin ningún filtro con un cap duro al page size).
- **ADD** una capa de **DTOs de respuesta** (no se devuelven los `@Document` directamente a HTTP) que normaliza timestamps a ISO-8601 UTC con sufijo `Z`, convierte `ObjectId` a `string` y aplana el `NormalizedTimestamp.utc` al valor que pinta el frontend (preservando `skewMs` y `zone` como campos auxiliares cuando aplica).
- **ADD** paginación **offset/limit** con cap duro (`maxPageSize=200`, `defaultPageSize=50`), devolviendo un envelope `{items, totalCount, page, pageSize}` que el frontend puede consumir sin inferir metadata.
- **ADD** **CORS configurable** por env var `MONITOR_API_CORS_ORIGINS` (lista coma-separada; vacía o ausente = CORS deshabilitado, misma política que hoy). Permite exponer la API al frontend sin tocar código al cambiar de entorno.
- **ADD** un `@RestControllerAdvice` que mapea `IllegalArgumentException` → `400`, documento no encontrado → `404`, y cualquier otra excepción → `500` con un body JSON `{error, message, path}` consistente.
- Los endpoints son **abiertos** (sin autenticación), consistente con `GET /actuator/health` del mismo módulo. Se asume que la restricción de acceso vive en infra (VPN / reverse-proxy / IP ACL). Añadir autenticación es un follow-up explícito, NO parte de este change.
- **NO BREAKING**: cero cambios al código de Pub/Sub, persistencia Mongo o shape de las colecciones. Nuevos endpoints son aditivos.

## Capabilities

### New Capabilities
<!-- Ninguna nueva — el spec `pos-entity-monitor` existente ya cubre todo el servicio y es el lugar natural para los requirements REST (mismo módulo, mismo lifecycle, misma config). -->

### Modified Capabilities
- `pos-entity-monitor`: añade requirements ADDED sobre la capa REST (`/api/pipeline/**` endpoints, DTOs de respuesta, paginación, CORS, manejo de errores). No se modifica ninguno de los 13 requirements existentes.

## Impact

- **Nuevos paquetes** bajo `pos-entity-monitor/src/main/java/org/poscompiler/monitor/`:
  - `rest/` — controllers (`PipelineRunsController`, `PipelineItemsController`, `PipelineEventsController`), DTOs (`PipelineRunResponse`, `PipelineItemResponse`, `PipelineEventResponse`, `PageResponse<T>`), `GlobalExceptionHandler`, `PipelineRestProperties` (lee `MONITOR_API_CORS_ORIGINS` y page-size caps).
  - `rest/mapper/` — mappers de `@Document` → DTO (una función estática por tipo, sin framework).
- **Nuevos env vars (opcionales)**:
  - `MONITOR_API_CORS_ORIGINS` — lista coma-separada; vacía/ausente = CORS off.
  - `MONITOR_API_MAX_PAGE_SIZE` / `MONITOR_API_DEFAULT_PAGE_SIZE` — opcionales, defaults `200` / `50`.
- **Nuevas rutas HTTP** bajo `/api/pipeline/**` (puerto `8081`). `/actuator/health` sigue intacto.
- **Dependencias**: ninguna nueva. `spring-boot-starter-web` ya está presente (lo usa el actuator); `spring-boot-starter-data-mongodb` ya está presente (lo usan los writers). Los controllers reutilizan los repositorios `PipelineEventRepository`, `PipelineRunRepository`, `PipelineItemRepository` que ya existen.
- **Tests**:
  - Nuevos tests MVC-style pegándose a un server real en `RANDOM_PORT` + JDK `HttpClient` (patrón de `ConversionRestControllerTest` del entity-compiler; `TestRestTemplate` y `@AutoConfigureMockMvc` NO son usables por el Artifactory corporativo, documentado en `AGENTS.md`).
  - Extensión del `PipelineMongoIntegrationTest` (Testcontainers `mongo:7`) para también pegar HTTP al controller y validar el shape de los DTOs.
- **AGENTS.md**: nueva sección "REST API del monitor" con endpoints, defaults de paginación, política de CORS, convenciones de DTO.
- **Fuera de scope** (follow-ups separados):
  - Autenticación (basic/jwt/api-key) — se discute en `design.md` por qué se difiere.
  - Endpoints de escritura (DELETE para limpiar runs viejos, PATCH para re-trigger) — este change es read-only.
  - WebSocket / SSE push al frontend — polling es suficiente para v1.
  - Agregaciones avanzadas (`GET /api/pipeline/stats` con rollups por día/entity) — follow-up `add-monitor-pipeline-metrics` (marker 11.3 del change anterior).
