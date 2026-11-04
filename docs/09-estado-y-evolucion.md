# 9. Estado Actual del Prototipo y Hoja de Ruta (Evolución)

## 9.1 Evaluación Transparente del Estado Actual

El prototipo **LiverFlow** se encuentra en un nivel de **madurez funcional alta (TRL 6–7 / Prototipo Funcional End-to-End)**. No se trata de una maqueta estática ni de una simulación con datos ficticios: tanto el backend (`liverflow-backend`) como el frontend (`liverflow-ui`) cuentan con implementación completa de su arquitectura hexagonal, pruebas unitarias y de integración, persistencia real en MongoDB y consumo real de Google Cloud Pub/Sub.

### Resumen de Estado por Capacidad

| Capacidad / Módulo | Estado Actual | Detalle de Implementación y Pendientes |
| :--- | :--- | :--- |
| **Framework de Consumo Pub/Sub** | **Terminado** | `PubSubListenerRegistrar` operacional con arranque *fail-fast*, parada limpia (`@PreDestroy`) y manejo de `ACK`/`NACK`. |
| **Motor de Proyección e Idempotencia** | **Terminado** | `IngestEventService` + `PipelineProjection` con índice único `(listener, messageId)`, soporte *out-of-order* y auto-reparación al arranque. |
| **Reconciliación de Precios Sin Cambios** | **Terminado** | Implementado en `QueryPipelineRunService` con ventana de gracia configurable (`15s`) contra `priceBatches`. |
| **Inspección de XML y SKUs (`prices`)** | **Terminado** | Lectura bajo demanda de `priceBatches` (`/xml`) y `prices` (`/skus` en canales `epl` y `eplf`) integrada en `ItemDetail.tsx`. |
| **Monitoreo y Republicación DLQ** | **Terminado para `prices` / Extensible** | El flujo completo (listener, persistencia, UI `DlqDashboard` y `POST .../republish`) funciona extremo a extremo para `orchestrator-prices-dlq`. Falta replicar la configuración de suscripciones DLQ para `exrates` y futuras entidades. |
| **Healthcheck de Enactor** | **Terminado** | `ProbeExternalEndpointService` + `HttpExternalEndpointProberAdapter` + difusión WebSocket en `external-health`. |
| **Visualización React Flow y Tiempo Real** | **Terminado** | `PipelineDiagram` con `StageNode` y `ExternalEndpointNode`, invalidación WebSocket con *debounce* de `200 ms` y fallback a *polling* REST cada `15 s`. |
| **Ingesta Manual de Contingencia** | **Terminado** | Módulo `/ingestion` en UI conectado a `entity-compiler` (`:8080`) para `user`, `store`, `exchangerate`, `commercialhierarchy` y `letters`. |
| **Cobertura de Otras Entidades en Orquestador** | **Parcial** | El orquestador escucha hoy `exrates` y `prices`. Falta registrar los listeners de `ORCHESTRATOR` para `store`, `user`, `commercialhierarchy` y `letters` cuando Servicios Retail habilite sus tópicos. |
| **Catálogo Multi-Dominio en Home (`/`)** | **Parcial** | El dominio `core-catalog` está conectado a datos reales (`/api/pipeline/domains`); los otros 5 dominios del Home están marcados como `comingSoon: true`. |
| **Autenticación Corporativa en Monitor** | **Pendiente para Producción** | `entity-compiler` ya tiene autenticación por token; falta agregar OAuth2/OIDC y RBAC sobre `/api/pipeline/**` y `/ws/pipeline`. |

---

## 9.2 Discrepancias Identificadas entre el Contexto Conceptual y el Código Fuente Real

Como resultado de la auditoría del código fuente, se documentan las siguientes precisiones técnicas donde la implementación real difiere o refina la descripción conceptual inicial:

1. **Nombres de los Paquetes Verticales del Backend**:
   - *Contexto conceptual*: `ingestion`, `query`, `dlq`, `health`, `shared`.
   - *Código real (`org.poscompiler.liverflow.*`)*: **`ingestion`**, **`query`**, **`probing`**, **`realtime`** y **`shared`**. La funcionalidad de `dlq` está distribuida transversalmente entre `ingestion` (recepción), `query` (republicación REST) y `shared.pubsub` (publicador al tópico primario), mientras que `health` fue renombrado a **`probing`** y la capa WebSocket se consolidó en **`realtime`**.
