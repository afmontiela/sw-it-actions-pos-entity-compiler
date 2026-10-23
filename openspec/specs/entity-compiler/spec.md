# entity-compiler Specification

## Purpose

Define el comportamiento observable del REST API del módulo `entity-compiler/` que convierte archivos de datos (CSV/DAT/TXT) a XML listo para ingestar en el Estate Manager de Enactor. El API expone las entidades compilables como un conjunto discoverable y acepta ingestas sincrónicas por entidad, con opción de postear el XML resultante al Estate Manager. Es consumido por humanos vía UI (`pos-entity-monitor-ui` ingesta manual), por CLI (`java -jar ... -Dentity=...`), y por integraciones automatizadas (p.ej. REST clients). No tiene autenticación por diseño — el perímetro se protege por red (VPN / firewall / reverse-proxy).

## Requirements

### Requirement: El API SHALL exponer la lista de entidades soportadas en tiempo de ejecución

El API SHALL responder `GET /api/convert` con `200 OK`, `Content-Type: application/json`, y body = JSON array (`Set<String>`) con los nombres de las entidades que el compilador puede procesar. La lista SHALL derivarse en runtime del contexto de Spring (los bean names del `Map<String, EntityService>` registrados vía `@Bean public EntityService <nombre>(...)` en los `@Configuration` del package `org.poscompiler.core.config`). Añadir o remover una entidad al compilador NO SHALL requerir cambios en este endpoint ni en el consumidor del UI.

#### Scenario: Compiler con todas las entidades registradas
- **WHEN** cliente hace `GET http://localhost:8080/api/convert`
- **THEN** el response es `200 OK` con body = JSON array
- **AND** el array contiene (como mínimo, en el estado actual del código) los nombres `user`, `store`, `exchangerate`, `commercialhierarchy`, `letters`, `employee`, `subbrand` (orden del array no está garantizado — es un `Set`)

#### Scenario: Nueva entidad añadida al compiler
- **WHEN** se añade un nuevo `@Bean public EntityService prices(...)` al compilador y se reinicia el jar
- **AND** cliente hace `GET http://localhost:8080/api/convert`
- **THEN** el response incluye `"prices"` en el array
- **AND** el UI (consumidor) muestra una nueva card para "prices" sin requerir cambios de código

### Requirement: El API SHALL aceptar ingesta de archivos por entidad y devolver el XML generado

El API SHALL responder `POST /api/convert/{entity}` con:
- `200 OK` + `Content-Type: application/xml` + body = XML generado por el pipeline de la entidad, si la ingesta tuvo éxito.
- `400 Bad Request` con body vacío, si el body del request está vacío.
- `404 Not Found`, si `{entity}` no está en la lista devuelta por `GET /api/convert`.
- `422 Unprocessable Entity`, si el contenido falla validación de negocio (p.ej. `InvalidUserDataException` cuando una fila de user CSV no tiene exactamente 15 columnas; `InvalidCsvFileException` cuando el archivo CSV está malformado).
- `502 Bad Gateway` con body JSON `{error, message, url, statusCode, responseBody, cause, detail}`, si `?post=true` fue true y el POST a Enactor falló.
- `500 Internal Server Error`, para errores no categorizados.

#### Scenario: Ingesta exitosa de exchangerate
- **WHEN** cliente hace `POST http://localhost:8080/api/convert/exchangerate` con `Content-Type: application/octet-stream` y body = contenido de un `.dat` válido de exchangerate (3 campos coma-separados por fila)
- **THEN** el response es `200 OK` con `Content-Type: application/xml`
- **AND** el body es el XML del batch de exchangerate, validado contra el XSD bundled

#### Scenario: Entidad desconocida
- **WHEN** cliente hace `POST http://localhost:8080/api/convert/unknownentity` con cualquier body
- **THEN** el response es `404 Not Found`

#### Scenario: Body vacío
- **WHEN** cliente hace `POST http://localhost:8080/api/convert/exchangerate` con body vacío (0 bytes)
- **THEN** el response es `400 Bad Request`

#### Scenario: Datos de negocio inválidos
- **WHEN** cliente hace `POST http://localhost:8080/api/convert/user` con un CSV donde una fila tiene 14 columnas en vez de 15
- **THEN** el response es `422 Unprocessable Entity`
- **AND** el body contiene un mensaje humano describiendo el error

### Requirement: El API SHALL permitir disparar el POST al Estate Manager vía query param opcional

