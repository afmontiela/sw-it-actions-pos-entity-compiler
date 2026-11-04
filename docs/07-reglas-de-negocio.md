# 7. Reglas de Negocio y Mecanismos de Confiabilidad

En una arquitectura distribuida basada en Google Cloud Pub/Sub, **los mensajes pueden entregarse más de una vez (*at-least-once delivery*) y el orden de llegada entre distintos tópicos o particiones no está garantizado**. Si un sistema de monitoreo asume que los eventos llegan una sola vez y en orden secuencial estricto (`1 → 2 → 3 → 4`), sus contadores se corromperán y las corridas quedarán atrapadas en estados inconsistentes.

A continuación se documentan los **6 mecanismos de confiabilidad** implementados en el código real de `liverflow-backend` para garantizar exactitud matemática y resiliencia operativa.

---

## 7.1 Idempotencia Estricta y Control de Duplicados

### ¿Por qué es crítica?
Cuando Google Cloud Pub/Sub no recibe confirmación (`ACK`) dentro de la ventana de *ack-deadline* o ante micro-cortes de red, reenvía el mismo mensaje (`messageId`). Sin control de idempotencia, un reenvío duplicado de `WORKER_MESSAGING_RESPONSE` sumaría dos veces el `acceptedCount` en `pipelineRuns.counters.accepted` y duplicaría entradas en `pipelineItems.responses[]`.

### Cómo está implementada en el código real
1. **Índice Único Compuesto en MongoDB (`MongoIndexInitializer`)**:
   En la colección `pipelineEvents`, se crea al arranque el índice único:
   ```java
   new Index()
       .on("listener", Sort.Direction.ASC)
       .on("messageId", Sort.Direction.ASC)
       .named("listener_messageId_unique")
       .unique()
   ```
   Se incluye `listener` además de `messageId` por si un mismo mensaje se observara desde dos suscripciones distintas.
2. **Compuerta de Inserción Atómica (`MongoPipelineEventRepositoryAdapter.insertIfAbsent`)**:
   En `IngestEventService.ingest()`, **antes** de ejecutar cualquier lógica de proyección o tocar `pipelineRuns` / `pipelineItems`, se intenta insertar el documento en `pipelineEvents`:
   - Si MongoDB lanza `DuplicateKeyException`, el adaptador la captura limpiamente, registra en log a nivel `DEBUG` (`"Duplicate (listener={}, messageId={}) — ignoring"`), retorna `Optional.empty()` y `IngestEventService` finaliza normalmente para que `PubSubListenerRegistrar` envíe **`ACK`** a Pub/Sub sin alterar ningún contador ni emitir eventos WebSocket duplicados.

---

## 7.2 Tolerancia a Eventos Fuera de Orden (*Out-of-Order Tolerance*)

### ¿Por qué es crítica?
Debido a que `gcs-upload`, `orchestrator-*`, `worker-messaging-request` y `worker-messaging-response` viajan por tópicos y suscripciones independientes con hilos de consumo paralelos, es frecuente que un evento posterior llegue a `liverflow-backend` milisegundos antes que su evento predecesor.

### Escenarios Soportados en `PipelineProjection` e `IngestEventService`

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
    subgraph CASE1["Caso A: Desorden entre GCS_UPLOAD y ORCHESTRATOR"]
        O1["Llega ORCHESTRATOR primero (Crea Run en DISPATCHED)"]
        G1["Llega GCS_UPLOAD después (Enlaza por bucket+objectId y rellena size/md5Hash)"]
        O1 ==> G1
    end

    subgraph CASE2["Caso B: Desorden entre REQUEST (XML) y RESPONSE (ACK)"]
        R1["Llega RESPONSE primero (Crea Item en PARSED_PENDING y suma responded/accepted)"]
        Q1["Llega REQUEST después (Completa parsed.data y pasa Item a ACCEPTED o REJECTED)"]
        R1 ==> Q1
    end

    classDef nodeA fill:#2563eb,stroke:#1e3a8a,stroke-width:3px,color:#ffffff,font-weight:bold;
    classDef nodeB fill:#831843,stroke:#500724,stroke-width:3px,color:#ffffff,font-weight:bold;

    class O1,G1 nodeA;
    class R1,Q1 nodeB;
```

1. **Llegada de `GCS_UPLOAD` antes que `ORCHESTRATOR` (Orden Normal)**:
   - Cuando llega `GCS_UPLOAD`, aún no existe `correlationId`. El evento se guarda en `pipelineEvents` con sus atributos `bucketId` y `objectId`.
   - Cuando llega `ORCHESTRATOR` (que trae `correlationId` y `filePath = gs://bucket/objectId`), `IngestEventService.projectOrchestrator()` busca en `pipelineEvents` el evento `GCS_UPLOAD` más reciente para ese `bucket` y `objectId`, extrae de su payload `size` y `md5Hash`, los incorpora en `PipelineRun.source` y actualiza retroactivamente el `correlationId` en el documento `pipelineEvents` de `GCS_UPLOAD`.
