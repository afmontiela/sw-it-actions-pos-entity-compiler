# Design

## Context

El monorepo ya está en pie (ver `openspec/specs/monorepo-build/spec.md`). El módulo `pos-entity-monitor` hoy contiene sólo `MonitorApplication` (`@SpringBootApplication`), un `application.yml` con `server.port: 8081` + health del actuator, y un `MonitorApplicationTests` trivial. Dependencias actuales: `spring-boot-starter-web`, `spring-boot-starter-actuator`, `spring-boot-starter-test`. Sin `.env` propio. Boot 4.1 / Java 21. Maven bundleado de IntelliJ (`C:\Program Files\JetBrains\IntelliJ IDEA 2026.1\plugins\maven\lib\maven3\bin\mvn.cmd`); el Artifactory corporativo a veces no tiene las últimas versiones y a veces sirve artefactos truncados (ver `AGENTS.md`). El tópico y la suscripción de GCS Pub/Sub ya están creados fuera de este repo; esta propuesta sólo entrega el código consumidor. Ver `proposal.md` para el porqué.

## Goals / Non-Goals

**Goals:**
- Dejar en producción una abstracción `PubSubMessageHandler` + registro declarativo que cualquier fase futura del monitor pueda extender añadiendo un bean y una entrada en `application.yml`.
- Entregar el primer handler concreto que consume la suscripción de uploads GCS y lo loguea.
- Hacer que el monitor falle fast si falta configuración GCP, para evitar que arranque "sano" pero sin consumir mensajes.
- Mantener el build verde: `mvn clean package` desde raíz sigue funcionando, los tests del compiler no cambian, los del monitor pasan sin requerir Pub/Sub real.

**Non-Goals:**
- Interpretar el payload de GCS (bucket, nombre de archivo, event type, generation). El handler loguea el payload crudo; el parseo se abordará en otro change.
- Correlacionar el upload con alguna entidad del compiler (`user`, `store`, etc.) o disparar lógica downstream.
- Persistir eventos en base de datos.
- Exponer REST para la UI.
- Añadir React, UI, o cualquier frontend al monitor.
- Dockerfiles, pipelines CI, deployment a GCP, Workload Identity, Pub/Sub emulator en el repo.
- Métricas custom, tracing distribuido o export a Prometheus (actuator default basta por ahora).
- Dead-letter topics o políticas de reintento custom; se delega a la configuración server-side de la suscripción.

## Decisions

### D1. Cliente de Pub/Sub: `spring-cloud-gcp-starter-pubsub`

Añadir al módulo `pos-entity-monitor` la dependencia `com.google.cloud:spring-cloud-gcp-starter-pubsub`. Al parent-pom (`pom.xml` raíz) añadir un `<dependencyManagement>` que importe `com.google.cloud:spring-cloud-gcp-dependencies` como BOM, para que la versión quede alineada con Spring Boot 4.1 y para no pin-earla en el módulo.

Beneficios: expone `PubSubSubscriberTemplate` ya con bean, autoconfigura credenciales desde Application Default Credentials, soporta ACK/NACK por mensaje con `AckReplyConsumer`, y respeta `spring.cloud.gcp.project-id` como property.

**Alternativa**: `com.google.cloud:google-cloud-pubsub` directo. Más control, menos integración con Spring. Lo usaremos como **fallback** si el Artifactory corporativo no tiene `spring-cloud-gcp-starter-pubsub` disponible: en ese caso construimos `Subscriber` manualmente en una `@Configuration`, inyectamos `CredentialsProvider` que resuelva ADC, y gestionamos ACK/NACK con `MessageReceiver`. La API externa (`PubSubMessageHandler` + registro declarativo) no cambia.

**Validar en implementación**: `mvn dependency:get -Dartifact=com.google.cloud:spring-cloud-gcp-starter-pubsub:LATEST` contra el Artifactory antes de hardcodear la elección (ver tasks).

### D2. Credenciales: ADC vía `GOOGLE_APPLICATION_CREDENTIALS`

