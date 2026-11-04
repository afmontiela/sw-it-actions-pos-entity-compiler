# 3. Arquitectura del Backend (`liverflow-backend`)

## 3.1 Visión General y Punto de Entrada

El backend de LiverFlow es una aplicación **Spring Boot 4.1** escrita en **Java 21** que se ejecuta en el puerto **`8081`**. Su punto de entrada es la clase `org.poscompiler.liverflow.LiverFlowApplication` (`@SpringBootApplication`), complementada por inicializadores de ciclo de vida que garantizan un arranque **fail-fast**:

- Si falta cualquiera de las variables de entorno obligatorias (proyecto GCP, suscripciones Pub/Sub o URI de MongoDB), el contenedor de Spring aborta inmediatamente al resolver placeholders.
- Si MongoDB es inalcanzable al arrancar, `MongoIndexInitializer` lanza `IllegalStateException` antes de que se abran los consumidores de Pub/Sub.
- Si alguna suscripción de Pub/Sub no alcanza el estado `RUNNING` en un máximo de 10 segundos o referencia un handler inexistente, `PubSubListenerRegistrar` aborta el arranque.

---

## 3.2 Organización de Paquetes: Arquitectura Hexagonal Vertical por Funcionalidad

> **Hallazgo de Auditoría sobre el Código Real**: Aunque en documentos conceptuales previos se mencionaban los paquetes `ingestion`, `query`, `dlq`, `health` y `shared`, en el código fuente real (`org.poscompiler.liverflow.*`), tras las fases de refactorización hexagonal, el backend está organizado en **5 paquetes verticales de primer nivel**: **`ingestion`**, **`query`**, **`probing`**, **`realtime`** y **`shared`**.
> - La recepción de mensajes DLQ vive dentro de **`ingestion`** (`PricesOrchestratorDlqEventHandler` y `PipelineProjection.projectDlq`).
> - La consulta y republicación de eventos DLQ vive dentro de **`query`** (`QueryPipelineEventService.republishDlqEvent` y `PipelineEventsController`) apoyándose en el adaptador `PubSubDlqTopicPublisherAdapter` ubicado en **`shared.pubsub`**.
> - El healthcheck de Enactor fue extraído como el slice vertical **`probing`**.
> - El transporte WebSocket fue extraído como el slice vertical **`realtime`**.

```mermaid
%%{init: {
  'theme': 'base',
  'themeVariables': {
    'fontSize': '20px',
    'fontFamily': 'Segoe UI, Roboto, Helvetica, Arial, sans-serif',
    'lineColor': '#475569'
  },
  'flowchart': {
    'nodeSpacing': 50,
    'rankSpacing': 65,
    'padding': 22,
    'curve': 'basis'
  }
}}%%
flowchart TB
    ING["📥 1. ingestion (Handlers Pub/Sub + IngestEventService + PipelineProjection)"]
    QRY["🔍 2. query (Controllers REST + Servicios de Consulta + Republicación DLQ)"]

    PRB["🩺 3. probing (ProbeExternalEndpointService + Healthcheck HTTP a Enactor)"]
    RT["⚡ 4. realtime (PipelineWebSocketHandler + Broadcaster /ws/pipeline)"]

    SHD["🧱 5. shared (Modelos Core, Persistencia Mongo, Framework Pub/Sub, Utilidades)"]

    ING ==>|"Usa puertos y persistencia"| SHD
    QRY ==>|"Consulta modelos y publica DLQ"| SHD
    ING ==>|"Publica eventos de dominio"| RT
    QRY ==>|"Notifica republicación DLQ y reconciliación"| RT
    PRB ==>|"Emite cambios de salud UP/DOWN"| RT

    classDef slice fill:#2563eb,stroke:#1e3a8a,stroke-width:4px,color:#ffffff,font-weight:bold;
    classDef rt fill:#831843,stroke:#500724,stroke-width:4px,color:#ffffff,font-weight:bold;
    classDef shared fill:#059669,stroke:#064e3b,stroke-width:4px,color:#ffffff,font-weight:bold;

    class ING,QRY,PRB slice;
    class RT rt;
    class SHD shared;
```