2. **Llegada de `ORCHESTRATOR` antes que `GCS_UPLOAD` (Orden Invertido)**:
   - `ORCHESTRATOR` crea la corrida en `pipelineRuns` con `source.bucket` y `source.objectId` extraídos de `filePath`, pero sin `size` ni `md5Hash`.
   - Cuando más tarde llega `GCS_UPLOAD`, `IngestEventService.projectGcsUpload()` busca en `pipelineRuns` por `(source.bucket, source.objectId, source.generation)` (con fallback a `(source.bucket, source.objectId)`), encuentra la corrida existente y completa `source.size`, `source.md5Hash`, `source.uploadEventId` y `uploadedAt` sin degradar el estado `status` actual de la corrida.
3. **Llegada de `WORKER_MESSAGING_RESPONSE` antes que `WORKER_MESSAGING_REQUEST` (Orden Invertido)**:
   - Si la respuesta HTTP de Enactor llega al monitor antes que el XML del parser, `PipelineProjection.projectMessagingResponse()` crea el documento `PipelineItem` en el estado transitorio **`PARSED_PENDING`**, guarda la respuesta en `responses[]` y adelanta el incremento de `counters.responded` y `counters.accepted`.
   - Cuando milisegundos después llega el XML en `WORKER_MESSAGING_REQUEST`, `PipelineProjection.projectMessagingRequest()` detecta que el ítem ya tenía respuestas registradas (`!item.getResponses().isEmpty()`), rellena el bloque `parsed` y transiciona inmediatamente el ítem de `PARSED_PENDING` a **`ACCEPTED`** (si alguna respuesta tuvo `acceptedCount > 0`) o **`REJECTED`**, recalculando el estado final de la corrida.
4. **Deduplicación de Bloques (`chunks[]`)**:
   - En corridas multi-chunk, `PipelineProjection.mergeChunk()` verifica si ya existe un bloque con el mismo `chunkIndex` dentro de `run.getChunks()` antes de insertarlo y antes de sumar `endLine - startLine + 1` a `expectedItems`, manteniendo la lista ordenada ascendentemente por `chunkIndex`.

---

## 7.3 Reconciliación de Precios ("Corridas Sin Cambios" y Sincronización de Lotes)

### El Problema de Negocio en la Entidad `prices`
El microservicio productivo `worker-prices` mantiene una base de datos con el último precio enviado a Enactor para cada SKU (`prices`). Cuando se sube un archivo `.dat` de precios:
- Si **todos los SKUs del archivo ya tienen exactamente el mismo precio vigente en la base de datos**, el `worker-prices` detecta que no hay cambios que transmitir y **no publica ningún mensaje XML en `worker-messaging-request`**.
- Desde el punto de vista de Pub/Sub, el monitor recibió `GCS_UPLOAD` y todos los chunks de `ORCHESTRATOR`, pero `counters.parsed` permanece en `0` indefinidamente. Sin una regla especial, la corrida quedaría estancada para siempre en estado **`DISPATCHED`**.

### Cómo funciona la Reconciliación en `QueryPipelineRunService.reconcilePricesRunIfEligible`
Implementada en `org.poscompiler.liverflow.query.application.QueryPipelineRunService` (invocada al consultar el listado o el detalle de corridas), la reconciliación se activa cuando una corrida cumple simultáneamente **4 condiciones**:
1. Pertenece a la entidad `"prices"`.
2. Su estado actual es `PipelineRunStatus.DISPATCHED` y `counters.parsed == 0` y `counters.dlq == 0`.
3. Ya se recibieron todos los bloques esperados del Orchestrator (`allChunksArrived(run) == true`, es decir, `chunks.size() >= totalChunkCount`).
4. Ha transcurrido un tiempo mayor o igual a la **ventana de gracia** configurable `monitor.prices.no-changes-grace-ms` (por defecto **`15,000 ms` / 15 segundos**, configurable con `PRICES_NO_CHANGES_GRACE_MS`) desde `lastEventAt` (o `dispatchedAt`).

Cuando se cumplen estas 4 condiciones, LiverFlow consulta la colección `priceBatches` por `correlationId`:
- **Subcaso 1 — `0` lotes en `priceBatches` (Archivo 100% sin cambios)**:
  Se confirma que el parser procesó los bloques pero todos los SKUs eran duplicados/sin cambios. LiverFlow establece `counters.expectedItems = 0`, transiciona la corrida a **`COMPLETED`**, sella `completedAt` y emite `run.updated` por WebSocket.
