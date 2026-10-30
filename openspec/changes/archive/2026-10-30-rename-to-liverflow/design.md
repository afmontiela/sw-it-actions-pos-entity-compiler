# Design — `rename-to-liverflow`

## Context

El monorepo aloja actualmente tres componentes principales:
1. `entity-compiler/` — servicio CLI y REST que transforma archivos de entidades POS a XML y los envía a Enactor (**sistema observado; fuera de alcance e invariante**).
2. `pos-entity-monitor/` — backend Spring Boot 4.1 / Java 21 (92 clases en `src/main/java` y 48 clases de test con **323 métodos `@Test`**; nota: el prompt original menciona 174 tests de un corte previo, hoy la suite cuenta con 323 tests en el monitor + 20 en `entity-compiler`).
3. `pos-entity-monitor-ui/` — frontend React 19 / TypeScript / Vite / Redux Toolkit (**256 tests** en 36 archivos Vitest).

Ver `proposal.md` para la motivación del cambio. Este documento define la **convención de nombres objetivo**, las **decisiones técnicas** para ejecutar el renombrado mecánico sin alterar el comportamiento observable, y el **catálogo de decisiones pendientes de infraestructura** (variables de entorno, prefijos YAML de configuración y suscripciones de GCP Pub/Sub) que **NO** deben renombrarse en este cambio para no romper despliegues existentes.

## Goals / Non-Goals

**Goals:**
- Establecer una convención de nombres uniforme basada en **LiverFlow** (`liverflow-backend`, `liverflow-ui`, paquete base `org.poscompiler.liverflow`, clase principal `LiverFlowApplication`).
- Garantizar que las suites de pruebas existentes (323 `@Test` en `liverflow-backend`, 20 `@Test` en `entity-compiler`, 256 tests en `liverflow-ui`), incluyendo los 6 tests de fronteras arquitectónicas y los tests de "pin" con `Clock.fixed`, pasen sin modificar qué verifican.
- Documentar exhaustivamente todas las variables de entorno, propiedades de configuración y suscripciones de Pub/Sub que conservan su nombre actual como decisiones pendientes de infraestructura, detallando qué despliegues se romperían si se renombraran.

**Non-Goals:**
- Renombrar o modificar cualquier archivo, paquete, endpoint o configuración de `entity-compiler/`.
- Modificar nombres de colecciones o campos en MongoDB (`pipelineEvents`, `pipelineRuns`, `pipelineItems`).
- Modificar rutas o payloads de los contratos REST (`/api/pipeline/**`, `/actuator/health`, `PageResponse`, errores) o WebSocket (`/ws/pipeline` y sus 5 wire-formats).
- Renombrar variables de entorno (`MONITOR_*`, `VITE_*`, `ESTATE_MANAGER_HEALTH_*`, etc.), claves YAML `monitor.*` atadas por *relaxed binding*, o suscripciones de GCP Pub/Sub.

## Decisions

### 1. Convención de Nombres Propuesta (Before → After)

