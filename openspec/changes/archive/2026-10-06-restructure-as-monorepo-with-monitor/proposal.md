# Proposal

## Why

Hoy el repositorio es un único JAR Spring Boot (`pos-entity-compiler`) que ingesta archivos (CSV/DAT/TXT) hacia Enactor. Pronto necesitaremos sumar un segundo microservicio (monitoreo de un sistema productivo externo), pero esa funcionalidad aún no está lo suficientemente definida para implementarse. Esta propuesta se enfoca sólo en **preparar el terreno**: convertir el repo en un monorepo Maven multi-módulo con un parent-pom y dejar listo un módulo esqueleto para el futuro monitor, sin tocar el comportamiento del compilador y sin implementar ninguna funcionalidad de monitoreo todavía.

## What Changes

- **BREAKING (build)**: Se reestructura el repo como monorepo Maven multi-módulo con `pom.xml` raíz (parent-pom) `sw-it-actions-pos-entity-compiler`. El pom actual deja de ser raíz.
- Nuevo módulo `entity-compiler`: contiene **tal cual** todo el código, `src/`, `schema/`, `.env`, tests y empaquetado del proyecto Spring Boot actual. **No cambia su comportamiento observable** (CLI con `-Dentity`, REST `/api/convert/{entity}`, salidas XML, posting a Enactor). Sólo cambia su ubicación en el árbol y su `artifactId` (`pos-entity-compiler` → `entity-compiler`); el fat-JAR sigue siendo ejecutable igual que hoy.
- Nuevo módulo `pos-entity-monitor` como **esqueleto Spring Boot vacío**: un único módulo (sin sub-módulos) con `packaging=jar`, una clase `@SpringBootApplication` con su `main`, un `application.yml` mínimo (puerto por defecto `8081`) y nada más. **No implementa nada de la futura funcionalidad de monitoreo** — se trata únicamente del cascarón sobre el que se construirá en una propuesta posterior.
- El parent-pom hereda de `spring-boot-starter-parent` 4.1 y centraliza versiones, properties (`java.version=21`, encoding) y plugins comunes.
- Los dos módulos se compilan, testean y empaquetan con un único `mvn clean package` desde la raíz.
- `entity-compiler` y `pos-entity-monitor` **no se comunican entre sí** y no comparten código ni dependencias en runtime.

## Capabilities

### New Capabilities
- `monorepo-build`: Estructura, convenciones y contrato de build del monorepo Maven multi-módulo (parent-pom `sw-it-actions-pos-entity-compiler`, módulos `entity-compiler` y `pos-entity-monitor`), incluyendo la garantía de que `pos-entity-monitor` arranca como esqueleto Spring Boot sin funcionalidad de dominio.

### Modified Capabilities
<!-- Ninguna. entity-compiler no cambia su comportamiento observable; su reubicación y renombrado de artifactId se cubren dentro de monorepo-build. No existen specs previas en el proyecto. -->

## Impact

- **Build / repo layout**: la raíz pasa a tener `pom.xml` de tipo `pom` (parent) y dos directorios de módulos (`entity-compiler/` y `pos-entity-monitor/`). El `pom.xml` actual se mueve a `entity-compiler/pom.xml` como `<packaging>jar</packaging>` con `<parent>` al parent-pom; el `<relativePath/>` al Spring Boot parent se desplaza al parent-pom.
- **Comando de build**: `mvn clean package` ahora se corre en la raíz y genera dos fat-JARs (`entity-compiler/target/entity-compiler-<v>.jar` y `pos-entity-monitor/target/pos-entity-monitor-<v>.jar`). Los invocadores del CLI del compiler deben actualizar la ruta al JAR (`java -jar entity-compiler/target/...`); los endpoints REST del compilador no cambian.
- **AGENTS.md**: necesita actualización para reflejar nuevas rutas de build/JAR y la existencia del módulo `pos-entity-monitor` como esqueleto a construir.
- **Dependencias nuevas** (sólo en `pos-entity-monitor`): únicamente `spring-boot-starter-web` (o `spring-boot-starter` si no se expone HTTP en el esqueleto) para que arranque como aplicación Spring Boot. Sin GCP Pub/Sub, sin Node, sin React.
- **Config**: nuevo `application.yml` en `pos-entity-monitor` con `server.port=8081`. No se introducen variables de entorno nuevas en esta propuesta; el `.env` del compilador (`API_ENACTOR_URL`, `API_AUTH`) permanece sin cambios y aplica sólo al módulo `entity-compiler`.
- **CI/IDE**: no hay CI hoy; IntelliJ reconocerá el multi-módulo al re-importar el pom raíz. Lombok sigue siendo `provided`.
- **Fuera de alcance (explícito, para propuestas futuras)**: toda la funcionalidad del monitor — integración con GCP Pub/Sub, modelo de estado operativo, REST API de monitoreo, SPA React/TypeScript/Redux, persistencia, autenticación de la UI, Dockerfiles y despliegue. Esta propuesta sólo entrega el cascarón vacío sobre el cual se diseñará todo lo anterior en changes posteriores.