2. **Cantidad de Listeners Registrados vs. Etapas del Pipeline**:
   - *Contexto conceptual*: Menciona "cinco listeners" y nombra la etapa de mensajes muertos como `ORCHESTRATOR_DLQ`.
   - *Código real*: El enum `PipelineStage` define **5 etapas** (`GCS_UPLOAD`, `ORCHESTRATOR`, `DLQ`, `WORKER_MESSAGING_REQUEST`, `WORKER_MESSAGING_RESPONSE`), pero existen **6 listeners activos** en `application.yml` porque la etapa `ORCHESTRATOR` tiene dos listeners dedicados por entidad (`orchestrator-exrates` y `orchestrator-prices`), además de `orchestrator-prices-dlq` cuyo `stage` en código se llama exactamente **`DLQ`** (no `ORCHESTRATOR_DLQ`).
3. **Estructura de Respuesta en `PipelineItem.Response`**:
   - *Contexto conceptual*: Menciona que las respuestas de `WORKER_MESSAGING_RESPONSE` incluyen `acceptedCount` y `statusCode`.
   - *Código real*: El parser `IngestEventService.extractAcceptedCount()` sí lee envelopes JSON que contienen `statusCode` y `responseBody`, y el JSON íntegro se preserva en `pipelineEvents.payloadRaw`; sin embargo, en el subdocumento proyectado `PipelineItem.Response` solo se almacenan los campos `messageId`, `publishedAt`, `acceptedCount` y `eventId`.
4. **Cálculo de `expectedItems` en Entidades por Lote (`prices`)**:
   - En entidades lineales (`exrates`), `expectedItems` se calcula desde el evento `ORCHESTRATOR` como `endLine - startLine + 1`.
   - En entidades por lote (`prices`), un bloque de 500 líneas se agrupa en un número variable de lotes `<Batch>` según cuántos SKUs cambiaron de precio. Por ello, `PipelineProjection.isBatchEntity("prices")` mantiene `expectedItems = null` durante el despacho y lo consolida al reconciliar contra `priceBatches`.

---

## 9.3 Aspectos que Requieren Validación Adicional antes de Producción

1. **Pruebas de Carga y Concurrencia Multi-Réplica**: Validar el comportamiento de `IngestEventService` cuando se despliegan 2 o más réplicas de `liverflow-backend` consumiendo simultáneamente de las suscripciones de Pub/Sub (verificar ausencia de condiciones de carrera en las actualizaciones de `pipelineRuns`).
2. **Dimensionamiento de Ventana de Gracia (`PRICES_NO_CHANGES_GRACE_MS`)**: Confirmar con volúmenes reales de producción si `15,000 ms` es suficiente cuando un archivo de precios muy grande está siendo evaluado por el `worker-prices`, para evitar que una corrida lenta se marque prematuramente como `COMPLETED` (0 lotes) antes de que el parser escriba el primer documento en `priceBatches`.
3. **Resolución de Colisiones en `entity-compiler`**: En el servicio de ingesta manual, `PathUtils.buildTimestampedPath` utiliza resolución de segundos para escribir archivos temporales en `./output`, lo cual puede colisionar si dos operadores envían la misma entidad en el mismo segundo.

---

## 9.4 Hoja de Ruta (Roadmap de Evolución y Nuevas Funcionalidades Propuestas)

A continuación se estructura el plan de evolución recomendado para llevar LiverFlow de prototipo funcional a plataforma corporativa productiva, incorporando tanto mejoras arquitectónicas como las nuevas funcionalidades operativas identificadas:

### Fase 1: Mejoras Funcionales de Corto Plazo (Quick Wins Operativos)
1. **Enlace directo al archivo en el Bucket de GCP**:
   - *Estado actual*: `PipelineRun.source` ya almacena y expone en el API REST los campos `bucket` y `objectId`.
   - *Implementación propuesta*: Renderizar en `RunDetail.tsx` y en el nodo `GCS Upload` un botón externo hacia `https://console.cloud.google.com/storage/browser/_details/{bucket}/{objectId}`.