- **Subcaso 2 — `B > 0` lotes en `priceBatches` (Sincronización de lotes)**:
  Si el parser sí escribió `B` lotes en `priceBatches` pero las notificaciones de `worker-messaging-request` no habían actualizado aún los ítems, LiverFlow crea o actualiza los `PipelineItem` faltantes a partir de los resúmenes de `priceBatches`, ajusta `counters.expectedItems = B` y `counters.parsed`, y recalcula el estado de la corrida.

---

## 7.4 Manejo y Republicación de Dead-Letter Queue (`DLQ`)

### Captura Pasiva del Fallo (`PricesOrchestratorDlqEventHandler` + `PipelineProjection.projectDlq`)
Cuando un comando del Orchestrator de precios falla repetidamente en el parser y alcanza el máximo de intentos de entrega en GCP Pub/Sub:
1. Pub/Sub desvía automáticamente el mensaje al tópico DLQ adjuntando atributos diagnósticos (`CloudPubSubDeadLetterSourceDeliveryCount`, `CloudPubSubDeadLetterSourceSubscription`, etc.).
2. `PricesOrchestratorDlqEventHandler` consume la suscripción `ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID` y registra el evento con `stage = PipelineStage.DLQ` en `pipelineEvents`, **conservando el `payloadRaw` JSON completo**.
3. `PipelineProjection.projectDlq()` incrementa `counters.dlq` en `pipelineRuns` y, si todos los chunks ya fueron despachados y no hay ítems en vuelo, coloca la corrida en estado **`PARTIAL`** para alertar visualmente en el dashboard.

### Republicación Activa con Limpieza de Atributos (`QueryPipelineEventService.republishDlqEvent`)
Cuando un operador da clic en **"Republicar"** en el UI (`POST /api/pipeline/events/{eventId}/republish`):
1. Se valida que el evento exista, que su etapa sea estrictamente `PipelineStage.DLQ` y que su `payloadRaw` no esté vacío.
2. Se construye una copia limpia de los atributos del mensaje (`buildSanitizedAttributes`), **eliminando todas las llaves que comiencen con `CloudPubSubDeadLetter`** y agregando dos atributos de auditoría:
   - `x-dlq-republished-from-event-id`: ID del evento DLQ original en MongoDB.
   - `x-dlq-republished-at`: Timestamp UTC exacto de la republicación.
3. `PubSubDlqTopicPublisherAdapter` publica el mensaje en el tópico primario configurado (`ORCHESTRATOR_PRICES_TOPIC_ID`) con un timeout estricto de **10 segundos**.
4. Se incrementa `republishCount`, se guarda el `republishedMessageId` devuelto por GCP y la fecha `republishedAt` en `pipelineEvents`, y se emite un evento WebSocket `run.updated`.

---

## 7.5 Healthcheck Activo de Enactor (`probing`)

Para distinguir entre un problema interno del pipeline y una caída del sistema destino (**Enactor Estate Manager**), el paquete `org.poscompiler.liverflow.probing` ejecuta un monitoreo activo periódico:

1. **Configuración (`ExternalHealthAutoConfiguration` + `ExternalHealthProperties`)**:
   - Lee `ESTATE_MANAGER_HEALTH_URL` (`monitor.external-health.endpoints.estate-manager.url`), intervalo `ESTATE_MANAGER_HEALTH_INTERVAL_MS` (default `30,000 ms`) y timeout `ESTATE_MANAGER_HEALTH_TIMEOUT_MS` (default `5,000 ms`).
   - Está acoplado inteligentemente a `monitor.ws.enabled=true`: si los WebSockets están deshabilitados, el prober no se instancia para evitar tráfico de red innecesario.
2. **Semántica de Disponibilidad en `HttpExternalEndpointProberAdapter`**:
   - Envía una petición `HTTP GET` usando `java.net.http.HttpClient` con redirecciones `NORMAL` y timeout por petición.
   - **Cualquier código de respuesta HTTP entre `100` y `599` (incluyendo `401 Unauthorized` o `404 Not Found`) se clasifica como `UP`**, ya que demuestra que el proceso HTTP de Enactor está vivo y alcanzable en la red.
   - **Únicamente fallos a nivel de transporte/red** (`HttpTimeoutException`, fallo DNS, conexión rechazada TCP o error de handshake TLS) se clasifican como **`DOWN`**.
3. **Notificación por Transición (`ProbeExternalEndpointService`)**:
   - El primer chequeo al arranque actualiza el estado inicial (`UNKNOWN` → `UP` o `DOWN`) en `ExternalHealthRegistry` sin emitir alerta de cambio (los clientes reciben este estado inicial vía `external-health.snapshot` al suscribirse).
   - En los chequeos subsecuentes, solo si el estado nuevo difiere del anterior (`UP` → `DOWN` o `DOWN` → `UP`), actualiza `changedAt` y transmite `external-health.changed` en tiempo real a todos los navegadores conectados.
