# 11. Requerimientos de Infraestructura en Google Cloud Platform (GCP)

Este documento detalla los recursos exactos de **Google Cloud Platform (GCP)**, permisos **IAM** y reglas de **conectividad de red** que el equipo de Infraestructura / Cloud debe aprovisionar para desplegar y operar **LiverFlow (`liverflow-backend`)**.

---

## 1. Principio Clave para Infraestructura: Suscripciones Espejo (*Wiretap*)

LiverFlow funciona como un **observador pasivo**. Para no robarle mensajes a los microservicios productivos de Servicios Retail:

> **REGLA DE ORO**: `liverflow-backend` **NUNCA debe conectarse a las suscripciones existentes de los workers productivos**. El equipo de infraestructura debe crear **suscripciones nuevas y dedicadas exclusivamente al monitor**, conectadas a los mismos tópicos productivos existentes. De esta forma, Google Cloud Pub/Sub entrega una copia independiente de cada mensaje al flujo productivo y otra copia al monitor.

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
    TOPIC["📨 Tópico Productivo Existente en GCP Pub/Sub"]

    SUB_PROD["🔵 Suscripción Productiva (Uso exclusivo del Worker)"]
    SUB_MON["🟣 Suscripción Espejo Nueva (Uso exclusivo de LiverFlow)"]

    WORKER["⚙️ Microservicio Productivo (Servicios Retail)"]
    MONITOR["👁️ LiverFlow Backend (:8081)"]

    TOPIC ==>|"Copia A (100% de mensajes)"| SUB_PROD ==> WORKER
    TOPIC ==>|"Copia B (100% de mensajes)"| SUB_MON ==> MONITOR

    classDef topic fill:#d97706,stroke:#78350f,stroke-width:3px,color:#ffffff,font-weight:bold;
    classDef prod fill:#2563eb,stroke:#1e3a8a,stroke-width:3px,color:#ffffff,font-weight:bold;
    classDef mon fill:#831843,stroke:#500724,stroke-width:3px,color:#ffffff,font-weight:bold;

    class TOPIC topic;
    class SUB_PROD,WORKER prod;
    class SUB_MON,MONITOR mon;
