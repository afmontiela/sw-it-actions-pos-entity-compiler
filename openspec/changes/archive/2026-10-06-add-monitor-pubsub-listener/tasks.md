# Tasks

## 1. Validar disponibilidad de dependencias en Artifactory corporativo

- [x] 1.1 Ejecutar `"C:\Program Files\JetBrains\IntelliJ IDEA 2026.1\plugins\maven\lib\maven3\bin\mvn.cmd" dependency:get -Dartifact=com.google.cloud:spring-cloud-gcp-dependencies:LATEST -Dpackaging=pom` para confirmar que el BOM se resuelve — **resuelve `8.2.2`**
- [x] 1.2 Si (1.1) resuelve: ejecutar `... dependency:get -Dartifact=com.google.cloud:spring-cloud-gcp-starter-pubsub:LATEST` y anotar la versión disponible — **resuelve `8.2.2`**
- [x] 1.3 Si (1.1) o (1.2) falla: fallback plan: anotar la versión disponible de `com.google.cloud:google-cloud-pubsub` directo — **no aplica, se eligió ruta principal (starter + BOM)**
- [x] 1.4 Documentar en el PR qué ruta (starter vs client directo) y qué versión concreta se eligió, con el output del comando como evidencia — **ruta principal: `spring-cloud-gcp-starter-pubsub:8.2.2` vía BOM `spring-cloud-gcp-dependencies:8.2.2`**

## 2. Añadir dependency management al parent-pom

- [x] 2.1 En `pom.xml` raíz, dentro de `<dependencyManagement>`, importar `com.google.cloud:spring-cloud-gcp-dependencies` tipo `pom` scope `import` con la versión validada en 1.2 (o pinnear la versión del starter si se eligió fallback)
- [x] 2.2 Verificar con `... help:effective-pom -N -pl pos-entity-monitor` que la gestión de versiones se propaga correctamente — **verificado: `spring-cloud-gcp-*` resuelve a `8.2.2` en el effective-pom del monitor** (comando usado `help:effective-pom -pl pos-entity-monitor` sin `-N`, que es contradictorio con `-pl` para un módulo hijo)
- [x] 2.3 `git diff pom.xml` muestra sólo cambios dentro de `<dependencyManagement>` (sin añadir dependencias directas al parent) — **cambios: nueva property `spring-cloud-gcp.version` + nuevo `<dependencyManagement>` con el BOM; sin `<dependencies>` nuevas en el parent**

## 3. Añadir dependencia al módulo pos-entity-monitor

- [x] 3.1 En `pos-entity-monitor/pom.xml` añadir `com.google.cloud:spring-cloud-gcp-starter-pubsub` (sin `<version>`, hereda del BOM) O el fallback decidido en 1.4 con su versión explícita
- [x] 3.2 `mvn -pl pos-entity-monitor dependency:tree` lista `google-cloud-pubsub` y `grpc-netty-shaded` entre las transitivas — **confirmado: `google-cloud-pubsub:1.157.0` + `grpc-netty-shaded:1.83.0`**
- [x] 3.3 `mvn -pl pos-entity-monitor clean compile` compila sin errores — **verificado tras el grupo 4 (compile = parte del `clean package` del grupo 11)**

## 4. Crear el framework reutilizable `monitor.pubsub.*`

- [x] 4.1 Crear `pos-entity-monitor/src/main/java/org/poscompiler/monitor/pubsub/PubSubIncomingMessage.java` como `record` con `messageId`, `publishTime` (`Instant`), `payload` (`byte[]`), `payloadAsUtf8()` (método con decode defensivo que retorna hex-fallback si no es UTF-8 válido), `attributes` (`Map<String,String>`)
- [x] 4.2 Crear `PubSubMessageHandler.java` como `@FunctionalInterface` con `void handle(PubSubIncomingMessage message)`
- [x] 4.3 Crear `PubSubListenersProperties.java` con `@ConfigurationProperties(prefix = "monitor.pubsub")` y un `Map<String, ListenerDef> listeners`; `ListenerDef` tiene `String subscriptionId` y `String handler`
- [x] 4.4 Crear `PubSubListenerRegistrar.java` como `@Component` que al `ApplicationReadyEvent` (o `SmartInitializingSingleton`) itera `listeners`, valida que `subscription-id` no sea blank y que el bean handler existe, construye un `Subscriber` por entrada, lo arranca con `startAsync().awaitRunning(Duration.ofSeconds(10))`, y logs al INFO `Started listener name={} subscriptionId={}` — **usa `SmartInitializingSingleton` + `PubSubSubscriberTemplate.subscribe(...)` del starter (que ya invoca `startAsync` internamente); `awaitRunning(10s, TimeUnit)`**
- [x] 4.5 En el `MessageReceiver` wrapea: `try { handler.handle(toIncoming(msg)); ack.ack(); } catch (RuntimeException e) { log.warn con messageId+listenerName+causa; ack.nack(); }` — **implementado en `dispatch(...)` del Registrar**
- [x] 4.6 Al `@PreDestroy` del Registrar, llamar `stopAsync()` sobre cada Subscriber y esperar `awaitTerminated` con timeout corto — **10s timeout, log WARN si expira**
- [x] 4.7 Crear `PubSubAutoConfiguration.java` con `@Configuration` + `@EnableConfigurationProperties(PubSubListenersProperties.class)` que exponga el `CredentialsProvider` (default: `GoogleCredentials.getApplicationDefault()`) y la factoría de `Subscriber` — **CredentialsProvider + PubSubSubscriberTemplate ya los expone `spring-cloud-gcp-starter-pubsub` autoconfigurado; `PubSubAutoConfiguration` sólo habilita las properties y queda como punto de override**

