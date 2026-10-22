# Spec Delta

## ADDED Requirements

### Requirement: Endpoint WebSocket `/ws/pipeline` para notificaciones de cambio en tiempo real

El monitor SHALL exponer un endpoint WebSocket (raw, sin STOMP ni SockJS) en la ruta `GET /ws/pipeline`. El endpoint SHALL compartir el servidor y puerto del REST (`8081` por default). Cada cliente conectado SHALL recibir frames `TextMessage` con payload JSON cada vez que un agregado al que esté suscrito cambia en Mongo. El endpoint SHALL ser read-only: cualquier mensaje que el cliente envíe que no sea un `subscribe` / `unsubscribe` válido SHALL ser rechazado sin cerrar la conexión.

#### Scenario: Handshake exitoso
- **WHEN** un cliente abre `ws://host:8081/ws/pipeline` con un header `Origin` permitido (o sin lista configurada)
- **THEN** el servidor completa el handshake HTTP 101 Switching Protocols
- **AND** la sesión queda registrada en el broadcaster hasta que el cliente cierre o se detecte una excepción de I/O

#### Scenario: Handshake rechazado por `Origin` no permitido
- **WHEN** la env var `MONITOR_API_CORS_ORIGINS` está poblada con `https://ui.example.com` y un cliente intenta conectarse con header `Origin: https://evil.example.com`
- **THEN** el servidor responde `HTTP 403` y la conexión no se completa

#### Scenario: Mensaje mal formado del cliente
- **WHEN** un cliente conectado envía un frame de texto que no es JSON válido o cuyo `type` no es `subscribe`/`unsubscribe`
- **THEN** el servidor loguea un WARN con el `sessionId` y lo ignora
- **AND** la conexión permanece abierta

#### Scenario: Cierre normal del cliente
- **WHEN** un cliente conectado cierra el socket con código 1000 (normal) o 1001 (going away)
- **THEN** el servidor remueve la sesión del broadcaster sin loguear ERROR

### Requirement: Protocolo de subscribe/unsubscribe por tipo de topic

El protocolo del canal `/ws/pipeline` SHALL definir dos tipos de topic: `runs` (todos los cambios en `pipelineRuns`) y `items` (todos los cambios en `pipelineItems`). El cliente SHALL enviar `{"type":"subscribe","topic":"runs"}` o `{"type":"subscribe","topic":"items"}` para empezar a recibir eventos de ese topic, y `{"type":"unsubscribe","topic":"<name>"}` para parar. Hasta que no haga `subscribe`, el cliente NO recibe ningún evento (default silencioso). Un cliente puede suscribirse a 0, 1 o ambos topics simultáneamente.

#### Scenario: Suscribir a `runs` recibe eventos de runs y no de items
- **WHEN** un cliente envía `{"type":"subscribe","topic":"runs"}` y después el backend aplica un cambio a un `pipelineRun`
- **THEN** el cliente recibe un frame con payload `{"type":"run.updated","correlationId":"<id>","updatedAt":"<iso>"}`
- **AND** si el backend aplica un cambio a un `pipelineItem` en paralelo, el cliente NO recibe ese frame

#### Scenario: Suscribir a `items` recibe eventos de items
- **WHEN** un cliente envía `{"type":"subscribe","topic":"items"}` y después el backend aplica un cambio a un `pipelineItem`
- **THEN** el cliente recibe `{"type":"item.updated","fileName":"<name>","correlationId":"<cid>","updatedAt":"<iso>"}`

#### Scenario: Unsubscribe deja de recibir
- **WHEN** un cliente previamente suscrito a `runs` envía `{"type":"unsubscribe","topic":"runs"}`
- **THEN** cualquier evento de run posterior NO se envía a este cliente
- **AND** si estaba también suscrito a `items`, sigue recibiendo eventos de items

#### Scenario: Topic desconocido
- **WHEN** un cliente envía `{"type":"subscribe","topic":"zebras"}`
- **THEN** el servidor responde con un frame `{"type":"error","message":"unknown topic: zebras"}` y la suscripción no se registra
- **AND** la conexión permanece abierta

### Requirement: Broadcast de eventos de cambio tras cada escritura exitosa a Mongo

El servicio que persiste cambios en `pipelineRuns` y `pipelineItems` SHALL emitir un evento de notificación al broadcaster inmediatamente después de que cada operación de upsert/update retorne con éxito. El evento SHALL llevar solo el identificador del agregado y un timestamp UTC — NUNCA el documento completo. El evento NO SHALL emitirse si la escritura a Mongo lanza una excepción (el handler Pub/Sub va a NACK y reentregar; el próximo intento emitirá el evento cuando la escritura por fin tenga éxito).

#### Scenario: Upsert de run emite `run.updated`
- **WHEN** el servicio aplica con éxito un upsert sobre `pipelineRuns._id=X`
- **THEN** el broadcaster recibe un evento con topic `runs`, type `run.updated`, `correlationId=X` y `updatedAt` igual al timestamp UTC del momento del broadcast
- **AND** cada cliente suscrito al topic `runs` recibe el frame correspondiente

