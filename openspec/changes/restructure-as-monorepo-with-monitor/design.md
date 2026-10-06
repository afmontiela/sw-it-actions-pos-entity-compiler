# Design

## Context

Hoy el repo es un único proyecto Spring Boot (ver `pom.xml` raíz y `AGENTS.md`): Boot 4.1 / Java 21, un fat-JAR producido por `spring-boot-maven-plugin` con `mainClass=org.poscompiler.Main`, y arranque dual CLI / REST. `.env`, `schema/`, `output/`, `lib/`, `examples/` están gitignored. No existe pipeline de CI; el único checkpoint es `mvn clean package`. Maven no está en PATH y se invoca con el binario bundleado de IntelliJ (`C:\Program Files\JetBrains\IntelliJ IDEA 2026.1\plugins\maven\lib\maven3\bin\mvn.cmd`). El Artifactory corporativo sirve algunos artefactos truncados y versiones pinneadas por debajo del latest (ver AGENTS.md). Ver `proposal.md` para el porqué del cambio.

## Goals / Non-Goals

**Goals:**
- Mover el proyecto actual a un módulo `entity-compiler` **sin tocar su código Java, su empaquetado observable ni sus tests**; sólo cambia `artifactId` y ubicación.
- Introducir un parent-pom `sw-it-actions-pos-entity-compiler` que centralice versión de Java, encoding, plugins comunes y herede de `spring-boot-starter-parent` 4.1 (misma versión que hoy).
- Alojar `pos-entity-monitor` como un módulo Spring Boot **vacío** (sólo `@SpringBootApplication` y `application.yml`) que arranca pero no implementa dominio, listo para construir sobre él en propuestas posteriores.
- Mantener build reproducible y verificable con un único `mvn clean package` desde la raíz.

**Non-Goals:**
- Modificar la lógica de negocio de las 5 pipelines de entidades, los namespaces XML, el posting a Enactor ni los códigos de error REST del compilador.
- Implementar cualquier funcionalidad del monitor: integración con GCP Pub/Sub, modelo de estado operativo, REST API de monitoreo, SPA, Redux, persistencia, autenticación. Todo eso se diseña y specifica en propuestas futuras.
- Introducir dependencias de dominio en `pos-entity-monitor` (cliente de Pub/Sub, drivers de BD, librerías de UI). Esta propuesta sólo añade `spring-boot-starter-web` (o `spring-boot-starter`) y nada más.
- Añadir Node, React, TypeScript, Redux o cualquier toolchain de frontend al monorepo.
- Añadir CI, pipelines de despliegue, Dockerfiles o Helm charts.
- Añadir autenticación/autorización.

## Decisions

### D1. Layout del monorepo

```
sw-it-actions-pos-entity-compiler/                 (parent-pom; packaging=pom)
├── pom.xml                                         (parent-pom; hereda de spring-boot-starter-parent 4.1)
├── AGENTS.md                                       (actualizado para reflejar el nuevo layout)
├── entity-compiler/                                (ex pos-entity-compiler, sin cambios de código)
│   ├── pom.xml                                     (packaging=jar; <parent> = parent-pom)
│   ├── src/
│   ├── schema/                                     (gitignored)
│   └── .env                                        (gitignored; sigue siendo requisito de arranque)
└── pos-entity-monitor/                             (módulo simple; packaging=jar)
    ├── pom.xml
    └── src/main/
        ├── java/.../monitor/MonitorApplication.java   (sólo @SpringBootApplication + main)
        └── resources/application.yml                   (server.port: 8081)
```

**Alternativa considerada:** `pos-entity-monitor` como pom-aggregator con sub-módulos `backend` y `frontend` desde ya. Rechazado para este alcance: no hay frontend ni funcionalidad backend que diseñar aún, y abrir sub-módulos vacíos añade ceremonia Maven sin beneficio. La subdivisión podrá introducirse en una propuesta futura si llega React/Redux.

### D2. Parent-pom hereda de Spring Boot vs. importa su BOM

El parent-pom **hereda de `spring-boot-starter-parent` 4.1** (como hoy el pom del compiler). Ambos módulos son Spring Boot y queremos aprovechar `spring-boot-maven-plugin` preconfigurado y el `dependencyManagement` completo. Si en el futuro algún módulo deja de ser Spring Boot, migraremos a BOM import en ese momento.

**Alternativa:** importar `spring-boot-dependencies` como BOM; da más flexibilidad pero perdemos la plantilla de `spring-boot-maven-plugin` por defecto, y hoy no hay un módulo no-Boot que lo justifique.

### D3. entity-compiler conserva su `groupId` y comportamiento

- `groupId`: se mantiene `org.poscompiler` (código y paquetes Java intactos).
- `artifactId`: cambia de `pos-entity-compiler` a `entity-compiler` (nombre del módulo).
- `version`: se mantiene `1.0.0`.
- `mainClass`: sigue siendo `org.poscompiler.Main` (configurado en `spring-boot-maven-plugin`).
- `.env`, `schema/`, `output/` siguen gitignored y en su misma relación relativa dentro de `entity-compiler/`.
- Los tests existentes (`ContextLoadsTest`, `ConversionRestControllerTest`, `XmlPosterTest`) **deben seguir pasando sin modificaciones**.
- `AGENTS.md` se mueve al root y se actualiza para reflejar la ruta nueva (`java -jar entity-compiler/target/entity-compiler-1.0.0.jar ...`) y mencionar `pos-entity-monitor` como "módulo esqueleto, pendiente de diseño".

### D4. pos-entity-monitor como esqueleto Spring Boot

