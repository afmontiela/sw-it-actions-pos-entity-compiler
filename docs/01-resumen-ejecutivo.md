# 1. Resumen Ejecutivo, Problemática, Objetivos y Valor de Negocio

## 1.1 Resumen Ejecutivo

**LiverFlow** es un sistema de observabilidad, trazabilidad y monitoreo en tiempo real diseñado para supervisar el pipeline asíncrono de **Servicios Retail** encargado de procesar archivos de entidades de negocio (tales como precios `prices`, tipos de cambio `exrates`, entre otros) e inyectarlos como documentos XML en la plataforma de punto de venta **Enactor (Estate Manager)**.

En una arquitectura orientada a eventos sobre Google Cloud Platform (GCP), el procesamiento de un solo archivo de negocio atraviesa múltiples microservicios desacoplados: desde la carga del archivo plano (`.dat` o `.csv`) en un bucket de **Google Cloud Storage (GCS)**, pasando por la fragmentación y despacho en el **Orchestrator**, la transformación a XML en los **Worker-Parsers**, hasta el envío HTTP final hacia Enactor mediante el **Worker-Messaging**.

LiverFlow resuelve la opacidad inherente a este flujo distribuido implementando el patrón arquitectónico **Wiretap (Observador Pasivo)**:

- **Cero interferencia productiva**: LiverFlow no modifica ni intercepta el tráfico entre los microservicios de Servicios Retail; en su lugar, escucha copias de los eventos mediante **suscripciones espejo dedicadas** en Google Cloud Pub/Sub y realiza consultas de solo lectura (*Read-Only*) sobre las colecciones del parser de precios.
- **Correlación unificada extremo a extremo**: Reconstruye el ciclo de vida completo de cada archivo asociando todos los mensajes dispersos bajo un identificador único de corrida (`correlationId`).
- **Visibilidad en vivo y capacidad de respuesta operativa**: Presenta el avance de cada etapa en un dashboard interactivo actualizado por **WebSockets**, monitorea activamente la salud del servidor Enactor y permite **inspeccionar y republicar mensajes fallidos** desde las colas de mensajes muertos (*Dead-Letter Queues* / DLQ) con un solo clic.

---

## 1.2 Problemática y Oportunidad

En arquitecturas de microservicios asíncronos comunicados por colas de mensajería, la ausencia de una capa centralizada de observabilidad funcional genera cinco limitaciones operativas críticas:

| Problemática sin LiverFlow | Impacto en la Operación de Servicios Retail | Cómo lo resuelve LiverFlow |
| :--- | :--- | :--- |
| **1. Dificultad para conocer el estado de procesamiento** | Cuando un sistema origen deposita un archivo en GCS, el equipo operativo no sabe si el archivo sigue en cola, si se está transformando o si ya terminó de enviarse a Enactor. | Consolida una vista única por corrida (`PipelineRun`) con estados claros (`UPLOADED`, `DISPATCHED`, `IN_PROGRESS`, `COMPLETED`, `PARTIAL`, `STALLED`) y contadores en vivo. |
| **2. Falta de trazabilidad entre etapas** | Los logs están fragmentados en múltiples contenedores (Orchestrator, Parsers, Messaging). Seguir la pista de un archivo requiere cruzar manualmente `messageId`, nombres de archivo y `correlationId` en Cloud Logging. | Correlaciona automáticamente las 4 etapas del flujo y los eventos de DLQ bajo el `correlationId`, mostrando una representación gráfica interactiva (React Flow) de extremo a extremo. |
| **3. Detección tardía de errores** | Si un bloque (*chunk*) falla repetidamente en el parser o si Enactor rechaza un lote XML, el incidente suele descubrirse horas después, cuando las tiendas reportan precios o tipos de cambio desactualizados. | Detecta rechazos (`REJECTED`), corridas parciales (`PARTIAL`), mensajes desviados a `DLQ` y caídas de red del Estate Manager (`DOWN`) en el instante en que ocurren. |
| **4. Complejidad para identificar archivos o chunks detenidos** | Cuando un archivo grande se divide en decenas de bloques (`chunks`) o cuando todos los SKUs de un archivo de precios ya estaban actualizados en BD (sin cambios), es difícil distinguir un bloqueo real de una corrida sin cambios. | Registra cada `chunkIndex` recibido frente al `totalChunkCount` esperado e incorpora una regla automática de **reconciliación de precios sin cambios** tras una ventana de gracia configurable (`15s`). |
| **5. Dificultad para consultar resultados y recuperar fallos** | Verificar qué XML exacto se envió a Enactor, qué precio tenía un SKU específico en los canales `epl`/`eplf`, o reintentar un mensaje de DLQ exige acceso directo a base de datos o ejecución manual de scripts en GCP. | Ofrece visores bajo demanda del XML completo del lote, tablas de desglose por SKU/canal y un botón operativo de **Republicación DLQ** que limpia cabeceras de error y reenvía el mensaje al tópico primario. |

