# Proposal

## Why

Hoy los 4 handlers del monitor sólo loguean. Reconstruir "qué pasó con este archivo subido" obliga a leer logs crudos, buscar por `x-correlation-id` y pegarlos a mano, y aun así se pierde cuando los logs rotan o el servicio se reinicia. No hay forma programática de preguntar "¿cuántos runs quedaron atorados en las últimas 24h?" o "¿cuánto tardó end-to-end el run X?". Para construir una línea de tiempo UI que muestre cada etapa de la ingesta, primero hay que tener los eventos persistidos en algo consultable.

Además, los `publishTime` y `receivedAt` llegan en formatos y zonas distintas (unos con `Z`, el `timestamp` del orchestator en hora local sin zona, los `startDate`/`endDate` del XML en UTC sin zona). Sin normalización, un ORDER BY cronológico cruza mal entre fuentes.

## What Changes

- **ADDED** persistencia en MongoDB con 3 colecciones en camelCase, pobladas por los 4 handlers existentes y por un servicio de correlación:
  - `pipelineEvents` — append-only, un documento por mensaje recibido por listener. Es la fuente de verdad cruda; nunca se modifica.
  - `pipelineRuns` — un documento por `correlationId` (= un archivo subido al bucket). Se crea cuando el orchestator dispara y se actualiza con cada evento del mismo correlationId. Agrega contadores (`expectedItems`, `parsed`, `responded`, `accepted`) y `status` (`UPLOADED | DISPATCHED | IN_PROGRESS | COMPLETED | PARTIAL | STALLED`).
  - `pipelineItems` — un documento por XML generado (`fileName`), con subdocumento `parsed` (del parser) y arreglo `responses` (del response del API, puede ser más de uno si hubo reintentos).
- **ADDED** utilidad `NormalizedTimestamp` que acepta fechas con zona (`OffsetDateTime`) o sin zona (`LocalDateTime` + zona configurable por fuente), guarda el string original (`raw`), la fecha UTC (`utc`), la zona usada (`zone`) y la diferencia con `publishTime` (`skewMs`) para detectar deriva de zonas o reloj. Zonas configurables en `application.yml` bajo `monitor.timestamps.*`.
- **ADDED** `PipelineEventWriter` + `PipelineRunService` que decoran a los handlers existentes sin cambiar su contrato log-only: el handler sigue logueando, Y además delega la persistencia al writer/servicio. Framework `pubsub/*` no cambia.
- **ADDED** nueva variable requerida de entorno `MONGODB_URI` (fail-fast si falta, como el resto). Spring Data MongoDB (`spring-boot-starter-data-mongodb`) autoconfigura el cliente a partir de esa URI.
- **MODIFIED** requirement de arranque: añade `MONGODB_URI` a la lista de env vars fail-fast.
- **ADDED** índices Mongo para los patrones de consulta esperados: dedup por listener+messageId, por correlationId+publishTime, por status+lastEventAt (para detectar runs atorados), TTL opcional sobre `pipelineEvents.receivedAt`.
- Testing: usa `@DataMongoTest` + Testcontainers (`mongo:7`) para integración; sin tocar Mongo real en CI.
- Documentación: `AGENTS.md`, `.env.example`, `application.yml` reflejan el nuevo starter, env var y configuración de zonas.

Out of scope (changes posteriores):
- API REST para leer `pipelineRuns` y `pipelineItems` (consumidor de estos documentos).
- UI React/TS/Redux de línea de tiempo (consumidor del API).
- Alertas de runs STALLED (job programado o endpoint que consulta el estado).

## Capabilities

### New Capabilities
<!-- Ninguna. La persistencia es una ampliación de `pos-entity-monitor`; no abre una capability nueva. -->

### Modified Capabilities
- `pos-entity-monitor`: añade persistencia Mongo end-to-end (3 colecciones + utilidad de normalización UTC + wiring en los 4 handlers) y una nueva variable de entorno requerida (`MONGODB_URI`). Los handlers siguen log-only desde el POV externo; adicionalmente escriben a Mongo.

