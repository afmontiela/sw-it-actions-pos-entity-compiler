# Design: add-domain-dashboard

## Context

`liverflow-backend` y `liverflow-ui` ya operan con los nombres definitivos de **LiverFlow** tras archivar `rename-to-liverflow`. Actualmente:

1. **Modelo de persistencia (`pipelineRuns`)**: Cada documento en MongoDB tiene `_id` (`correlationId`), `entity` (p.ej. `"exrates"`, o `null` temporalmente cuando un evento de `worker-messaging` llega antes que el de `orchestrator`), `status` (`UPLOADED | DISPATCHED | IN_PROGRESS | COMPLETED | PARTIAL | STALLED`), `source`, `chunks`, `counters` y timestamps. **No existe un campo `domain`** en los documentos actuales.
2. **Salud externa (`probing` + `realtime`)**: `liverflow-backend` ejecuta probes HTTP periódicos configurados en `monitor.external-health.endpoints.*` (hoy `estate-manager`) y publica `external-health.snapshot` y `external-health.changed` en el topic WebSocket `external-health` sobre `/ws/pipeline`. En `liverflow-ui`, `AppShell` monta `useRealtimeInvalidation()` una sola vez por sesión y mantiene `externalHealthSlice` sincronizado en Redux.
3. **Pantalla principal (`HomePage.tsx`)**: Hoy `/` muestra 2 cards estáticas ("Ingesta Manual" y "Monitoreo") sin visibilidad de salud ni de contadores de runs por dominio.

Ver `proposal.md` para la motivación de negocio y el alcance general.

## Goals / Non-Goals

**Goals:**
- Convertir `/` en un dashboard de cards donde cada card representa un **dominio de Comercio Unificado** (empezando por `"Servicios Retail"` / `servicios-retail`).
- Resolver explícitamente las 4 decisiones de arquitectura: asociación run→dominio retrocompatible, agregación de salud por dominio, cálculo de contadores + sincronización WebSocket, y contrato REST aditivo.
- Permitir agregar futuros dominios (p.ej. `"Tenders"`) mediante configuración declarativa (`application.yml`) sin cambios estructurales en la UI ni migraciones en MongoDB.
- Respetar las fronteras hexagonales verificadas por `CoreNoFrameworkImportsTest`, `ApplicationFrameworkWhitelistTest` y `QueryFeatureBoundaryTest`.

**Non-Goals:**
- Configurar cards activas para otros dominios distintos de `"Servicios Retail"` en este cambio.
- Desglosar estado o contadores por microservicio/entidad individual dentro de la card (la card es a nivel de dominio).
- Introducir autenticación o modificar contratos REST/WebSocket existentes.

## Decisions

### D1: Asociación de un `PipelineRun` a un Dominio (sin romper el schema Mongo existente)

**Decisión:** Asociación declarativa por catálogo de dominios en `application.yml` (`monitor.domains.<domain-id>`) basada en el campo existente `PipelineRun.entity`, con un dominio marcado como `default-domain: true` (`servicios-retail`) que absorbe cualquier run cuyo `entity` sea `null` o no esté mapeado explícitamente en otro dominio.

Configuración en `liverflow-backend/src/main/resources/application.yml`:

```yaml
monitor:
  domains:
    servicios-retail:
      name: Servicios Retail
      description: Microservicios de compilación e ingesta de entidades POS hacia Enactor (entity-compiler).
      default-domain: true
      entities:
        - exrates
        - exchangerate
        - user
        - store
        - commercialhierarchy
        - letters
        - employee
        - subbrand
      endpoints:
        - estate-manager
```

**Regla de resolución `resolveDomainId(String entity)`:**
1. Si `entity != null`, se busca (case-insensitive) el dominio cuya lista `entities` contenga `entity`.
2. Si `entity == null` (p.ej., run creado durante la ventana de reordenamiento antes de `orchestrator`, o run en `UPLOADED`) o no coincide con ningún dominio explícito, se asigna al dominio con `default-domain: true` (`servicios-retail`).

**Por qué esta opción sobre las alternativas:**
- *Alternativa A — Añadir campo `domain` obligatorio en `pipelineRuns`*: Rompería la compatibilidad inmediata con los documentos ya persistidos en ambientes existentes (requeriría script de backfill en Mongo) y aun así no resolvería el caso donde `GCS_UPLOAD` o `WORKER_MESSAGING_*` crean el run antes de conocer el `entity`.
- *Alternativa B — Hardcodear `"servicios-retail"` en el frontend*: Impide que el backend agrupe contadores por dominio cuando se agregue `"Tenders"` y obliga a tocar código React para dar de alta un dominio.
- La asociación declarativa por `entity` + `default-domain` es 100% compatible hacia atrás con todos los documentos actuales de `pipelineRuns`, no requiere migración en Mongo, y permite dar de alta `"Tenders"` agregando una entrada bajo `monitor.domains.tenders` en `application.yml`.

