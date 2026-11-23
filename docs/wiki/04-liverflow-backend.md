# 4. liverflow-backend

Servicio Spring Boot 4.1 sobre Java 21, puerto 8081. Paquete raíz `org.poscompiler.liverflow`, entrada en `LiverFlowApplication`.

Hace cuatro cosas, y cada una es un **feature** con su propio paquete:

| Feature | Qué hace | Entrada | Salida |
| :--- | :--- | :--- | :--- |
| `ingestion` | Recibe mensajes de Pub/Sub, los guarda y proyecta corridas e ítems. | 9 listeners Pub/Sub | MongoDB + avisos de cambio |
| `query` | Expone corridas, ítems, eventos y dominios; reenvía mensajes DLQ. | REST `/api/pipeline/**` | JSON |
| `realtime` | Empuja avisos de cambio y estado de salud a la UI. | Avisos del dominio | WebSocket `/ws/pipeline` |
| `probing` | Verifica periódicamente si Estate Manager responde. | Programador de tareas | Registro de salud + avisos |

`shared` contiene lo que usan varios features: modelo de dominio, puertos de repositorio, el framework de listeners de Pub/Sub, la capa de Mongo y la normalización de fechas.

## Arquitectura hexagonal por feature

Cada feature se organiza en capas:

```text
<feature>/
  core/          dominio puro: modelos, puertos (interfaces), servicios de dominio
    port/in/     casos de uso que el feature ofrece
    port/out/    lo que el feature necesita del exterior
  application/   orquesta casos de uso; implementa port/in
  infra/         adaptadores que implementan port/out (Mongo, HTTP, WebSocket)
  inbound/       adaptadores de entrada (handlers de Pub/Sub)   [ingestion]
  rest/          controladores, DTOs y mappers                  [query]
  ws/            endpoint WebSocket y formato de frames          [realtime]
```

```mermaid
flowchart LR
    subgraph ingestion
        IN["inbound/*Handler"] --> UC["core/port/in<br/>IngestEventUseCase"]
        UC --> SVC["application/<br/>IngestEventService"]
        SVC --> PROJ["core/service/<br/>PipelineProjection"]
        SVC --> PORTS["shared/core/port/out<br/>repositorios"]
        INFRA["infra/Mongo*Adapter"] -. implementa .-> PORTS
    end
    SVC --> PUB["shared/core/port/out<br/>DomainEventPublisherPort"]
    RT["realtime/infra/<br/>PipelineChangeBroadcasterAdapter"] -. implementa .-> PUB
    subgraph query
        CTRL["rest/*Controller"] --> QSVC["application/Query*Service"]
        QSVC --> PORTS
    end
```

### Reglas que hacen cumplir las pruebas

| Prueba | Regla |
| :--- | :--- |
| `CoreNoFrameworkImportsTest` | Nada bajo `*/core/` importa Spring, Mongo, GCP, Jackson, Servlet ni Spring Web. |
| `ApplicationFrameworkWhitelistTest` | `*/application/` sólo importa framework de una lista blanca (estereotipos de Spring, `TaskScheduler`, SLF4J, `JsonNode`/`ObjectMapper` para parsear payloads, etc.). |
| `IngestionFeatureBoundaryTest`, `QueryFeatureBoundaryTest`, `ProbingFeatureBoundaryTest`, `RealtimeFeatureBoundaryTest` | Un feature no importa paquetes de otro feature; sólo `shared`. |

> **Problema conocido:** las cuatro pruebas de frontera y la parte del whitelist que vigila imports entre capas buscan el paquete viejo `org.poscompiler.monitor.*`. El código vive en `org.poscompiler.liverflow.*`, así que **hoy esas reglas no detectan violaciones**. `CoreNoFrameworkImportsTest` y la lista blanca de framework sí funcionan. Mientras no se corrija, revisa a mano los imports entre features en los PR.

## Ingesta

### El framework de listeners (`shared/pubsub`)

