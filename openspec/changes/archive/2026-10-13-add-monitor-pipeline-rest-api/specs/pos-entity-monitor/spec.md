# Spec Delta

## ADDED Requirements

### Requirement: Listado paginado de runs con filtros

El monitor SHALL exponer `GET /api/pipeline/runs` que devuelve un envelope paginado `{items, totalCount, page, pageSize}` con documentos de `pipelineRuns` mapeados a DTO. SHALL aceptar los query params opcionales `status` (uno de `UPLOADED|DISPATCHED|IN_PROGRESS|COMPLETED|PARTIAL|STALLED`), `entity` (string, match exacto), `from` y `to` (ISO-8601 UTC, filtran por `lastEventAt`), `page` (base 0, default 0), `pageSize` (default `50`, cap duro `200`). Ordenamiento por defecto `lastEventAt desc`.

#### Scenario: Listado sin filtros devuelve la primera página
- **WHEN** se hace `GET /api/pipeline/runs`
- **THEN** la respuesta es `HTTP 200` con `Content-Type: application/json` y body `{items: [...], totalCount: <int>, page: 0, pageSize: 50}`
- **AND** los items vienen ordenados por `lastEventAt desc`
- **AND** `items.length <= 50`

#### Scenario: Filtro por status
- **WHEN** se hace `GET /api/pipeline/runs?status=COMPLETED`
- **THEN** la respuesta sólo contiene items con `status="COMPLETED"`
- **AND** `totalCount` refleja el total con ese filtro aplicado, NO el total de la colección

#### Scenario: Filtro por rango de fechas
- **WHEN** se hace `GET /api/pipeline/runs?from=2026-10-13T00:00:00Z&to=2026-10-14T00:00:00Z`
- **THEN** la respuesta sólo contiene items con `lastEventAt >= from` y `lastEventAt < to`
- **AND** la zona del parámetro SHALL ser siempre interpretada como UTC (ignorando la zona del cliente)

#### Scenario: pageSize mayor al cap duro
- **WHEN** se hace `GET /api/pipeline/runs?pageSize=500`
- **THEN** el servidor responde con `pageSize=200` en el envelope (clamp silencioso al cap)
- **AND** `items.length <= 200`

#### Scenario: Página fuera de rango
- **WHEN** se hace `GET /api/pipeline/runs?page=99999` sobre una colección con 5 documentos
- **THEN** la respuesta es `HTTP 200` con `items=[]`, `totalCount=5`, `page=99999`, `pageSize=50`

#### Scenario: Parámetro inválido
- **WHEN** se hace `GET /api/pipeline/runs?status=INVALID_VALUE` o `?from=not-a-date`
- **THEN** la respuesta es `HTTP 400` con body `{error, message, path}` donde `message` identifica el parámetro inválido y su valor recibido

### Requirement: Detalle de un run por `correlationId`

El monitor SHALL exponer `GET /api/pipeline/runs/{correlationId}` que devuelve el documento completo de `pipelineRuns` cuyo `_id == correlationId`, mapeado a DTO. SHALL responder `404` si no existe.

#### Scenario: Run existente
- **WHEN** se hace `GET /api/pipeline/runs/34f50155-abc` sobre un run existente
- **THEN** la respuesta es `HTTP 200` con body que contiene al menos los campos `correlationId`, `entity`, `source`, `chunks`, `counters`, `status`, `uploadedAt`, `dispatchedAt`, `lastEventAt`, `completedAt`
- **AND** los timestamps son strings ISO-8601 UTC con sufijo `Z` (p.ej. `"2026-10-13T17:19:09.957Z"`)

#### Scenario: Run inexistente
- **WHEN** se hace `GET /api/pipeline/runs/no-existe` sobre un `correlationId` que no está en Mongo
- **THEN** la respuesta es `HTTP 404` con body `{error:"NOT_FOUND", message:"PipelineRun not found: correlationId=no-existe", path:"/api/pipeline/runs/no-existe"}`

### Requirement: Items de un run

El monitor SHALL exponer `GET /api/pipeline/runs/{correlationId}/items` que devuelve el envelope paginado de `pipelineItems` cuyo `correlationId` coincide. SHALL aceptar `page`, `pageSize` (mismos defaults y cap que `/runs`) y `status` opcional (`PARSED|ACCEPTED|REJECTED|PARSED_PENDING`).