### Estructura Interna de Cada Paquete Vertical

Cada slice vertical respeta la separación hexagonal en subpaquetes:
- **`core`**: Modelos de dominio puros (`model`), puertos de entrada (`port.in`), puertos de salida (`port.out`) y servicios de dominio sin dependencias de frameworks (`service`).
- **`application`**: Casos de uso orquestadores (`@Service`) que implementan los puertos de entrada y coordinan puertos de salida.
- **`inbound`** (o `web`): Adaptadores primarios que reciben estímulos externos (listeners de Pub/Sub en `ingestion.inbound`, controladores REST en `query.inbound.rest`, WebSocket handler en `realtime.inbound`).
- **`infra`**: Adaptadores secundarios que implementan puertos de salida contra tecnologías concretas (repositorios MongoDB con `MongoTemplate`, cliente HTTP de healthcheck, adaptador de broadcast WebSocket).

| Paquete Vertical | Clases Clave | Responsabilidad Principal |
| :--- | :--- | :--- |
| **`ingestion`** | `IngestEventUseCase`, `IngestEventService`, `PipelineProjection`, `GcsUploadEventHandler`, `ExratesOrchestratorEventHandler`, `PricesOrchestratorEventHandler`, `PricesOrchestratorDlqEventHandler`, `WorkerMessagingRequestEventHandler`, `WorkerMessagingResponseEventHandler`, `MongoPipeline*RepositoryAdapter`, `MongoPriceParserReadRepositoryAdapter` | Recibir los mensajes de las 6 suscripciones de Pub/Sub, garantizar la idempotencia en `pipelineEvents`, parsear payloads JSON/XML, proyectar el estado sobre `pipelineRuns` y `pipelineItems`, y disparar eventos de actualización en tiempo real. |
| **`query`** | `PipelineDomainsController`, `PipelineRunsController`, `PipelineItemsController`, `PipelineEventsController`, `GlobalExceptionHandler`, `QueryDomainSummaryService`, `QueryPipelineRunService`, `QueryPipelineItemService`, `QueryPipelineEventService` | Exponer la API REST de consulta (`/api/pipeline/**`), ejecutar la reconciliación bajo demanda de corridas de `prices`, consultar XML/SKUs en `priceBatches`/`prices`, y ejecutar la republicación de eventos `DLQ`. |
| **`probing`** | `ProbeExternalEndpointService`, `ExternalHealthRegistry`, `ExternalEndpointProberPort`, `HttpExternalEndpointProberAdapter`, `ExternalHealthAutoConfiguration`, `ExternalHealthProperties` | Ejecutar sondas HTTP GET periódicas hacia endpoints externos (Enactor Estate Manager), mantener su estado en memoria (`UNKNOWN`, `UP`, `DOWN`) y notificar transiciones. |
| **`realtime`** | `PipelineWebSocketHandler`, `PipelineWebSocketConfig`, `PipelineWebSocketOriginInterceptor`, `WebSocketSessionRegistry`, `PipelineChangeBroadcasterAdapter`, `SpringDomainEventPublisherAdapter` | Gestionar las sesiones WebSocket en `/ws/pipeline`, manejar suscripciones por tópico (`runs`, `items`, `external-health`) y transmitir eventos JSON en tiempo real a los clientes conectados. |
| **`shared`** | `PipelineEvent`, `PipelineRun`, `PipelineItem`, `PipelineStage`, `MongoIndexInitializer`, `PubSubListenerRegistrar`, `PubSubDlqTopicPublisherAdapter`, `TimestampNormalizer`, `MonitorCorsConfig` | Alojar el núcleo compartido de entidades de dominio y documentos MongoDB, inicialización de índices y auto-reparación al arranque, registro genérico de suscriptores Pub/Sub, publicación a tópicos DLQ y normalización de zonas horarias. |

---

## 3.3 Flujo de Recepción y Procesamiento de Eventos (`ingestion`)

