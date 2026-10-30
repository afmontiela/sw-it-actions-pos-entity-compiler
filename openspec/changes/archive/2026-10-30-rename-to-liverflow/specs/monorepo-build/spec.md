# Spec Delta

## MODIFIED Requirements

### Requirement: El parent-pom declara los módulos del monorepo

El parent-pom SHALL declarar en su sección `<modules>` exactamente dos módulos: `entity-compiler` y `liverflow-backend`. Ambos SHALL ser módulos simples con `<packaging>jar</packaging>`; esta propuesta no introduce sub-módulos adicionales.

#### Scenario: Los módulos están registrados
- **WHEN** se lee la sección `<modules>` del parent-pom
- **THEN** contiene exactamente `entity-compiler` y `liverflow-backend`

#### Scenario: Ambos módulos son JARs ejecutables
- **WHEN** se inspeccionan `entity-compiler/pom.xml` y `liverflow-backend/pom.xml`
- **THEN** ambos tienen `<packaging>jar</packaging>`
- **AND** su `<parent>` apunta al parent-pom del monorepo

### Requirement: El build desde la raíz construye todos los módulos

Un `mvn clean package` ejecutado en la raíz del repositorio SHALL compilar, testear y empaquetar todos los módulos declarados, en el orden de dependencias correcto, sin requerir argumentos extra.

#### Scenario: Build limpio desde cero
- **WHEN** un desarrollador clona el repo y ejecuta `mvn clean package` en la raíz (con un `.env` válido para `entity-compiler`)
- **THEN** el comando termina con exit code 0
- **AND** existe el fat-JAR `entity-compiler/target/entity-compiler-<version>.jar`
- **AND** existe el fat-JAR `liverflow-backend/target/liverflow-backend-<version>.jar`

#### Scenario: Build selectivo de un solo módulo
- **WHEN** se ejecuta `mvn -pl entity-compiler -am clean package` en la raíz
- **THEN** sólo `entity-compiler` se empaqueta
- **AND** `liverflow-backend` no genera artefactos

### Requirement: entity-compiler y liverflow-backend son independientes en runtime

Los módulos `entity-compiler` y `liverflow-backend` SHALL ser desplegables, arrancables y testeables de forma independiente. Ninguno de los dos SHALL declarar al otro como dependencia Maven, ni compartir beans de Spring, ni compartir configuración en tiempo de ejecución.

#### Scenario: Ningún módulo depende del otro
- **WHEN** se inspeccionan los `<dependencies>` de `entity-compiler/pom.xml` y `liverflow-backend/pom.xml`
- **THEN** ninguno declara al otro módulo del monorepo como dependencia

#### Scenario: Arranque independiente
- **WHEN** se arranca sólo el fat-JAR de `liverflow-backend` sin tener `entity-compiler` corriendo (y viceversa)
- **THEN** el servicio arranca y se mantiene en ejecución normalmente