#### Scenario: Items de un run existente
- **WHEN** se hace `GET /api/pipeline/runs/34f50155-abc/items` sobre un run con 5 items
- **THEN** la respuesta es `HTTP 200` con `items.length <= 50`, `totalCount=5` y todos los `items[*].correlationId == "34f50155-abc"`

#### Scenario: Run existente sin items todavía
- **WHEN** se hace `GET /api/pipeline/runs/34f50155-abc/items` sobre un run que ya existe (status=DISPATCHED) pero cuyos XMLs del parser todavía no llegan
- **THEN** la respuesta es `HTTP 200` con `items=[]`, `totalCount=0`

#### Scenario: Run inexistente
- **WHEN** se hace `GET /api/pipeline/runs/no-existe/items`
- **THEN** la respuesta es `HTTP 404` (no se devuelve `200` con lista vacía, para distinguir "run no existe" de "run existe sin items")

### Requirement: Detalle de un item por `fileName`

El monitor SHALL exponer `GET /api/pipeline/items/{fileName}` que devuelve el documento completo de `pipelineItems` cuyo `_id == fileName`, mapeado a DTO. SHALL responder `404` si no existe.

#### Scenario: Item existente
- **WHEN** se hace `GET /api/pipeline/items/exchangeRate-6ace620f04695a1dd1dedfed.xml`
- **THEN** la respuesta es `HTTP 200` con body que contiene al menos `fileName`, `correlationId`, `entity`, `parsed`, `responses`, `responseCount`, `status`, `updatedAt`
- **AND** `parsed.publishedAt` y `responses[*].publishedAt` son strings ISO-8601 UTC con sufijo `Z`

#### Scenario: Item con fileName con caracteres especiales
- **WHEN** se hace `GET /api/pipeline/items/exchangeRate-6ace620f04695a1dd1dedfed.xml` donde el `fileName` incluye puntos y guiones
- **THEN** el matching path-variable captura el fileName completo (incluyendo la extensión `.xml`) sin truncar en el punto
- **AND** la respuesta es `HTTP 200` para un fileName existente

#### Scenario: Item inexistente
- **WHEN** se hace `GET /api/pipeline/items/no-existe.xml`
- **THEN** la respuesta es `HTTP 404` con body `{error:"NOT_FOUND", message:"PipelineItem not found: fileName=no-existe.xml", path:"/api/pipeline/items/no-existe.xml"}`

### Requirement: Listado filtrable de eventos crudos

El monitor SHALL exponer `GET /api/pipeline/events` que devuelve el envelope paginado de `pipelineEvents`. SHALL exigir **al menos un filtro** (`correlationId`, `listener`, o `stage`) para no permitir dumps completos de la colección (que crece sin cota). SHALL aceptar `page`, `pageSize` (mismos defaults y cap que `/runs`) y los filtros opcionales adicionales `from`/`to` sobre `publishTime`.

#### Scenario: Listado por correlationId
- **WHEN** se hace `GET /api/pipeline/events?correlationId=34f50155-abc`
- **THEN** la respuesta es `HTTP 200` con sólo los eventos de ese correlationId, ordenados por `publishTime asc`
- **AND** incluye los 4 stages esperados cuando el run está completo (`GCS_UPLOAD`, `ORCHESTRATOR`, `WORKER_MESSAGING_REQUEST`, `WORKER_MESSAGING_RESPONSE`)

#### Scenario: Listado por listener (debugging del listener gcs-upload)
- **WHEN** se hace `GET /api/pipeline/events?listener=gcs-upload&from=2026-10-13T00:00:00Z`
- **THEN** la respuesta sólo contiene eventos con `listener="gcs-upload"` y `publishTime >= from`

#### Scenario: Sin ningún filtro
- **WHEN** se hace `GET /api/pipeline/events` sin ningún query param de filtro
- **THEN** la respuesta es `HTTP 400` con body `{error, message, path}` donde `message` indica que al menos uno de `correlationId`, `listener`, `stage` es requerido

#### Scenario: Payload no-UTF-8 (hex fallback) en la respuesta
- **WHEN** se hace `GET /api/pipeline/events?correlationId=X` y uno de los eventos tiene `payloadRaw="0x<hex>"` (fallback hex por payload no-UTF-8)
- **THEN** el DTO devuelve `payloadRaw` tal cual, sin re-decodificar ni fallar la serialización

### Requirement: DTOs normalizan el shape de respuesta