| Ámbito | Antes (`pos-entity-monitor*`) | Después (`LiverFlow`) | Justificación |
|---|---|---|---|
| **Nombre visible del monorepo** (`pom.xml` raíz `<name>`) | `SW IT Actions - POS Entity Compiler (Monorepo)` | `SW IT Actions - LiverFlow & POS Entity Compiler (Monorepo)` | Refleja ambos productos en el display name sin romper el `<parent>` (`artifactId`: `sw-it-actions-pos-entity-compiler`) del que hereda `entity-compiler/pom.xml`. |
| **Directorio y `artifactId` Maven del backend** | `pos-entity-monitor` | `liverflow-backend` | Distingue explícitamente el servicio backend de la UI (`liverflow-ui`) y sigue el estándar kebab-case de artefactos Maven. |
| **Fat-JAR del backend** | `pos-entity-monitor/target/pos-entity-monitor-0.1.0-SNAPSHOT.jar` | `liverflow-backend/target/liverflow-backend-0.1.0-SNAPSHOT.jar` | Derivado automáticamente del nuevo `<artifactId>liverflow-backend</artifactId>`. |
| **`<name>` y `<description>` en `liverflow-backend/pom.xml`** | `POS Entity Monitor` / `Monitoring service for POS Entity Compiler ...` | `LiverFlow Backend` / `LiverFlow — Pipeline monitoring and operations backend (Spring Boot 4.1, Java 21)` | Alineado con la identidad del producto. |
| **`<groupId>` y paquete base Java del backend** | `org.poscompiler.monitor` | `org.poscompiler.liverflow` | Mantiene la raíz corporativa del monorepo (`org.poscompiler`) compartida con el parent-pom y sustituye el subdominio `monitor` por `liverflow`. |
| **Subpaquetes Java (hexagonal)** | `org.poscompiler.monitor.{ingestion,probing,query,realtime,shared,pubsub,config,persistence}.*` | `org.poscompiler.liverflow.{ingestion,probing,query,realtime,shared,pubsub,config,persistence}.*` | Renombrado 1:1 de carpetas bajo `src/main/java` y `src/test/java` sin alterar la topología hexagonal. |
| **Clase `@SpringBootApplication` y su test** | `MonitorApplication` / `MonitorApplicationTests` | `LiverFlowApplication` / `LiverFlowApplicationTests` | Únicas dos clases en el repositorio cuyo identificador contiene `Monitor` como nombre propio del servicio. |
| **Directorio y `name` en `package.json` del frontend** | `pos-entity-monitor-ui` | `liverflow-ui` | Simétrico con `liverflow-backend`. |
| **Título HTML y meta description (`index.html`)** | `<title>POS Entity Monitor</title>` / `POS Entity Monitor — trazabilidad end-to-end de runs, items y eventos del pipeline` | `<title>LiverFlow</title>` / `LiverFlow — trazabilidad end-to-end e ingesta manual de entidades POS` | Título visible en la pestaña del navegador. |
| **Textos de marca en `AppShell.tsx`** | Badge `M` (`title="pos-entity-monitor"`), header `POS Entity` / `Compiler & Monitor`, footer `pos-entity-monitor-ui · trazabilidad end-to-end · solo lectura` | Badge `LF` (`title="LiverFlow"`), header `LiverFlow` / `Pipeline & Ingestion`, footer `liverflow-ui · trazabilidad end-to-end · solo lectura` | Actualiza el chrome global sin tocar navegación ni selectores de tests. |
| **Textos de marca en `HomePage.tsx`** | Eyebrow `POS Entity`, subtítulo card Monitoreo `pos-entity-monitor` | Eyebrow `LiverFlow`, subtítulo card Monitoreo `liverflow-backend` (card Ingesta Manual conserva `entity-compiler`) | Preserva `entity-compiler` en la tarjeta de ingesta manual porque es el sistema observado. |
| **Eyebrows en vistas (`RunsDashboard.tsx`, `EventsExplorer.tsx`)** | `monitor · pipeline` / `monitor · events` | `liverflow · pipeline` / `liverflow · events` | Consistencia visual en las vistas de monitoreo. |
| **Mensajes en `NotFound.tsx` y `apiSlice.ts`** | `La ruta solicitada no existe dentro del UI del monitor.` / `No se pudo contactar al monitor` | `La ruta solicitada no existe dentro de LiverFlow.` / `No se pudo contactar a LiverFlow Backend` | Ningún test de Vitest hace pin sobre el literal `"No se pudo contactar al monitor"`. |

**Alternativas consideradas:**
- *Paquete base `org.liverflow` vs `org.poscompiler.liverflow`*: Se eligió `org.poscompiler.liverflow` porque el parent-pom raíz tiene `<groupId>org.poscompiler</groupId>`; conservar el prefijo `org.poscompiler.*` mantiene coherencia en el árbol de artefactos Maven del monorepo sin tocar `entity-compiler`.
- *Renombrar el `<artifactId>` del `pom.xml` raíz*: Descartado porque `entity-compiler/pom.xml` declara `<parent><artifactId>sw-it-actions-pos-entity-compiler</artifactId></parent>` y `entity-compiler/` es un invariante que no debe tocarse. Solo se actualiza el `<name>` descriptivo y el `<module>liverflow-backend</module>` en el `pom.xml` raíz.

### 2. Preservación de las 6 Guardas Arquitectónicas (Pure-JDK Tests)