## Impact

- **Código afectado** (sólo `pos-entity-monitor`):
  - **Nuevo paquete** `org.poscompiler.monitor.persistence`:
    - `PipelineEvent`, `PipelineRun`, `PipelineItem` (POJOs `@Document` con campos camelCase).
    - `PipelineEventRepository`, `PipelineRunRepository`, `PipelineItemRepository` (Spring Data `MongoRepository`).
    - `PipelineEventWriter` (append-only idempotente a `pipelineEvents`).
    - `PipelineRunService` (upsert/update en `pipelineRuns` y `pipelineItems` según el stage del evento).
    - `MongoIndexInitializer` (crea los índices al arranque; falla fast si Mongo no responde).
  - **Nuevo paquete** `org.poscompiler.monitor.util`:
    - `NormalizedTimestamp` (record inmutable con `raw`, `utc`, `zone`, `skewMs`).
    - `TimestampNormalizer` (parsea cadenas con/sin zona usando la zona configurada por fuente).
    - `TimestampsProperties` (`@ConfigurationProperties("monitor.timestamps")`).
  - **Modificados** los 4 handlers existentes para inyectar `PipelineEventWriter` y `PipelineRunService` y llamarlos tras loguear.
  - **Nuevo**: suites de test unitarias por cada componente nuevo + 1 suite de integración `PipelineMongoIntegrationTest` (`@DataMongoTest` + Testcontainers) que verifica end-to-end los 3 upserts para un run exrates con 5 items.
  - **Actualizado**: `pos-entity-monitor/pom.xml` (añade `spring-boot-starter-data-mongodb` + `org.testcontainers:mongodb` scope test), `application.yml` (bloque `spring.mongodb.uri` + `monitor.timestamps.*`; en Boot 4.1 el prefix es `spring.mongodb.*`, no `spring.data.mongodb.*`), `.env.example` (añade `MONGODB_URI`), `MonitorApplicationTests` (añade placeholder `MONGODB_URI=mongodb://localhost:27017/test` + excluye `MongoAutoConfiguration` para que el smoke no requiera Mongo real), `AGENTS.md` (nueva sección "Persistencia en Mongo", vars, convención camelCase, Testcontainers).
- **APIs**: ninguna expuesta. Los documentos quedan listos para consumirse por un REST futuro (ya diseñado como follow-up).
- **Dependencias (`pom.xml`)**:
  - Monitor: añade `spring-boot-starter-data-mongodb` (versión gestionada por Spring Boot BOM del parent) y `org.testcontainers:mongodb` (test scope; versión gestionada por `testcontainers-bom` que debe añadirse al `<dependencyManagement>` del parent).
  - Parent `pom.xml`: añade `testcontainers-bom` al `<dependencyManagement>` para fijar la versión de forma global.
- **Entity-compiler**: cero cambios.
- **Framework (`pubsub/*`)**: cero cambios.
- **Breaking change local**:
  - El operador debe añadir `MONGODB_URI` a su `.env` / configuración de ejecución. Fail-fast si falta.
  - Si Mongo no es alcanzable al arranque, el `MongoIndexInitializer` lo detecta (crear índice ping-ea) y el proceso termina con exit non-zero. Comportamiento intencional (evita arrancar "sano" sin poder persistir).
- **Infra**: debe aprovisionar un MongoDB alcanzable desde donde corre el monitor (producción: Mongo externo o Mongo Atlas; dev: `docker run -d -p 27017:27017 mongo:7` es suficiente). Credenciales van embebidas en la URI (`mongodb://user:pass@host:port/dbname?...`). Infra decide la DB; el monitor NO crea DBs ni usuarios.
- **Logs**: cada evento ahora genera, además de la línea INFO existente, una traza DEBUG con el `_id` del documento Mongo creado/actualizado. Nivel configurable; el default produce el mismo volumen que hoy.
