# 8. Tecnologías, Seguridad y Consideraciones Operativas

## 8.1 Justificación del Stack Tecnológico

| Capa | Tecnología / Versión | Propósito en LiverFlow | ¿Por qué es adecuada para esta solución? |
| :--- | :--- | :--- | :--- |
| **Backend Core** | **Java 21 + Spring Boot 4.1** | Motor de ingesta, proyección de estados, APIs REST, WebSockets y sondas de salud. | Ofrece tipado fuerte (`records`, *pattern matching*), concurrencia robusta para múltiples suscriptores Pub/Sub y un ecosistema empresarial maduro con observabilidad vía Actuator. |
| **Mensajería** | **Spring Cloud GCP Pub/Sub (BOM 8.2.2)** | Consumo asíncrono de las 6 suscripciones espejo y republicación hacia tópicos primarios. | Se integra nativamente con `Application Default Credentials` (ADC) de Google Cloud, administra pools de hilos gRPC y permite control explícito de `ACK`/`NACK` por mensaje. |
| **Persistencia** | **Spring Data MongoDB** | Almacenamiento de corridas, ítems y bitácora de eventos, así como lectura de `priceBatches` y `prices`. | El modelo documental BSON se adapta naturalmente a payloads heterogéneos (atributos variables de Pub/Sub y estructuras XML dinámicas), además de proveer índices compuestos únicos de alta velocidad. |
| **Tiempo Real** | **Spring WebSocket (`TextWebSocketHandler`)** | Canal bidireccional `/ws/pipeline` para notificar cambios de corridas, ítems y salud externa. | Evita la sobrecarga de un broker STOMP externo innecesario para el volumen de clientes de un dashboard operativo, manteniendo baja latencia y sesiones concurrentes seguras (`ConcurrentWebSocketSessionDecorator`). |
| **Frontend Core** | **React 18 + TypeScript 5 + Vite** | Construcción de la interfaz de usuario (`liverflow-ui`). | Garantiza seguridad de tipos extremo a extremo frente a los DTOs del backend y tiempos de compilación instantáneos. |
| **Estado y Caché** | **Redux Toolkit + RTK Query** | Administración de caché HTTP, invalidación selectiva por *tags* y estado de conexión en tiempo real. | Permite combinar de forma declarativa la invalidación empujada por WebSocket con el fallback automático a *polling* REST (`pollingInterval`). |
| **Visualización** | **React Flow (`@xyflow/react`) + Tailwind CSS v4** | Renderizado del grafo interactivo de etapas del pipeline y diseño visual responsivo. | Permite construir nodos personalizados (`StageNode` y `ExternalEndpointNode` anidado) con animaciones de flujo en vivo y zoom/pan fluido. |

---

## 8.2 Variables de Entorno y Configuración Operativa

### A. Variables Obligatorias en `liverflow-backend` (Arranque *Fail-Fast*)
Definidas sin valor por defecto en `liverflow-backend/src/main/resources/application.yml`. Si falta cualquiera, el proceso aborta inmediatamente al iniciar:

| Variable de Entorno | Propósito |
| :--- | :--- |
| `GCP_PROJECT_ID` | ID del proyecto de Google Cloud donde residen las suscripciones y tópicos de Pub/Sub. |
| `GOOGLE_APPLICATION_CREDENTIALS` | Ruta al archivo JSON del Service Account (en desarrollo local; en GKE con Workload Identity se resuelve por metadata server). |
| `GCS_UPLOAD_SUBSCRIPTION_ID` | Nombre de la suscripción espejo para eventos `GCS_UPLOAD`. |
| `ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID` | Nombre de la suscripción espejo para comandos del Orchestrator de `exrates`. |
| `ORCHESTRATOR_PRICES_SUBSCRIPTION_ID` | Nombre de la suscripción espejo para comandos del Orchestrator de `prices`. |
| `ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID` | Nombre de la suscripción conectada al tópico DLQ de `prices`. |
| `ORCHESTRATOR_PRICES_TOPIC_ID` | Nombre del tópico principal de `prices` al que se republicarán los mensajes desde DLQ. |
| `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID` | Nombre de la suscripción espejo para solicitudes XML (`worker-messaging-request`). |
| `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID` | Nombre de la suscripción espejo para respuestas HTTP (`worker-messaging-response`). |
| `MONGODB_URI` | Cadena de conexión completa a MongoDB (`mongodb://` o `mongodb+srv://`). |