2. **Visualización de Progreso por Bloques (`chunks`) además de por Ítems**:
   - *Estado actual*: El dashboard muestra contadores de ítems/lotes (`parsed`, `responded`, `accepted`).
   - *Implementación propuesta*: Añadir en `RunsDashboard` y `RunDetail` una barra de progreso de bloques (`chunks.length / totalChunkCount`) y vincular cada lote en `priceBatches` (que ya posee `chunkIndex`) con su bloque origen.
3. **Alertamiento Automático en Google Chat**:
   - *Implementación propuesta*: Crear un puerto de salida `AlertNotificationPort` y un adaptador `GoogleChatWebhookAdapter` que envíe tarjetas enriquecidas (*Google Chat Cards v2*) con enlace directo a la corrida cuando:
     - Llegue un evento a `DLQ`.
     - Una corrida cierre en estado `PARTIAL` o `STALLED`.
     - El healthcheck de Enactor transicione a `DOWN`.
4. **Métricas Ejecutivas adicionales en el Dashboard**:
   - Incorporar KPIs de tiempo promedio de procesamiento (`completedAt - uploadedAt`), tasa de aceptación de SKUs y throughput por hora.

### Fase 2: Capacidades Avanzadas de Diagnóstico y Operación (Mediano Plazo)
5. **Búsqueda de Texto en XMLs (*Text Search* en MongoDB por SKU)**:
   - *Objetivo*: Permitir a un operador buscar un número de SKU (ej. `10002345`) y descubrir inmediatamente en qué corridas y lotes XML fue enviado a Enactor.
   - *Implementación propuesta*: Aprovechar que `pipelineItems.parsed.data.skus` y `priceBatches.skus` ya almacenan el arreglo de SKUs para crear un índice multikey `{ "parsed.data.skus": 1 }` en `pipelineItems` (y/o un índice de texto en `priceBatches.xmlContent`) exponiendo el filtro `?sku=` en `GET /api/pipeline/items`.
6. **Agrupación Lógica de Flujos a Voluntad del Operador**:
   - Permitir seleccionar múltiples corridas en el UI o etiquetarlas bajo un `groupId` / campaña (ej. *"Cambio de Precios Buen Fin"*) para monitorear su progreso agregado.
7. **Hotfix de Ingestas Rápidas Integrado en el Detalle de Fallos**:
   - Conectar la vista de un ítem rechazado (`REJECTED`) o evento `DLQ` con el módulo `/ingestion/:entity`, precargando automáticamente los datos del registro fallido en `ManualEntryGrid` para corregirlo y reenviarlo a Enactor en segundos.
8. **Expansión Multi-Entidad de Orquestador y DLQ**:
   - Incorporar los listeners `ORCHESTRATOR` y `DLQ` para `store`, `user`, `commercialhierarchy`, `letters` y activar los dominios pendientes en `HomePage.tsx`.

### Fase 3: Endurecimiento para Producción (*Production Readiness*)
9. **Políticas de Retención y Ciclo de Vida de Datos (Índices TTL)**:
   - Configurar un índice TTL en `pipelineEvents.receivedAt` (ej. retención de 30 o 60 días) para mantener acotado el almacenamiento en MongoDB sin perder el historial consolidado en `pipelineRuns`.
10. **Detección Automática de Corridas Estancadas (`STALLED`)**:
    - Agregar un `@Scheduled` job en el backend que marque como `STALLED` aquellas corridas en `UPLOADED`, `DISPATCHED` o `IN_PROGRESS` que no reciban eventos tras un umbral configurable (ej. 30 minutos).
11. **Observabilidad Propia de LiverFlow (Métricas Micrometer / Prometheus)**:
    - Exponer en `/actuator/prometheus` métricas internas del monitor: latencia de proyección, mensajes procesados por listener, duplicados descartados y sesiones WebSocket activas.
12. **Escalabilidad Horizontal con Redis Pub/Sub (Opcional para Multi-Réplica)**:
    - Si `liverflow-backend` escala a múltiples pods en Kubernetes, publicar los eventos internos de WebSocket a través de Redis o un tópico ligero para que cualquier pod notifique a todas las sesiones de navegador conectadas.
