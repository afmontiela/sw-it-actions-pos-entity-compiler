# Tasks — `rename-to-liverflow`

## 1. Renombrado del Módulo Maven Backend y Paquetes Java (`liverflow-backend`)

- [x] 1.1 Mover el directorio `pos-entity-monitor/` a `liverflow-backend/` y actualizar el `<modules>` (`<module>liverflow-backend</module>`) y `<name>` en el `pom.xml` raíz, verificando que `liverflow-backend/pom.xml` existe en la nueva ruta y `entity-compiler/` permanece intacto.
- [x] 1.2 Actualizar `liverflow-backend/pom.xml` con `<groupId>org.poscompiler.liverflow</groupId>`, `<artifactId>liverflow-backend</artifactId>`, `<name>LiverFlow Backend</name>`, `<description>` y `<mainClass>org.poscompiler.liverflow.LiverFlowApplication</mainClass>`, verificando la validez del POM con `mvn -pl liverflow-backend help:effective-pom`.
- [x] 1.3 Mover el árbol de paquetes Java en `liverflow-backend/src/main/java/org/poscompiler/monitor` y `liverflow-backend/src/test/java/org/poscompiler/monitor` a `org/poscompiler/liverflow`, actualizar todas las declaraciones `package` e `import` de `org.poscompiler.monitor` a `org.poscompiler.liverflow`, y renombrar `MonitorApplication.java` → `LiverFlowApplication.java` y `MonitorApplicationTests.java` → `LiverFlowApplicationTests.java`, verificando que no queden archivos bajo `org/poscompiler/monitor`.
- [x] 1.4 Actualizar las rutas `Path.of("src/main/java/org/poscompiler/liverflow/...")`, constantes regex `FORBIDDEN_IMPORT` y Javadocs en los 6 tests de arquitectura (`CoreNoFrameworkImportsTest`, `ApplicationFrameworkWhitelistTest`, `IngestionFeatureBoundaryTest`, `ProbingFeatureBoundaryTest`, `QueryFeatureBoundaryTest`, `RealtimeFeatureBoundaryTest`), y verificar que los 323 `@Test` del módulo pasan ejecutando `mvn -pl liverflow-backend -am clean test`.
- [x] 1.5 Actualizar la documentación propia del módulo backend (`liverflow-backend/.env.example`, `liverflow-backend/src/main/resources/application.yml` comentarios y `liverflow-backend/REST_API_SMOKE.md`) para reflejar `liverflow-backend` y `LiverFlow`, verificando con `rg "pos-entity-monitor" liverflow-backend/` que no queden menciones obsoletas.

## 2. Renombrado del Frontend y Branding UI (`liverflow-ui`)

- [x] 2.1 Mover el directorio `pos-entity-monitor-ui/` a `liverflow-ui/`, actualizar las reglas de `.gitignore` (`liverflow-ui/node_modules/`, `liverflow-ui/dist/`, `liverflow-ui/.env`) y cambiar `"name": "liverflow-ui"` en `liverflow-ui/package.json` y `liverflow-ui/package-lock.json`, verificando con `git status` que `node_modules` y `dist` siguen ignorados.
- [x] 2.2 Actualizar los títulos y textos visibles de marca en `liverflow-ui/index.html`, `src/components/layout/AppShell.tsx`, `src/app/HomePage.tsx` (preservando `entity-compiler` en la tarjeta de Ingesta Manual), `src/features/runs/RunsDashboard.tsx`, `src/features/events/EventsExplorer.tsx`, `src/components/layout/NotFound.tsx`, `src/api/apiSlice.ts` y comentarios internos en `src/`, verificando que los 256 tests de UI y el build de producción pasan con `npm test -- --run` y `npm run build` dentro de `liverflow-ui/`.
- [x] 2.3 Actualizar `liverflow-ui/README.md` y `liverflow-ui/.env.example` con el nombre `liverflow-ui`, `liverflow-backend` y **LiverFlow**, verificando con `rg "pos-entity-monitor" liverflow-ui/` que no queden referencias al nombre anterior.

## 3. Documentación del Monorepo y Especificaciones OpenSpec

- [x] 3.1 Actualizar `AGENTS.md` en la raíz del repositorio reemplazando las referencias a `pos-entity-monitor`, `pos-entity-monitor-ui`, `org.poscompiler.monitor` y `MonitorApplication` por `liverflow-backend`, `liverflow-ui`, `org.poscompiler.liverflow` y `LiverFlowApplication` (preservando `entity-compiler` y las variables de entorno / suscripciones invariantes), verificando con `rg "pos-entity-monitor|org\.poscompiler\.monitor|MonitorApplication" AGENTS.md`.
- [x] 3.2 Actualizar las referencias en `openspec/specs/` (`monorepo-build/spec.md`, `pos-entity-monitor/spec.md`, `pos-entity-monitor-ui/spec.md`, `entity-compiler/spec.md`) y `refactor-hexagonal-pos-entity-monitor.md` para reflejar el renombrado a `liverflow-backend` y `liverflow-ui`, verificando que `openspec validate --all` se ejecute sin errores.

## 4. Verificación Integral y Criterios de Aceptación

- [x] 4.1 Ejecutar `mvn clean package` desde la raíz del monorepo y verificar que tanto `entity-compiler/target/entity-compiler-1.0.0.jar` como `liverflow-backend/target/liverflow-backend-0.1.0-SNAPSHOT.jar` se construyen con exit code 0 y pasan todos los tests sin modificar qué verifican (incluyendo los tests con `Clock.fixed`).
- [x] 4.2 Ejecutar una búsqueda global (`rg "pos-entity-monitor|org\.poscompiler\.monitor|MonitorApplication"` excluyendo `openspec/changes/archive/` y `openspec/changes/rename-to-liverflow/`) para confirmar que no quedan referencias al nombre anterior fuera de las decisiones pendientes listadas en `design.md`.