### B. Variables Opcionales con Valor por Defecto en `liverflow-backend`

| Variable de Entorno | Valor por Defecto | Propósito |
| :--- | :--- | :--- |
| `PRICES_BATCHES_COLLECTION` | `priceBatches` | Nombre de la colección externa donde `worker-prices` guarda los lotes XML. |
| `PRICES_ITEMS_COLLECTION` | `prices` | Nombre de la colección externa donde `worker-prices` guarda los precios por SKU. |
| `PRICES_NO_CHANGES_GRACE_MS` | `15000` (15 s) | Ventana de gracia antes de reconciliar corridas de precios en estado `DISPATCHED` con `parsed == 0`. |
| `TIMEZONE_GCS_UPLOAD` | `UTC` | Zona horaria para normalizar fechas sin offset en eventos GCS. |
| `TIMEZONE_ORCHESTRATOR_EXRATES` | `America/Mexico_City` | Zona horaria por defecto para timestamps locales del orquestador de `exrates`. |
| `TIMEZONE_ORCHESTRATOR_PRICES` | `America/Mexico_City` | Zona horaria por defecto para timestamps locales del orquestador de `prices`. |
| `TIMEZONE_WORKER_MESSAGING_REQUEST` | `America/Mexico_City` | Zona horaria para normalizar timestamps del worker-parser. |
| `TIMEZONE_WORKER_MESSAGING_RESPONSE` | `America/Mexico_City` | Zona horaria para normalizar timestamps del worker-messaging. |
| `MONITOR_API_CORS_ORIGINS` | `""` (CORS deshabilitado) | Lista separada por comas de orígenes permitidos para `/api/pipeline/**` y `/ws/pipeline` (ej. `http://localhost:5173`). |
| `MONITOR_WS_ENABLED` | `true` | Habilita o deshabilita el endpoint WebSocket `/ws/pipeline` y el prober de salud externa. |
| `ESTATE_MANAGER_HEALTH_URL` | `""` (Probing deshabilitado) | URL HTTP/HTTPS del Estate Manager de Enactor a monitorear periódicamente. |
| `ESTATE_MANAGER_HEALTH_INTERVAL_MS` | `30000` (30 s) | Intervalo entre sondas de salud hacia Enactor. |
| `ESTATE_MANAGER_HEALTH_TIMEOUT_MS` | `5000` (5 s) | Timeout por petición HTTP de healthcheck. |

### C. Variables de Entorno en `entity-compiler` y `liverflow-ui`
- **`entity-compiler` (`:8080`)**:
  - `API_ENACTOR_URL` y `API_AUTH`: Destino y credencial para el envío directo de XML a Enactor.
  - `ENTITY_COMPILER_CORS_ORIGINS`: Orígenes permitidos sobre `/api/convert/**`.
  - `ENTITY_COMPILER_AUTH_TOKEN`: Token compartido (ej. `Basic <base64>`) requerido en el header `Authorization`.
- **`liverflow-ui` (`:5173`)**:
  - `VITE_API_BASE_URL` (default `/api/pipeline`), `VITE_WS_URL` (default `ws://<host>/ws/pipeline`), `VITE_ENTITY_COMPILER_BASE_URL` y `VITE_ENTITY_COMPILER_AUTH_TOKEN`.

---

## 8.3 Análisis de Seguridad: Medidas Implementadas vs. Recomendaciones Productivas