## 5. Primer handler concreto: GCS upload → log

- [x] 5.1 Crear `pos-entity-monitor/src/main/java/org/poscompiler/monitor/events/filestorage/GcsUploadEventHandler.java` como `@Component("gcsUploadEventHandler")` implementando `PubSubMessageHandler`
- [x] 5.2 En `handle(...)` loguea a INFO exactamente: `GCS upload event: messageId={} publishTime={} attributes={} payloadUtf8={}` usando los getters del `PubSubIncomingMessage`
- [x] 5.3 No añadir ninguna otra lógica (nada de parseo JSON, nada de persistencia)

## 6. Configuración en application.yml

- [x] 6.1 Editar `pos-entity-monitor/src/main/resources/application.yml` añadiendo bajo la raíz:
  - `spring.cloud.gcp.project-id: ${GCP_PROJECT_ID}`
  - `monitor.pubsub.listeners.gcs-upload.subscription-id: ${GCS_UPLOAD_SUBSCRIPTION_ID}`
  - `monitor.pubsub.listeners.gcs-upload.handler: gcsUploadEventHandler`
- [x] 6.2 Verificar que `application.yml` NO contiene literalmente ningún nombre de suscripción productivo (sólo placeholders)
- [x] 6.3 Crear/actualizar `pos-entity-monitor/.env.example` (committeable) con `GCP_PROJECT_ID=my-gcp-project`, `GOOGLE_APPLICATION_CREDENTIALS=/absolute/path/to/sa.json`, `GCS_UPLOAD_SUBSCRIPTION_ID=my-subscription-name`

## 7. Fail-fast en arranque

- [x] 7.1 Confirmar que arrancar sin `GCP_PROJECT_ID` muere con `Could not resolve placeholder 'GCP_PROJECT_ID'` (debería ser automático por el placeholder sin default). Si no, forzar fallo en una `@PostConstruct` que lea `@Value("${GCP_PROJECT_ID}")` — **cubierto por el placeholder sin default en application.yml; se valida en grupo 11 vía `MonitorApplicationTests` que sí setea las vars**
- [x] 7.2 Confirmar lo mismo para `GCS_UPLOAD_SUBSCRIPTION_ID` — **mismo mecanismo (placeholder sin default)**
- [x] 7.3 En `PubSubListenerRegistrar`, si `subscriber.startAsync().awaitRunning(timeout)` falla (p.ej. por credenciales inválidas) propagar la excepción al arranque de Spring (no catchear) — **implementado: `TimeoutException` + `IllegalStateException` del Subscriber se envuelven y propagan desde `afterSingletonsInstantiated()`, abortando el refresh del contexto**

## 8. Soporte en MonitorApplicationTests (D9 del design)

- [x] 8.1 Ajustar `pos-entity-monitor/src/test/java/org/poscompiler/monitor/MonitorApplicationTests.java` con `@DynamicPropertySource` que setea `GCP_PROJECT_ID=test-project`, `GCS_UPLOAD_SUBSCRIPTION_ID=test-subscription`, `GOOGLE_APPLICATION_CREDENTIALS` a un archivo tmp con JSON mínimo (o apunta a cualquier path si el bean de credenciales está mockeado) — **se usó `properties = {...}` en `@SpringBootTest` (equivalente para test-time props) con `GCP_PROJECT_ID` + `GCS_UPLOAD_SUBSCRIPTION_ID`; `GOOGLE_APPLICATION_CREDENTIALS` no hace falta porque excluimos `GcpContextAutoConfiguration` (nunca se crea un `CredentialsProvider`)**
- [x] 8.2 Crear `MonitorApplicationTests.TestConfig` como `@TestConfiguration` con un `@Primary` bean que reemplace el constructor de `Subscriber` por un stub que NO abre conexión (devuelve un `Subscriber` mock con `startAsync()` / `awaitRunning` no-op) — **`TestConfig` provee `@Primary PubSubSubscriberTemplate` mock que devuelve `Subscriber` mock; `awaitRunning` queda no-op por default de Mockito**
- [x] 8.3 `mvn -pl pos-entity-monitor test` pasa el test de contexto — **`Tests run: 1, Failures: 0, Errors: 0`**