Los 6 tests de arquitectura en `src/test/java/org/poscompiler/liverflow/architecture/` no usan ArchUnit sino inspección directa de archivos (`Path.of("src/main/java/org/poscompiler/monitor/...")`) y expresiones regulares sobre statements `import`:
- `CoreNoFrameworkImportsTest` (5 rutas en `CORE_ROOTS`)
- `ApplicationFrameworkWhitelistTest` (3 rutas en `APPLICATION_ROOTS` + regex `FORBIDDEN_IMPORT`)
- `IngestionFeatureBoundaryTest` (`INGESTION_ROOT` + regex `FORBIDDEN_IMPORT`)
- `ProbingFeatureBoundaryTest` (`PROBING_ROOT` + regex `FORBIDDEN_IMPORT`)
- `QueryFeatureBoundaryTest` (`QUERY_ROOT` + regex `FORBIDDEN_IMPORT`)
- `RealtimeFeatureBoundaryTest` (`REALTIME_ROOT` + regex `FORBIDDEN_IMPORT`)

**Decisión:** Actualizar todas las constantes `Path.of(...)` de `org/poscompiler/monitor` a `org/poscompiler/liverflow` y los patrones regex de `org\.poscompiler\.monitor` a `org\.poscompiler\.liverflow`. Si una ruta quedara apuntando al directorio antiguo inexistente, el test fallaría inmediatamente (fail-closed), lo que garantiza que el renombrado del paquete sea verificado automáticamente por la propia suite.

### 3. Preservación de Prefijos YAML `monitor.*` junto con las Variables `MONITOR_*`

En `application.yml`, las propiedades internas del servicio están bajo el prefijo `monitor.*` (`monitor.api`, `monitor.ws`, `monitor.external-health`, `monitor.timestamps`, `monitor.pubsub`, `monitor.persistence.initialize-indexes`).

**Decisión:** Mantener intacto el prefijo `monitor.*` en `application.yml`, `@ConfigurationProperties(prefix = "monitor....")` y `@ConditionalOnProperty(prefix = "monitor.ws", ...)` durante este cambio, agrupándolo dentro de las decisiones pendientes de infraestructura.
**Por qué:**
1. Spring Boot *relaxed binding* enlaza automáticamente la variable de entorno `MONITOR_WS_ENABLED` a la propiedad `monitor.ws.enabled` sin necesidad de un placeholder explícito en `application.yml`. Si se cambiara el prefijo de `@ConfigurationProperties` / `@ConditionalOnProperty` a `liverflow.ws`, la variable de entorno `MONITOR_WS_ENABLED` dejaría de desactivar el WebSocket y el prober en producción, violando el invariante de variables de entorno y rompiendo `PipelineWsPropertiesTest` / `LiverFlowApplicationTests`.
2. Los escenarios normativos de `openspec/specs/pos-entity-monitor/spec.md` verifican explícitamente los paths de propiedad `monitor.pubsub.listeners.<name>.subscription-id` en los mensajes de error de arranque fail-fast.

### 4. Decisiones Pendientes de Infraestructura (NO renombrar en este cambio)

De acuerdo con los invariantes del cambio, las siguientes variables de entorno, suscripciones de GCP Pub/Sub y prefijos de configuración **NO se renombran**. La tabla siguiente documenta el inventario completo, el nombre futuro sugerido (si se decide migrar más adelante) y **qué despliegues o sistemas se romperían** si se cambiaran sin una migración coordinada:

