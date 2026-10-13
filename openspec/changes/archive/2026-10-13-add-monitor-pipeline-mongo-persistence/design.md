# Design

## Context

El monitor hoy solo loguea los 4 eventos del pipeline exrates (upload, orchestator, parser output, response). La información está, pero no es consultable: no hay forma programática de responder "¿cuántos runs quedaron atorados en las últimas 24h?" ni de construir la línea de tiempo de un correlationId. Antes de abrir una API o una UI que consuma esto, hay que materializar los eventos en una base de datos.

Los logs reales de las últimas 4 corridas (ver conversación de debugging) confirman las propiedades duras del dominio:
- Un `gcsUpload` tiene `md5Hash`, `generation`, `objectId`, `bucket` pero NO tiene `correlationId` (Pub/Sub lo crea el orchestator).
- Un `orchestrator-exrates` trae `x-correlation-id` + `x-gcs-message-id` + los `x-source-*` (bucket, objectId, generation). Es el único eslabón que une un correlationId con su upload.
- Un `worker-messaging-request` trae `x-correlation-id` + `x-file-name` + `x-module-name` y el XML parseado. **No** trae `x-source-*`: ese contexto se perdió en el salto. Para reconstruirlo hace falta el `pipelineRun` (que SÍ lo tiene porque vino del orchestator).
- Un `worker-messaging-response` trae `x-correlation-id` + `x-file-name` + `x-module-name` y un `[{entityName, acceptedCount}]`. Puede llegar más de una vez para el mismo `fileName` (observado en los logs: dos responses para el mismo item en una corrida).
- Los `messageId` de Pub/Sub son únicos por tópico (por suscripción). Dedupeo por `(listener, messageId)` es suficiente.
- Hay reordering entre tópicos: en una corrida, el response del `fileName=...dff8` llegó ~10s después que los demás, probablemente por ACK deadline vencido en el messaging-worker. El modelo tiene que tolerar que eventos lleguen fuera de orden.

Zonas horarias (observadas vs. deducidas):
- `publishTime` y `eventTime`: ISO con `Z` → UTC estricto.
- `timestamp` del orchestator: `2026-10-13T11:19:09.753` sin zona. Comparando con su propio `publishTime` (`17:19:09.957Z`) el skew es ~-204 ms si la zona es `America/Mexico_City`, y ~+6 h si fuera UTC → zona real = México.
- `startDate` del XML del parser: `2026-10-13T17:19:10.587` sin zona. Comparando con el `publishTime` del mismo mensaje (`17:19:10.944Z`), el skew es ~-357 ms si la zona es UTC → zona real = UTC.
- `endDate` del XML (`2099-12-31T23:00:00`): sentinel de "indefinido", no un instante real. No se normaliza para comparar.

## Goals / Non-Goals

**Goals:**
- Persistir todo evento en `pipelineEvents` de forma append-only + idempotente frente a reentregas.
- Agregar el estado de un run por `correlationId` en `pipelineRuns` con contadores + status machine.
- Agregar el estado de cada XML en `pipelineItems` con `parsed` + `responses[]` tolerante a reintentos y a reordering.
- Normalizar toda fecha externa a UTC conservando el string original + la zona asumida + el `skewMs`, para detectar cuando una fuente cambia de zona sin aviso.
- Zero downtime en los listeners existentes: siguen logueando igual, la persistencia es un paso adicional en la misma función `handle(...)`.
- Fail-fast si Mongo no es alcanzable al arranque (no arrancar un monitor que no puede persistir).

**Non-Goals:**
- API REST / UI para consultar lo persistido (changes posteriores).
- Job programado que recorra `pipelineRuns` y marque `STALLED` automáticamente (consumidor del dato, no productor).
- Correlación cross-entity (ej. si el futuro `pricesParser` reusa un correlationId para múltiples entidades): hoy un `correlationId` ↔ 1 `entity`.
- Reparseo del XML del parser para extraer todos sus campos: `pipelineItems.parsed.data` guarda sólo los campos clave que importan para dashboarding (`fromCurrencyId`, `toCurrencyId`, `regionId`, `buyRate`, `sellRate` para exchangeRate; para otras entidades, los campos equivalentes se definen cuando entren).
- Encripción at-rest a nivel de aplicación: se delega al Mongo (configurable en infra).
- Métricas / Prometheus en este change (follow-up natural una vez que haya datos).

## Decisions