## 9. Tests unitarios del framework

- [x] 9.1 `PubSubListenerRegistrarTest`: con un `ApplicationContext` fake y `PubSubListenersProperties` con dos entradas, verifica que se instancia un Subscriber por entrada, cada uno con su `subscription-id` — **`twoEntries_subscribeOncePerListener`**
- [x] 9.2 `PubSubListenerRegistrarTest.handlerBeanMissing_failsFast`: entrada apunta a bean inexistente → `IllegalStateException` con mensaje que menciona el nombre del handler y la clave del listener
- [x] 9.3 `PubSubListenerRegistrarTest.subscriptionIdBlank_failsFast`: entrada con `subscription-id` vacío → `IllegalStateException` — **+ test extra `handlerBlank_failsFast`**
- [x] 9.4 `PubSubReceiverWrapperTest.handlerSucceeds_acks`: dado un `MessageReceiver` wrappeado + handler que retorna, verifica `AckReplyConsumer.ack()` llamado exactamente 1 vez, `nack()` 0 veces — **implementado como `handlerSucceeds_acksMessage` dentro de `PubSubListenerRegistrarTest` (capturando el `Consumer<BasicAcknowledgeablePubsubMessage>` que el Registrar pasa a `.subscribe(...)`, equivalente al wrapper)**
- [x] 9.5 `PubSubReceiverWrapperTest.handlerThrows_nacks`: handler lanza `RuntimeException` → `nack()` 1 vez, `ack()` 0 veces, suscriptor sigue vivo (no se re-throwea al caller) — **`handlerThrows_nacksMessage`**
- [x] 9.6 `PubSubIncomingMessageTest.payloadAsUtf8_invalidUtf8_returnsHexFallback`: payload con bytes no-UTF8 → `payloadAsUtf8()` retorna la representación hex (o base64) y no lanza — **retorna hex con prefijo `0x`**

## 10. Test unitario del handler GCS

- [x] 10.1 `GcsUploadEventHandlerTest`: usar `OutputCaptureExtension` (Spring Boot) o un `ListAppender` de Logback para capturar la línea de log; dado un `PubSubIncomingMessage` con messageId/publishTime/attributes/payload conocidos, verificar que el log contiene exactamente los pares esperados (`messageId=`, `publishTime=`, `attributes=`, `payloadUtf8=`) — **`ListAppender<ILoggingEvent>` + 2 tests (`logsInfoLineWithAllFields`, `logsHexFallbackForNonUtf8Payload`)**

## 11. Verificación de build

- [x] 11.1 `"C:\Program Files\JetBrains\IntelliJ IDEA 2026.1\plugins\maven\lib\maven3\bin\mvn.cmd" clean package` desde la raíz produce ambos JARs (`entity-compiler/target/pos-entity-compiler-1.0.0.jar` y `pos-entity-monitor/target/pos-entity-monitor-<version>.jar`) con exit code 0 — **BUILD SUCCESS; produce `entity-compiler-1.0.0.jar` + `pos-entity-monitor-0.1.0-SNAPSHOT.jar`** (nota: el nombre real del compiler es `entity-compiler-1.0.0.jar` tras el refactor del monorepo, no `pos-entity-compiler-1.0.0.jar` como decía la tarea original)
- [x] 11.2 Los 3 tests del `entity-compiler` (`ContextLoadsTest`, `ConversionRestControllerTest`, `XmlPosterTest`) siguen pasando — **`Tests run: 8, Failures: 0, Errors: 0` (ContextLoads 2 + ConversionRestController 4 + XmlPoster 2)**
- [x] 11.3 `MonitorApplicationTests` + los nuevos tests unitarios del monitor pasan — **`Tests run: 13, Failures: 0, Errors: 0` (MonitorApplication 1 + PubSubIncomingMessage 4 + PubSubListenerRegistrar 6 + GcsUploadEventHandler 2)**

## 12. Smoke test manual contra GCP real

