# Spec Delta

## ADDED Requirements

### Requirement: Framework de health-probe para endpoints externos

El monitor SHALL soportar la configuración declarativa de una lista de endpoints HTTP externos a verificar periódicamente, bajo la raíz `monitor.external-health.endpoints.*` del `application.yml`. Cada entrada SHALL permitir configurar `url` (string, requerido para que la entrada sea activa), `interval-ms` (long, intervalo entre probes del mismo endpoint, default `30000`), y `timeout-ms` (long, timeout del HTTP request, default `5000`). El nombre de la entrada (la key del map) SHALL ser el identificador externo del endpoint usado en logs, API y UI.

#### Scenario: Entrada completa seedeada por env vars
- **WHEN** el monitor arranca con `monitor.external-health.endpoints.estate-manager.url=https://ema-cu-dev.liverpool.com.mx/WebRestApi/`, `interval-ms=30000`, `timeout-ms=5000`
- **THEN** se registra un prober para el endpoint llamado `estate-manager`
- **AND** el primer probe se dispara dentro del primer intervalo tras el arranque
- **AND** subsecuentes probes se disparan cada `interval-ms` tras el anterior

#### Scenario: Entrada con URL vacía se ignora
- **WHEN** el monitor arranca con `monitor.external-health.endpoints.estate-manager.url=` (string vacío) o con la env var `ESTATE_MANAGER_HEALTH_URL` ausente
- **THEN** la entrada se ignora silenciosamente
- **AND** se escribe UN log de nivel INFO: `External health endpoint 'estate-manager' skipped: no URL configured`
- **AND** la entrada queda registrada con status `UNKNOWN` para que el UI pueda mostrar el chip sin fallar
- **AND** NO se dispara ningún probe para ese endpoint

#### Scenario: Lista vacía
- **WHEN** el monitor arranca sin ninguna entrada bajo `monitor.external-health.endpoints`
- **THEN** no se registra ningún prober
- **AND** el topic `external-health` del WebSocket responde al subscribe con un snapshot vacío (`"endpoints": []`)
- **AND** NO se emite ningún frame `external-health.changed`

### Requirement: Primera entrada registrada — `estate-manager`

El monitor SHALL incluir en su `application.yml` por defecto una entrada bajo `monitor.external-health.endpoints.estate-manager` con sus tres campos seedeados por las env vars opcionales `ESTATE_MANAGER_HEALTH_URL`, `ESTATE_MANAGER_HEALTH_INTERVAL_MS` (default `30000`), `ESTATE_MANAGER_HEALTH_TIMEOUT_MS` (default `5000`). El entry debe estar presente en el `application.yml` comiteado — NO se crea por código al arranque; es config declarativa.

#### Scenario: Monitor arranca con las 3 vars seteadas
- **WHEN** el operador exporta `ESTATE_MANAGER_HEALTH_URL=https://ema-cu-dev.liverpool.com.mx/WebRestApi/` + `ESTATE_MANAGER_HEALTH_INTERVAL_MS=15000` + `ESTATE_MANAGER_HEALTH_TIMEOUT_MS=3000`
- **THEN** el prober queda registrado con esas 3 propiedades
- **AND** el log de arranque incluye `External health endpoint 'estate-manager' probing https://ema-cu-dev.liverpool.com.mx/WebRestApi/ every 15000ms (timeout 3000ms)`

#### Scenario: Monitor arranca sin las vars opcionales
- **WHEN** el operador exporta solo `ESTATE_MANAGER_HEALTH_URL=https://ema-cu-dev.liverpool.com.mx/WebRestApi/`
- **THEN** el prober queda registrado con `interval-ms=30000` y `timeout-ms=5000` (defaults aplicados)

#### Scenario: Monitor arranca sin ninguna var del Estate Manager
- **WHEN** el operador NO exporta `ESTATE_MANAGER_HEALTH_URL`
- **THEN** la entrada se ignora silenciosamente conforme al requirement de "Entrada con URL vacía"
- **AND** el monitor arranca sin fallar
- **AND** el UI muestra el chip de Estate Manager en estado `UNKNOWN`

### Requirement: Semántica del probe HTTP — qué cuenta como UP y qué como DOWN