- `PubSubListenersProperties` lee `monitor.pubsub.listeners.*` de `application.yml`. Cada entrada declara `subscription-id` y el nombre del bean `handler`.
- `PubSubListenerRegistrar`, al arrancar, crea un `Subscriber` por entrada, espera a que llegue a `RUNNING` (10 s máximo) y registra `Started listener name=... subscriptionId=...`. Aborta el arranque si la suscripción está vacía, el bean no existe o no llega a `RUNNING`. Al apagar, detiene cada suscriptor con 10 s de espera.
- Cada mensaje se envuelve en `PubSubIncomingMessage` y se pasa al handler. **ACK si el handler regresa, NACK si lanza.**

Agregar un listener nunca requiere tocar este paquete.

### Handlers (`ingestion/inbound`)

Los nueve handlers son adaptadores delgados: convierten el mensaje al modelo de dominio y llaman a `IngestEventUseCase.ingest(mensaje, listener, etapa)`.

| Bean | Listener | Etapa | Paquete |
| :--- | :--- | :--- | :--- |
| `gcsUploadEventHandler` | `gcs-upload` | `GCS_UPLOAD` | `inbound/filestorage` |
| `orchestratorControlEventHandler` | `orchestrator-control` | `ORCHESTRATOR_CONTROL` | `inbound/orchestrator` |
| `exratesOrchestratorEventHandler` | `orchestrator-exrates` | `ORCHESTRATOR` | `inbound/orchestrator` |
| `pricesOrchestratorEventHandler` | `orchestrator-prices` | `ORCHESTRATOR` | `inbound/orchestrator` |
| `pricesOrchestratorDlqEventHandler` | `orchestrator-prices-dlq` | `DLQ` | `inbound/orchestrator` |
| `workerParserTelemetryEventHandler` | `worker-parser-telemetry` | `PARSER_TELEMETRY` | `inbound/worker/telemetry` |
| `workerPersistenceEventHandler` | `worker-persistence` | `WORKER_PERSISTENCE` | `inbound/worker/persistence` |
| `workerMessagingRequestEventHandler` | `worker-messaging-request` | `WORKER_MESSAGING_REQUEST` | `inbound/worker/messaging` |
| `workerMessagingResponseEventHandler` | `worker-messaging-response` | `WORKER_MESSAGING_RESPONSE` | `inbound/worker/messaging` |

Un handler completo cabe en 40 líneas; ver `WorkerParserTelemetryEventHandler`.

### `IngestEventService` (`ingestion/application`)

Por cada mensaje:

1. Escribe una línea INFO con `listener`, `messageId`, `publishTime`, atributos y payload.
2. Construye el `PipelineEvent`: saca `correlationId`, `fileName` y entidad de los atributos (`x-correlation-id`, `x-file-name`, `x-module-name`) o, si faltan, del JSON del payload. En `WORKER_MESSAGING_REQUEST` descarta el payload.
3. Lo agrega a `pipelineEvents` vía `PipelineEventRepositoryPort.append`.
4. Según la etapa, llama a `PipelineProjection.project(evento, contexto)`, que regresa un resultado (por ejemplo `OrchestratorResult`, `MessagingResponseResult` o `NoOpResult` si no hay nada que hacer).
5. Aplica el resultado con los puertos de repositorio (upserts parciales, incrementos de contadores) y, si cambió algo, avisa por `DomainEventPublisherPort` (`runCreated`, `runUpdated`, `itemUpdated`).

Las escrituras de una misma corrida se serializan con 64 locks indexados por hash del `correlationId`.

### `PipelineProjection` (`ingestion/core/service`)