El monitor SHALL exponer DTOs de respuesta distintos de los `@Document` persistidos. Los DTOs SHALL: (a) serializar todos los `Instant` / `Date` como string ISO-8601 UTC con sufijo `Z`, (b) convertir cualquier `ObjectId` a string hex, (c) omitir campos internos irrelevantes al cliente (p.ej. no exponer la clase Java interna; sí exponer todo campo de dominio), (d) usar nombres de campo camelCase idénticos a los del documento Mongo (misma convención ya consolidada). Los `@Document` NO SHALL ser devueltos directamente por los controllers.

#### Scenario: Timestamps se serializan con sufijo Z
- **WHEN** se hace cualquier `GET /api/pipeline/**` que devuelve un documento con timestamps
- **THEN** todos los campos tipo fecha en el JSON de respuesta son strings con formato `yyyy-MM-ddTHH:mm:ss(.SSS)?Z` (siempre UTC, siempre con sufijo `Z`), no epoch millis ni formato local

#### Scenario: ObjectId de pipelineEvents se expone como string hex
- **WHEN** se hace `GET /api/pipeline/events?correlationId=X` y los eventos tienen `_id` tipo `ObjectId` en Mongo
- **THEN** cada item del response tiene `_id` (o `id`) como string hex de 24 caracteres, nunca como objeto `{$oid: "..."}`

#### Scenario: Un cambio al @Document no rompe el contrato HTTP
- **WHEN** un desarrollador añade un campo nuevo al `@Document` `PipelineRun` sin añadirlo al DTO
- **THEN** el response HTTP NO expone el campo nuevo automáticamente — queda opt-in explícito vía el mapper del DTO
- **AND** esto protege contra fugas accidentales de campos internos si se añaden en el futuro

### Requirement: Paginación offset/limit con envelope y cap duro

El monitor SHALL responder a los endpoints de listado con un envelope `PageResponse<T> {items: T[], totalCount: int, page: int, pageSize: int}`. SHALL aplicar un cap duro al `pageSize` (default `200`, configurable por env var `MONITOR_API_MAX_PAGE_SIZE`) y un default (`50`, configurable por env var `MONITOR_API_DEFAULT_PAGE_SIZE`). SHALL devolver `totalCount` reflejando el conteo con los filtros aplicados (no el conteo total de la colección), para que el frontend pueda renderizar un paginador consistente.

#### Scenario: Envelope presente en todos los endpoints de listado
- **WHEN** se hace cualquier `GET /api/pipeline/runs|events|runs/{id}/items`
- **THEN** el body de la respuesta tiene exactamente las 4 claves `items`, `totalCount`, `page`, `pageSize` en su raíz, sin wrappers adicionales (`data`, `result`, etc.)

#### Scenario: Cap configurable por env var
- **WHEN** el proceso arranca con `MONITOR_API_MAX_PAGE_SIZE=1000`
- **THEN** `GET /api/pipeline/runs?pageSize=500` responde con `pageSize=500` (no se clampa)
- **AND** `GET /api/pipeline/runs?pageSize=2000` responde con `pageSize=1000` (se clampa al nuevo cap)

#### Scenario: Default configurable por env var
- **WHEN** el proceso arranca con `MONITOR_API_DEFAULT_PAGE_SIZE=20`
- **THEN** `GET /api/pipeline/runs` (sin `pageSize`) responde con `pageSize=20`

### Requirement: CORS configurable por env var

El monitor SHALL leer la env var `MONITOR_API_CORS_ORIGINS` al arranque como lista coma-separada de orígenes permitidos para `/api/pipeline/**`. SHALL devolver los headers `Access-Control-Allow-Origin`, `Access-Control-Allow-Methods: GET, OPTIONS`, `Access-Control-Allow-Headers: Content-Type` para orígenes de la lista. SHALL dejar CORS **deshabilitado** cuando la env var está ausente o vacía (comportamiento default: no se añaden headers CORS, mismo que hoy sobre `/actuator/health`). `/actuator/health` NO SHALL ser afectado por esta configuración (mantiene su política actual).

#### Scenario: CORS deshabilitado por default
- **WHEN** el proceso arranca sin `MONITOR_API_CORS_ORIGINS`
- **AND** un browser hace un preflight `OPTIONS /api/pipeline/runs` con `Origin: https://dashboard.example.com`
- **THEN** la respuesta NO contiene header `Access-Control-Allow-Origin`
- **AND** el browser bloquea la request downstream

