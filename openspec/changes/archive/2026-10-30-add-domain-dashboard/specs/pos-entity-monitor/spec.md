# Spec Delta: pos-entity-monitor

## ADDED Requirements

### Requirement: Catálogo declarativo de dominios en configuración

El backend (`liverflow-backend`) SHALL soportar la definición declarativa de dominios bajo `monitor.domains.<domain-id>` en `application.yml`, con campos `name`, `description`, `entities` (lista de identificadores de entidad), `endpoints` (lista de nombres de endpoints de salud externa) y `default-domain` (booleano). Por defecto SHALL incluir el dominio `servicios-retail` ("Servicios Retail") marcado como `default-domain: true` con el endpoint `estate-manager`.

#### Scenario: Configuración por defecto incluye Servicios Retail
- **WHEN** `liverflow-backend` arranca con el `application.yml` por defecto
- **THEN** el catálogo de dominios contiene `servicios-retail` con `name="Servicios Retail"`, `defaultDomain=true`, `endpoints=["estate-manager"]` y las entidades de `entity-compiler` (`exrates`, `exchangerate`, `user`, `store`, `commercialhierarchy`, `letters`, `employee`, `subbrand`)

#### Scenario: Adición de un dominio nuevo por configuración
- **WHEN** se añade una entrada `monitor.domains.tenders` en `application.yml` con `name="Tenders"`, `entities=["tenders"]` y `endpoints=["tenders-api"]`
- **THEN** el catálogo expone ambos dominios (`servicios-retail` y `tenders`) en el orden configurado sin requerir cambios de código

### Requirement: Asociación retrocompatible de runs a dominios y conteo por estado

El backend SHALL asociar cada documento de `pipelineRuns` a un dominio comparando su campo `entity` (case-insensitive) con la lista `entities` de cada dominio configurado. Cualquier documento cuyo `entity` sea `null`, vacío o no coincida con ningún dominio explícito SHALL asociarse al dominio marcado con `default-domain: true` (`servicios-retail`), garantizando compatibilidad total con los documentos ya persistidos en MongoDB sin migración de schema.

#### Scenario: Run con entidad explícita de Servicios Retail
- **WHEN** existe un documento en `pipelineRuns` con `entity="exrates"` y `status="COMPLETED"`
- **THEN** el conteo del dominio `servicios-retail` incrementa su bucket `completed` en 1

#### Scenario: Run legacy o en reordenamiento con entity null
- **WHEN** existe un documento en `pipelineRuns` con `entity=null` (por ejemplo, creado por evento de mensajería antes de llegar el evento de `orchestrator`) y `status="IN_PROGRESS"`
- **THEN** el documento se contabiliza dentro del dominio default `servicios-retail` en el bucket `inProgress`

#### Scenario: Clasificación de estados de run en los 3 contadores del dominio
- **WHEN** existen documentos en `pipelineRuns` para un dominio con estados `UPLOADED`, `DISPATCHED`, `IN_PROGRESS`, `COMPLETED`, `PARTIAL` y `STALLED`
- **THEN** `inProgress` suma los runs en `UPLOADED`, `DISPATCHED` e `IN_PROGRESS`
- **AND** `completed` suma los runs en `COMPLETED`
- **AND** `failed` suma los runs en `PARTIAL` y `STALLED`
- **AND** `total` es igual a `inProgress + completed + failed`

### Requirement: Endpoint REST `GET /api/pipeline/domains` para el dashboard de dominios

El backend SHALL exponer `GET /api/pipeline/domains` sin autenticación (consistente con el resto de `/api/pipeline/**`), devolviendo HTTP 200 con un arreglo JSON de objetos de resumen por cada dominio configurado: `{id, name, description, entities, endpoints, counters: {inProgress, completed, failed, total}}`. Este endpoint es puramente aditivo y NO SHALL alterar ninguno de los endpoints REST ni wire-formats WebSocket existentes.

#### Scenario: Consulta exitosa con runs en distintos estados
- **WHEN** existen en `pipelineRuns` 2 runs en `IN_PROGRESS`, 5 en `COMPLETED` y 1 en `PARTIAL` para entidades de `servicios-retail`
- **AND** un cliente invoca `GET /api/pipeline/domains`
- **THEN** el backend responde HTTP 200 con `Content-Type: application/json`
- **AND** el primer elemento tiene `id="servicios-retail"`, `name="Servicios Retail"`, `endpoints=["estate-manager"]` y `counters={"inProgress":2,"completed":5,"failed":1,"total":8}`

#### Scenario: Consulta cuando la colección pipelineRuns está vacía
- **WHEN** la colección `pipelineRuns` no tiene documentos y se invoca `GET /api/pipeline/domains`
- **THEN** el backend responde HTTP 200 con `servicios-retail` y `counters={"inProgress":0,"completed":0,"failed":0,"total":0}`