---

## 1.3 Objetivos del Prototipo

### Objetivo General
Demostrar mediante un prototipo funcional, conectado a componentes reales de mensajería y persistencia, la viabilidad técnica y el valor operativo de una plataforma de observabilidad pasiva (*Wiretap*) y control operativo en tiempo real para los pipelines de ingesta de Servicios Retail hacia Enactor.

### Objetivos Específicos
1. **Capturar y correlacionar eventos asíncronos**: Consumir las notificaciones de carga en GCS, comandos de orquestación, solicitudes XML de parseo, respuestas de mensajería y eventos de DLQ mediante suscripciones dedicadas en GCP Pub/Sub.
2. **Garantizar consistencia en un entorno distribuido**: Implementar un motor de proyección determinista capaz de tolerar entregas duplicadas (*idempotencia*) y mensajes que llegan fuera de orden (*out-of-order*).
3. **Proveer visualización interactiva en tiempo real**: Construir una interfaz gráfica moderna que refleje instantáneamente los cambios de estado vía WebSockets (con respaldo automático por *polling* REST) y represente visualmente el flujo mediante un grafo de nodos.
4. **Habilitar diagnóstico profundo a nivel de lote y SKU**: Integrar consultas de solo lectura hacia las colecciones operativas del parser de precios (`priceBatches` y `prices`) para inspeccionar el XML generado y los precios por canal (`epl` y `eplf`).
5. **Dotar a la operación de herramientas de recuperación**: Permitir la republicación controlada de mensajes en Dead-Letter Queue (DLQ), el monitoreo activo de disponibilidad de Enactor y la ingesta manual directa de contingencia a través de `entity-compiler`.

---

## 1.4 Alcance y Limitaciones del Prototipo

Con base en la auditoría del código fuente actual (`liverflow-backend`, `liverflow-ui` y `entity-compiler`), se presenta la clasificación exacta de las capacidades según su estado real de implementación:

### A. Funcionalidades Totalmente Implementadas (En Código Actual)
- **Framework genérico de consumo Pub/Sub**: Registro dinámico al arranque (`PubSubListenerRegistrar`), control de ciclo de vida y manejo de confirmaciones (`ACK` / `NACK`).
- **Seis listeners configurados sobre cinco etapas (`PipelineStage`)**:
  1. `gcs-upload` (`GCS_UPLOAD`)
  2. `orchestrator-exrates` (`ORCHESTRATOR`)
  3. `orchestrator-prices` (`ORCHESTRATOR`)
  4. `orchestrator-prices-dlq` (`DLQ`)
  5. `worker-messaging-request` (`WORKER_MESSAGING_REQUEST`)
  6. `worker-messaging-response` (`WORKER_MESSAGING_RESPONSE`)
- **Motor de proyección e ingesta resiliente**:
  - Idempotencia garantizada por índice único compuesto `(listener, messageId)` en `pipelineEvents`.
  - Tolerancia completa a eventos fuera de orden entre `GCS_UPLOAD` ↔ `ORCHESTRATOR` y entre `WORKER_MESSAGING_REQUEST` ↔ `WORKER_MESSAGING_RESPONSE`.
  - Auto-reparación (*self-healing*) al arranque en `MongoIndexInitializer` para eventos huérfanos históricos y respuestas con formato *envelope*.
- **Reconciliación automática de corridas de precios (`prices`)**: Verificación contra `priceBatches` tras `15,000 ms` (`PRICES_NO_CHANGES_GRACE_MS`) para cerrar corridas sin cambios en `COMPLETED` o sincronizar lotes faltantes.
- **Gestión y Republicación de DLQ para `prices`**: Captura de metadatos `CloudPubSubDeadLetter*`, bandeja dedicada en UI (`/monitoring/dlq`), tarjeta de diagnóstico y endpoint `POST /api/pipeline/events/{eventId}/republish` con auditoría (`republishCount`, `republishedAt`, `republishedMessageId`).
- **Healthcheck activo hacia Enactor (Estate Manager)**: Sonda HTTP periódica (`ProbeExternalEndpointService`) que transmite el estado `UP`/`DOWN` en vivo por WebSocket (`external-health.snapshot` y `external-health.changed`).
- **Inspección de XML y SKUs bajo demanda**: Lectura *Read-Only* de `priceBatches` (visor de XML con copiado y descarga) y `prices` (tabla comparativa de canales `epl` y `eplf`).
- **Dashboard Frontend Reactivo (`liverflow-ui`)**:
  - Catálogo de dominios de Comercio Unificado (`/`), vista por dominio (`/domains/:domainId`), dashboard de corridas (`/monitoring`), grafo interactivo con React Flow (`/monitoring/runs/:correlationId`), detalle de ítem/lote, explorador de eventos crudos y bandeja DLQ.
  - Sincronización en tiempo real por WebSocket (`/ws/pipeline`) con invalidación selectiva de caché RTK Query y fallback automático a *polling* REST cada `15s` si el WebSocket se desconecta.
  - Módulo de ingesta manual (`/ingestion` y `/ingestion/:entity`) conectado al servicio `entity-compiler` (`:8080`) con carga de archivo drag-and-drop y captura manual en tabla.