### D1. 3 colecciones, no 1 ni 1 árbol anidado.

**Decisión**: `pipelineEvents` (crudo append-only) + `pipelineRuns` (por correlationId) + `pipelineItems` (por XML).

**Alternativas consideradas:**
- **Una sola `pipelineEvents` + agregaciones on-the-fly**: todo cae en una colección y las vistas (run, item) se calculan al leer. **Rechazado**: la UI necesita paginar runs y filtrar por `status`; esas consultas sobre eventos crudos son caras y requieren pipelines de agregación complejas en cada request. Pre-agregar es más barato en escritura y mucho más barato en lectura.
- **Árbol anidado**: `pipelineRuns` contiene `events[]` y `items[]` dentro del propio documento. **Rechazado**: un run de `prices` o `commercialhierarchy` puede generar miles de items (uno por producto). El límite de 16 MB por documento se rompe. Items como colección aparte es la salida natural.
- **4+ colecciones**: separar `pipelineRunChunks` de `pipelineRuns`. **Rechazado por ahora**: hoy cada run tiene 1 chunk; cuando haya N chunks por archivo, el arreglo `chunks[]` dentro de `pipelineRuns` sigue siendo manejable (decenas, no miles).

### D2. `_id` natural donde se puede (correlationId, fileName), ObjectId donde no.

**Decisión**:
- `pipelineEvents._id` = `ObjectId` autogenerado (una entrega distinta no tiene ID natural único; `messageId` sí lo es pero scopeado por listener, así que el único es `(listener, messageId)` como índice compuesto).
- `pipelineRuns._id` = `correlationId` (string).
- `pipelineItems._id` = `fileName` (string).

**Rationale**: usar IDs naturales como `_id` hace trivial el upsert idempotente (`db.coll.updateOne({_id: ...}, {$set: ...}, {upsert: true})`) y evita índices extra. Para eventos no hay ID natural único cross-listener, así que `ObjectId` + índice único compuesto.

### D3. Spring Data MongoDB (no driver crudo).

**Decisión**: Usar `spring-boot-starter-data-mongodb` con `@Document` + `MongoRepository` + `MongoTemplate`.

**Alternativas consideradas:**
- **Driver crudo (`mongodb-driver-sync`)**: control total, cero magia Spring. **Rechazado**: multiplicaría boilerplate (serialización manual, construcción de queries, connection management), sin aportar nada para el nivel de complejidad actual. Spring Data MongoDB ya está en el Spring BOM que usamos.
- **Reactive (`spring-boot-starter-data-mongodb-reactive`)**: para alto throughput. **Rechazado**: hoy el throughput es decenas de mensajes por minuto; el handler bloquea de todos modos esperando el ACK a Pub/Sub. Reactive añadiría complejidad y propagaría `Mono`/`Flux` a los handlers sin beneficio real.

### D4. camelCase también para colecciones (`pipelineEvents`, no `pipeline_events`).

**Decisión**: colecciones + campos en camelCase, consistente con la convención de Java/Spring.

**Alternativa considerada**: snake_case para colecciones, camelCase para campos (convención Mongo "clásica"). **Rechazado por decisión del usuario** y porque el proyecto no tiene convención Mongo previa — la consistencia con Spring (donde el default de Spring Data si no anotas es tomar el nombre de la clase) es más valiosa que seguir una convención informal del ecosistema Mongo. `@Document(collection="pipelineEvents")` queda explícito en cada entidad.

### D5. `NormalizedTimestamp` como record inmutable + guardar `raw` siempre.

**Decisión**: `record NormalizedTimestamp(String raw, Instant utc, ZoneId zone, Long skewMs)`. Siempre guarda el `raw` original, aun si la zona ya venía en el texto.

**Alternativas consideradas:**
- **Guardar solo `Instant utc`**: ahorra espacio. **Rechazado**: pierde la precisión de 7 decimales que trae el XML (`Instant` guarda nanosegundos pero Mongo guarda milisegundos), y pierde la capacidad de recalcular si se descubre que la zona asumida era incorrecta.
- **Guardar como string ISO en vez de `Date`**: facilita debug. **Rechazado**: perdemos los índices por rango de fechas y los operadores de agregación `$toDate`. El `Date` es Mongo-native y los índices son óptimos.
- **Zona hard-codeada en el código del handler**: simpler. **Rechazado**: cuando el orchestator se mueva a GKE empezará a emitir UTC sin aviso; un cambio en una constante Java requiere redeploy. Zona en `application.yml` por fuente es trivialmente reconfigurable.