```

---

## 2. Recursos de Google Cloud Pub/Sub Requeridos

### 2.1 Las 6 Suscripciones Dedicadas al Monitor (Consumo)

Todas las suscripciones deben crearse en el proyecto `GCP_PROJECT_ID` en modo **Pull** (el SDK de Spring Cloud GCP utiliza *StreamingPull* sobre gRPC):

| # | Variable de Entorno en `liverflow-backend` | ¿A qué Tópico de GCP debe conectarse esta suscripción? | Propósito |
| :--- | :--- | :--- | :--- |
| **1** | `GCS_UPLOAD_SUBSCRIPTION_ID` | Tópico de notificaciones del **Bucket de Google Cloud Storage** (eventos `OBJECT_FINALIZE` donde se suben los archivos `.dat`/`.csv`). | Detectar la llegada del archivo crudo al bucket (`GCS_UPLOAD`). |
| **2** | `ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID` | Tópico donde el **Orchestrator** publica los comandos para disparar al parser de la entidad **`exrates`**. | Capturar el `correlationId` y los bloques despachados para tipos de cambio (`ORCHESTRATOR`). |
| **3** | `ORCHESTRATOR_PRICES_SUBSCRIPTION_ID` | Tópico donde el **Orchestrator** publica los comandos (chunks) para disparar al parser de la entidad **`prices`**. | Capturar el `correlationId` y los bloques despachados para precios (`ORCHESTRATOR`). |
| **4** | `ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID` | **Tópico Dead-Letter Queue (DLQ)** asociado a la suscripción productiva del worker de `prices`. | Capturar los comandos de precios que agotaron sus reintentos (`max-delivery-attempts`) junto con sus atributos `CloudPubSubDeadLetter*`. |
| **5** | `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID` | Tópico compartido (**request**) donde los *worker-parsers* publican los XML generados para que los consuma `worker-messaging`. | Registrar cada XML o lote `<Batch>` generado (`WORKER_MESSAGING_REQUEST`). |
| **6** | `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID` | Tópico (**response**, ej. `comerciounificado.serviciosretail.monitor.messaging.resp`) donde `worker-messaging` publica el resultado tras invocar el API de Enactor. | Registrar el ACK / `acceptedCount` devuelto por Enactor (`WORKER_MESSAGING_RESPONSE`). |

> **Nota para nuevas entidades**: Cuando se desee monitorear el despacho del Orchestrator o la DLQ para otras entidades (`store`, `user`, `commercialhierarchy`, `letters`), solo se requerirá crear su suscripción espejo siguiendo la convención `ORCHESTRATOR_<ENTITY>_SUBSCRIPTION_ID`.

### 2.2 Tópico para Republicación de Mensajes Fallidos (Publicación DLQ)

| Variable de Entorno en `liverflow-backend` | Recurso en GCP Pub/Sub | Propósito |
| :--- | :--- | :--- |
| `ORCHESTRATOR_PRICES_TOPIC_ID` | El **tópico principal del Orchestrator de `prices`** (el mismo tópico al que está conectada la suscripción del worker de precios). | Permitir que `liverflow-backend` republique un mensaje desde la DLQ hacia el flujo principal cuando un operador lo solicite desde la interfaz web (`POST /api/pipeline/events/{eventId}/republish`). |

### 2.3 Parámetros Recomendados al Crear las Suscripciones en GCP
- **Tipo de entrega (Delivery type)**: `Pull`.
- **Plazo de confirmación (Acknowledgement deadline)**: `30 segundos`.
- **Retención de mensajes (Message retention duration)**: `7 días` (permite que, si el monitor se reinicia o entra en mantenimiento, ningún evento se pierda).
- **Ordenamiento de mensajes (Message ordering)**: No requerido (`Off`), ya que el motor de proyección de LiverFlow tolera eventos fuera de orden de forma nativa.

---

## 3. Permisos IAM y Service Account

Se requiere aprovisionar una **Cuenta de Servicio (Service Account)** dedicada para `liverflow-backend` (por ejemplo, `sa-liverflow-monitor@<gcp-project>.iam.gserviceaccount.com`).

### Roles IAM Mínimos Requeridos (Principio de Mínimo Privilegio)

| Rol IAM de GCP | Alcance (Resource Scope) | ¿Para qué lo necesita `liverflow-backend`? |
| :--- | :--- | :--- |
| **`roles/pubsub.subscriber`** *(Pub/Sub Subscriber)* | Sobre las **6 suscripciones** listadas en la sección 2.1 (o a nivel proyecto si así lo estandariza Infra). | Abrir las conexiones *StreamingPull*, recibir los mensajes y enviar confirmaciones `ACK` / `NACK`. |
| **`roles/pubsub.publisher`** *(Pub/Sub Publisher)* | Exclusivamente sobre el tópico **`ORCHESTRATOR_PRICES_TOPIC_ID`**. | Reenviar mensajes desde la bandeja DLQ del monitor hacia el tópico principal de precios. |

### Mecanismo de Autenticación
- **En GKE (Kubernetes) o Cloud Run (Recomendado)**: Vincular el Service Account mediante **Workload Identity**. En este escenario **no se necesita generar archivo JSON** ni definir `GOOGLE_APPLICATION_CREDENTIALS`, ya que el SDK de Google toma las credenciales automáticamente del *Metadata Server*.
- **En Máquina Virtual externa o Desarrollo Local**: Generar la llave JSON del Service Account y montar su ruta en la variable de entorno `GOOGLE_APPLICATION_CREDENTIALS`.

---

## 4. Base de Datos (MongoDB) y Conectividad de Red

Además de los recursos de Pub/Sub, el contenedor donde se ejecute `liverflow-backend` requiere acceso de red a los siguientes dos destinos:

| Destino | Variable de Entorno | Requerimiento de Red y Permisos |
| :--- | :--- | :--- |
| **1. Clúster de MongoDB** | `MONGODB_URI` | - Conectividad TCP saliente hacia la instancia/clúster de MongoDB donde el `worker-prices` escribe las colecciones `priceBatches` y `prices`.<br>- La base de datos debe existir previamente.<br>- El usuario de MongoDB en la URI debe tener permisos de **lectura/escritura y creación de índices** (`readWrite` / `dbAdmin`) sobre las colecciones del monitor (`pipelineEvents`, `pipelineRuns`, `pipelineItems`) y **lectura** (`read`) sobre `priceBatches` y `prices`. |
| **2. POS Enactor (Estate Manager)** | `ESTATE_MANAGER_HEALTH_URL` | - Salida HTTP/HTTPS (puerto `80`/`443` según ambiente, ej. `https://ema-cu-dev.liverpool.com.mx/WebRestApi/`) permitida en el Firewall / Cloud NAT.<br>- Necesaria para que el **Healthcheck activo** de `liverflow-backend` verifique cada 30 segundos si Enactor está en línea (`UP`/`DOWN`). |

---

## 5. Checklist de Entrega para el Equipo de Infraestructura

Para que el equipo de desarrollo pueda configurar y arrancar `liverflow-backend`, Infraestructura debe entregar los siguientes valores por ambiente (`DEV` / `QA` / `PROD`):

```dotenv
# 1. Proyecto GCP
GCP_PROJECT_ID=

# 2. Las 6 suscripciones espejo de Pub/Sub (solo el ID/nombre de la suscripción, no el path completo)
GCS_UPLOAD_SUBSCRIPTION_ID=
ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID=
ORCHESTRATOR_PRICES_SUBSCRIPTION_ID=
ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID=
WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID=
WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID=

# 3. Tópico principal de precios para republicación de DLQ (solo el ID/nombre del tópico)
ORCHESTRATOR_PRICES_TOPIC_ID=

# 4. Conexión a MongoDB y URL de Enactor
MONGODB_URI=
ESTATE_MANAGER_HEALTH_URL=
```