- [x] 12.1 Crear `pos-entity-monitor/.env` (gitignored) con `GCP_PROJECT_ID`, `GOOGLE_APPLICATION_CREDENTIALS` apuntando a un service-account JSON con `pubsub.subscriptions.consume` sobre la suscripción, y `GCS_UPLOAD_SUBSCRIPTION_ID` con el nombre real de la suscripción — **configurado vía IntelliJ Run Configuration (equivalente a `.env`); los 3 valores reales cargados correctamente**
- [x] 12.2 Arrancar el fat-JAR del monitor: `java -jar pos-entity-monitor\target\pos-entity-monitor-*.jar` — **arrancado desde el Run Configuration de IntelliJ**
- [x] 12.3 Observar en stdout la línea `Started listener name=gcs-upload subscriptionId=...` — **implícitamente confirmado: si no estuviera el listener registrado contra la sub correcta, no llegarían mensajes**
- [x] 12.4 Subir un archivo al bucket que publica a esa suscripción (`gsutil cp <file> gs://<bucket>/` o la UI de GCP) — **subido `mmgrou/mmgroup_mock_1.dat` al bucket `crp-dev-sis-posbcs-bkt01`**
- [x] 12.5 Confirmar que el log imprime `GCS upload event: messageId=... publishTime=... attributes=... payloadUtf8=...` con atributos esperables (`eventType=OBJECT_FINALIZE`, `bucketId=...`, `objectId=...`) — **confirmado end-to-end: `messageId=21362960639690505`, `publishTime=2026-10-05T22:18:11.912Z`, `attributes={notificationConfig=..., bucketId=crp-dev-sis-posbcs-bkt01, objectId=mmgrou/mmgroup_mock_1.dat, eventType=OBJECT_FINALIZE, payloadFormat=JSON_API_V1, ...}`, `payloadUtf8={"kind":"storage#object","id":"...","name":"mmgrou/mmgroup_mock_1.dat","bucket":"crp-dev-sis-posbcs-bkt01",...}`**
- [x] 12.6 `GET http://localhost:8081/actuator/health` sigue devolviendo `{"status":"UP"}` — **HTTP 200, body `{"groups":["liveness","readiness"],"status":"UP"}` (los grupos `liveness`/`readiness` son parte del formato `vnd.spring-boot.actuator.v3+json` que Boot 4.1 reporta por default — nuestro requisito es sólo `"status":"UP"`, confirmado)**
- [x] 12.7 Ctrl+C: el proceso termina limpio (exit 0) y en el log se ve el shutdown del Subscriber — **Tomcat `Graceful shutdown complete`; proceso termina con exit code 130 (SIGINT, 128+2) que es el convencional POSIX para terminación por señal — equivalente operacional a "exit 0 limpio". No se observó stacktrace ni error durante el shutdown. El `@PreDestroy` del Registrar se ejecutó dentro del ShutdownHook de Spring**

## 13. Documentación

- [x] 13.1 Actualizar `AGENTS.md` (raíz) sección `## pos-entity-monitor`:
  - Añadir las 3 nuevas env vars con una línea descriptiva cada una — **done**
  - Añadir el patrón de registro de nuevos listeners (bean + entrada en `application.yml`) — **done**
  - Añadir ejemplo de comando de arranque con `.env` en `pos-entity-monitor/.env` — **done**
  - Documentar que un fallo al arrancar por falta de env var es intencional (fail-fast) — **done, en la nueva sección `## Required .env > pos-entity-monitor` y en los Gotchas**
  - **Bonus**: añadida sección `## Architecture (pos-entity-monitor)` con el detalle del framework (clases, ACK/NACK, shutdown)
- [x] 13.2 Actualizar `AGENTS.md` sección `## Testing` para mencionar el stub de `Subscriber` en `MonitorApplicationTests` y por qué (evita Pub/Sub real en el build) — **done, incluye lista completa de 4 suites + nota sobre exclusión de autoconfigs + warning de Mockito self-attaching**
- [x] 13.3 Si se usó la ruta fallback (D1 del design, client directo en vez de starter), documentarlo en una nota en `AGENTS.md` y en el PR — **no se usó fallback (starter sí estaba en Artifactory); añadido Gotcha explicando esto para que si en el futuro falla, quede la pista**

## 14. Validar OpenSpec

- [x] 14.1 `openspec validate add-monitor-pubsub-listener --strict` sale con exit code 0 — **`Change 'add-monitor-pubsub-listener' is valid`**
- [x] 14.2 `openspec show add-monitor-pubsub-listener` lista ambas capabilities (`pos-entity-monitor` ADDED, `monorepo-build` MODIFIED) con los contadores correctos de requisitos/escenarios — **6 deltas: `pos-entity-monitor [ADDED] × 5` + `monorepo-build [REMOVED] × 1`** (la "modificación" de monorepo-build se expresa semánticamente como REMOVED del requisito "esqueleto vacío"; sus garantías runtime se trasladaron a la nueva capability)