---

### D2: Regla de Agregación de Salud a Nivel de Dominio (`UP` / `DOWN` / `UNKNOWN`)

**Decisión:** Cada dominio declara en su configuración la lista `endpoints: List<String>` con los nombres de los endpoints registrados en `monitor.external-health.endpoints.*` de los que depende (para `servicios-retail`: `["estate-manager"]`). La salud del dominio se calcula mediante una función pura `aggregateDomainHealth(endpointNames, endpointsMap, hasReceivedSnapshot)`:

1. Si `!hasReceivedSnapshot` o `endpointNames` es vacío → **`UNKNOWN`**.
2. Se proyecta cada `name` en `endpointNames` a su status actual en `endpointsMap[name]?.status ?? "UNKNOWN"`.
3. **Worst-wins (`DOWN` > `UNKNOWN` > `UP`)**:
   - Si **cualquier** endpoint del dominio está en `DOWN` → **`DOWN`**.
   - Si ninguno está en `DOWN` y **al menos uno** está en `UNKNOWN` → **`UNKNOWN`**.
   - Si **todos** están en `UP` → **`UP`**.

**Dónde se ejecuta:** En el frontend (`liverflow-ui/src/features/externalHealth/domainHealth.ts`) cruzando `domain.endpoints` (proveniente de `GET /api/pipeline/domains`) con el `externalHealthSlice` de Redux (alimentado por el WebSocket `external-health`).

**Justificación:**
- Respeta la frontera hexagonal del backend (`QueryFeatureBoundaryTest` prohíbe que `query/` importe de `probing/`) y mantiene el invariante de que cuando `MONITOR_WS_ENABLED=false` el prober no corre y el estado de salud es `UNKNOWN`.
- Es consistente con la lógica multi-endpoint que ya utiliza `ExternalHealthChip` en el topbar y se actualiza instantáneamente al llegar un frame `external-health.snapshot` o `external-health.changed` sin ningún request HTTP adicional.

---

### D3: Cálculo de Contadores de Runs y Cuadre en Tiempo Real con WebSocket

**Decisión:**
1. **Cálculo en MongoDB mediante agregación (`$group`) bajo demanda**, nunca mediante contadores mantenidos en memoria en el proceso Java.
   - `MongoPipelineRunRepositoryAdapter` implementa `countRunsByEntityAndStatus()` ejecutando en MongoDB:
     ```json
     [
       { "$group": { "_id": { "entity": "$entity", "status": "$status" }, "count": { "$sum": 1 } } }
     ]
     ```
   - `QueryDomainSummaryService` (en `query/application`) recibe la lista de `EntityStatusCount(entity, status, count)` y acumula los conteos en cada dominio según D1 y el siguiente mapeo de estados (`PipelineRunStatus` → contador de card):
     - **`inProgress` ("En curso")**: `UPLOADED`, `DISPATCHED`, `IN_PROGRESS`
     - **`completed` ("OK")**: `COMPLETED`
     - **`failed` ("Con error")**: `PARTIAL`, `STALLED`
     - **`total`**: `inProgress + completed + failed`
2. **Cuadre con tiempo real vía WebSocket existente (`runs` topic) + RTK Query tag invalidation**:
   - En `liverflow-ui`, el endpoint RTK Query `getDomains` (`GET /api/pipeline/domains`) declara `providesTags: [{ type: "Run", id: "LIST" }]`.
   - `useRealtimeInvalidation` **ya** invalida `{ type: "Run", id: "LIST" }` cada vez que llega `run.created` o `run.updated` por `/ws/pipeline` (con su ventana de dedupe de 50 ms para ráfagas).
   - Por lo tanto, cualquier alta o transición de estado de un run dispara automáticamente el refetch de `GET /api/pipeline/domains`, actualizando los contadores de la card en tiempo real y garantizando consistencia exacta con la base de datos.
   - Cuando el WebSocket está desconectado o `MONITOR_WS_ENABLED=false`, `HomePage` pasa `useRealtimeAwarePollingOptions()` a `useGetDomainsQuery(undefined, pollingOptions)`, degradando limpiamente a polling REST cada 5 segundos.

