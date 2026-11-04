# LiverFlow — Documentación Técnica y Funcional del Prototipo

**Sistema de Observabilidad y Monitoreo en Tiempo Real para Pipelines Asíncronos de Servicios Retail**

---

## Índice de Contenidos

1. [Resumen Ejecutivo](#1-resumen-ejecutivo)
2. [Problemática y Oportunidad](#2-problemática-y-oportunidad)
3. [Objetivos del Prototipo](#3-objetivos-del-prototipo)
4. [Alcance y Limitaciones](#4-alcance-y-limitaciones)
5. [Arquitectura General](#5-arquitectura-general)
6. [Flujo de Procesamiento Monitoreado](#6-flujo-de-procesamiento-monitoreado)
7. [Arquitectura del Backend (`liverflow-backend`)](#7-arquitectura-del-backend-liverflow-backend)
8. [Arquitectura del Frontend (`liverflow-ui`)](#8-arquitectura-del-frontend-liverflow-ui)
9. [Modelo de Datos en MongoDB](#9-modelo-de-datos-en-mongodb)
10. [Reglas de Negocio y Mecanismos de Confiabilidad](#10-reglas-de-negocio-y-mecanismos-de-confiabilidad)
11. [API y Contratos de Comunicación](#11-api-y-contratos-de-comunicación)
12. [Interfaz de Usuario, Funcionalidades y Guía de Capturas de Pantalla](#12-interfaz-de-usuario-funcionalidades-y-guía-de-capturas-de-pantalla)
13. [Tecnologías Utilizadas](#13-tecnologías-utilizadas)
14. [Seguridad y Consideraciones Operativas](#14-seguridad-y-consideraciones-operativas)
15. [Valor de Negocio](#15-valor-de-negocio)
16. [Estado Actual del Prototipo](#16-estado-actual-del-prototipo)
17. [Evolución y Siguientes Pasos (Roadmap)](#17-evolución-y-siguientes-pasos-roadmap)
18. [Conclusiones](#18-conclusiones)

---

## 1. Resumen Ejecutivo

**LiverFlow** es una solución de observabilidad funcional y monitoreo en tiempo real diseñada para supervisar el pipeline asíncrono de **Servicios Retail** encargado de procesar archivos de entidades de negocio (`prices`, `exrates`, `store`, `user`, `commercialhierarchy`, `letters`) y enviarlos como documentos XML hacia la plataforma de punto de venta **Enactor (Estate Manager)**.

El procesamiento productivo se ejecuta a través de múltiples componentes distribuidos en Google Cloud Platform (Google Cloud Storage, Orchestrator, Worker-Parsers y Worker-Messaging) comunicados mediante **Google Cloud Pub/Sub**.

LiverFlow opera bajo el patrón **Wiretap (Observador Pasivo)**:
- **No interviene ni altera el flujo productivo**: Consume copias independientes de los mensajes a través de **suscripciones espejo dedicadas** en GCP Pub/Sub y realiza lecturas bajo demanda (*Read-Only*) sobre las colecciones del parser de precios.
- **Correlación extremo a extremo**: Une todos los eventos dispersos de un archivo mediante su identificador de corrida (`correlationId`), reconstruye su estado en **MongoDB** y empuja actualizaciones en vivo hacia el navegador mediante **WebSockets**.
- **Control operativo integrado**: Además de visualizar el avance en un grafo interactivo, monitorea activamente la disponibilidad de Enactor, permite inspeccionar el XML exacto y los precios por SKU/canal (`epl` y `eplf`), y habilita la **republicación de mensajes fallidos desde las Dead-Letter Queues (DLQ)** con un clic.

---

## 2. Problemática y Oportunidad

Sin una herramienta centralizada de observabilidad funcional, la operación de un pipeline asíncrono basado en colas presenta cinco puntos ciegos críticos:

| Limitación sin LiverFlow | Consecuencia Operativa | Solución Aportada por LiverFlow |
| :--- | :--- | :--- |
| **1. Dificultad para conocer el estado de procesamiento** | Al depositar un archivo `.dat` o `.csv` en GCS, se desconoce si sigue en espera, si está transformándose o si ya finalizó. | Consolida cada archivo en un documento `PipelineRun` con estados claros (`UPLOADED`, `DISPATCHED`, `IN_PROGRESS`, `COMPLETED`, `PARTIAL`, `STALLED`) y contadores en vivo. |
| **2. Falta de trazabilidad entre etapas** | Rastrear un archivo requiere buscar manualmente en logs de múltiples microservicios en Cloud Logging. | Enlaza automáticamente las 4 etapas del pipeline y la DLQ mediante `correlationId` y las representa en un grafo visual interactivo (React Flow). |
| **3. Detección tardía de errores** | Los rechazos de Enactor o los fallos de parseo se detectan cuando las tiendas reportan precios o tipos de cambio incorrectos. | Identifica inmediatamente ítems `REJECTED`, mensajes en `DLQ` y caídas de red del servidor Enactor (`DOWN`). |
| **4. Complejidad para identificar archivos o bloques detenidos** | Es complejo saber si faltan bloques (*chunks*) por procesar o si un archivo de precios no generó XML porque todos sus SKUs ya estaban actualizados. | Monitorea `chunks.length` vs `totalChunkCount` e incluye una regla automática de **reconciliación de precios sin cambios** tras `15s` contra `priceBatches`. |
| **5. Dificultad para consultar resultados y recuperar fallos** | Revisar el XML enviado, verificar el precio de un SKU o reenviar un mensaje de DLQ exige intervención manual sobre base de datos o consola de GCP. | Provee visor de XML, desglose de SKUs por canal (`epl`/`eplf`), republicación de DLQ en un clic y estación de ingesta manual directa. |

---

## 3. Objetivos del Prototipo

### Objetivo General
Validar mediante un prototipo funcional conectado a infraestructura real de mensajería y base de datos una arquitectura de observabilidad pasiva (*Wiretap*) y recuperación operativa en tiempo real para los pipelines de ingesta de Servicios Retail hacia Enactor.

### Objetivos Específicos
1. **Escuchar y correlacionar los eventos del pipeline** desde la carga en GCS hasta la respuesta HTTP de Enactor sin impactar el rendimiento de los workers productivos.
2. **Garantizar exactitud en sistemas distribuidos**, tolerando entregas duplicadas (*idempotencia*) y mensajes que llegan fuera de orden (*out-of-order*).
3. **Proveer visualización reactiva en tiempo real** mediante WebSockets (`/ws/pipeline`) con respaldo automático a *polling* REST y diagramas de flujo interactivos.
4. **Habilitar inspección profunda a nivel de lote XML y SKU** integrando lecturas no intrusivas sobre las colecciones operativas `priceBatches` y `prices`.
5. **Facilitar la recuperación ante incidentes** mediante la republicación controlada de mensajes en Dead-Letter Queue (DLQ), el monitoreo de salud de Enactor y la ingesta manual de contingencia.

---

## 4. Alcance y Limitaciones

| Categoría | Elementos Cubiertos |Detalle Verificado en el Código Fuente |
| :--- | :--- | :--- |
| **Funcionalidades Implementadas** | - Framework genérico de listeners Pub/Sub (`PubSubListenerRegistrar`).<br>- 6 listeners activos sobre 5 etapas (`GCS_UPLOAD`, `ORCHESTRATOR`, `DLQ`, `WORKER_MESSAGING_REQUEST`, `WORKER_MESSAGING_RESPONSE`).<br>- Idempotencia por índice único `(listener, messageId)` y proyección tolerante a desorden (`PipelineProjection`).<br>- Reconciliación automática de corridas de `prices` sin cambios (`15s`).<br>- Lectura bajo demanda de XML (`priceBatches`) y SKUs en canales `epl`/`eplf` (`prices`).<br>- Bandeja DLQ y republicación (`POST /api/pipeline/events/{eventId}/republish`).<br>- Healthcheck periódico a Enactor (`ProbeExternalEndpointService`).<br>- UI completa en React 18 + React Flow + WebSockets + módulo de ingesta manual (`entity-compiler`). | Totalmente operativas y respaldadas por pruebas unitarias y de integración en `liverflow-backend` y `liverflow-ui`. |
| **Funcionalidades Parcialmente Implementadas** | - **Cobertura de entidades en `ORCHESTRATOR` y `DLQ`**: Las etapas de GCS y Worker-Messaging son globales para todas las entidades, pero la etapa `ORCHESTRATOR` tiene hoy listeners configurados para `exrates` y `prices`, y la `DLQ` está configurada para `prices`.<br>- **Catálogo de Dominios en Home (`/`)**: El dominio `core-catalog` consume datos reales; los otros 5 dominios se muestran como `comingSoon: true`.<br>- **Seguridad**: `entity-compiler` valida token en tiempo constante; `liverflow-backend` tiene validación de origen CORS/WebSocket pero aún no exige OAuth2/RBAC. | La arquitectura permite agregar las entidades restantes mediante configuración en `application.yml` y nuevos handlers ligeros. |
| **Funcionalidades Propuestas / Futuras** | - Botón con hipervínculo directo al archivo en el bucket de GCP.<br>- Barra de progreso por bloques (`chunks`) en el listado.<br>- Alertas automáticas en **Google Chat**.<br>- Búsqueda de texto (*Text Search*) por SKU en XMLs.<br>- Agrupación personalizada de corridas y políticas TTL en MongoDB. | Documentadas en la Sección 17 como hoja de ruta hacia producción. |

---

## 5. Arquitectura General

LiverFlow separa estrictamente el **flujo productivo** de Servicios Retail del **flujo de observación pasiva**:

```mermaid
%%{init: {
  'theme': 'base',
  'themeVariables': {
    'fontSize': '18px',
    'fontFamily': 'Segoe UI, Roboto, Helvetica, Arial, sans-serif',
    'lineColor': '#475569'
  },
  'flowchart': {
    'nodeSpacing': 45,
    'rankSpacing': 65,
    'padding': 20,
    'curve': 'basis'
  }
}}%%
flowchart TB
    subgraph PROD["🔵 FLUJO PRODUCTIVO (SERVICIOS RETAIL)"]
        GCS["Google Cloud Storage (Archivos .dat / .csv)"]
        ORCH["Orchestrator (Fragmenta en Chunks y asigna correlationId)"]
        DLQ_T["Tópico DLQ (Mensajes agotados en reintentos)"]
        PARSER["Worker-Parsers (exrates, prices, etc. -> Generan XML)"]
        MSG["Worker-Messaging (Cliente HTTP hacia Enactor)"]
        ENAC["POS Enactor (Estate Manager)"]

        GCS ==>|"Notificación Upload"| ORCH
        ORCH ==>|"Comando Chunk JSON"| PARSER
        ORCH -.->|"Max delivery attempts"| DLQ_T
        PARSER ==>|"Publica XML / Batch"| MSG
        MSG ==>|"HTTP POST XML"| ENAC
    end

    subgraph OBS["🟣 FLUJO DE OBSERVACIÓN PASIVA (LIVERFLOW)"]
        L1["1. Listener: gcs-upload (GCS_UPLOAD)"]
        L2["2. Listener: orchestrator-exrates (ORCHESTRATOR)"]
        L3["3. Listener: orchestrator-prices (ORCHESTRATOR)"]
        L4["4. Listener: orchestrator-prices-dlq (DLQ)"]
        L5["5. Listener: worker-messaging-request (WORKER_MESSAGING_REQUEST)"]
        L6["6. Listener: worker-messaging-response (WORKER_MESSAGING_RESPONSE)"]

        BACK["LiverFlow Backend (:8081) - IngestEventService + PipelineProjection"]
        DB_OWN["MongoDB Monitor (pipelineEvents, pipelineRuns, pipelineItems)"]
        DB_EXT["MongoDB Precios Read-Only (priceBatches, prices)"]
        WS["Servidor WebSocket (/ws/pipeline) + API REST (/api/pipeline/**)"]
        FRONT["LiverFlow UI (:5173) - React 18 + RTK Query + React Flow"]
        COMP["Entity Compiler (:8080) - Ingesta Manual Directa"]

        L1 & L2 & L3 & L4 & L5 & L6 ==> BACK
        BACK <==>|"Lectura / Escritura"| DB_OWN
        BACK -.->|"Lectura Bajo Demanda"| DB_EXT
        BACK ==> WS
        WS <==>|"Eventos en Vivo + Consultas REST"| FRONT
        FRONT -.->|"POST /api/convert/{entity}"| COMP
    end

    GCS -.->|"Suscripción Espejo"| L1
    ORCH -.->|"Suscripción Espejo exrates"| L2
    ORCH -.->|"Suscripción Espejo prices"| L3
    DLQ_T -.->|"Suscripción DLQ prices"| L4
    PARSER -.->|"Suscripción Espejo Request"| L5
    PARSER ==>|"Escribe Lotes y SKUs"| DB_EXT
    MSG -.->|"Suscripción Espejo Response"| L6
    BACK -.->|"Republica DLQ a Tópico Principal"| ORCH
    BACK -.->|"Healthcheck GET Periódico"| ENAC
    COMP -.->|"HTTP POST XML (?post=true)"| ENAC

    classDef prodNode fill:#1d4ed8,stroke:#1e3a8a,stroke-width:3px,color:#ffffff,font-weight:bold;
    classDef dlqNode fill:#b91c1c,stroke:#7f1d1d,stroke-width:3px,color:#ffffff,font-weight:bold;
    classDef listenerNode fill:#d97706,stroke:#78350f,stroke-width:3px,color:#ffffff,font-weight:bold;
    classDef backNode fill:#831843,stroke:#500724,stroke-width:3px,color:#ffffff,font-weight:bold;
    classDef dbNode fill:#059669,stroke:#064e3b,stroke-width:3px,color:#ffffff,font-weight:bold;
    classDef uiNode fill:#0f172a,stroke:#334155,stroke-width:3px,color:#ffffff,font-weight:bold;

    class GCS,ORCH,PARSER,MSG,ENAC prodNode;
    class DLQ_T,L4 dlqNode;
    class L1,L2,L3,L5,L6 listenerNode;
    class BACK,WS,COMP backNode;
    class DB_OWN,DB_EXT dbNode;
    class FRONT uiNode;
```

---

## 6. Flujo de Procesamiento Monitoreado

El ciclo de vida de una corrida atraviesa las siguientes etapas:

1. **`GCS_UPLOAD` (`gcs-upload`)**: Se detecta la subida de un archivo `.dat` o `.csv` al bucket de GCS. Se registra el evento en `pipelineEvents` con `bucketId`, `objectId`, `size` y `md5Hash`.
2. **`ORCHESTRATOR` (`orchestrator-exrates` / `orchestrator-prices`)**: El Orchestrator asigna el `correlationId` y emite un comando JSON por cada bloque (`chunkIndex`, `totalChunkCount`, `startLine`, `endLine`, `filePath`). LiverFlow enlaza el evento de GCS previo y crea o actualiza la corrida en `pipelineRuns` en estado **`DISPATCHED`**.
3. **`DLQ` (`orchestrator-prices-dlq`)**: Si un bloque falla repetidamente y agota sus reintentos en Pub/Sub, cae en la suscripción DLQ. LiverFlow preserva el `payloadRaw`, incrementa `counters.dlq` y marca la corrida como **`PARTIAL`**.
4. **`WORKER_MESSAGING_REQUEST` (`worker-messaging-request`)**: Los parsers publican los documentos XML individuales o lotes `<Batch>` con los atributos `x-correlation-id`, `x-file-name` y `x-module-name`. LiverFlow extrae los campos o la lista de `skus[]`, crea el `PipelineItem` en estado **`PARSED`**, incrementa `counters.parsed` y pasa la corrida a **`IN_PROGRESS`**.
5. **`WORKER_MESSAGING_RESPONSE` (`worker-messaging-response`)**: Tras enviar el XML a Enactor, `worker-messaging` publica la respuesta con `acceptedCount`. LiverFlow actualiza el ítem a **`ACCEPTED`** (`acceptedCount > 0`) o **`REJECTED`** (`acceptedCount == 0`), incrementa `counters.responded` y `counters.accepted`, y al completarse todos los ítems cierra la corrida en **`COMPLETED`** o **`PARTIAL`**.

```mermaid
%%{init: {
  'theme': 'base',
  'themeVariables': {
    'fontSize': '16px',
    'fontFamily': 'Segoe UI, Roboto, Helvetica, Arial, sans-serif'
  }
}}%%
sequenceDiagram
    autonumber
    participant GCS as Bucket GCS
    participant ORCH as Orchestrator
    participant PARSER as Worker-Parser
    participant MSG as Worker-Messaging
    participant ENAC as Enactor API
    participant PUB as GCP Pub/Sub (Espejo)
    participant MON as LiverFlow Backend (:8081)
    participant DB as MongoDB
    participant UI as LiverFlow UI (:5173)

    GCS->>PUB: 1. Notificación OBJECT_FINALIZE
    PUB->>MON: Listener gcs-upload (GCS_UPLOAD)
    MON->>DB: Inserta pipelineEvents (bucket, objectId)

    ORCH->>PUB: 2. Comando JSON (correlationId, chunkIndex, totalChunkCount)
    PUB->>MON: Listener orchestrator-* (ORCHESTRATOR)
    MON->>DB: Enlaza GCS_UPLOAD + Upsert pipelineRuns (status=DISPATCHED)
    MON-->>UI: WebSocket: run.created / run.updated

    PARSER->>DB: 3a. Persiste lote en priceBatches y SKUs en prices
    PARSER->>PUB: 3b. Publica XML con x-correlation-id y x-file-name
    PUB->>MON: Listener worker-messaging-request
    MON->>DB: Upsert pipelineItems (status=PARSED) + Run (status=IN_PROGRESS)
    MON-->>UI: WebSocket: item.updated + run.updated

    MSG->>ENAC: 4a. HTTP POST XML
    ENAC-->>MSG: 4b. HTTP 200 OK (acceptedCount)
    MSG->>PUB: 4c. Publica respuesta JSON
    PUB->>MON: Listener worker-messaging-response
    MON->>DB: Actualiza Item (ACCEPTED/REJECTED) + Cierra Run (COMPLETED/PARTIAL)
    MON-->>UI: WebSocket: item.updated + run.updated
```

---

## 7. Arquitectura del Backend (`liverflow-backend`)

El backend (`liverflow-backend`, puerto `:8081`) está construido con **Java 21 y Spring Boot 4.1** siguiendo una **Arquitectura Hexagonal Vertical por Funcionalidad** dividida en **5 paquetes de primer nivel** bajo `org.poscompiler.liverflow`:

1. **`ingestion`**:
   - **Inbound (`ingestion.inbound.*`)**: Los 6 handlers de Pub/Sub (`GcsUploadEventHandler`, `ExratesOrchestratorEventHandler`, `PricesOrchestratorEventHandler`, `PricesOrchestratorDlqEventHandler`, `WorkerMessagingRequestEventHandler`, `WorkerMessagingResponseEventHandler`).
   - **Application (`IngestEventService`)**: Orquesta la extracción de metadatos, la inserción idempotente en `pipelineEvents`, la invocación a `PipelineProjection`, el guardado en MongoDB y la emisión de eventos de dominio.
   - **Core (`PipelineProjection`)**: Motor de proyección puro (sin dependencias de frameworks) que calcula las transiciones de estado y contadores.
   - **Infra (`MongoPipeline*RepositoryAdapter`, `MongoPriceParserReadRepositoryAdapter`)**: Adaptadores de persistencia con `MongoTemplate`.
2. **`query`**:
   - **Inbound (`query.inbound.rest.*`)**: Controladores REST (`PipelineDomainsController`, `PipelineRunsController`, `PipelineItemsController`, `PipelineEventsController`, `GlobalExceptionHandler`).
   - **Application (`QueryDomainSummaryService`, `QueryPipelineRunService`, `QueryPipelineItemService`, `QueryPipelineEventService`)**: Implementan las consultas paginadas, la reconciliación bajo demanda de corridas de precios y la republicación de mensajes DLQ.
3. **`probing`**:
   - **`ProbeExternalEndpointService` + `HttpExternalEndpointProberAdapter` + `ExternalHealthRegistry`**: Ejecuta sondas HTTP GET periódicas hacia Enactor y mantiene el estado en memoria (`UNKNOWN`, `UP`, `DOWN`).
4. **`realtime`**:
   - **`PipelineWebSocketHandler` + `PipelineChangeBroadcasterAdapter` + `WebSocketSessionRegistry`**: Gestiona el endpoint `/ws/pipeline` y difunde eventos en tiempo real a las sesiones suscritas a los tópicos `runs`, `items` y `external-health`.
5. **`shared`**:
   - Modelos de dominio y documentos MongoDB (`PipelineEvent`, `PipelineRun`, `PipelineItem`, `PipelineStage`), inicializador de índices y auto-reparación (`MongoIndexInitializer`), registro de suscriptores (`PubSubListenerRegistrar`), publicador DLQ (`PubSubDlqTopicPublisherAdapter`) y normalizador de fechas (`TimestampNormalizer`).

*(Para mayor detalle técnico del backend, consulta [`03-backend.md`](./03-backend.md)).*

---

## 8. Arquitectura del Frontend (`liverflow-ui`)

El frontend (`liverflow-ui`, puerto `:5173`) está construido con **React 18, TypeScript 5, Vite, Tailwind CSS v4, Redux Toolkit (RTK Query) y React Flow (`@xyflow/react`)**:

- **Estado y Caché (`app/store.ts`)**: Combina `apiSlice` (`/api/pipeline`), `compilerApiSlice` (`/api/convert`), `realtimeSlice`, `externalHealthSlice` y `toastSlice`.
- **Sincronización en Tiempo Real (`useRealtimeInvalidation.ts`)**: Abre una conexión WebSocket a `/ws/pipeline` y se suscribe a `runs`, `items` y `external-health`. Agrupa las ráfagas de notificaciones con un *debounce* de **`200 ms`** para invalidar únicamente los *tags* afectados en RTK Query.
- **Fallback Automático a Polling (`api/polling.ts`)**: Mientras el WebSocket está conectado, el *polling* HTTP se apaga (`0 ms`). Si la conexión WebSocket se interrumpe, todos los componentes conmutan automáticamente a *polling* REST cada **`15,000 ms`** mientras el cliente intenta reconectarse con *backoff* exponencial (`1s` hasta `30s`).
- **Visualización del Pipeline (`PipelineDiagram.tsx`)**: Renderiza con React Flow los 4 nodos de etapa (`GCS Upload`, `Orchestrator`, `Parser`, `Messaging / Enactor`) más el nodo hijo `ExternalEndpointNode` que muestra en vivo el estado `UP`/`DOWN` del Estate Manager.

*(Para mayor detalle técnico del frontend, consulta [`04-frontend.md`](./04-frontend.md)).*

---

## 9. Modelo de Datos en MongoDB

El sistema utiliza **5 colecciones en MongoDB** (3 propias de lectura/escritura y 2 externas de solo lectura) con **13 índices** creados al arranque por `MongoIndexInitializer`:

| Nombre de Colección | Propósito | Información Almacenada | Origen de los Datos | Tipo de Acceso (LiverFlow) |
| :--- | :--- | :--- | :--- | :--- |
| **`pipelineEvents`** | Bitácora cruda de eventos Pub/Sub, garantía de idempotencia y almacén de mensajes DLQ. | `listener`, `stage`, `messageId`, `correlationId`, `fileName`, `moduleName`, `attributes`, `payloadRaw` (`null` en `WORKER_MESSAGING_REQUEST`), `publishTime`, `receivedAt`, `republishedAt`, `republishedMessageId`, `republishCount`. | Las 6 suscripciones de GCP Pub/Sub. | **Lectura / Escritura** |
| **`pipelineRuns`** | Cabecera consolidada por cada corrida (1 documento por archivo). | `_id` (`correlationId`), `entity`, `status`, `source` (`bucket`, `objectId`, `size`, `md5Hash`), `chunks[]`, `counters` (`expectedItems`, `parsed`, `responded`, `accepted`, `dlq`) y fechas UTC (`uploadedAt`, `dispatchedAt`, `lastEventAt`, `completedAt`). | Proyección incremental (`PipelineProjection`). | **Lectura / Escritura** |
| **`pipelineItems`** | Detalle por cada archivo XML o lote `<Batch>` enviado a Enactor. | `_id` (`{correlationId}:{fileName}`), `fileName`, `correlationId`, `entity`, `status`, `parsed` (`data` o `skus[]`), `responses[]` (`messageId`, `publishedAt`, `acceptedCount`), `responseCount`, `updatedAt`. | Eventos de `worker-messaging` y sincronización con `priceBatches`. | **Lectura / Escritura** |
| **`priceBatches`** | Almacén de lotes XML de precios (administrada por el parser). | `correlationId`, `enactorFileName`, `batchKey`, `chunkIndex`, `batchSeq`, `skuCount`, `skus[]`, `publishStatus`, **`xmlContent`**. | Escrita por el microservicio `worker-prices`. | **Solo Lectura (*Read-Only*)** |
| **`prices`** | Estado y precios individuales por SKU y canal (administrada por el parser). | `sku`, `correlationId`, `active`, `updatedAt` y subdocumentos de canal **`epl`** y **`eplf`** (`priceCents`, `currencyId`, `startDate`, `endDate`, `revision`, `publicationState`). | Escrita por el microservicio `worker-prices`. | **Solo Lectura (*Read-Only*)** |

```mermaid
%%{init: {
  'theme': 'base',
  'themeVariables': {
    'fontSize': '20px',
    'fontFamily': 'Segoe UI, Roboto, Helvetica, Arial, sans-serif',
    'lineColor': '#475569'
  },
  'flowchart': {
    'nodeSpacing': 55,
    'rankSpacing': 70,
    'padding': 24,
    'curve': 'basis'
  }
}}%%
flowchart TB
    EVENTS["1️⃣ pipelineEvents (Bitácora Pub/Sub + Idempotencia + DLQ)"]

    RUNS["2️⃣ pipelineRuns (_id = correlationId | Cabecera, Chunks y Contadores)"]
    ITEMS["3️⃣ pipelineItems (_id = correlationId:fileName | XML y Respuestas)"]

    BATCHES["4️⃣ priceBatches (Externa Read-Only | xmlContent y skus[])"]
    PRICES["5️⃣ prices (Externa Read-Only | Precios por SKU en canales epl / eplf)"]

    EVENTS ==>|"Proyecta estado global"| RUNS
    EVENTS ==>|"Proyecta XML y ACKs"| ITEMS
    RUNS ==>|"Relación 1:N por correlationId"| ITEMS
    RUNS -.->|"Reconcilia corridas sin cambios"| BATCHES
    ITEMS -.->|"Lee xmlContent por (correlationId, enactorFileName)"| BATCHES
    BATCHES -.->|"Cruza skus[] contra campo sku"| PRICES

    classDef own fill:#831843,stroke:#500724,stroke-width:4px,color:#ffffff,font-weight:bold;
    classDef ext fill:#059669,stroke:#064e3b,stroke-width:4px,color:#ffffff,font-weight:bold;

    class EVENTS,RUNS,ITEMS own;
    class BATCHES,PRICES ext;
```

*(Para consultar el detalle campo por campo y los 13 índices, revisa [`05-modelo-de-datos.md`](./05-modelo-de-datos.md)).*

---

## 10. Reglas de Negocio y Mecanismos de Confiabilidad

1. **Idempotencia Estricta (`listener_messageId_unique`)**:
   Cada mensaje recibido se inserta primero en `pipelineEvents` mediante `insertIfAbsent`. Si el par `(listener, messageId)` ya existe (`DuplicateKeyException`), el evento se descarta silenciosamente y se confirma (`ACK`) a Pub/Sub sin alterar contadores.
2. **Tolerancia a Eventos Fuera de Orden (*Out-of-Order*)**:
   - Si `ORCHESTRATOR` llega antes que `GCS_UPLOAD`, la corrida nace en `DISPATCHED` y, cuando llega `GCS_UPLOAD`, se enlaza por `(bucket, objectId)` para completar `size` y `md5Hash`.
   - Si `WORKER_MESSAGING_RESPONSE` llega antes que `WORKER_MESSAGING_REQUEST`, el ítem nace en estado **`PARSED_PENDING`** conservando la respuesta y pasa a `ACCEPTED`/`REJECTED` en cuanto arriba el XML del parser.
3. **Reconciliación de Precios Sin Cambios (`QueryPipelineRunService`)**:
   Si una corrida de `prices` permanece en `DISPATCHED` con todos sus chunks recibidos y `parsed == 0` por más de **15 segundos** (`PRICES_NO_CHANGES_GRACE_MS`), LiverFlow consulta `priceBatches` por `correlationId`. Si existen `0` lotes (porque todos los SKUs ya tenían ese precio en BD), cierra automáticamente la corrida como **`COMPLETED`**. Si existen `B > 0` lotes, sincroniza los ítems faltantes.
4. **Manejo y Republicación de DLQ (`QueryPipelineEventService.republishDlqEvent`)**:
   Permite reenviar eventos con `stage == DLQ` al tópico primario (`ORCHESTRATOR_PRICES_TOPIC_ID`), eliminando las cabeceras `CloudPubSubDeadLetter*`, agregando trazabilidad (`x-dlq-republished-from-event-id`, `x-dlq-republished-at`) e incrementando `republishCount`.
5. **Healthcheck Activo de Enactor (`ProbeExternalEndpointService`)**:
   Verifica periódicamente `ESTATE_MANAGER_HEALTH_URL` mediante `HTTP GET`. Cualquier código HTTP `100–599` cuenta como **`UP`** (servidor vivo); errores de red/timeout cuentan como **`DOWN`**, emitiendo `external-health.changed` por WebSocket solo cuando ocurre una transición.

*(Para profundizar en estos mecanismos, consulta [`07-reglas-de-negocio.md`](./07-reglas-de-negocio.md)).*

---

## 11. API y Contratos de Comunicación

### Resumen de Endpoints REST (`liverflow-backend` `:8081` y `entity-compiler` `:8080`)

| Método | Ruta | Parámetros Principales | Respuesta Real (DTO) | Códigos HTTP |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/api/pipeline/domains` | Ninguno | `List<DomainSummaryResponse>` (`entity`, `inProgress`, `completed`, `failed`, `total`) | `200` |
| `GET` | `/api/pipeline/runs` | `status`, `entity`, `from`, `to`, `page`, `pageSize` | `PageResponse<PipelineRunResponse>` | `200`, `400` |
| `GET` | `/api/pipeline/runs/{correlationId}` | Path: `correlationId` | `PipelineRunResponse` | `200`, `404` |
| `GET` | `/api/pipeline/runs/{correlationId}/items` | `status`, `page`, `pageSize` | `PageResponse<PipelineItemResponse>` | `200`, `400`, `404` |
| `GET` | `/api/pipeline/runs/{correlationId}/items/{fileName:.+}` | Path: `correlationId`, `fileName` | `PipelineItemResponse` | `200`, `404` |
| `GET` | `/api/pipeline/runs/{correlationId}/items/{fileName:.+}/xml` | Path: `correlationId`, `fileName` | `PriceBatchXmlResponse` (`xmlContent`, `skuCount`, `skus[]`, ...) | `200`, `404` |
| `GET` | `/api/pipeline/runs/{correlationId}/items/{fileName:.+}/skus` | Path: `correlationId`, `fileName` | `List<PriceSkuDetailResponse>` (`sku`, `epl`, `eplf`, ...) | `200`, `404` |
| `GET` | `/api/pipeline/items/{fileName:.+}` | Path: `fileName`; Query: `correlationId` | `PipelineItemResponse` | `200`, `404` |
| `GET` | `/api/pipeline/events` | `correlationId`, `listener`, `stage` *(al menos 1 obligatorio)*, `from`, `to`, `page`, `pageSize` | `PageResponse<PipelineEventResponse>` | `200`, `400` |
| `GET` | `/api/pipeline/events/{eventId}` | Path: `eventId` (24-char hex) | `PipelineEventResponse` | `200`, `400`, `404` |
| `POST` | `/api/pipeline/events/{eventId}/republish` | Path: `eventId` (24-char hex) | `PipelineEventResponse` (con `republishCount`, `republishedAt`, `republishedMessageId`) | `200`, `400`, `404`, `502` |
| `GET` | `/actuator/health` | Ninguno | `{"status": "UP"}` | `200` |
| `GET` | `/api/convert` (`:8080`) | Ninguno | `{"entities": [...]}` | `200` |
| `POST` | `/api/convert/{entity}` (`:8080`) | Query: `post=true|false`; Body: CSV/DAT/TXT | XML compilado (`application/xml`) | `200`, `400`, `401`, `404`, `422`, `502` |

### Eventos WebSocket (`/ws/pipeline`)
- **Tópico `runs`**: `run.created` y `run.updated` (`{type, correlationId, updatedAt}`).
- **Tópico `items`**: `item.updated` (`{type, fileName, correlationId, updatedAt}`).
- **Tópico `external-health`**: `external-health.snapshot` (`{type, endpoints: [...]}`) y `external-health.changed` (`{type, name, status, changedAt, lastCheckedAt}`).

*(Ejemplos JSON completos disponibles en [`06-api-y-comunicacion.md`](./06-api-y-comunicacion.md)).*

---

## 12. Interfaz de Usuario, Funcionalidades y Guía de Capturas de Pantalla

> **Nota de Veracidad**: Cumpliendo con las restricciones de documentación, no se inventan ni simulan imágenes. A continuación se describen las pantallas reales implementadas en `liverflow-ui` y se incluyen los **marcadores exactos donde debes insertar tus capturas de pantalla** para tu presentación formal.

---

### 12.1 Pantalla de Inicio — Catálogo de Dominios (`/`)
Implementada en `HomePage.tsx` y `DomainCard.tsx`. Presenta los dominios de negocio de Comercio Unificado:
- La tarjeta **Catálogo Core (`core-catalog`)** muestra las entidades `prices` y `exrates`, los contadores en tiempo real (`En curso`, `Completadas`, `Fallidas`, `Total`) y el indicador de salud del servidor Enactor (`Saludable` / `Degradado`).
- Incluye el botón de acceso rápido a la **Ingesta Manual (`/ingestion`)** y el indicador de conexión WebSocket (`En vivo`) en la barra superior (`AppShell.tsx`).

> 📸 **[INSERTAR CAPTURA 1 AQUÍ: `docs/img/01-home-catalogo-dominios.png`]**
> - **Ruta en navegador**: `http://localhost:5173/`
> - **Qué mostrar**: La vista completa del Catálogo de Dominios con el badge verde `"En vivo"` arriba a la derecha y la tarjeta `"Catálogo Core"` mostrando sus métricas y el estado de salud de Enactor.

---

### 12.2 Vista de Detalle de Dominio y Dashboard de Corridas (`/domains/core-catalog` y `/monitoring`)
Implementada en `DomainDetailPage.tsx` y `RunsDashboard.tsx`. Permite filtrar corridas por entidad (`Todas`, `prices`, `exrates`), por estado (`UPLOADED`, `DISPATCHED`, `IN_PROGRESS`, `COMPLETED`, `PARTIAL`, `STALLED`) y por rango de fechas, mostrando en cada fila el `correlationId`, archivo origen, estado, progreso de ítems (`parsed`, `responded`, `accepted`, `dlq`) y marcas de tiempo.

> 📸 **[INSERTAR CAPTURA 2 AQUÍ: `docs/img/02-dashboard-corridas.png`]**
> - **Ruta en navegador**: `http://localhost:5173/domains/core-catalog` (o `http://localhost:5173/monitoring`)
> - **Qué mostrar**: La tabla paginada de corridas con los filtros superiores visibles, mostrando corridas en estado `COMPLETED` (verde) y alguna en `PARTIAL` o `IN_PROGRESS`.

---

### 12.3 Detalle de Corrida y Grafo Interactivo del Pipeline (`/monitoring/runs/:correlationId`)
Implementada en `RunDetail.tsx` y `PipelineDiagram.tsx`. Es la vista central de trazabilidad:
- **Grafo React Flow**: Muestra de izquierda a derecha los 4 nodos (`GCS Upload` → `Orchestrator` → `Parser` → `Messaging / Enactor`) con el sub-nodo embebido de salud de **`estate-manager` (`UP` / `DOWN`)**.
- **Tarjetas de métricas y metadatos**: Tamaño del archivo, hash MD5, tiempos por etapa, tabla de bloques (`chunks[]`) y tabla paginada de los lotes XML generados (`pipelineItems`).

> 📸 **[INSERTAR CAPTURA 3 AQUÍ: `docs/img/03-detalle-corrida-grafo.png`]**
> - **Ruta en navegador**: `http://localhost:5173/monitoring/runs/<correlationId>`
> - **Qué mostrar**: El grafo interactivo de React Flow con los 4 nodos coloreados, el indicador `estate-manager: UP` dentro del cuarto nodo, las tarjetas de contadores y la tabla inferior de lotes XML.

---

### 12.4 Detalle de Lote XML y Desglose de SKUs por Canal (`/monitoring/runs/:correlationId/items/:fileName`)
Implementada en `ItemDetail.tsx`. Permite auditar un lote específico (ej. `price-batch-0-0.xml`):
- Muestra los metadatos del parseo, la lista de SKUs incluidos y la tabla de respuestas recibidas de Enactor (`acceptedCount`).
- **Visor bajo demanda del XML (`priceBatches`)**: Al pulsar **"Ver XML del batch"**, despliega el código XML completo con botones para **Copiar** al portapapeles y **Descargar `.xml`**.
- **Tabla de Precios por SKU y Canal (`prices`)**: Para lotes de `prices`, muestra cada SKU con sus precios en centavos/moneda, vigencia, revisión y estado de publicación comparando lado a lado los canales **`epl`** y **`eplf`**.

> 📸 **[INSERTAR CAPTURA 4 AQUÍ: `docs/img/04-detalle-item-xml-y-skus.png`]**
> - **Ruta en navegador**: `http://localhost:5173/monitoring/runs/<correlationId>/items/<fileName>`
> - **Qué mostrar**: La vista de detalle de un lote de precios con el bloque de código XML desplegado (tras dar clic en *"Ver XML del batch"*) y la tabla inferior con el desglose de SKUs en los canales `epl` y `eplf`.

---

### 12.5 Bandeja de Dead-Letter Queue y Diagnóstico con Republicación (`/monitoring/dlq` y `/monitoring/events/:eventId`)
Implementada en `DlqDashboard.tsx` y `EventDetail.tsx`:
- En `/monitoring/dlq`, el operador visualiza todos los mensajes caídos en la DLQ, filtra por `Todos`, `Pendientes` o `Republicados`, observa cuántos intentos de entrega realizó Pub/Sub (`CloudPubSubDeadLetterSourceDeliveryCount`) y puede pulsar **"Republicar"**.
- En `/monitoring/events/:eventId`, la tarjeta **`DlqEventDiagnosticsCard`** muestra la suscripción origen del fallo, el historial de republicación (`republishCount`, `republishedAt`, `republishedMessageId`) y el payload JSON crudo.

> 📸 **[INSERTAR CAPTURA 5 AQUÍ: `docs/img/05-bandeja-dlq-y-republicacion.png`]**
> - **Ruta en navegador**: `http://localhost:5173/monitoring/dlq` (y/o el detalle de un evento DLQ en `/monitoring/events/<eventId>`)
> - **Qué mostrar**: La bandeja de Dead-Letter Queue mostrando los filtros de estado (`Pendientes` / `Republicados`), el badge de intentos de entrega y el botón de acción **"Republicar"**.

---

### 12.6 Estación de Ingesta Manual de Contingencia (`/ingestion` y `/ingestion/:entity`)
Implementada en `IngestionLandingPage.tsx` y `EntityIngestionPage.tsx`:
- Permite seleccionar una entidad (`exchangerate`, `store`, `user`, `commercialhierarchy`, `letters`), cargar un archivo por *drag-and-drop* o capturar filas manualmente en `ManualEntryGrid`, activar el switch **"Enviar a Enactor (`post=true`)"** y visualizar el XML compilado resultante.

> 📸 **[INSERTAR CAPTURA 6 AQUÍ: `docs/img/06-ingesta-manual-compiler.png`]**
> - **Ruta en navegador**: `http://localhost:5173/ingestion/exchangerate`
> - **Qué mostrar**: La pantalla de ingesta manual mostrando las pestañas de carga de archivo / captura manual y el resultado del XML compilado.

---

## 13. Tecnologías Utilizadas

- **Backend (`liverflow-backend` `:8081`)**: Java 21, Spring Boot 4.1, Spring Cloud GCP Pub/Sub (BOM 8.2.2), Spring Data MongoDB, Spring WebSocket nativo, Jackson y JUnit 5 / Testcontainers.
- **Compilador (`entity-compiler` `:8080`)**: Java 21, Spring Boot 4.1, Glassfish JAXB (con validación XSD), OpenCSV y `springboot4-dotenv`.
- **Frontend (`liverflow-ui` `:5173`)**: React 18, TypeScript 5, Vite, Tailwind CSS v4, Redux Toolkit, RTK Query, React Flow (`@xyflow/react`), React Router v6 y Vitest / Testing Library.

---

## 14. Seguridad y Consideraciones Operativas

### Medidas Implementadas en el Código Actual
1. **Prevención de XXE**: El parser XML en `IngestEventService` deshabilita DTDs y entidades externas.
2. **Validación de Origen en CORS y WebSocket**: `MonitorCorsConfig` y `PipelineWebSocketOriginInterceptor` restringen el acceso a los orígenes explícitos en `MONITOR_API_CORS_ORIGINS`.
3. **Autenticación en Tiempo Constante en Ingesta Manual**: `ConversionAuthInterceptor` protege `/api/convert/**` mediante `MessageDigest.isEqual` contra `ENTITY_COMPILER_AUTH_TOKEN`.
4. **Enmascaramiento de Credenciales en Logs**: `MongoIndexInitializer.redactCredentials` oculta usuarios y contraseñas de `MONGODB_URI` si ocurre un error de conexión al arranque.
5. **Protección contra Consultas sin Índice**: `/api/pipeline/events` exige obligatoriamente al menos un filtro indexado (`correlationId`, `listener` o `stage`) y limita `pageSize` a un máximo de `200`.

### Recomendaciones para Producción
- Incorporar autenticación corporativa (**OAuth2 / OIDC**) y autorización por roles (**RBAC**) en los endpoints de `liverflow-backend` (especialmente en `POST /api/pipeline/events/{eventId}/republish`).
- Gestionar secretos mediante **Google Secret Manager** y autenticar contra GCP Pub/Sub usando **GKE Workload Identity**.

---

## 15. Valor de Negocio

1. **Visibilidad operativa de extremo a extremo**: Elimina la incertidumbre sobre el estado de los archivos de catálogo y precios depositados en Google Cloud Storage.
2. **Trazabilidad auditable por archivo, bloque, lote y SKU**: Permite verificar con exactitud matemática cuántos registros fueron enviados y cuántos fueron aceptados por Enactor.
3. **Reducción del tiempo medio de diagnóstico (MTTR)**: Acota en segundos si un incidente ocurrió en el Orchestrator, en el Parser, en el transporte HTTP de Messaging o por indisponibilidad del servidor Enactor.
4. **Recuperación autónoma de mensajes fallidos**: Permite a operaciones reprocesar eventos desde la DLQ sin requerir despliegues ni intervención manual en la consola de GCP.
5. **Ahorro de falsas alarmas operativas**: La reconciliación inteligente de precios distingue automáticamente una corrida detenida de un archivo cuyos precios no presentaban cambios respecto a la base de datos.

---

## 16. Estado Actual del Prototipo

El prototipo **LiverFlow** presenta un estado de desarrollo **sólido, funcional y verificable en código (TRL 6–7)**:
- El núcleo de ingesta, proyección idempotente, tolerancia a desorden, reconciliación de precios, lectura de XML/SKUs, republicación DLQ de precios, healthcheck de Enactor y visualización en tiempo real están **100% implementados**.
- Como pasos previos a producción se requiere: validar el comportamiento bajo concurrencia multi-réplica, afinar en ambiente productivo el umbral `PRICES_NO_CHANGES_GRACE_MS` para archivos masivos y extender la configuración de suscripciones `ORCHESTRATOR` y `DLQ` al resto de las entidades del catálogo.

---

## 17. Evolución y Siguientes Pasos (Roadmap)

1. **Corto Plazo (Mejoras Rápidas de UX y Alertas)**:
   - Agregar botón con **link directo al archivo en el Bucket de GCP** usando `source.bucket` y `source.objectId`.
   - Mostrar **progreso por bloques (`chunks`)** además de por ítems en el dashboard principal.
   - Integrar **alertas automáticas con Google Chat** ante eventos `DLQ`, corridas `PARTIAL` o caídas de Enactor (`DOWN`).
   - Incorporar KPIs adicionales en el dashboard (tiempo promedio de corrida y throughput).
2. **Mediano Plazo (Búsqueda y Operación Avanzada)**:
   - **Búsqueda de texto en XMLs (*Text Search* / índice por SKU)** para localizar en qué corridas se envió un SKU específico.
   - **Agrupación de flujos a voluntad** del usuario para dar seguimiento a cargas masivas o campañas comerciales.
   - **Hotfix para ingestas rápidas** conectando un ítem rechazado con el formulario de ingesta manual precargado.
   - Extensión de listeners `ORCHESTRATOR` y `DLQ` a todas las entidades de Servicios Retail.
3. **Largo Plazo (Endurecimiento Productivo)**:
   - Índices TTL en `pipelineEvents` para retención automatizada, job programado para transición automática a `STALLED`, métricas Prometheus del propio monitor y seguridad OAuth2/RBAC.

---

## 18. Conclusiones

**LiverFlow** demuestra con código real y arquitectura limpia cómo resolver uno de los desafíos más comunes en ecosistemas de microservicios orientados a eventos: recuperar la trazabilidad de negocio extremo a extremo sin sacrificar el desacoplamiento.

Su diseño basado en el patrón **Wiretap**, su motor de proyección resiliente a duplicados y desorden, su integración de solo lectura con las colecciones de precios y su interfaz reactiva en tiempo real lo convierten no solo en un prototipo exitoso, sino en una base tecnológica lista para evolucionar hacia la plataforma institucional de observabilidad de **Servicios Retail**.