Lógica pura, sin I/O: dado un evento y el estado actual (corrida, ítem, info del upload), calcula qué cambiar. También contiene `reconcileRunStatus`, que decide cuándo una corrida termina. Las reglas están en [Recorrido de una corrida](03-recorrido-de-una-corrida.md#reglas-de-cierre).

Al ser pura, se prueba sin Spring ni Mongo (`PipelineProjectionTest`). Es el mejor lugar para entender el comportamiento.

## Consultas (`query`)

- Controladores en `query/rest`: `PipelineRunsController`, `PipelineItemsController`, `PipelineEventsController`, `PipelineDomainsController`. Catálogo completo en [Contratos](07-contratos.md#rest-del-monitor).
- DTOs en `query/rest/dto`, **separados de los documentos de Mongo**. Agregar un campo a Mongo no lo expone al API hasta agregarlo al DTO y a su mapper.
- `GlobalExceptionHandler`, limitado al paquete `query.rest` para no interferir con `/actuator`, traduce: no encontrado → 404, argumento inválido → 400, cualquier otra excepción → 500 con mensaje genérico (el stack trace sólo va al log).
- `QueryPipelineRunService` aplica la reconciliación de precios al consultar (ver página 3).
- `QueryPipelineEventService.republishDlqEvent` publica de nuevo un evento `DLQ` en el tópico configurado en `monitor.pubsub.dlq-republish-topics.<listener>` vía `DlqTopicPublisherPort` (`PubSubDlqTopicPublisherAdapter`) y guarda la auditoría del reenvío.
- `QueryDomainSummaryService` arma el catálogo de dominios (`monitor.domains.*`) con contadores: en curso (`UPLOADED`, `DISPATCHED`, `IN_PROGRESS`), completadas y fallidas (`PARTIAL`, `STALLED`, `CONTROL_MISMATCH`).

Paginación: `page` empieza en 0; `pageSize` por defecto 50, máximo 200 (se recorta sin error).

## Tiempo real (`realtime`)

- `PipelineWebSocketConfig` registra `/ws/pipeline` (WebSocket puro, sin STOMP ni SockJS) cuando `monitor.ws.enabled=true`.
- `PipelineWebSocketOriginInterceptor` valida el header `Origin` del handshake contra la misma lista que el CORS del REST (`MONITOR_API_CORS_ORIGINS`). Lista vacía = cualquier origen.
- `PipelineWebSocketHandler` maneja `subscribe`/`unsubscribe` a los temas `runs`, `items` y `external-health`.
- `PipelineChangeBroadcasterAdapter` implementa `DomainEventPublisherPort`: envía cada aviso a las sesiones suscritas. Las sesiones muertas se descartan; un aviso perdido no se reintenta (la UI se pone al día por REST).
- Con `MONITOR_WS_ENABLED=false`, el endpoint responde 404, el adaptador no hace nada y el log dice `WebSocket endpoint DISABLED`.

Los avisos se emiten **después** de que Mongo confirmó la escritura. Si la escritura falla, no hay aviso.

## Salud externa (`probing`)

- `ExternalHealthProperties` lee `monitor.external-health.endpoints.*` (hoy sólo `estate-manager`).
- `ProbeExternalEndpointService` agenda un `GET` por endpoint con URL configurada, cada `interval-ms` (30 s), con `timeout-ms` (5 s).
- **Cualquier respuesta HTTP cuenta como UP**, incluso 404 o 500. DOWN sólo si falla la red (timeout, DNS, TCP, TLS). La pregunta es "¿el servidor está accesible?", no "¿la petición de negocio funciona?". Estate Manager responde 404 a `GET /WebRestApi/` por diseño.
- `ExternalHealthRegistry` guarda el estado en memoria. El primer resultado (`UNKNOWN` → X) no genera aviso; después sólo se avisa en transiciones reales UP↔DOWN. Un DOWN repetido con el mismo error sólo registra WARN la primera vez.
- Depende de `monitor.ws.enabled`: sin WebSocket no hay a quién avisar, así que no se agenda nada.

Agregar otro endpoint es sólo configuración en `application.yml`.

## MongoDB

### Colecciones propias

| Colección | `_id` | Contenido |
| :--- | :--- | :--- |
| `pipelineEvents` | `ObjectId` | Un documento por mensaje recibido: listener, etapa, `messageId`, `correlationId`, `fileName`, atributos, `payloadRaw` (nulo en requests), `publishTime`. Campos de auditoría de reenvío DLQ. Append-only. |
| `pipelineRuns` | `correlationId` | La corrida: `entity`, `source` (incluye `uploadEventId`, `orchestratorEventId`), `control`, `chunks[]`, `parserTelemetry`, `workerPersistence`, `counters` (`expectedItems`, `parsed`, `responded`, `accepted`, `dlq`), `status`, fechas. |
| `pipelineItems` | `"{correlationId}:{fileName}"` | Un XML o lote: `parsed` (resumen del XML y `eventId`), `responses[]` (cada una con `eventId`), `responseCount`, `status`, `updatedAt`. Documentos antiguos usan sólo `fileName` como `_id`. |

Los campos `*EventId` apuntan a `pipelineEvents._id` y permiten ir de una corrida o ítem a su mensaje original.

### Colecciones del worker de precios (sólo lectura)

`priceBatches` (XML de cada lote) y `prices` (precios `epl`/`eplf` por SKU). Nombres configurables con `PRICES_BATCHES_COLLECTION` y `PRICES_ITEMS_COLLECTION`. Las lee `MongoPriceParserReadRepositoryAdapter`.

### Índices

`MongoIndexInitializer` crea 13 índices al arrancar (11 sobre colecciones propias y 2 sobre las de precios); `ensureIndex` es idempotente. El más importante es el único `(listener, messageId)` de `pipelineEvents`, que hace la deduplicación. Si Mongo no responde, el arranque falla con la URI sin contraseña en el mensaje. Se desactiva con `monitor.persistence.initialize-indexes=false` (lo usan las pruebas de contexto).

### Cuidados con las actualizaciones

- En Boot 4.1 la URI va en `spring.mongodb.uri`, no en `spring.data.mongodb.uri`. Con el prefijo viejo Boot la ignora y se conecta a `localhost/test`.
- En un upsert, `$setOnInsert` no puede tocar un campo que el mismo update incrementa o al que hace `$push`; Mongo lo rechaza con `code=40`. Los contadores se inicializan solos con `$inc`.
- `jackson-databind` está declarado explícitamente en el pom: Boot 4 ya no lo trae con el starter web y el servicio de ingesta lo usa para leer payloads.

## Configuración

Todo en `src/main/resources/application.yml`. Las suscripciones, el proyecto GCP y la URI de Mongo **no tienen valor por defecto**: si falta una variable, el arranque falla con `Could not resolve placeholder`. En el YAML sólo van placeholders `${...}`; nunca nombres reales de suscripciones. Lista de variables en [Entorno local](08-entorno-local.md#liverflow-backend).

## Pruebas

59 archivos de prueba. Lo principal:

- **Proyección pura:** `PipelineProjectionTest`.
- **Servicio de ingesta:** `IngestEventServiceLogTest`, `IngestEventServiceBroadcastTest` (qué avisos se emiten en cada caso).
- **Handlers:** una prueba por handler, con `ListAppender` de Logback.
- **Adaptadores Mongo y mappers:** pruebas unitarias.
- **REST:** levantan el servidor real en puerto aleatorio y llaman con `HttpClient` del JDK. `TestRestTemplate` y MockMvc no sirven: el Artifactory corporativo entrega un `spring-boot-test-autoconfigure` incompleto.
- **WebSocket de punta a punta:** `PipelineWebSocketIntegrationTest`.
- **Mongo real:** `PipelineMongoIntegrationTest` con Testcontainers (`mongo:7`); se salta si no hay Docker.
- **Contexto completo:** `LiverFlowApplicationTests` arranca sin GCP ni Mongo reales (excluye la autoconfiguración de GCP, simula el suscriptor y pasa valores falsos para cada variable). Cada listener nuevo necesita su variable aquí.

```bash
mvn -pl liverflow-backend -am test
mvn -pl liverflow-backend -am test '-Dtest=!PipelineMongoIntegrationTest'   # sin Testcontainers
```