El API SHALL aceptar un query param `?post={true|false}` (default: `false`) en `POST /api/convert/{entity}`. Cuando `post=true`, el compiler SHALL postear el XML generado al Estate Manager de Enactor (URL leída de `API_ENACTOR_URL` + path `/configuration/import/{filename}?async=false`, con header `Authorization` de `API_AUTH`). El resultado del post upstream SHALL influir en el status code del response.

#### Scenario: Post exitoso al Estate Manager
- **WHEN** cliente hace `POST http://localhost:8080/api/convert/exchangerate?post=true` con body válido
- **AND** Enactor responde `200 OK` al POST upstream
- **THEN** el response del compiler es `200 OK` con el XML en el body

#### Scenario: Post fallido al Estate Manager
- **WHEN** cliente hace `POST http://localhost:8080/api/convert/exchangerate?post=true` con body válido
- **AND** Enactor responde `401 Unauthorized` (o cualquier non-2xx) al POST upstream
- **THEN** el response del compiler es `502 Bad Gateway`
- **AND** el body es JSON `{error, message, url, statusCode, responseBody, cause, detail}` donde `statusCode: 401` y `responseBody` contiene el body que Enactor devolvió

#### Scenario: Default sin query param
- **WHEN** cliente hace `POST http://localhost:8080/api/convert/exchangerate` SIN `?post=`
- **THEN** el compiler NO postea a Enactor
- **AND** el response es solo el XML generado (`200 OK`) o un error del compiler, nunca `502`

### Requirement: El API SHALL soportar CORS con allow-list configurable para orígenes del browser

El API SHALL leer la variable de entorno `ENTITY_COMPILER_CORS_ORIGINS` (o la propiedad `app.cors.origins`) al arrancar. El valor es una lista comma-separated de orígenes HTTP permitidos. Cuando la lista está vacía (default), el API NO SHALL registrar ningún mapping CORS y el comportamiento SHALL ser idéntico al legacy (sin headers `Access-Control-*`). Cuando la lista tiene uno o más orígenes, el API SHALL registrar un mapping CORS SOLO sobre `/api/convert/**` (NO sobre `/actuator/**` ni `/error` ni futuros endpoints) con métodos permitidos `GET`, `POST`, `OPTIONS`.

#### Scenario: Default sin configurar CORS (legacy)
- **WHEN** el compiler arranca sin `ENTITY_COMPILER_CORS_ORIGINS` (o con valor vacío `""`)
- **AND** un browser desde `http://localhost:5173` hace preflight `OPTIONS /api/convert`
- **THEN** el response NO incluye `Access-Control-Allow-Origin` header
- **AND** el browser bloquea el request subsecuente con `No 'Access-Control-Allow-Origin' header is present`
- **AND** cualquier request desde curl / Postman (sin preflight) sigue funcionando normalmente (comportamiento legacy preservado)

#### Scenario: Origen whitelisted
- **WHEN** el compiler arranca con `ENTITY_COMPILER_CORS_ORIGINS=http://localhost:5173`
- **AND** un browser desde `http://localhost:5173` hace preflight `OPTIONS /api/convert`
- **THEN** el response incluye `Access-Control-Allow-Origin: http://localhost:5173`
- **AND** `Access-Control-Allow-Methods: GET, POST, OPTIONS`
- **AND** el browser procede con el request subsecuente

#### Scenario: Origen no whitelisted
- **WHEN** el compiler arranca con `ENTITY_COMPILER_CORS_ORIGINS=http://localhost:5173`
- **AND** un browser desde `http://evil.example.com` hace preflight `OPTIONS /api/convert`
- **THEN** el response NO incluye `Access-Control-Allow-Origin` matching ese origen
- **AND** el browser bloquea el request

#### Scenario: CORS scope limitado a /api/convert/**
- **WHEN** el compiler arranca con `ENTITY_COMPILER_CORS_ORIGINS=http://localhost:5173`
- **AND** un browser desde `http://localhost:5173` hace preflight `OPTIONS /actuator/health`
- **THEN** el response NO incluye `Access-Control-Allow-Origin` header
- **AND** el `/actuator/**` sigue sin CORS (comportamiento legacy preservado — probes de infra no reciben headers CORS)

#### Scenario: Lista con múltiples orígenes
- **WHEN** el compiler arranca con `ENTITY_COMPILER_CORS_ORIGINS=http://localhost:5173,https://portal.liverpool.com.mx`
- **AND** browser desde cualquiera de los 2 orígenes hace preflight
- **THEN** el response incluye `Access-Control-Allow-Origin` matching el origen correcto para cada caso