| Variable / Recurso Actual | Componente | Nombre Futuro Sugerido (Pendiente) | Qué despliegues / sistemas se romperían si se cambia hoy |
|---|---|---|---|
| `MONITOR_API_CORS_ORIGINS` | `liverflow-backend` | `LIVERFLOW_API_CORS_ORIGINS` | **Despliegues Cloud Run / GKE / VMs y entornos locales**: Al cambiar el nombre, el backend caería al default `""` (CORS deshabilitado), bloqueando todas las llamadas HTTP y el handshake WebSocket desde el navegador (`liverflow-ui`) en dev/QA/prod. |
| `MONITOR_API_MAX_PAGE_SIZE` | `liverflow-backend` | `LIVERFLOW_API_MAX_PAGE_SIZE` | **Configuración de runtime en Cloud Run / GKE / ConfigMaps**: Se ignoraría cualquier override operativo del límite de paginación, volviendo silenciosamente al default `200`. |
| `MONITOR_API_DEFAULT_PAGE_SIZE` | `liverflow-backend` | `LIVERFLOW_API_DEFAULT_PAGE_SIZE` | **Configuración de runtime en Cloud Run / GKE / ConfigMaps**: Se ignoraría cualquier override del tamaño de página por defecto (`50`). |
| `MONITOR_WS_ENABLED` | `liverflow-backend` | `LIVERFLOW_WS_ENABLED` | **Kill-switch operativo en Cloud Run / GKE / VMs y Spring Relaxed Binding**: Si un operador tiene `MONITOR_WS_ENABLED=false` en un entorno para desactivar `/ws/pipeline` y el `ExternalHealthProber`, renombrarla reactivaría silenciosamente el WebSocket y los probes HTTP contra el Estate Manager (`default=true`). |
| Prefijos YAML `monitor.*` (`monitor.api`, `monitor.ws`, `monitor.external-health`, `monitor.timestamps`, `monitor.pubsub`, `monitor.persistence`) | `liverflow-backend` | `liverflow.*` | **Relaxed binding de `MONITOR_*`, overrides por `-Dmonitor.*` en CLI/systemd/Docker y tests de propiedades**: Rompería el enlace automático `MONITOR_WS_ENABLED` → `monitor.ws.enabled` y cualquier override pasado por línea de comandos (`--monitor.persistence.initialize-indexes=false`). |
| `GCS_UPLOAD_SUBSCRIPTION_ID` | `liverflow-backend` / GCP Pub/Sub | *(Mantener o coordinar con Infra)* | **Arranque del servicio (Fail-Fast) + Terraform / IAM de GCP**: Como no tiene default en `application.yml`, cambiar el nombre de la env var aborta el arranque de Spring Boot (`Could not resolve placeholder`). Cambiar el nombre de la suscripción en GCP requiere recrear el recurso en Terraform, reasignar permisos `roles/pubsub.subscriber` al service account y actualizar el binding al tópico de notificaciones del bucket GCS. |
| `ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID` | `liverflow-backend` / GCP Pub/Sub | *(Mantener o coordinar con Infra)* | **Arranque del servicio (Fail-Fast) + Terraform / IAM de GCP**: Aborta el arranque si la variable no está definida en el entorno de despliegue; renombrar la suscripción en GCP rompe el consumo de eventos del orquestador y requiere cambios en IaC. |
| `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID` | `liverflow-backend` / GCP Pub/Sub | *(Mantener o coordinar con Infra)* | **Arranque del servicio (Fail-Fast) + Terraform / IAM de GCP**: Aborta el arranque del contenedor/proceso; cambiar la suscripción en GCP dejaría sin consumir los eventos `REQUEST_PUBLISHED` o requeriría reprovisionar la suscripción dedicada en infra. |
| `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID` | `liverflow-backend` / GCP Pub/Sub | *(Mantener o coordinar con Infra)* | **Arranque del servicio (Fail-Fast) + Terraform / IAM de GCP**: Aborta el arranque del servicio; la suscripción sobre `comerciounificado.serviciosretail.monitor.messaging.resp` es administrada por infraestructura y cambiarla rompería el cierre del circuito request→response. |
| `GCP_PROJECT_ID` | `liverflow-backend` | *(Estándar GCP — mantener)* | **Arranque del servicio (Fail-Fast)**: Sin esta variable en Secret Manager / Deployment YAML / `.env`, el proceso muere al iniciar antes de abrir el puerto 8081. |
| `GOOGLE_APPLICATION_CREDENTIALS` | `liverflow-backend` (SDK GCP) | *(Estándar ADC de Google — NO cambiar nunca)* | **SDK oficial de Google Cloud (`CredentialsProvider`)**: Es la variable estándar de Application Default Credentials; renombrarla rompe la autenticación contra GCP Pub/Sub fuera de Workload Identity. |
| `MONGODB_URI` | `liverflow-backend` | *(Estándar — mantener)* | **Arranque del servicio (Fail-Fast en `MongoIndexInitializer`)**: Sin `MONGODB_URI` en el despliegue, Spring Boot aborta inmediatamente al no poder resolver el placeholder ni conectar a MongoDB. |
| `ESTATE_MANAGER_HEALTH_URL`, `ESTATE_MANAGER_HEALTH_INTERVAL_MS`, `ESTATE_MANAGER_HEALTH_TIMEOUT_MS` | `liverflow-backend` | *(Mantener — refieren al sistema externo Estate Manager)* | **Monitoreo de salud del Estate Manager en dev/QA/prod**: Si se renombran sin actualizar los manifiestos de despliegue, `ESTATE_MANAGER_HEALTH_URL` cae a `""` y el prober queda en estado `UNKNOWN` permanentemente (`skipped: no URL configured`). |
| `VITE_API_BASE_URL`, `VITE_POLLING_INTERVAL_MS`, `VITE_REALTIME_WS_URL`, `VITE_REALTIME_FALLBACK_THRESHOLD_MS`, `VITE_ENTITY_COMPILER_URL`, `VITE_ENTITY_COMPILER_AUTH_TOKEN` | `liverflow-ui` | *(Mantener)* | **Pipelines de build de Frontend (CI/CD, Dockerfiles estáticos, `.env` locales)**: Vite incrusta las variables `VITE_*` en tiempo de compilación (`npm run build`). Renombrarlas sin actualizar los pipelines de CI/CD haría que el bundle de producción caiga a `http://localhost:8081` / `http://localhost:8080` y omita el header `Authorization` hacia `entity-compiler` (causando errores `401`). |
| `API_ENACTOR_URL`, `API_AUTH`, `ENTITY_COMPILER_CORS_ORIGINS`, `ENTITY_COMPILER_AUTH_TOKEN`, `SERVER_PORT`, `APP_OUTPUT_DIR`, `APP_SCHEMA_DIR` | `entity-compiler` | *(Invariante — fuera de alcance)* | **Despliegues y ejecución CLI/REST de `entity-compiler`**: `entity-compiler` es el sistema observado y no forma parte de LiverFlow. |