### D6. Handler + Writer colaboran: no reescribir handlers desde cero.

**Decisión**: Los 4 handlers existentes reciben via DI un `PipelineEventWriter` y un `PipelineRunService`. Tras el `log.info(...)` que ya existe, llaman:
1. `writer.append(message, listener)` — persiste a `pipelineEvents` idempotentemente.
2. `runService.apply(event)` — actualiza `pipelineRuns` y `pipelineItems` según el stage.

**Alternativa considerada**: `PubSubListenerRegistrar` wrappea cada handler con un decorador que persiste antes de delegar. **Rechazado**: toca el framework (`pubsub/*`) que explícitamente queremos dejar intacto. Que el handler haga la llamada mantiene la responsabilidad explícita y permite que un handler futuro no persistente simplemente no inyecte el writer.

### D7. `apply(event)` como router por stage con un `switch` exhaustivo.

**Decisión**: `PipelineRunService.apply(PipelineEvent event)` hace `switch (event.stage())` y despacha a métodos `applyGcsUpload`, `applyOrchestrator`, `applyParserOutput`, `applyMessagingResponse`. El default lanza `IllegalStateException` para forzar el update del switch si se añade un stage nuevo.

**Rationale**: cada stage tiene lógica distinta (crear run vs. actualizar contadores vs. crear item). Un switch exhaustivo + lanzar en default es la forma Java de garantizar que un nuevo listener añadido en el futuro no se olvide de considerar su efecto en el pipeline agregado.

### D8. Testcontainers para integración, no Flapdoodle ni mock de MongoTemplate.

**Decisión**: `@DataMongoTest` + `org.testcontainers:mongodb` corriendo `mongo:7`. Un contenedor por suite de integración.

**Alternativas consideradas:**
- **Flapdoodle embedded Mongo**: no requiere Docker. **Rechazado**: Flapdoodle solo soporta versiones viejas de Mongo (<= 6), y en ambientes modernos (Boot 4) requiere workarounds. Testcontainers es más estable y usa la misma imagen que producción.
- **Mock de `MongoTemplate`**: unit tests puros. **Rechazado para el test de integración**: los índices únicos (dedup por `(listener, messageId)`), los upserts, y la deduplicación de responses por `messageId` son behavior del motor Mongo que un mock no reproduce. Habrá mocks puros a nivel unit (p.ej. tests del `PipelineRunService` cuando se puede inyectar un repo mock), pero la verificación end-to-end necesita Mongo real.

### D9. `MongoAutoConfiguration` queda excluida en `MonitorApplicationTests` (smoke).

**Decisión**: `MonitorApplicationTests` (smoke de arranque sin GCP real) añade `MongoAutoConfiguration` a la lista de autoconfigs excluidas, igual que ya hace con las de GCP. El placeholder `MONGODB_URI=mongodb://localhost:27017/test` queda sólo para satisfacer la resolución de `${MONGODB_URI}`.

**Alternativa considerada**: levantar un Testcontainer también para `MonitorApplicationTests`. **Rechazado**: ese test es smoke de arranque, no de integración. Añadir Docker a su ejecución lo vuelve lento y lo encadena a tener Docker local; es una regresión del valor que aporta hoy (feedback rápido de "el contexto arranca").

### D10. `.openspec.yaml` NO declara `retire_capabilities: true`.

**Decisión**: El cambio sincroniza normalmente — hace `MODIFIED` + `ADDED` sobre `pos-entity-monitor`. No retira capability.

## Risks / Trade-offs