El SDK de Google (y `spring-cloud-gcp`) resuelven credenciales automáticamente usando Application Default Credentials. El patrón `GOOGLE_APPLICATION_CREDENTIALS=/path/to/sa.json` es la convención estándar y funciona idéntico en local (service-account JSON descargado) y en GCE/GKE (si la variable no está seteada, ADC cae a metadata server). No hace falta exponer esto como property propia; lo lee el SDK directo.

**Alternativa descartada**: una property `monitor.gcp.credentials-path` propia que pase el path al SDK. Añade código sin aportar valor sobre ADC. Si en el futuro necesitamos múltiples SAs (uno por entidad), podemos revisarlo entonces.

### D3. Shape del registro genérico: handler funcional + map declarativo

```java
@FunctionalInterface
public interface PubSubMessageHandler {
    void handle(PubSubIncomingMessage message);  // POJO con payload (byte[] + decoded String), attributes (Map), messageId, publishTime
}
```

`application.yml`:
```yaml
monitor:
  pubsub:
    listeners:
      gcs-upload:
        subscription-id: ${GCS_UPLOAD_SUBSCRIPTION_ID}
        handler: gcsUploadEventHandler
      # futuros: processed-notifications: {subscription-id: ..., handler: ...}
```

`@ConfigurationProperties("monitor.pubsub")` carga el map. Un `@Component` `PubSubListenerRegistrar` (implementando `SmartInitializingSingleton` o `ApplicationListener<ApplicationReadyEvent>`) itera el map al arrancar: por cada entrada resuelve el bean handler por nombre con `BeanFactory.getBean(handlerName, PubSubMessageHandler.class)`, construye un suscriptor sobre `subscription-id`, y lo arranca. Fallos de resolución (bean inexistente, subscription-id vacío) hacen fail-fast con `IllegalStateException` que detiene el arranque.

**Alternativas descartadas**:
- Clase abstracta `AbstractPubSubListener<T>` subclaseada por entidad: más código por listener, obliga a `extends`, dificulta tests, no gana nada sobre la interfaz funcional.
- Spring Integration + `PubSubInboundChannelAdapter`: idiomática para pipelines completos pero sobredimensionada para "recibir mensaje → invocar handler → ACK". Si en el futuro necesitamos pipelines de transformación por entidad podemos migrar.

### D4. ACK/NACK: contrato explícito del framework

El framework wrappea cada `MessageReceiver.receiveMessage(PubsubMessage, AckReplyConsumer)` así:

```java
try {
    handler.handle(toIncomingMessage(message));
    ackReplyConsumer.ack();
} catch (RuntimeException ex) {
    log.warn("Handler '{}' threw for messageId={}: {}", listenerName, message.getMessageId(), ex.toString(), ex);
    ackReplyConsumer.nack();
}
```

Esto garantiza:
- Un handler que termina normalmente → ACK → Pub/Sub no reintenta.
- Un handler que lanza → NACK → Pub/Sub reintenta según la política de la suscripción (ackDeadline, maxDeliveryAttempts, dead-letter si está configurado).
- El suscriptor NO muere por una excepción del handler; sólo esa entrega concreta queda NACK-eada.

No implementamos backoff ni dead-letter en código: queda delegado a la config server-side de la suscripción (que es donde debe vivir según la guía de Google).

### D5. Package layout dentro del módulo

```
pos-entity-monitor/src/main/java/org/poscompiler/monitor/
├── MonitorApplication.java                           (existente)
├── pubsub/                                           (framework reutilizable)
│   ├── PubSubMessageHandler.java                     (interfaz funcional)
│   ├── PubSubIncomingMessage.java                    (POJO: payload bytes + payload UTF-8 + attributes + messageId + publishTime)
│   ├── PubSubListenersProperties.java                (@ConfigurationProperties("monitor.pubsub"))
│   ├── PubSubListenerRegistrar.java                  (arranca un suscriptor por entrada)
│   └── PubSubAutoConfiguration.java                  (@Configuration @EnableConfigurationProperties)
└── events/
    └── filestorage/
        └── GcsUploadEventHandler.java                (bean: @Component("gcsUploadEventHandler"))
```

Separar `pubsub/` (reusable, no sabe de GCS) de `events/filestorage/` (concreto, no sabe de framework) deja claro qué pedacitos reutilizan las fases futuras y cuáles son específicos de GCS.