## Risks / Trade-offs

- **[Riesgo] Rutas hardcodeadas en tests de arquitectura o specs de diseño** → **Mitigación**: Actualizar explícitamente las constantes `Path.of(...)` y regex en los 6 tests bajo `org.poscompiler.liverflow.architecture.*` y ejecutar `mvn clean package` + `rg` al final para confirmar cero referencias residuales fuera de las excepciones documentadas.
- **[Riesgo] Archivos ignorados por Git (`.gitignore`) en el directorio UI renombrado** → **Mitigación**: Actualizar `.gitignore` para cambiar `pos-entity-monitor-ui/node_modules/`, `pos-entity-monitor-ui/dist/` y `pos-entity-monitor-ui/.env` a `liverflow-ui/...` en el mismo paso en que se mueve el directorio.
- **[Riesgo] Nombre del directorio de especificación en OpenSpec (`openspec/specs/pos-entity-monitor` y `openspec/specs/pos-entity-monitor-ui`)** → **Mitigación**: En OpenSpec, las capacidades modificadas deben mantener su path en `specs/<capability-path>/spec.md` durante el cambio para que `openspec validate` pueda emparejar los deltas contra `openspec/specs/<capability-path>/spec.md`; el contenido interno de las especificaciones se actualiza para referenciar `liverflow-backend` y `liverflow-ui`.

## Migration Plan

1. **Módulo Maven y Directorio Backend**: Mover `pos-entity-monitor/` a `liverflow-backend/`, actualizar `pom.xml` raíz (`<module>liverflow-backend</module>` y `<name>`) y `liverflow-backend/pom.xml` (`groupId`, `artifactId`, `name`, `description`, `mainClass`).
2. **Paquetes y Clases Java**: Mover `src/{main,test}/java/org/poscompiler/monitor` a `src/{main,test}/java/org/poscompiler/liverflow`, renombrar `MonitorApplication` → `LiverFlowApplication` y `MonitorApplicationTests` → `LiverFlowApplicationTests`, y actualizar `package`/`import` + las 6 guardas arquitectónicas.
3. **Directorio y Branding Frontend**: Mover `pos-entity-monitor-ui/` a `liverflow-ui/`, actualizar `.gitignore`, `package.json`, `package-lock.json` y los textos visibles en `index.html`, `AppShell.tsx`, `HomePage.tsx`, `RunsDashboard.tsx`, `EventsExplorer.tsx`, `NotFound.tsx` y `apiSlice.ts`.
4. **Documentación y Specs**: Actualizar `AGENTS.md`, `liverflow-ui/README.md`, `liverflow-backend/REST_API_SMOKE.md`, comentarios en `.env.example`, y referencias en `openspec/specs/`.
5. **Verificación**: Ejecutar `mvn clean package` en la raíz, `npm test` y `npm run build` en `liverflow-ui/`, y verificar con `rg` que no queden referencias al nombre anterior fuera de las decisiones pendientes e historial de archivos.