### 1. Registro y Ciclo de Vida de Suscriptores (`PubSubListenerRegistrar`)
Al iniciar la aplicación, `PubSubListenerRegistrar` (`@PostConstruct`) lee el mapa `monitor.pubsub.listeners` desde `application.yml`. Por cada entrada configurada:
1. Verifica que `subscriptionId` y `handler` no estén vacíos y que exista un bean de tipo `PubSubMessageHandler` con ese nombre en el contexto de Spring.
2. Utiliza `PubSubSubscriberTemplate.subscribe(subscriptionId, consumer)` de Spring Cloud GCP.
3. Inicia el `Subscriber` y espera hasta 10 segundos (`awaitRunning(10, TimeUnit.SECONDS)`) para confirmar que la conexión con GCP Pub/Sub está activa.
4. Cuando llega un mensaje:
   - Convierte el `PubsubMessage` de protobuf en el record inmutable `PubSubIncomingMessage` (`messageId`, `publishTime`, `attributes`, `data`).
   - Invoca `handler.handle(incoming)`.
   - Si el handler termina normalmente, envía **`consumer.ack()`** a Pub/Sub.
   - Si el handler lanza cualquier `RuntimeException`, registra el error en el log y envía **`consumer.nack()`** para que Pub/Sub reintente la entrega según su política de *backoff*.

### 2. Orquestación de Ingesta (`IngestEventService`)
Todos los handlers concretos delegan en `IngestEventUseCase.ingest(Command)`. El servicio `IngestEventService` ejecuta una secuencia determinista de 4 pasos:

```mermaid
%%{init: {
  'theme': 'base',
  'themeVariables': {
    'fontSize': '20px',
    'fontFamily': 'Segoe UI, Roboto, Helvetica, Arial, sans-serif',
    'lineColor': '#475569'
  },
  'flowchart': {
    'nodeSpacing': 50,
    'rankSpacing': 65,
    'padding': 22,
    'curve': 'basis'
  }
}}%%
flowchart TB
    CMD["1️⃣ Handler Pub/Sub invoca IngestEventService.ingest(Command)"]
    EXT["2️⃣ Extracción de Metadatos (correlationId, fileName, moduleName, XML/JSON)"]
    IDEM["3️⃣ Inserción Idempotente en pipelineEvents (Índice único listener + messageId)"]
    DUP["🛑 Duplicado Detectado: Retorna sin tocar contadores (ACK)"]
    PROJ["4️⃣ PipelineProjection.project(): Calcula cambios en Run e Item"]
    PERS["5️⃣ Persistencia Atómica en MongoDB (pipelineRuns y pipelineItems)"]
    WS["6️⃣ Publicación de Eventos de Dominio -> Broadcast WebSocket"]

    CMD ==> EXT ==> IDEM
    IDEM ==>|"Ya existía en BD"| DUP
    IDEM ==>|"Evento nuevo"| PROJ ==> PERS ==> WS

    classDef step fill:#2563eb,stroke:#1e3a8a,stroke-width:3px,color:#ffffff,font-weight:bold;
    classDef stop fill:#d97706,stroke:#78350f,stroke-width:3px,color:#ffffff,font-weight:bold;
    classDef core fill:#831843,stroke:#500724,stroke-width:3px,color:#ffffff,font-weight:bold;

    class CMD,EXT,IDEM,PERS step;
    class DUP stop;
    class PROJ,WS core;
```

---

## 3.4 El Motor de Proyección (`PipelineProjection`)

`PipelineProjection` (`org.poscompiler.liverflow.ingestion.core.service.PipelineProjection`) es una clase de dominio **100% pura (libre de Spring y de MongoDB)** que recibe un `PipelineProjectionContext` con el estado actual de la corrida/ítem y devuelve un `PipelineProjectionResult` con las mutaciones exactas a persistir.

### Cálculo de Estados de una Corrida (`PipelineRunStatus`)
El método `PipelineProjection.recomputeRunStatus(PipelineRun run)` evalúa el estado global de la corrida en cada evento bajo las siguientes reglas de precedencia:

