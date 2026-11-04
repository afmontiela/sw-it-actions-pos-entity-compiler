# 2. Arquitectura General y Flujo Monitoreado

## 2.1 Patrón Arquitectónico: Observador Pasivo (*Wiretap*)

LiverFlow se integra con el ecosistema de **Servicios Retail** siguiendo el patrón de integración empresarial **Wiretap (Observador Pasivo)**. El principio fundamental de este diseño es el **desacoplamiento total entre el flujo productivo y el flujo de observación**:

1. **Cero contención de mensajes en Pub/Sub**: En Google Cloud Pub/Sub, si dos aplicaciones consumen la misma suscripción, compiten por los mensajes (*competing consumers*). Para evitarlo, se aprovisionan **suscripciones espejo dedicadas exclusivamente a LiverFlow** sobre los mismos tópicos productivos. Así, Pub/Sub entrega una copia independiente del 100% de los mensajes a los workers productivos y otra copia idéntica a `liverflow-backend`.
2. **Aislamiento de fallos**: Si `liverflow-backend` se detiene por mantenimiento o experimenta latencia, el pipeline productivo de Servicios Retail continúa procesando archivos hacia Enactor sin ninguna degradación. Mientras tanto, GCP Pub/Sub retiene los mensajes en las suscripciones del monitor hasta que éste vuelve a estar en línea.
3. **Consulta no intrusiva (*Read-Only*) de lotes pesados**: Para no duplicar megabytes de payloads XML en las colecciones propias del monitor, `liverflow-backend` descarta el cuerpo crudo en `pipelineEvents` durante la etapa `WORKER_MESSAGING_REQUEST` y consulta bajo demanda (en modo solo lectura) las colecciones `priceBatches` y `prices` que el `worker-parser` de precios ya escribe en MongoDB.

---

## 2.2 Diagrama de Bloques de Alto Nivel: Servicios Retail ↔ LiverFlow

El siguiente diagrama de bloques muestra la relación de alto nivel entre el flujo productivo de Servicios Retail, los buses de datos compartidos y el sistema de monitoreo LiverFlow:

```mermaid
%%{init: {
  'theme': 'base',
  'themeVariables': {
    'fontSize': '22px',
    'fontFamily': 'Segoe UI, Roboto, Helvetica, Arial, sans-serif',
    'lineColor': '#475569'
  },
  'flowchart': {
    'nodeSpacing': 60,
    'rankSpacing': 75,
    'padding': 26,
    'curve': 'basis'
  }
}}%%
flowchart TB
    SR["📦 SERVICIOS RETAIL (Bucket GCS + Orchestrator + Workers)"]

    PUBSUB["📨 GCP PUB/SUB (6 Suscripciones Espejo + Tópico Reenvío DLQ)"]
    MONGO["🗄️ MONGODB (3 Colecciones Monitor + 2 Read-Only Precios)"]

    MONITOR["⚙️ LIVERFLOW BACKEND (Motor de Proyección y Salud :8081)"]
    ENACTOR["🏪 POS ENACTOR (Estate Manager API)"]

    UI["📊 LIVERFLOW UI (Dashboard Reactivo + React Flow :5173)"]

    SR ==>|"1. Publica eventos por etapa"| PUBSUB
    SR ==>|"Persiste lotes XML y SKUs"| MONGO
    SR ==>|"POST XML productivo"| ENACTOR

    PUBSUB ==>|"2. Consume copia pasiva"| MONITOR
    MONITOR -.->|"Republica DLQ"| PUBSUB
    MONGO <==>|"3. Persiste corridas y lee lotes"| MONITOR
    MONITOR -.->|"4. Healthcheck HTTP GET"| ENACTOR

    MONITOR ==>|"5. WebSocket (/ws/pipeline) + REST"| UI

    classDef retail fill:#2563eb,stroke:#1e3a8a,stroke-width:4px,color:#ffffff,font-weight:bold;
    classDef pubsub fill:#d97706,stroke:#78350f,stroke-width:4px,color:#ffffff,font-weight:bold;
    classDef mongo fill:#059669,stroke:#064e3b,stroke-width:4px,color:#ffffff,font-weight:bold;
    classDef monitor fill:#831843,stroke:#500724,stroke-width:4px,color:#ffffff,font-weight:bold;
    classDef enactor fill:#4f46e5,stroke:#312e81,stroke-width:4px,color:#ffffff,font-weight:bold;
    classDef ui fill:#0f172a,stroke:#334155,stroke-width:4px,color:#ffffff,font-weight:bold;

    class SR retail;
    class PUBSUB pubsub;
    class MONGO mongo;
    class MONITOR monitor;
    class ENACTOR enactor;
    class UI ui;
```