#### Scenario: Upsert de item emite `item.updated`
- **WHEN** el servicio aplica con éxito un upsert sobre `pipelineItems._id=exchangeRate-abc.xml` cuyo `correlationId` es `X`
- **THEN** el broadcaster recibe un evento con topic `items`, type `item.updated`, `fileName=exchangeRate-abc.xml`, `correlationId=X`
- **AND** cada cliente suscrito al topic `items` recibe el frame

#### Scenario: Primera aparición del run emite `run.created`
- **WHEN** el servicio hace upsert sobre un `pipelineRuns._id=X` que no existía (el upsert resulta en INSERT)
- **THEN** el broadcaster emite `{"type":"run.created","correlationId":"X","updatedAt":"<iso>"}` en vez de `run.updated` para que el frontend sepa invalidar también el listado `/runs`
- **AND** operaciones subsecuentes sobre el mismo `_id` emiten `run.updated`

#### Scenario: Escritura fallida NO emite evento
- **WHEN** el servicio intenta un upsert y MongoDB lanza (`MongoWriteException` por conflicto de versión, pérdida de conexión, etc.)
- **THEN** la excepción se propaga al handler Pub/Sub (que hace NACK)
- **AND** el broadcaster NO recibe el evento (los clientes NO ven una invalidación espuria sobre un cambio que no ocurrió)

#### Scenario: Payload del evento es minimal (identificador + timestamp)
- **WHEN** el broadcaster emite un evento de cualquier tipo
- **THEN** el frame enviado al cliente contiene exclusivamente los campos documentados (`type`, el identificador del agregado, `updatedAt`); NO contiene el documento Mongo serializado ni ningún otro campo del dominio

### Requirement: Feature flag `MONITOR_WS_ENABLED` para apagar WebSocket sin recompilar

El monitor SHALL leer la env var `MONITOR_WS_ENABLED` al arranque (default `true` cuando ausente). Cuando el valor es `false`, el endpoint `/ws/pipeline` NO SHALL ser registrado (una conexión al path devuelve `404`), el `PipelineChangeBroadcaster` NO SHALL mantener sesiones y el servicio que persiste cambios NO SHALL emitir eventos (cero overhead cuando el feature está apagado).

#### Scenario: Flag `true` activa el endpoint
- **WHEN** el monitor arranca con `MONITOR_WS_ENABLED=true` (o sin la var)
- **THEN** `/ws/pipeline` responde al handshake WebSocket
- **AND** los logs al arranque incluyen una línea indicando que el endpoint está activo

#### Scenario: Flag `false` desactiva el endpoint
- **WHEN** el monitor arranca con `MONITOR_WS_ENABLED=false`
- **THEN** una conexión a `/ws/pipeline` recibe `HTTP 404`
- **AND** los logs al arranque incluyen una línea `WebSocket endpoint disabled (MONITOR_WS_ENABLED=false)`

#### Scenario: Flag `false` evita broadcast
- **WHEN** el flag está `false` y un handler Pub/Sub persiste un cambio en `pipelineRuns`
- **THEN** la escritura a Mongo se completa igual
- **AND** NO se invoca ningún método del broadcaster (verificable por el log)

### Requirement: Validación de `Origin` del handshake WebSocket contra `MONITOR_API_CORS_ORIGINS`

El handshake del WebSocket SHALL validar el header `Origin` de la request HTTP de upgrade contra la misma lista configurada en `MONITOR_API_CORS_ORIGINS` que ya aplica al REST. Cuando la lista está vacía (default), el handshake SHALL permitir cualquier `Origin` (consistente con el permisivo del REST sin CORS configurado). Cuando la lista tiene al menos un origen, el handshake SHALL responder `HTTP 403` si el `Origin` entrante no está en la lista.

#### Scenario: Sin lista configurada, cualquier origen pasa
- **WHEN** `MONITOR_API_CORS_ORIGINS` está vacía y un cliente conecta con cualquier `Origin` (o sin Origin)
- **THEN** el handshake se completa con `HTTP 101`

#### Scenario: Origen en la lista pasa
- **WHEN** `MONITOR_API_CORS_ORIGINS=http://localhost:5173,https://ui.example.com` y un cliente conecta con `Origin: http://localhost:5173`
- **THEN** el handshake se completa con `HTTP 101`

#### Scenario: Origen fuera de la lista es rechazado
- **WHEN** `MONITOR_API_CORS_ORIGINS=https://ui.example.com` y un cliente conecta con `Origin: https://evil.example.com`
- **THEN** el servidor responde `HTTP 403` y el log incluye un WARN con el `Origin` rechazado

#### Scenario: La config CORS del REST no se afecta
- **WHEN** cambia `MONITOR_API_CORS_ORIGINS`
- **THEN** el comportamiento de `/api/pipeline/**` sigue siendo exactamente el documentado (headers `Access-Control-Allow-Origin` solo para orígenes de la lista) sin cambios por este requirement
