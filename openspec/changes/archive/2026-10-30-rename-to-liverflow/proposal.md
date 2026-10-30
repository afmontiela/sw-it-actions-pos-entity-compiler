## Why

El proyecto de monitoreo y operación del pipeline de entidades POS nació con el nombre provisional `pos-entity-monitor` / `pos-entity-monitor-ui` derivado del servicio observado (`entity-compiler`). A medida que la plataforma consolidó capacidades propias (ingesta de eventos Pub/Sub, proyecciones en MongoDB, API REST de consulta, streaming WebSocket en tiempo real, sondeo de salud externa e ingesta manual desde la UI), el producto adoptó la identidad oficial **LiverFlow**.

Renombrar los módulos, paquetes Java, clases de entrada, textos visibles de la UI y documentación a **LiverFlow** alinea el código y las especificaciones con el nombre real del producto sin alterar ningún comportamiento observable, contrato de red, esquema de base de datos ni variable de entorno de infraestructura.

## What Changes

- **Módulo Maven de backend (`pos-entity-monitor` → `liverflow-backend`)**:
  - Renombrar el directorio del módulo de `pos-entity-monitor/` a `liverflow-backend/` y actualizar `<module>liverflow-backend</module>` en el `pom.xml` raíz.
  - Cambiar `<artifactId>` a `liverflow-backend`, `<groupId>` a `org.poscompiler.liverflow` y `<name>` a `LiverFlow Backend` (generando el fat-JAR `liverflow-backend/target/liverflow-backend-0.1.0-SNAPSHOT.jar`).
- **Paquetes y clases Java (`org.poscompiler.monitor` → `org.poscompiler.liverflow`)**:
  - Mover todos los paquetes bajo `org.poscompiler.monitor.*` (en `src/main/java` y `src/test/java`) a `org.poscompiler.liverflow.*`.
  - Renombrar la clase principal `MonitorApplication` a `LiverFlowApplication` y su test `MonitorApplicationTests` a `LiverFlowApplicationTests` (actualizando `<mainClass>` en `liverflow-backend/pom.xml`).
  - Actualizar las rutas de filesystem (`Path.of(...)`) y expresiones regulares (`FORBIDDEN_IMPORT`) de los 6 tests de fronteras arquitectónicas (`CoreNoFrameworkImportsTest`, `ApplicationFrameworkWhitelistTest`, `IngestionFeatureBoundaryTest`, `ProbingFeatureBoundaryTest`, `QueryFeatureBoundaryTest`, `RealtimeFeatureBoundaryTest`) al nuevo paquete `org.poscompiler.liverflow`.
- **Aplicación Frontend (`pos-entity-monitor-ui` → `liverflow-ui`)**:
  - Renombrar el directorio `pos-entity-monitor-ui/` a `liverflow-ui/`, actualizar `"name": "liverflow-ui"` en `package.json` / `package-lock.json` y actualizar las reglas de `.gitignore`.
  - Actualizar títulos, encabezados, badges y textos visibles en `index.html`, `AppShell.tsx`, `HomePage.tsx`, `RunsDashboard.tsx`, `EventsExplorer.tsx`, `NotFound.tsx` y `apiSlice.ts` para mostrar la marca **LiverFlow** (`liverflow-ui` / `liverflow-backend`).
- **Documentación y especificaciones OpenSpec**:
  - Actualizar `AGENTS.md`, `liverflow-ui/README.md`, `liverflow-backend/REST_API_SMOKE.md`, comentarios en `.env.example`, y las especificaciones de OpenSpec que referencian `pos-entity-monitor` o `pos-entity-monitor-ui`.
- **Invariantes estrictos (NO cambian)**:
  - `entity-compiler/` permanece intacto (es el sistema observado).
  - Esquema MongoDB intacto: nombres de colecciones (`pipelineEvents`, `pipelineRuns`, `pipelineItems`), índices y campos de documentos.
  - Contratos REST (`/api/pipeline/**`, `/actuator/health`, `PageResponse`, códigos y shapes de error) y WebSocket (`/ws/pipeline` y los 5 wire-formats) intactos.
  - Variables de entorno (incluyendo prefijos `MONITOR_*`, `VITE_*`, `ESTATE_MANAGER_HEALTH_*`, `ENTITY_COMPILER_*`), prefijos de propiedades `monitor.*` en `application.yml` y nombres de suscripciones de GCP Pub/Sub intactos (documentados en `design.md` como decisiones pendientes de infraestructura).

## Capabilities

### New Capabilities
<!-- Ninguna capacidad funcional nueva: es un renombrado mecánico sin cambio de comportamiento. -->

### Modified Capabilities
- `monorepo-build`: Actualizar la estructura de módulos del monorepo y rutas de artefactos de `pos-entity-monitor` a `liverflow-backend` y `pos-entity-monitor-ui` a `liverflow-ui`, preservando `entity-compiler` sin cambios.
- `pos-entity-monitor`: Actualizar las referencias normativas del módulo (`liverflow-backend`), artefacto JAR, paquete base Java (`org.poscompiler.liverflow`) y clase de arranque (`LiverFlowApplication`), manteniendo intactos los contratos REST/WS, colecciones Mongo, propiedades `monitor.*` y variables de entorno.
- `pos-entity-monitor-ui`: Actualizar las referencias normativas del directorio y paquete (`liverflow-ui`), textos visibles de marca (**LiverFlow**) y referencias al backend (`liverflow-backend`), manteniendo intactos rutas, comportamiento y variables `VITE_*`.

## Impact

- **Build & Packaging**: El módulo Maven pasa de `pos-entity-monitor` a `liverflow-backend` (`mvn -pl liverflow-backend -am clean package`) y el fat-JAR resultante cambia a `liverflow-backend/target/liverflow-backend-0.1.0-SNAPSHOT.jar`. El frontend pasa a ejecutarse desde `liverflow-ui/`.
- **Código Java**: Movimiento mecánico de 92 archivos en `src/main/java` y 48 archivos en `src/test/java` de `org.poscompiler.monitor` a `org.poscompiler.liverflow`, más renombrado de `MonitorApplication` y `MonitorApplicationTests`.
- **Código UI**: Renombrado del directorio a `liverflow-ui/` y actualización de strings de marca en componentes de layout y páginas sin alterar selectores ni aserciones funcionales de los 256 tests de Vitest.
- **Infraestructura y Despliegues**: Cero impacto en variables de entorno, suscripciones Pub/Sub, base de datos MongoDB ni contratos HTTP/WS; cualquier cambio de ruta de directorio o nombre de JAR en scripts de CI/CD locales se detalla en `design.md`.