| Estado (`PipelineRunStatus`) | Condición Exacta en `PipelineProjection` | Significado Operativo |
| :--- | :--- | :--- |
| **`UPLOADED`** | `dispatchedAt == null && parsed == 0 && responded == 0 && dlq == 0` | El archivo fue detectado en GCS pero el Orchestrator aún no ha despachado comandos. |
| **`DISPATCHED`** | `dispatchedAt != null && parsed == 0 && responded == 0 && dlq == 0` | El Orchestrator ya asignó `correlationId` y despachó bloques, pero ningún parser ha emitido XML aún (y no hay fallos DLQ). |
| **`IN_PROGRESS`** | `parsed > 0` y aún no se cumplen las condiciones de cierre (`responded < parsed`, o faltan chunks por llegar, o en entidades lineales `parsed < expectedItems`). | Los parsers están generando XMLs y/o el worker-messaging está enviándolos a Enactor. |
| **`COMPLETED`** | Todos los chunks esperados llegaron (`allChunksArrived`), `parsed > 0`, `responded >= parsed`, `dlq == 0` y ningún ítem tiene estado `REJECTED` (y para entidades no-batch, `parsed >= expectedItems`). *(También se asigna cuando la reconciliación de `prices` confirma `0` lotes por "sin cambios").* | Corrida finalizada exitosamente de principio a fin sin errores. Se sella el timestamp `completedAt`. |
| **`PARTIAL`** | La corrida ya alcanzó condición de cierre (o `parsed == 0 && dlq > 0 && allChunksArrived`), pero presenta al menos un evento en `DLQ` (`counters.dlq > 0`) o al menos un ítem con `status == REJECTED`. | La corrida terminó de ejecutarse con errores parciales o totales (lotes rechazados por Enactor o bloques enviados a DLQ). |
| **`STALLED`** | Estado contemplado en el enum `PipelineRunStatus` y soportado en filtros/UI para corridas estancadas. | Reservado para identificar corridas detenidas que exceden umbrales de tiempo sin actividad. |

### Cálculo de Estados de un Ítem / Lote XML (`PipelineItemStatus`)
Cada XML o lote individual en `pipelineItems` transiciona por 4 estados:
- **`PARSED`**: El parser generó el XML (`WORKER_MESSAGING_REQUEST`), pero aún no se ha recibido respuesta de Enactor (`responses` vacío).
- **`PARSED_PENDING`**: El evento `WORKER_MESSAGING_RESPONSE` llegó a LiverFlow **antes** que el evento `WORKER_MESSAGING_REQUEST` (*out-of-order*). El ítem guarda la respuesta anticipada y espera a que llegue el XML para completarse.
- **`ACCEPTED`**: Se recibió tanto el XML como la respuesta de Enactor con `acceptedCount > 0`.
- **`REJECTED`**: Se recibió tanto el XML como la respuesta de Enactor, pero `acceptedCount == 0` (ningún registro fue aceptado por Enactor).

---

## 3.5 Persistencia e Inicialización en MongoDB

La capa de persistencia utiliza `Spring Data MongoDB` (`MongoTemplate`) a través de adaptadores que convierten entre los modelos de dominio (`shared.core.model.*`) y los documentos anotados con `@Document` (`shared.persistence.model.*`) mediante mappers dedicados (`PipelineEventDocumentMapper`, `PipelineRunDocumentMapper`, `PipelineItemDocumentMapper`).

Al arranque, `MongoIndexInitializer` (`ApplicationRunner`) ejecuta tres tareas críticas:
1. **Verificación de conectividad y creación idempotente de 13 índices** distribuidos en las 5 colecciones (`pipelineEvents`, `pipelineRuns`, `pipelineItems`, `priceBatches` y `prices`).
2. **`repairOrphanedOrchestratorEvents()`**: Busca eventos `ORCHESTRATOR` históricos cuyo `correlationId` no haya sido extraído o cuya corrida `PipelineRun` no exista y los reconstruye automáticamente.
3. **`repairEnvelopeMessagingResponses()`**: Detecta respuestas históricas de `WORKER_MESSAGING_RESPONSE` que contenían un JSON *envelope* (`responseBody` anidado) mal contabilizado como `REJECTED` (`acceptedCount = 0`) y recalcula sus contadores y el estado de sus corridas.