Cada probe SHALL ejecutar una request `HTTP GET` sin cuerpo, sin headers de autenticación, sin seguir redirects (seguir redirects es irrelevante — el objetivo es verificar que el server contesta HTTP), con el timeout configurado por la entrada. CUALQUIER respuesta HTTP del servidor (status entre `100` y `599` inclusive) SHALL ser interpretada como `UP`. CUALQUIER fallo de red previo a recibir una respuesta HTTP (timeout, `ConnectException`, `SSLHandshakeException`, `UnknownHostException`, cualquier `IOException`) SHALL ser interpretado como `DOWN`.

#### Scenario: Respuesta 200
- **WHEN** el servidor responde `HTTP 200 OK` dentro del timeout
- **THEN** el status del endpoint se evalúa como `UP`

#### Scenario: Respuesta 404
- **WHEN** el servidor responde `HTTP 404 Not Found` dentro del timeout
- **THEN** el status del endpoint se evalúa como `UP`
- **AND** el log del probe no reporta error (es el comportamiento esperado del `GET /WebRestApi/` sin verbo específico)

#### Scenario: Respuesta 500
- **WHEN** el servidor responde `HTTP 500 Internal Server Error` dentro del timeout
- **THEN** el status del endpoint se evalúa como `UP`
- **AND** el log del probe no reporta error (el server está vivo aunque esté respondiendo mal)

#### Scenario: Timeout
- **WHEN** el servidor no responde en el `timeout-ms` configurado y se lanza `HttpTimeoutException`
- **THEN** el status del endpoint se evalúa como `DOWN`
- **AND** el log del probe reporta WARN: `External health endpoint 'estate-manager' probe failed: timeout after Xms`

#### Scenario: Error de conexión
- **WHEN** el host no es resoluble (`UnknownHostException`), el puerto rechaza la conexión (`ConnectException`), o falla el handshake TLS (`SSLHandshakeException`)
- **THEN** el status del endpoint se evalúa como `DOWN`
- **AND** el log del probe reporta WARN con el nombre de la excepción y su mensaje (sin stacktrace completo para no inundar logs cuando el endpoint está caído por horas)

### Requirement: Estado inicial `UNKNOWN` y transiciones

Un endpoint recién registrado SHALL arrancar con status `UNKNOWN` hasta completarse el primer probe. El resultado del primer probe (sea `UP` o `DOWN`) SHALL actualizar el status del endpoint pero NO SHALL ser considerado una transición (no se emite el frame `external-health.changed`). A partir del segundo probe, el prober SHALL emitir un `external-health.changed` SOLO cuando el status actual difiere del previo (dedupe de UP→UP y DOWN→DOWN).

#### Scenario: Primer probe exitoso
- **WHEN** el monitor arranca y el primer probe del endpoint responde `UP`
- **THEN** el status del endpoint queda registrado como `UP`
- **AND** `lastCheckedAt` se setea al timestamp del probe
- **AND** NO se broadcastea ningún frame `external-health.changed`

#### Scenario: Primer probe fallido
- **WHEN** el monitor arranca y el primer probe del endpoint responde `DOWN`
- **THEN** el status del endpoint queda registrado como `DOWN`
- **AND** NO se broadcastea ningún frame `external-health.changed`

#### Scenario: Transición UP → DOWN
- **WHEN** un endpoint estaba `UP` y el siguiente probe responde `DOWN`
- **THEN** el status del endpoint queda registrado como `DOWN`
- **AND** `changedAt` se setea al timestamp de la transición
- **AND** se broadcastea un frame `{"type":"external-health.changed","name":"<name>","status":"DOWN","changedAt":"<iso>","lastCheckedAt":"<iso>"}` a todas las sesiones suscritas al topic `external-health`

#### Scenario: Transición DOWN → UP
- **WHEN** un endpoint estaba `DOWN` y el siguiente probe responde `UP`
- **THEN** se broadcastea un frame `{"type":"external-health.changed","name":"<name>","status":"UP","changedAt":"<iso>","lastCheckedAt":"<iso>"}`