- [Fallo transitorio de Mongo entre `log.info` y `writer.append`] → el handler lanza, el framework hace NACK, Pub/Sub reintenta. Al re-recibir, el `writer.append` dedupea por `(listener, messageId)`. Resultado: el log sale dos veces (una por entrega), el documento Mongo queda una vez. Mitigación: ninguna adicional; es el comportamiento esperado del at-least-once de Pub/Sub.
- [Reordering: un `response` llega antes que su `parsed`] → el `pipelineItems` se crea con `parsed=null` y status `PARSED_PENDING`; cuando el parse llega, se completa. Scenario explícito en el spec.
- [Pub/Sub repite el mismo `fileName` en dos tópicos distintos] → `pipelineItems` dedupea responses por `messageId`, pero si el mismo XML viajara por dos `fileName` distintos, serían dos items. Hoy el `fileName` lo genera el parser con MongoId único, así que esto no pasa.
- [Zona del orchestator cambia (hoy MX, mañana UTC al migrar a GKE)] → se detecta cuando `skewMs` del nuevo evento se aleja de los demás por horas. Mitigación: actualizar `monitor.timestamps.orchestrator-zone` en `application.yml` y redeploy; los documentos viejos conservan su zona registrada en el `zone` por documento, los nuevos usan la actualizada. El dashboard podrá verlo en un gráfico de `skewMs`. **Mejor solución a futuro**: pedir al orchestator que emita `OffsetDateTime` (`...Z`), y la utilidad lo respeta sola.
- [Crecimiento de `pipelineEvents`] → TTL opcional configurable (p.ej. 90 días). Scenario del spec habla de "opcionalmente TTL". Para la fase 1 queda sin TTL (configurable, default off); se activa cuando el volumen lo pida.
- [Credenciales en `MONGODB_URI` quedan en env vars y en logs si alguien hace `log.info("MONGODB_URI=" + env)`] → ninguna línea del monitor hace eso. El `MongoIndexInitializer`, al fallar, loguea la URI con las credenciales redactadas (`mongodb://***:***@host:port/db`). Scenario del spec habla de "sin exponer credenciales".
- [Spring Boot 4 + Spring Data MongoDB versión incompatible en Artifactory corporativo] → el BOM de Spring Boot 4 ya gestiona `spring-boot-starter-data-mongodb`. Si por lo que sea el Artifactory no sirve esa versión, el fallback es declarar la versión explícita a mano. Se verifica en el task 7.1 del plan.
- [Hex fallback de payloads no-UTF-8 se guarda como string] → el `payloadRaw` siempre es `String` (nunca `byte[]`). Ventaja: una query trivial lo muestra legible. Desventaja: perdemos el payload original binario. Mitigación: hoy en los logs ya se perdía igual (sólo se logueaba el hex). Si en el futuro alguna entidad llega como binary, cambiará el design — por ahora todos los payloads son JSON/XML/texto.

## Migration Plan

1. **Antes del deploy**: Infra aprovisiona Mongo accesible. En dev, basta `docker run -d -p 27017:27017 --name mongo-monitor mongo:7`. En prod, Mongo Atlas o similar.
2. **Deploy del código**: build + test (`mvn -pl pos-entity-monitor -am clean test`). Los tests de integración requieren Docker local; en CI, Docker-in-Docker o Testcontainers con un daemon disponible.
3. **Actualizar entorno del operador**:
   - Añadir `MONGODB_URI=mongodb://user:pass@host:port/pos-entity-monitor?authSource=admin` al `.env` / configuración.
   - Verificar que los `MONITOR_TIMESTAMPS_*_ZONE` del `application.yml` tengan los defaults correctos (`America/Mexico_City` para orchestator, `UTC` para parser XML).
4. **Smoke**: arrancar, verificar 4 `Started listener...`, verificar `/actuator/health` → UP, verificar en Mongo (`db.pipelineEvents.getIndexes()`) que los índices se crearon.
5. **Primer run real**: subir un `exrates/tdc.dat.txt`, confirmar que `pipelineEvents` tiene 1 upload + 1 orchestator + 5 requests + 5 responses, `pipelineRuns` tiene 1 run con `status=COMPLETED`, `pipelineItems` tiene 5 items con `status=ACCEPTED`.
6. **Rollback**: revertir el commit y restaurar el `.env`. Los documentos de Mongo quedan intactos; una versión siguiente que lea desde Mongo no requiere migración.

## Open Questions

Ninguna que afecte este change. Las siguientes son follow-ups explícitos (NO abrir en este change):

- API REST para leer runs/items (incluye paginación, filtros por status/entity/fecha, y el formato del DTO que consumirá la UI).
- Policy de retención (`TTL` sobre `pipelineEvents.receivedAt`) y para `pipelineRuns`/`pipelineItems` (probablemente nunca expirar; el valor histórico está ahí).
- Job de detección de `STALLED` (background scheduled task que marque runs sin eventos nuevos en N minutos).
- Métricas Prometheus (volumen de eventos por stage, items en `PARSED` sin `ACCEPTED`, p95 de latencia parsed→response).
- Normalización del `endDate` sentinel (hoy se guarda como string "2099-12-31T23:00:00"; si alguna UI quiere mostrarlo como "indefinido", lo decide ella).