**Por qué agregación en Mongo + invalidación WS sobre contadores en memoria:**
- Los contadores en memoria en el backend sufrirían deriva si hay múltiples réplicas del monitor, si un documento cambia por TTL/operación manual, o durante condiciones de carrera en el arranque.
- Incrementar/decrementar contadores localmente en el cliente con `run.updated` tampoco es seguro porque el wire-format actual de `run.updated` (`{type: "run.updated", correlationId, status, counters, lastEventAt}`) **no incluye el `status` anterior ni el `entity`**, por lo que el cliente no sabría a qué bucket restarle 1 sin cambiar el wire-format o mantener todos los runs en memoria. Reutilizar la invalidación de `{ type: "Run", id: "LIST" }` contra una agregación ligera en Mongo resuelve ambos problemas sin tocar los wire-formats existentes.

---

### D4: Contrato REST Nuevo (`GET /api/pipeline/domains`) y Preservación de Contratos Existentes

**Decisión:** Añadir un único endpoint REST de solo lectura `GET /api/pipeline/domains` en el módulo `query/rest` y **no añadir ni modificar ningún wire-format de WebSocket**.

**Shape de respuesta (`200 OK`, `application/json`):**

```json
[
  {
    "id": "servicios-retail",
    "name": "Servicios Retail",
    "description": "Microservicios de compilación e ingesta de entidades POS hacia Enactor (entity-compiler).",
    "entities": [
      "exrates",
      "exchangerate",
      "user",
      "store",
      "commercialhierarchy",
      "letters",
      "employee",
      "subbrand"
    ],
    "endpoints": [
      "estate-manager"
    ],
    "counters": {
      "inProgress": 2,
      "completed": 14,
      "failed": 1,
      "total": 17
    }
  }
]
```

**Garantía sobre contratos existentes:**
- **REST**: Los 6 endpoints actuales (`GET /api/pipeline/runs`, `GET /api/pipeline/runs/{correlationId}`, `GET /api/pipeline/runs/{correlationId}/items`, `GET /api/pipeline/items/{fileName}`, `GET /api/pipeline/events`, `GET /api/pipeline/events/{eventId}`) no cambian ni en path, ni en parámetros, ni en DTOs.
- **WebSocket**: Los 5 wire-formats server→client (`run.created`, `run.updated`, `item.updated`, `external-health.snapshot`, `external-health.changed`) y los 3 client→server (`subscribe`, `unsubscribe`, `ping`) permanecen intactos.

## Risks / Trade-offs

- **[Risk] Costo de `$group` en colecciones grandes de `pipelineRuns`** → **Mitigation**: `pipelineRuns` almacena 1 documento por corrida (archivo subido), cuyo volumen es órdenes de magnitud menor que `pipelineItems` o `pipelineEvents`. Además, podemos añadir un índice compuesto `{entity: 1, status: 1}` en `MongoIndexInitializer` para que el `$group` sea un *covered index scan* en memoria del motor Mongo.
- **[Risk] Violación accidental de reglas de frontera hexagonal en tests de arquitectura** → **Mitigation**:
  - Los records de dominio (`DomainDefinition`, `DomainRunCounters`, `DomainSummary`, `EntityStatusCount`) viven en `shared/core/model/` (sin imports de Spring/Jackson/Mongo, cumpliendo `CoreNoFrameworkImportsTest`).
  - `QueryDomainSummaryService` vive en `query/application/` e importa únicamente `shared/core/*`, `query/core/*` y estereotipos Spring permitidos por `ApplicationFrameworkWhitelistTest` (la clase `@ConfigurationProperties` `DomainCatalogProperties` se ubica en `shared/config/` o `query/rest/` y provee un `@Bean List<DomainDefinition>` inyectado al servicio).
  - La agregación de salud se realiza en el frontend para que `query/` no importe nada de `probing/` (cumpliendo `QueryFeatureBoundaryTest`).

## Migration Plan

1. **Despliegue**: Totalmente compatible hacia atrás. No requiere migración de datos en MongoDB ni nuevas variables de entorno obligatorias (el catálogo de `servicios-retail` viene preconfigurado en `application.yml`). `MongoIndexInitializer` crea idempotentemente el índice `{entity: 1, status: 1}` en `pipelineRuns`.
2. **Rollback**: Revertir el despliegue del backend y frontend restaura la `HomePage` de 2 cards estáticas; el nuevo índice en `pipelineRuns` es inocuo para versiones previas.