### D6. Logging: SLF4J INFO estructurado

El handler GCS loguea:
```java
log.info("GCS upload event: messageId={} publishTime={} attributes={} payloadUtf8={}",
    msg.messageId(), msg.publishTime(), msg.attributes(), msg.payloadAsUtf8());
```

Formato key=value para que sea scrapeable con `grep` o cualquier ingestor de logs. El framework añade por su cuenta un log INFO al arrancar cada suscriptor (`"Started listener name=gcs-upload subscriptionId=..."`), para que al leer stdout se vea qué listeners quedaron activos.

### D7. Fail-fast de configuración

Dos capas de validación al arrancar:

1. **Spring Property Placeholder**: `${GCP_PROJECT_ID}` en `application.yml` sin default. Si no está, Spring muere con `Could not resolve placeholder 'GCP_PROJECT_ID'`. Igual para `${GCS_UPLOAD_SUBSCRIPTION_ID}`. Esto captura olvidos típicos sin código custom.
2. **`PubSubListenerRegistrar`**: por cada entrada del registro, valida que `subscription-id` no sea blank y que el bean handler exista. Si falla, lanza `IllegalStateException` que impide `ApplicationReadyEvent` y hace que `java -jar` termine non-zero.

Credenciales GCP (JSON inexistente, SA sin permisos): el error llega cuando el `Subscriber` abre su primera conexión. Para que falle fast en el arranque y no en tiempo de primer mensaje, el `Registrar` dispara explícitamente `subscriber.startAsync().awaitRunning(timeout)` dentro del bootstrap. Si no logra pasar a RUNNING en, p.ej., 10s, aborta.

### D8. Tests: evitar Pub/Sub real en `MonitorApplicationTests`

Opciones consideradas:
- (a) Pub/Sub emulator (`gcloud beta emulators pubsub`) — requeriría dependencia del gcloud SDK en la máquina del dev, no está en el repo.
- (b) Testcontainers con `gcr.io/google.com/cloudsdktool/cloud-sdk:emulators` — añade Docker como dependencia del test; probablemente overkill para fase 1.
- (c) `@TestConfiguration` con `@Primary` mock del `PubSubSubscriberTemplate` / `SubscriberFactory` que no abre conexión + `@DynamicPropertySource` con valores dummy. Rápido, sin infra externa, suficiente para validar wiring y fail-fast.

**Elegido**: (c). Las pruebas de integración reales contra Pub/Sub quedan fuera de alcance de esta propuesta (son manuales en el sprint que entregue este change, usando credenciales de un ambiente dev de GCP).

### D9. Compatibilidad con el escenario actual de `MonitorApplicationTests`

Hoy ese test se levanta sin ninguna variable de entorno. Para que siga pasando, el test añade `@DynamicPropertySource` con:
- `GCP_PROJECT_ID=test-project`
- `GCS_UPLOAD_SUBSCRIPTION_ID=test-subscription`
- `GOOGLE_APPLICATION_CREDENTIALS` apuntando a un archivo tmp con JSON mínimo (o un mock bean de `CredentialsProvider` que retorne `NoCredentialsProvider`)

Y provee un `@TestConfiguration` que reemplaza el bean que construye `Subscriber` con un stub que no abre socket. Esto se documenta en el design y se materializa en la tarea correspondiente.

## Risks / Trade-offs