---

## 2.3 Arquitectura Detallada: Flujo Productivo vs. Flujo de Observación

En el código real (`liverflow-backend/src/main/resources/application.yml`), el monitor registra **6 listeners de Pub/Sub** agrupados en **5 etapas (`PipelineStage`)**:

- `gcs-upload` → Etapa `GCS_UPLOAD`
- `orchestrator-exrates` → Etapa `ORCHESTRATOR` (entidad `exrates`)
- `orchestrator-prices` → Etapa `ORCHESTRATOR` (entidad `prices`)
- `orchestrator-prices-dlq` → Etapa `DLQ` (mensajes muertos del orquestador de `prices`)
- `worker-messaging-request` → Etapa `WORKER_MESSAGING_REQUEST` (compartido por todas las entidades)
- `worker-messaging-response` → Etapa `WORKER_MESSAGING_RESPONSE` (compartido por todas las entidades)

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

    %% Conexiones entre Flujo Productivo y Observación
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

## 2.4 Catálogo de Suscripciones y Tópicos de Google Cloud Pub/Sub

El diseño de canales de comunicación entre Servicios Retail y LiverFlow es **híbrido**:
- Las etapas iniciales (**GCS Upload**) y finales (**Worker-Messaging Request** y **Worker-Messaging Response**) utilizan **tópicos globales compartidos** por todas las entidades.
- La etapa intermedia (**Orchestrator → Worker-Parser** y su respectiva **DLQ**) utiliza **tópicos segregados por entidad de negocio**.

| # | Nombre del Listener (`application.yml`) | Bean Handler en `liverflow-backend` | Etapa (`PipelineStage`) | Variable de Entorno Requerida | Alcance | Propósito en el Flujo |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **1** | `gcs-upload` | `gcsUploadEventHandler` | `GCS_UPLOAD` | `GCS_UPLOAD_SUBSCRIPTION_ID` | Global | Recibe notificaciones nativas de GCS (`OBJECT_FINALIZE`) cuando se deposita un archivo `.dat` o `.csv`. |
| **2** | `orchestrator-exrates` | `exratesOrchestratorEventHandler` | `ORCHESTRATOR` | `ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID` | Entidad `exrates` | Recibe el comando JSON que el Orchestrator publica para disparar al parser de tipos de cambio. |
| **3** | `orchestrator-prices` | `pricesOrchestratorEventHandler` | `ORCHESTRATOR` | `ORCHESTRATOR_PRICES_SUBSCRIPTION_ID` | Entidad `prices` | Recibe los comandos JSON (uno por *chunk*) que el Orchestrator publica para disparar al parser de precios. |
| **4** | `orchestrator-prices-dlq` | `pricesOrchestratorDlqEventHandler` | `DLQ` | `ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID` | Entidad `prices` (DLQ) | Recibe los comandos del orquestador de precios que agotaron `max-delivery-attempts` y fueron desviados por Pub/Sub a la DLQ. |
| **5** | `worker-messaging-request` | `workerMessagingRequestEventHandler` | `WORKER_MESSAGING_REQUEST` | `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID` | Global | Recibe cada documento XML (individual o lote `<Batch>`) que los parsers envían al `worker-messaging`. |
| **6** | `worker-messaging-response` | `workerMessagingResponseEventHandler` | `WORKER_MESSAGING_RESPONSE` | `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID` | Global | Recibe la confirmación/ACK JSON publicada por `worker-messaging` tras hacer HTTP POST del XML a Enactor. |

