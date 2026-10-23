# Spec Delta

## REMOVED Requirements

### Requirement: pos-entity-monitor existe como esqueleto Spring Boot vacío

**Reason**: Al introducirse la capability `pos-entity-monitor` con sus primeros listeners de Pub/Sub, el módulo deja de ser un esqueleto sin dependencias de dominio. Las cláusulas "sólo contiene @SpringBootApplication", "SHALL NO declarar dependencias de dominio" y "SHALL NO contener lógica funcional de monitoreo" dejan de ser verdad. Mantener la restricción bloquearía todas las fases posteriores del monitor.

**Migration**: Las garantías de nivel runtime del módulo (arranca como aplicación Spring Boot válida con `@SpringBootApplication` y responde a `/actuator/health`) se trasladan a la nueva capability `pos-entity-monitor` como parte del requisito de arranque con configuración válida. Las garantías de nivel build del módulo (packaging=jar, parent=parent-pom, declarado en `<modules>`) ya están cubiertas por los demás requisitos de `monorepo-build` ("El parent-pom declara los módulos del monorepo", "El build desde la raíz construye todos los módulos", "entity-compiler y pos-entity-monitor son independientes en runtime"), que permanecen sin cambios.