- **[Riesgo] `spring-cloud-gcp-starter-pubsub` no está en el Artifactory corporativo**. → **Mitigación**: tarea 1 valida con `mvn dependency:get`. Fallback a `google-cloud-pubsub` directo (D1); la API pública del framework no cambia.
- **[Riesgo] `spring-cloud-gcp-dependencies` BOM pin-eado a Boot 4.1 puede no existir aún en el Artifactory corporativo** (Boot 4.1 es reciente). → **Mitigación**: si no existe, pin-ear versión del starter directamente en el `dependencyManagement` del parent-pom con la última compatible con Boot 4.1 disponible, documentarlo en el design que se escriba al cerrar la tarea.
- **[Riesgo] El `MonitorApplicationTests` existente deja de pasar al introducir el fail-fast de env vars**. → **Mitigación**: D9 lo contempla; la tarea de D9 lo arregla en el mismo change.
- **[Riesgo] Credenciales GCP en el ambiente de dev**. Cada dev que corra el monitor en local necesita un service-account JSON con `pubsub.subscriptions.consume` sobre la suscripción. → **Mitigación**: documentar en `AGENTS.md` cómo obtenerlo (o cómo seguir sin él usando el emulador en un futuro change). No bloquea el build (los tests no requieren creds reales).
- **[Riesgo] Un handler lento bloquea su suscripción** (una entrega a la vez por hilo del executor del Subscriber). → **Mitigación**: el `Subscriber` de Google por default paraleliza con un ExecutorProvider configurable; dejamos los defaults y lo revisitamos sólo si vemos backlog en producción.
- **[Trade-off] Framework sin reintento propio**. Si Pub/Sub no tiene dead-letter configurado y el handler lanza siempre, el mensaje se reintenta indefinidamente. → Aceptado: la política correcta vive server-side; cuando configuremos dead-letters a nivel infra, el framework ya los respeta sin cambios.
- **[Trade-off] Sin métricas custom en esta fase**. Actuator da `/health` básico, no cuenta mensajes consumidos ni errores. → Aceptado: se añadirán en un change de observabilidad separado cuando haya un consumidor downstream (Grafana / Datadog / lo que elijamos).
- **[Trade-off] Nombres de suscripciones no versionados en el repo**. Los lee de env vars. → Aceptado: evita filtrar nombres de infra productiva en git y permite distintas subscriptions por ambiente sin tocar código.

## Migration Plan

1. **Preparación (sin impacto)**: validar disponibilidad de `spring-cloud-gcp-starter-pubsub` y su BOM en el Artifactory corporativo.
2. **Config central**: añadir `spring-cloud-gcp-dependencies` BOM al `<dependencyManagement>` del parent-pom. Verificar con `mvn help:effective-pom -N` que la versión resuelve.
3. **Framework reutilizable**: crear el paquete `pubsub/` con `PubSubMessageHandler`, `PubSubIncomingMessage`, `PubSubListenersProperties`, `PubSubListenerRegistrar`, `PubSubAutoConfiguration`. Tests unitarios con `Subscriber` mockeado que verifican el flujo ACK/NACK.
4. **Handler concreto GCS**: crear `events/filestorage/GcsUploadEventHandler`. Test unitario que valida el formato del log line (Mockito del logger o `OutputCaptureExtension`).
5. **Integración con el contexto**: ajustar `application.yml` con `monitor.pubsub.listeners.gcs-upload` y `spring.cloud.gcp.project-id`. Crear `.env.example`. Ajustar `MonitorApplicationTests` (D9) para que siga pasando.
6. **Smoke manual contra GCP real**: con credenciales de dev, arrancar el JAR, forzar una subida de archivo al bucket, confirmar que el log imprime el evento. Dejar evidencia (screenshot o log snippet) en el PR.
7. **Documentación**: actualizar `AGENTS.md` sección `pos-entity-monitor` con las nuevas env vars, el patrón de registro y los comandos de arranque.
8. **Rollback**: revertir el commit del change. El monitor vuelve a ser el esqueleto sin dependencias de dominio. Las variables de entorno quedan sin usar.

## Open Questions

- ¿Cuál es el nombre exacto de la suscripción productiva de GCS uploads? No afecta al código ni a los specs (se inyecta por env var); sólo afecta la documentación operativa de setup. Se resuelve al tomar la env var del equipo de infra en el momento del arranque.
- ¿Hay un ambiente de dev separado del productivo donde probar sin ensuciar métricas? Preferible — se asume que sí y queda explícito en el PR al momento del smoke test (si no lo hay, se usa un tópico/suscripción de staging creado para esto).
- ¿Convención corporativa para el `groupId` del service-account y los permisos IAM mínimos necesarios? Fuera de alcance de esta propuesta; se delega al equipo de infra el aprovisionamiento del SA y se documenta en el AGENTS cómo apuntarlo.