Adicionalmente, para la funcionalidad de **Republicación de DLQ**, el backend utiliza la variable `ORCHESTRATOR_PRICES_TOPIC_ID` mapeada en `monitor.pubsub.dlq-republish-topics.orchestrator-prices-dlq` para reenviar el mensaje limpio al tópico principal de precios.

---

## 2.5 Flujo de Procesamiento Monitoreado Paso a Paso

### Etapa 1: Carga de Archivo en Google Cloud Storage (`GCS_UPLOAD`)
1. Un sistema externo o usuario deposita un archivo plano (por ejemplo, `prices/20261103_prices.dat`) en el bucket de GCS.
2. GCS publica un evento en Pub/Sub con atributos (`bucketId`, `objectId`, `objectGeneration`, `eventType`) y un payload JSON con metadatos (`size`, `md5Hash`, `timeCreated`).
3. **Papel de LiverFlow**: `GcsUploadEventHandler` recibe el mensaje. Como en este punto el Orchestrator aún no ha intervenido, **todavía no existe un `correlationId`**. LiverFlow persiste el evento crudo en `pipelineEvents` (donde queda indexado por `bucket` y `objectId`) a la espera de ser enlazado cuando llegue el comando del Orchestrator (o actualiza la corrida existente si el evento `GCS_UPLOAD` llegó tarde).

### Etapa 2: Fragmentación y Despacho en el Orchestrator (`ORCHESTRATOR`)
1. El servicio **Orchestrator** detecta el archivo en GCS, genera un identificador único para toda la corrida (`correlationId`), divide el archivo en bloques de líneas (`chunks`) y publica un mensaje JSON por cada bloque (`chunkIndex`, `totalChunkCount`, `startLine`, `endLine`, `filePath`).
2. **Papel de LiverFlow**: `ExratesOrchestratorEventHandler` o `PricesOrchestratorEventHandler` consume el comando. `IngestEventService` busca en `pipelineEvents` el evento `GCS_UPLOAD` previo que coincida con el `bucket` y `objectId` extraídos de `filePath` (`gs://bucket/objectId`), enlaza ambos eventos con el `correlationId` y crea o actualiza el documento maestro en `pipelineRuns` en estado **`DISPATCHED`**, agregando el bloque a la lista `chunks[]` y calculando `counters.expectedItems` (`endLine - startLine + 1` para entidades lineales).

### Etapa 2-Bis: Captura de Mensajes Fallidos en Dead-Letter Queue (`DLQ`)
1. Si el `worker-parser` falla repetidamente al procesar un mensaje del Orchestrator y alcanza el límite de reintentos configurado en Pub/Sub, la infraestructura de GCP mueve el mensaje al tópico DLQ adjuntando atributos `CloudPubSubDeadLetter*`.
2. **Papel de LiverFlow**: `PricesOrchestratorDlqEventHandler` consume el mensaje con `stage = DLQ`, conserva el `payloadRaw` íntegro en `pipelineEvents`, incrementa `counters.dlq` en `pipelineRuns`, marca la corrida como **`PARTIAL`** y notifica inmediatamente al UI por WebSocket.

### Etapa 3: Transformación a XML en el Worker-Parser (`WORKER_MESSAGING_REQUEST`)
1. El **Worker-Parser** transforma las líneas asignadas en documentos XML compatibles con los esquemas XSD de Enactor (un XML individual por registro o un XML `<Batch>` con múltiples SKUs en el caso de `prices`) y los publica hacia `worker-messaging` incluyendo los atributos `x-correlation-id`, `x-file-name` y `x-module-name`.
2. **Papel de LiverFlow**: `WorkerMessagingRequestEventHandler` recibe el XML:
   - Guarda el registro en `pipelineEvents` con `payloadRaw = null` (optimización deliberada de almacenamiento).
   - Parsea el XML en memoria con un parser DOM seguro (XXE deshabilitado): si es un XML individual extrae sus campos clave-valor; si es un `<Batch>` cuenta los elementos hijos (`skuCount`), infiere la entidad (`productPrice` → `prices`) y extrae la lista de SKUs únicos (`skus[]`).
   - Crea o actualiza el documento en `pipelineItems` (`_id = "{correlationId}:{fileName}"`) en estado **`PARSED`** (o lo reconcilia a `ACCEPTED`/`REJECTED` si la respuesta llegó antes).
   - Incrementa `counters.parsed` en `pipelineRuns` y transiciona la corrida a **`IN_PROGRESS`**.