### B. Funcionalidades Parcialmente Implementadas
- **Cobertura de entidades en la capa `ORCHESTRATOR` y `DLQ`**:
  - Las etapas `GCS_UPLOAD`, `WORKER_MESSAGING_REQUEST` y `WORKER_MESSAGING_RESPONSE` son compartidas y agnósticas a la entidad.
  - Sin embargo, en la etapa `ORCHESTRATOR` actualmente están cableados los listeners para **`exrates`** y **`prices`**, y el listener/republicación de **`DLQ`** está cableado específicamente para **`prices`** (`orchestrator-prices-dlq` → `ORCHESTRATOR_PRICES_TOPIC_ID`). Agregar nuevas entidades (`store`, `user`, `commercialhierarchy`, `letters`) sólo requiere declarar su suscripción y bean en configuración siguiendo el mismo patrón.
- **Catálogo de Dominios en el Home (`/`)**:
  - La tarjeta del dominio **Catálogo Core (`core-catalog`)** consume métricas reales agregadas desde el backend (`GET /api/pipeline/domains`) y el healthcheck real de Enactor.
  - Los otros 5 dominios mostrados en la página de inicio (*Promociones y Lealtad*, *Inventario y Logística*, *Órdenes y Transacciones*, * Configuración POS*, *Asociados y Accesos*) están definidos como placeholders visuales (`comingSoon: true`) para ilustrar la visión corporativa multi-dominio.
- **Seguridad de Acceso**:
  - El módulo de ingesta manual (`entity-compiler` en `/api/convert/**`) cuenta con autenticación por token compartido en tiempo constante (`ENTITY_COMPILER_AUTH_TOKEN`) y CORS restringido.
  - Los endpoints de consulta y republicación de `liverflow-backend` (`/api/pipeline/**`) cuentan con control de CORS y validación de origen en el handshake WebSocket (`PipelineWebSocketOriginInterceptor`), pero **aún no exigen un token JWT/OAuth2 o RBAC** por usuario.

### C. Funcionalidades Propuestas / Fuera del Alcance Actual (Roadmap)
- Enlace directo en el UI para abrir el archivo origen en la consola de Google Cloud Storage (los campos `source.bucket` y `source.objectId` ya existen en BD y API, falta renderizar el hipervínculo en el frontend).
- Alertamiento proactivo hacia **Google Chat** (webhooks) cuando una corrida cae en `PARTIAL`, `DLQ` o cuando Enactor pasa a `DOWN`.
- Búsqueda de texto completo (*Text Search*) sobre el contenido de los XML para localizar en qué corrida viajó un SKU arbitrario sin conocer el `correlationId`.
- Agrupación lógica de flujos/corridas a voluntad del operador (campañas o cargas masivas).
- Políticas de retención automática (índices TTL en MongoDB) para purgar eventos históricos crudos.

---

## 1.5 Valor de Negocio para Servicios Retail

1. **Visibilidad inmediata de principio a fin**: Transforma una "caja negra" de colas asíncronas en un tablero visual comprensible tanto para ingenieros de soporte como para líderes operativos.
2. **Trazabilidad auditable por archivo y entidad**: Permite responder en segundos cuándo llegó un archivo a GCS, en cuántos bloques se partió, cuántos lotes XML generó y cuántos registros fueron efectivamente aceptados por Enactor (`acceptedCount`).
3. **Reducción drástica en el tiempo de diagnóstico (MTTR)**: En lugar de rastrear logs en múltiples servicios de GCP, el operador identifica de un vistazo en el grafo interactivo exactamente en qué nodo del pipeline se detuvo o falló una corrida.
4. **Recuperación operativa sin intervención de desarrollo**: La bandeja de DLQ con republicación integrada permite que el equipo de operaciones recupere bloqueos transitorios desde la interfaz web, manteniendo un rastro de auditoría (`republishCount` y `republishedAt`).
5. **Distinción inteligente entre fallos reales y cargas sin cambios**: Evita falsas alarmas operativas en el procesamiento de precios cuando un archivo contiene SKUs que ya estaban actualizados en la base de datos.
6. **Monitoreo continuo de dependencias externas**: El healthcheck activo hacia Enactor permite correlacionar de inmediato si los rechazos en la etapa de mensajería se deben a una caída del Estate Manager.