---

## 3.6 APIs REST y Manejo Global de Excepciones (`query`)

El paquete `query.inbound.rest` expone 4 controladores REST bajo el prefijo `/api/pipeline`:
1. **`PipelineDomainsController` (`/api/pipeline/domains`)**: Agrega contadores de corridas por entidad para alimentar las tarjetas de dominio del Home (`QueryDomainSummaryService`).
2. **`PipelineRunsController` (`/api/pipeline/runs`)**: Lista corridas paginadas con filtros combinables, devuelve el detalle de una corrida (ejecutando reconciliación en vivo para `prices`), lista sus ítems y expone los endpoints bajo demanda para leer el XML completo (`/xml`) y el desglose de SKUs (`/skus`).
3. **`PipelineItemsController` (`/api/pipeline/items/{fileName}`)** : Permite buscar un ítem directamente por su `fileName` (con `correlationId` opcional).
4. **`PipelineEventsController` (`/api/pipeline/events`)**: Explora eventos crudos paginados (exigiendo al menos un filtro de índice), consulta el detalle de un evento por su ObjectId hexadecimal de 24 caracteres y ejecuta la republicación de eventos DLQ (`POST /api/pipeline/events/{eventId}/republish`).

### Manejo Estandarizado de Errores (`GlobalExceptionHandler`)
`GlobalExceptionHandler` (`@RestControllerAdvice`) captura las excepciones de dominio y devuelve respuestas JSON estructuradas con el record `ApiErrorResponse` (`status`, `error`, `message`, `path`, `timestamp`):
- `IllegalArgumentException` → **`400 Bad Request`** (ej. ObjectId inválido, falta de filtros obligatorios en `/api/pipeline/events`, o intento de republicar un evento cuyo `stage != DLQ`).
- `PipelineRunNotFoundException`, `PipelineItemNotFoundException`, `PipelineEventNotFoundException`, `PriceBatchXmlNotFoundException` → **`404 Not Found`**.
- `DlqRepublishFailedException` → **`502 Bad Gateway`** (cuando falla la publicación hacia el tópico de GCP Pub/Sub o expira el timeout de 10 segundos).

---

## 3.7 WebSockets en Tiempo Real (`realtime`)

El servidor WebSocket nativo se configura en `PipelineWebSocketConfig` sobre la ruta **`/ws/pipeline`** (controlado por el flag `monitor.ws.enabled`, activo por defecto):

- **Seguridad de Handshake (`PipelineWebSocketOriginInterceptor`)**: Valida el header `Origin` contra la lista blanca configurada en `monitor.api.cors.allowed-origins`. Si la lista está vacía, rechaza handshakes de navegador que traigan `Origin` (permitiendo clientes CLI sin `Origin`).
- **Suscripción Multiplexada por Tópicos (`WebSocketSessionRegistry`)**: En una sola conexión TCP/WebSocket, el cliente envía tramas JSON `{"type": "subscribe", "topic": "runs" | "items" | "external-health"}`.
- **Desacoplamiento por Eventos de Dominio**: Cuando `IngestEventService`, `QueryPipelineRunService` o `QueryPipelineEventService` modifican una corrida o ítem, publican un `DomainEvent` de Spring (`RunCreatedDomainEvent`, `RunUpdatedDomainEvent`, `ItemUpdatedDomainEvent`). `PipelineChangeBroadcasterAdapter` (`@EventListener`) lo transforma en `PipelineChangeEvent` y lo envía de forma segura (`ConcurrentWebSocketSessionDecorator` con límite de tiempo de `5,000 ms` y buffer de `64 KB`) únicamente a las sesiones suscritas al tópico correspondiente.