#### Scenario: Origin permitido
- **WHEN** el proceso arranca con `MONITOR_API_CORS_ORIGINS=https://dashboard.example.com,http://localhost:3000`
- **AND** se hace `OPTIONS /api/pipeline/runs` con `Origin: http://localhost:3000`
- **THEN** la respuesta tiene `Access-Control-Allow-Origin: http://localhost:3000`
- **AND** `Access-Control-Allow-Methods` incluye `GET` y `OPTIONS`

#### Scenario: Origin no permitido
- **WHEN** el proceso arranca con `MONITOR_API_CORS_ORIGINS=https://dashboard.example.com`
- **AND** se hace `OPTIONS /api/pipeline/runs` con `Origin: https://atacante.com`
- **THEN** la respuesta NO contiene header `Access-Control-Allow-Origin`

### Requirement: Manejo de errores HTTP consistente

El monitor SHALL exponer un `@RestControllerAdvice` que convierte las excepciones de los controllers `/api/pipeline/**` en respuestas JSON con shape consistente `{error: <code>, message: <human>, path: <request-path>}`. Los códigos SHALL ser: `400` para `IllegalArgumentException` / `MethodArgumentTypeMismatchException` / parámetros faltantes o inválidos, `404` para documento no encontrado (via una `PipelineNotFoundException` lanzada por los controllers), `500` para cualquier otra excepción no capturada. Los errores SHALL loguearse a nivel WARN (400/404) o ERROR (500) con el path, método HTTP, y causa.

#### Scenario: 400 por parámetro inválido
- **WHEN** se hace `GET /api/pipeline/runs?pageSize=abc` (no numérico)
- **THEN** la respuesta es `HTTP 400 Bad Request` con body `{error:"BAD_REQUEST", message:"Invalid value for parameter 'pageSize': 'abc'", path:"/api/pipeline/runs"}`
- **AND** el log del monitor contiene una línea WARN con el `path`, método `GET` y la causa

#### Scenario: 404 con body estructurado
- **WHEN** se hace `GET /api/pipeline/runs/no-existe`
- **THEN** la respuesta es `HTTP 404 Not Found` con body `{error:"NOT_FOUND", message:"PipelineRun not found: correlationId=no-existe", path:"/api/pipeline/runs/no-existe"}`

#### Scenario: 500 por fallo inesperado
- **WHEN** un controller lanza una excepción no mapeada (p.ej. `MongoTimeoutException` por caída de la conexión)
- **THEN** la respuesta es `HTTP 500 Internal Server Error` con body `{error:"INTERNAL_ERROR", message:<mensaje genérico sin exponer stacktrace al cliente>, path:<path>}`
- **AND** el log del monitor contiene una línea ERROR con el stacktrace completo

#### Scenario: El manejador no afecta a /actuator/health
- **WHEN** se detiene Mongo y se hace `GET /actuator/health`
- **THEN** el handler del actuator responde según su política propia (p.ej. `503 Service Unavailable` con el payload de health groups), NO con el shape `{error, message, path}` del advice de `/api/pipeline/**`

### Requirement: Los endpoints `/api/pipeline/**` son abiertos (sin autenticación)

El monitor SHALL exponer los endpoints `/api/pipeline/**` sin ninguna capa de autenticación o autorización en el código, consistente con `GET /actuator/health` del mismo módulo. SHALL asumir que la restricción de acceso vive en infra (VPN, reverse-proxy, IP ACL, firewall). SHALL NO introducir `spring-boot-starter-security` ni leer env vars de credenciales. Añadir autenticación es un follow-up explícito, NO parte de este scope.

#### Scenario: GET sin credenciales devuelve 200
- **WHEN** se hace `GET /api/pipeline/runs` sin ningún header `Authorization`, `Cookie`, ni `X-API-Key`
- **THEN** la respuesta es `HTTP 200` con el envelope paginado habitual

#### Scenario: No se declaran dependencias de seguridad
- **WHEN** se inspecciona el `pom.xml` de `pos-entity-monitor` después del change
- **THEN** NO contiene `spring-boot-starter-security`, `spring-security-core`, ni ninguna otra dependencia de seguridad

#### Scenario: AGENTS.md documenta la decisión explícita
- **WHEN** se lee la sección "REST API del monitor" de `AGENTS.md`
- **THEN** incluye una línea explícita indicando que los endpoints son abiertos por diseño, consistente con `/actuator/health`, y que la restricción de acceso se delega a infra