#### Scenario: Probe consecutivo del mismo status
- **WHEN** un endpoint estaba `UP` y los siguientes 5 probes responden `UP`
- **THEN** NO se broadcastea ningún frame `external-health.changed`
- **AND** `lastCheckedAt` se actualiza en cada probe (visible para clientes nuevos que se suscriban después)

### Requirement: Nuevo topic WebSocket `external-health` sobre el canal `/ws/pipeline`

El endpoint WebSocket existente `/ws/pipeline` SHALL aceptar un nuevo topic llamado `external-health` en los frames `subscribe`/`unsubscribe`. Al recibir `{"type":"subscribe","topic":"external-health"}`, el servidor SHALL responder inmediatamente con un frame `{"type":"external-health.snapshot","endpoints":[...]}` conteniendo el estado actual de TODOS los endpoints registrados, independientemente de su status. A partir de ese momento, la sesión SHALL recibir cada `external-health.changed` que se broadcastee. Suscribirse a `external-health` NO SHALL afectar las suscripciones a `runs` o `items` (son topics independientes).

#### Scenario: Subscribe recibe snapshot inmediato
- **WHEN** un cliente conectado envía `{"type":"subscribe","topic":"external-health"}`
- **THEN** el servidor responde con `{"type":"external-health.snapshot","endpoints":[{"name":"estate-manager","status":"UP","lastCheckedAt":"<iso>","changedAt":"<iso>"}]}` dentro de la misma conexión
- **AND** la sesión queda registrada en la lista del topic `external-health`

#### Scenario: Snapshot incluye endpoints en estado UNKNOWN
- **WHEN** un cliente se suscribe antes de que el primer probe de `estate-manager` se complete
- **THEN** el snapshot incluye `{"name":"estate-manager","status":"UNKNOWN","lastCheckedAt":null,"changedAt":null}`

#### Scenario: Snapshot sin endpoints registrados
- **WHEN** el monitor arranca con `monitor.external-health.endpoints` vacío (o sin la raíz definida) y un cliente se suscribe
- **THEN** el snapshot es `{"type":"external-health.snapshot","endpoints":[]}`
- **AND** la sesión queda registrada en el topic pero nunca recibirá un `external-health.changed`

#### Scenario: Unsubscribe deja de recibir changes
- **WHEN** un cliente previamente suscrito a `external-health` envía `{"type":"unsubscribe","topic":"external-health"}`
- **THEN** cualquier `external-health.changed` posterior NO se envía a este cliente
- **AND** suscripciones a `runs` o `items` siguen activas si existían

#### Scenario: Topic coexiste con los existentes
- **WHEN** un cliente envía `subscribe` a `runs`, `items`, y `external-health` en 3 frames separados
- **THEN** la sesión queda registrada en los 3 topics
- **AND** recibe eventos de cualquiera de ellos sin interferencia (p.ej. una respuesta `run.updated` no evita que llegue un `external-health.changed`)

### Requirement: El prober comparte el feature flag `MONITOR_WS_ENABLED`

El framework de health-probe SHALL arrancar sus schedulers solo cuando `MONITOR_WS_ENABLED=true` (el default). Cuando el flag está en `false`, los probers NO SHALL arrancar (cero overhead), el topic `external-health` NO existe (consistente con que `/ws/pipeline` entero responde `404`), y el registry NO mantiene estado alguno. Esta decisión es deliberada: el health externo sólo es útil cuando el canal WS está vivo, porque es su único transporte al UI.

#### Scenario: Flag false evita probes
- **WHEN** el monitor arranca con `MONITOR_WS_ENABLED=false`
- **THEN** NO se registra ningún prober aunque el YAML tenga entradas pobladas
- **AND** NO se dispara ningún `HttpClient.send(...)` a los endpoints externos
- **AND** el log al arranque incluye una línea `External health probing DISABLED (MONITOR_WS_ENABLED=false)` para que el operador sepa por qué no ve actividad

#### Scenario: Flag true activa probes
- **WHEN** el monitor arranca con `MONITOR_WS_ENABLED=true` (o sin la var)
- **THEN** los probers de cada entry con URL se registran y empiezan a correr
- **AND** el log de arranque incluye una línea por entrada activa indicando URL + intervalo (ver requirement de `estate-manager`)