| Dimensión de Seguridad | Medidas Implementadas Hoy en el Código | Recomendaciones para Salida a Producción |
| :--- | :--- | :--- |
| **1. Autenticación y Autorización** | - En `entity-compiler` (`/api/convert/**`), `ConversionAuthInterceptor` valida el header `Authorization` en **tiempo constante** (`MessageDigest.isEqual`) contra `ENTITY_COMPILER_AUTH_TOKEN` para prevenir ataques de temporización (*timing attacks*), devolviendo `401` si no coincide.<br>- En `liverflow-backend` (`/api/pipeline/**`), los endpoints no exigen aún autenticación de usuario. | Integrar **Spring Security + OAuth2 Resource Server (OIDC / Google Identity / corporativo)** en `liverflow-backend` y establecer control de acceso basado en roles (**RBAC**): rol `VIEWER` para consulta y rol `OPERATOR` para ejecutar `POST .../republish` e ingesta manual. |
| **2. Protección contra XXE en Parseo XML** | En `IngestEventService.newSecureDocumentBuilder()`, el parser DOM deshabilita explícitamente `disallow-doctype-decl`, `external-general-entities`, `external-parameter-entities` y `load-external-dtd`, bloqueando vulnerabilidades de *XML External Entity (XXE)*. | Mantener esta configuración en cualquier nuevo parser XML que se incorpore al proyecto. |
| **3. CORS y Seguridad de WebSockets** | - `MonitorCorsConfig` restringe CORS exclusivamente a `/api/pipeline/**` y solo para los orígenes declarados en `MONITOR_API_CORS_ORIGINS` (por defecto vacío = bloqueado).<br>- `PipelineWebSocketOriginInterceptor` valida el header `Origin` durante el handshake de `/ws/pipeline` para impedir ataques de *Cross-Site WebSocket Hijacking (CSWSH)*. | En ambientes productivos, fijar `MONITOR_API_CORS_ORIGINS` exclusivamente al dominio HTTPS oficial del frontend (nunca usar `*`). |
| **4. Manejo de Credenciales y Secretos** | - Los archivos `.env` están excluidos en `.gitignore`; solo se versionan plantillas `.env.example` sin valores reales.<br>- Si MongoDB falla al arrancar, `MongoIndexInitializer.redactCredentials(uri)` enmascara `usuario:password@` como `<redacted>@` antes de escribir el mensaje de excepción en los logs.<br>- `ConversionAuthConfig` nunca registra el valor de `ENTITY_COMPILER_AUTH_TOKEN` en logs. | En despliegues sobre GKE / Cloud Run, inyectar `MONGODB_URI` y tokens desde **Google Secret Manager** y utilizar **Workload Identity** para eliminar por completo archivos JSON de Service Accounts. |
| **5. Permisos en GCP Pub/Sub y MongoDB** | - El Service Account requiere `roles/pubsub.subscriber` para los 6 listeners y `roles/pubsub.publisher` sobre `ORCHESTRATOR_PRICES_TOPIC_ID` para republicar DLQ.<br>- El acceso a `priceBatches` y `prices` está encapsulado en el puerto de solo lectura `PriceParserReadRepositoryPort`. | Aprovisionar roles IAM con privilegio mínimo a nivel de suscripción/tópico individual (en lugar de nivel proyecto) y asegurar que el usuario de MongoDB tenga permisos `readWrite` solo en `pipeline*` y `read` en `priceBatches`/`prices`. |
| **6. Exposición de Endpoints y Validación** | - `PipelineEventsController` rechaza con `400 Bad Request` cualquier consulta a `/api/pipeline/events` que no incluya al menos un filtro indexado (`correlationId`, `listener` o `stage`), evitando *collection scans* masivos.<br>- El tamaño de página (`pageSize`) se acota automáticamente entre `1` y `200`. | Añadir *Rate Limiting* en el API Gateway o Ingress frente a los endpoints de republicación DLQ y consulta bajo demanda de XML. |