- Un único módulo Maven, `packaging=jar`, hereda del parent-pom.
- `groupId` propuesto: `org.poscompiler.monitor` (consistente con el namespace del compiler, pero separado para dejar claro que son servicios distintos).
- `artifactId`: `pos-entity-monitor`.
- `version`: `0.1.0-SNAPSHOT` (nuevo servicio aún no estable).
- Dependencias: `spring-boot-starter-web` (para que haya un servidor HTTP arriba y validar arranque end-to-end con `/actuator/health` si se quiere) o `spring-boot-starter` a secas si preferimos **cero** endpoints. **Recomendación:** `spring-boot-starter-web` + `spring-boot-starter-actuator`, para poder confirmar vida con `GET /actuator/health` sin escribir código propio. No hay controllers de dominio; sólo lo que estos starters pre-registren.
- `mainClass`: `org.poscompiler.monitor.MonitorApplication` (configurado en `spring-boot-maven-plugin`).
- `application.yml` mínimo: `server.port: 8081` y, opcional, `management.endpoints.web.exposure.include: health`.
- Sin `.env` propio todavía: no se consume ninguna variable de entorno.
- Sin tests propios en esta propuesta más allá, opcionalmente, de un `ContextLoadsTest` trivial para validar que el contexto arranca (recomendable; es una red de seguridad barata).

### D5. Versionado y propagación

- Parent-pom `version=1.0.0`.
- `entity-compiler` mantiene `version=1.0.0` (heredada del parent o declarada explícitamente).
- `pos-entity-monitor` arranca en `version=0.1.0-SNAPSHOT` declarada explícitamente (no se hereda) para evolucionar servicios por separado.

## Risks / Trade-offs

- **[Riesgo] Mover `src/` a `entity-compiler/src/` rompe builds locales de desarrolladores con ramas abiertas.** → **Mitigación:** coordinar la fusión con el equipo, hacer el movimiento en un commit atómico que preserve `git log --follow`, actualizar `AGENTS.md` en el mismo PR.
- **[Riesgo] IntelliJ puede quedarse con el proyecto antiguo cacheado.** → **Mitigación:** documentar en `AGENTS.md` el "File → Invalidate Caches / Re-import POM raíz" tras pull del cambio.
- **[Riesgo] `springboot4-dotenv` puede buscar `.env` en el working directory del proceso, no en el del módulo.** Si se arranca el JAR del compiler desde la raíz del monorepo, podría no encontrar `entity-compiler/.env`. → **Mitigación:** documentar en `AGENTS.md` que el compiler debe arrancarse desde `entity-compiler/` o con `-Ddotenv.directory=entity-compiler` (o la propiedad equivalente que exponga `springboot4-dotenv`), y validar en la tarea de verificación.
- **[Trade-off] `pos-entity-monitor` ocupa espacio en el repo sin funcionalidad.** → Aceptado: el beneficio es que la próxima propuesta sólo tenga que añadir código, no reestructurar builds.
- **[Trade-off] Elegimos `spring-boot-starter-web` (+ actuator) en vez de `spring-boot-starter` a secas.** → Aceptado: añade peso al fat-JAR pero da `GET /actuator/health` gratis como señal de vida; se puede recortar en una propuesta futura si molesta.

## Migration Plan

1. **Preparación (sin impacto)**: crear estructura de directorios vacía (`entity-compiler/`, `pos-entity-monitor/`) y nuevo parent-pom; verificar en una rama que `mvn help:effective-pom -N` corre antes de mover código.
2. **Movimiento atómico del compiler**: en un único commit, mover `src/`, `.env.example`, `README.md` del compiler a `entity-compiler/`; renombrar `pom.xml` → `entity-compiler/pom.xml` con `<parent>` apuntando al nuevo parent; mover `AGENTS.md` al root y actualizarlo. Verificar con `mvn clean package` desde la raíz que los 3 tests siguen pasando.
3. **Añadir esqueleto de `pos-entity-monitor`**: crear `pos-entity-monitor/pom.xml`, `MonitorApplication`, `application.yml`. Verificar que `mvn -pl pos-entity-monitor -am clean package` genera el fat-JAR y que `java -jar pos-entity-monitor/target/pos-entity-monitor-0.1.0-SNAPSHOT.jar` arranca y responde a `GET /actuator/health` con `{"status":"UP"}`.
4. **Documentación**: actualizar `AGENTS.md` para reflejar nuevas rutas y mencionar explícitamente que `pos-entity-monitor` es un esqueleto a construir en propuestas posteriores.
5. **Rollback**: cada paso vive en su propio commit; revertir el commit del paso 2 restaura el repo al estado monolítico. El esqueleto del monitor puede eliminarse borrando su directorio y la entrada en `<modules>` del parent.

## Open Questions

- ¿Elegimos `spring-boot-starter-web` + `spring-boot-starter-actuator` (recomendado en D4 para tener `/actuator/health` como señal de vida) o nos quedamos con `spring-boot-starter` puro para minimizar la superficie del esqueleto? Decisión menor; no bloquea las specs y puede ajustarse en implementación sin cambiar tareas.
- ¿El groupId del monitor es `org.poscompiler.monitor` (propuesto) o algo diferente alineado con la convención corporativa (`com.<empresa>.pos.monitor`)? No afecta las specs; se resuelve en implementación consultando al equipo.
- Alcance, pila y arquitectura del futuro monitor (Pub/Sub, UI, persistencia). Se tratarán en una propuesta posterior; esta propuesta se cierra entregando sólo el cascarón.