### Etapa 4: Envío HTTP a Enactor y Confirmación (`WORKER_MESSAGING_RESPONSE`)
1. El servicio **Worker-Messaging** consume el XML, realiza un `HTTP POST` hacia el API REST de **Enactor (Estate Manager)** y publica la respuesta obtenida en el tópico de respuestas con `x-correlation-id`, `x-file-name` y el JSON de resultado (`acceptedCount`, `statusCode`).
2. **Papel de LiverFlow**: `WorkerMessagingResponseEventHandler` procesa la confirmación:
   - Extrae `acceptedCount` soportando tres variantes de estructura JSON (objeto directo, arreglo JSON o *envelope* del worker con `responseBody` anidado).
   - Añade la respuesta al historial `responses[]` del documento en `pipelineItems` y actualiza su estado a **`ACCEPTED`** (si `acceptedCount > 0`) o **`REJECTED`** (si `acceptedCount == 0`).
   - Incrementa `counters.responded` y suma `acceptedCount` a `counters.accepted` en `pipelineRuns`.
   - Evalúa si la corrida ha finalizado: cuando todos los ítems han respondido (y todos los chunks esperados han llegado), cierra la corrida en **`COMPLETED`** (si todos los ítems fueron aceptados y `dlq == 0`) o en **`PARTIAL`** (si hubo algún rechazo o evento DLQ), registrando `completedAt`.

---

## 2.6 Diagrama de Secuencia: Ciclo de Vida Completo de una Corrida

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

    Note over GCS,UI: Etapa 1 — Carga del archivo en Cloud Storage
    GCS->>PUB: Publica notificación OBJECT_FINALIZE
    PUB->>MON: Listener gcs-upload (GCS_UPLOAD)
    MON->>DB: Inserta pipelineEvents (bucket, objectId, sin correlationId aún)

    Note over GCS,UI: Etapa 2 — Fragmentación y asignación de correlationId
    ORCH->>PUB: Publica comando JSON (correlationId, chunk 0/1, filePath)
    PUB->>MON: Listener orchestrator-prices (ORCHESTRATOR)
    MON->>DB: Inserta pipelineEvents y enlaza evento GCS_UPLOAD previo
    MON->>DB: Upsert pipelineRuns (_id=correlationId, status=DISPATCHED, chunks=[0])
    MON-->>UI: WebSocket push: run.created / run.updated

    Note over GCS,UI: Etapa 3 — Parseo a XML / Lotes
    PARSER->>DB: Persiste lote en priceBatches y SKUs en prices
    PARSER->>PUB: Publica XML (<Batch>) con x-correlation-id y x-file-name
    PUB->>MON: Listener worker-messaging-request (WORKER_MESSAGING_REQUEST)
    MON->>DB: Inserta pipelineEvents (payloadRaw=null)
    MON->>DB: Upsert pipelineItems (status=PARSED, skus=[...])
    MON->>DB: Actualiza pipelineRuns (status=IN_PROGRESS, counters.parsed=1)
    MON-->>UI: WebSocket push: item.updated + run.updated

    Note over GCS,UI: Etapa 4 — Envío a Enactor y Respuesta
    MSG->>ENAC: HTTP POST XML
    ENAC-->>MSG: HTTP 200 OK (acceptedCount: 100)
    MSG->>PUB: Publica respuesta JSON con x-correlation-id y x-file-name
    PUB->>MON: Listener worker-messaging-response (WORKER_MESSAGING_RESPONSE)
    MON->>DB: Inserta pipelineEvents (payloadRaw=JSON)
    MON->>DB: Actualiza pipelineItems (status=ACCEPTED, responseCount=1)
    MON->>DB: Actualiza pipelineRuns (status=COMPLETED, responded=1, accepted=100, completedAt)
    MON-->>UI: WebSocket push: item.updated + run.updated
```
