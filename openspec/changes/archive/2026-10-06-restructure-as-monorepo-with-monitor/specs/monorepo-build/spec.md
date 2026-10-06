# Spec Delta

## Purpose

Define cómo se organiza y se construye el monorepo `sw-it-actions-pos-entity-compiler`: el parent-pom, los dos módulos que aloja (`entity-compiler` y `pos-entity-monitor`) y las garantías de build que un desarrollador o pipeline puede asumir al clonar el repo. Define cómo se organiza y se construye el monorepo `sw-it-actions-pos-entity-compiler`: el parent-pom, los dos módulos que aloja (`entity-compiler` y `pos-entity-monitor`) y las garantías de build (empaquetado, independencia runtime, preservación del comportamiento del compiler) que un desarrollador o pipeline puede asumir al clonar el repo. El comportamiento de dominio de cada módulo vive en su propia capability (`entity-compiler-*`, `pos-entity-monitor`).

## ADDED Requirements

### Requirement: Parent POM identifica al monorepo

El repositorio SHALL contener un `pom.xml` en la raíz con `<packaging>pom</packaging>` cuyo `artifactId` sea `sw-it-actions-pos-entity-compiler`. Este parent-pom SHALL heredar de `spring-boot-starter-parent` 4.1 y SHALL declarar `java.version=21` y `project.build.sourceEncoding=UTF-8` como propiedades heredables.

#### Scenario: El parent-pom existe en la raíz
- **WHEN** se inspecciona `pom.xml` en la raíz del repositorio
- **THEN** su `artifactId` es `sw-it-actions-pos-entity-compiler`
- **AND** su `packaging` es `pom`
- **AND** su `parent` apunta a `org.springframework.boot:spring-boot-starter-parent:4.1.0`

#### Scenario: Las propiedades comunes están centralizadas
- **WHEN** un módulo hijo no redeclara `java.version` ni `project.build.sourceEncoding`
- **THEN** hereda `java.version=21` y encoding `UTF-8` del parent-pom

### Requirement: El parent-pom declara los módulos del monorepo

El parent-pom SHALL declarar en su sección `<modules>` exactamente dos módulos: `entity-compiler` y `pos-entity-monitor`. Ambos SHALL ser módulos simples con `<packaging>jar</packaging>`; esta propuesta no introduce sub-módulos adicionales.

#### Scenario: Los módulos están registrados
- **WHEN** se lee la sección `<modules>` del parent-pom
- **THEN** contiene exactamente `entity-compiler` y `pos-entity-monitor`

#### Scenario: Ambos módulos son JARs ejecutables
- **WHEN** se inspeccionan `entity-compiler/pom.xml` y `pos-entity-monitor/pom.xml`
- **THEN** ambos tienen `<packaging>jar</packaging>`
- **AND** su `<parent>` apunta al parent-pom del monorepo

### Requirement: El build desde la raíz construye todos los módulos

Un `mvn clean package` ejecutado en la raíz del repositorio SHALL compilar, testear y empaquetar todos los módulos declarados, en el orden de dependencias correcto, sin requerir argumentos extra.

#### Scenario: Build limpio desde cero
- **WHEN** un desarrollador clona el repo y ejecuta `mvn clean package` en la raíz (con un `.env` válido para `entity-compiler`)
- **THEN** el comando termina con exit code 0
- **AND** existe el fat-JAR `entity-compiler/target/entity-compiler-<version>.jar`
- **AND** existe el fat-JAR `pos-entity-monitor/target/pos-entity-monitor-<version>.jar`

#### Scenario: Build selectivo de un solo módulo
- **WHEN** se ejecuta `mvn -pl entity-compiler -am clean package` en la raíz
- **THEN** sólo `entity-compiler` se empaqueta
- **AND** `pos-entity-monitor` no genera artefactos

### Requirement: entity-compiler conserva su comportamiento observable

El módulo `entity-compiler` SHALL preservar sin cambios observables el comportamiento del `pos-entity-compiler` original: el CLI (`-Dentity=user|store|exchangerate|commercialhierarchy|letters`), los endpoints REST (`GET /api/convert`, `POST /api/convert/{entity}`), los códigos de error (404/400/422/502), los XML generados, el posting a Enactor y la lectura de `.env` (`API_ENACTOR_URL`, `API_AUTH`). Sólo cambia su `artifactId` a `entity-compiler` y la ubicación de sus fuentes bajo `entity-compiler/`.

#### Scenario: CLI sigue funcionando desde el nuevo JAR
- **WHEN** se ejecuta `java -jar entity-compiler/target/entity-compiler-<version>.jar -Dentity=exchangerate <input> <xsd> <outputDir>` con un `.env` válido
- **THEN** produce el mismo XML de salida (byte-equivalente modulo timestamps del nombre de archivo) que el `pos-entity-compiler-<version>.jar` anterior sobre los mismos insumos

#### Scenario: REST API responde igual que antes
- **WHEN** el fat-JAR del nuevo `entity-compiler` arranca sin `-Dentity` y recibe `POST /api/convert/exchangerate` con un cuerpo `.dat` válido
- **THEN** responde HTTP 200 con `Content-Type: application/xml` y el mismo XML que el servicio anterior

#### Scenario: Fallos de arranque sin .env se preservan
- **WHEN** el nuevo `entity-compiler` se arranca sin `API_ENACTOR_URL` disponible
- **THEN** falla el arranque de Spring con `Could not resolve placeholder 'API_ENACTOR_URL'` (idéntico al comportamiento previo)

### Requirement: pos-entity-monitor existe como esqueleto Spring Boot vacío

El módulo `pos-entity-monitor` SHALL ser una aplicación Spring Boot 4.1 válida que **sólo contiene** una clase `@SpringBootApplication` con su `main`, un `application.yml` con el puerto por defecto, y los metadatos de Maven. SHALL NO declarar dependencias de dominio (sin Pub/Sub, sin cliente HTTP a otros servicios), SHALL NO exponer endpoints de dominio propios y SHALL NO contener lógica funcional de monitoreo. Su única garantía observable es que el proceso arranca y termina limpiamente.

#### Scenario: El fat-JAR arranca sin errores
- **WHEN** se ejecuta `java -jar pos-entity-monitor/target/pos-entity-monitor-<version>.jar` sin variables de entorno adicionales
- **THEN** Spring Boot inicializa el contexto correctamente
- **AND** el proceso queda escuchando en el puerto configurado (por defecto `8081`)
- **AND** termina con exit code 0 al enviarle SIGINT / Ctrl+C

#### Scenario: No expone endpoints de dominio
- **WHEN** se enumeran las rutas HTTP del servicio arrancado
- **THEN** no hay controllers de dominio registrados por este módulo (sólo las rutas que Spring Boot u otros starters pre-registren por defecto)

### Requirement: entity-compiler y pos-entity-monitor son independientes en runtime

Los módulos `entity-compiler` y `pos-entity-monitor` SHALL ser desplegables, arrancables y testeables de forma independiente. Ninguno de los dos SHALL declarar al otro como dependencia Maven, ni compartir beans de Spring, ni compartir configuración en tiempo de ejecución.

#### Scenario: Ningún módulo depende del otro
- **WHEN** se inspeccionan los `<dependencies>` de `entity-compiler/pom.xml` y `pos-entity-monitor/pom.xml`
- **THEN** ninguno declara al otro módulo del monorepo como dependencia

#### Scenario: Arranque independiente
- **WHEN** se arranca sólo el fat-JAR de `pos-entity-monitor` sin tener `entity-compiler` corriendo (y viceversa)
- **THEN** el servicio arranca y se mantiene en ejecución normalmente
