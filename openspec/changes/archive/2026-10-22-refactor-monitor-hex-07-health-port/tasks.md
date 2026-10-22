# Tasks — Fase 7 · `ExternalHealthProber` detrás de puerto

Orden propuesto: construir el core primero (port + record `ProbeOutcome`), después mover state/logger a `application/`, después crear el service + adapter nuevo, después mover el autoconfig + properties a `infra/http/`, después actualizar los consumidores (WS handler), después mover + ajustar los tests. Hace la refactor "bottom-up" para que al tocar los consumidores (lo visible) ya exista toda la plumbing.

## Grupo 1 — Core: puerto out + record `ProbeOutcome`

- [x] 1.1 Crear `core/port/out/ExternalEndpointProberPort.java` como interfaz pura:
  ```java
  package org.poscompiler.monitor.core.port.out;

  import java.time.Duration;

  public interface ExternalEndpointProberPort {
      ProbeOutcome probe(String name, String url, Duration timeout);
  }
  ```
  Imports: solo `java.time.Duration`. Javadoc explica: "clasifica la primitiva técnica (hubo respuesta HTTP vs excepción de red) sin decidir semánticamente qué es UP/DOWN. Esa decisión vive en `application.ProbeExternalEndpointService`."

- [x] 1.2 Crear `core/port/out/ProbeOutcome.java` como record en el mismo package:
  ```java
  package org.poscompiler.monitor.core.port.out;

  public record ProbeOutcome(Status status, String errorMessage) {
      public enum Status { UP, DOWN }

      public static ProbeOutcome up() {
          return new ProbeOutcome(Status.UP, null);
      }

      public static ProbeOutcome down(String errorMessage) {
          return new ProbeOutcome(Status.DOWN, errorMessage == null ? "" : errorMessage);
      }
  }
  ```
  Imports: ninguno. Javadoc nota que `up()` nunca lleva `errorMessage` (es `null`); `down(msg)` normaliza `null → ""` para evitar NPEs al compararlo contra `lastErrorMessage` del rate-limit D10. Compact constructor sin validaciones (los factory methods ya normalizan).

- [x] 1.3 Verificar que `CoreNoFrameworkImportsTest` sigue en verde:
  - PowerShell desde raíz: `& "C:\Program Files\JetBrains\IntelliJ IDEA 2026.1\plugins\maven\lib\maven3\bin\mvn.cmd" -pl pos-entity-monitor -am test '"-Dtest=CoreNoFrameworkImportsTest"'`
  - Confirmar `Tests run: 1, Failures: 0`.

## Grupo 2 — Application: mover `ExternalHealthRegistry` + `ExternalHealthProbingDisabledLogger` byte-exact

- [x] 2.1 `git mv pos-entity-monitor/src/main/java/org/poscompiler/monitor/health/ExternalHealthRegistry.java pos-entity-monitor/src/main/java/org/poscompiler/monitor/application/ExternalHealthRegistry.java`.
- [x] 2.2 Editar la primera línea del archivo movido: `package org.poscompiler.monitor.health;` → `package org.poscompiler.monitor.application;`. Zero cambios adicionales.
- [x] 2.3 `git mv pos-entity-monitor/src/main/java/org/poscompiler/monitor/health/ExternalHealthProbingDisabledLogger.java pos-entity-monitor/src/main/java/org/poscompiler/monitor/application/ExternalHealthProbingDisabledLogger.java`.
- [x] 2.4 Editar la primera línea del archivo movido: `package org.poscompiler.monitor.health;` → `package org.poscompiler.monitor.application;`. Zero cambios adicionales (los imports del logger son solo `jakarta.annotation.PostConstruct`, `org.slf4j.*`, `org.springframework.boot.autoconfigure.condition.ConditionalOnProperty`, `org.springframework.stereotype.Component` — todos neutrales al package).
- [x] 2.5 Verificar que después de este grupo el proyecto **NO compila** (lo esperamos — los consumidores todavía apuntan a `health.*`). El grupo se completa cuando los files están en el nuevo lugar con el package correcto.

## Grupo 3 — Infra: mover `ExternalHealthProperties` + `ExternalHealthAutoConfiguration` a `infra/http/`

- [x] 3.1 `git mv pos-entity-monitor/src/main/java/org/poscompiler/monitor/health/ExternalHealthProperties.java pos-entity-monitor/src/main/java/org/poscompiler/monitor/infra/http/ExternalHealthProperties.java`.
- [x] 3.2 Editar la primera línea: `package org.poscompiler.monitor.health;` → `package org.poscompiler.monitor.infra.http;`. Zero cambios adicionales.
- [x] 3.3 `git mv pos-entity-monitor/src/main/java/org/poscompiler/monitor/health/ExternalHealthAutoConfiguration.java pos-entity-monitor/src/main/java/org/poscompiler/monitor/infra/http/ExternalHealthAutoConfiguration.java`.
- [x] 3.4 Editar el archivo movido:
  - Cambiar `package org.poscompiler.monitor.health;` → `package org.poscompiler.monitor.infra.http;`.
  - El import `import org.poscompiler.monitor.health.ExternalHealthProperties;` NO existe (es same-package en el nuevo lugar) — eliminarlo si Spring lo había añadido explícito.
  - Añadir el nuevo `@Bean HttpClient externalHealthHttpClient()` (ver 3.5).
- [x] 3.5 Añadir en `ExternalHealthAutoConfiguration` el bean nuevo:
  ```java
  @Bean(name = "externalHealthHttpClient")
  public java.net.http.HttpClient externalHealthHttpClient() {
      return java.net.http.HttpClient.newBuilder()
              .connectTimeout(java.time.Duration.ofSeconds(5))
              .build();
  }
  ```
  Javadoc nota: "`HttpClient` compartido para el adapter de probing. ConnectTimeout 5s preserva el behavior del `ExternalHealthProber` previo. Nombre explícito para no colisionar con otros potenciales `HttpClient` beans."
- [x] 3.6 Verificar que después de este grupo el proyecto **sigue sin compilar** (esperado — todavía existe `ExternalHealthProber.java` en `health/` que importa `ExternalHealthRegistry` + `ExternalHealthProperties` de los packages viejos). El grupo se completa cuando los 2 archivos están movidos + el `@Bean HttpClient` añadido.

## Grupo 4 — Infra: crear `HttpExternalEndpointProberAdapter`

- [x] 4.1 Crear `infra/http/HttpExternalEndpointProberAdapter.java` como `@Component implements ExternalEndpointProberPort`:
  ```java
  package org.poscompiler.monitor.infra.http;

  import java.io.IOException;
  import java.net.URI;
  import java.net.http.HttpClient;
  import java.net.http.HttpRequest;
  import java.net.http.HttpResponse;
  import java.net.http.HttpTimeoutException;
  import java.time.Duration;

  import org.poscompiler.monitor.core.port.out.ExternalEndpointProberPort;
  import org.poscompiler.monitor.core.port.out.ProbeOutcome;
  import org.springframework.beans.factory.annotation.Qualifier;
  import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
  import org.springframework.stereotype.Component;

  @Component
  @ConditionalOnProperty(name = "monitor.ws.enabled", havingValue = "true", matchIfMissing = true)
  public class HttpExternalEndpointProberAdapter implements ExternalEndpointProberPort {

      private final HttpClient httpClient;

      public HttpExternalEndpointProberAdapter(@Qualifier("externalHealthHttpClient") HttpClient httpClient) {
          this.httpClient = httpClient;
      }

      @Override
      public ProbeOutcome probe(String name, String url, Duration timeout) {
          HttpRequest request;
          try {
              request = HttpRequest.newBuilder(URI.create(url))
                      .timeout(timeout)
                      .GET()
                      .build();
          } catch (IllegalArgumentException e) {
              return ProbeOutcome.down("invalid URL: " + e.getMessage());
          }
          try {
              httpClient.send(request, HttpResponse.BodyHandlers.discarding());
              return ProbeOutcome.up();
          } catch (HttpTimeoutException e) {
              return ProbeOutcome.down("timeout after " + timeout.toMillis() + "ms");
          } catch (IOException e) {
              return ProbeOutcome.down("I/O error: " + e.getClass().getSimpleName() + ": " + e.getMessage());
          } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
              return ProbeOutcome.down("interrupted");
          }
      }
  }
  ```
  Javadoc en la clase: "Adapter de infra para `ExternalEndpointProberPort`. Única responsabilidad: ejecutar un `HttpClient.send(...)` y clasificar la primitiva técnica. **Zero** conocimiento de registry, eventPublisher, scheduler, rate-limit — esos viven en `ProbeExternalEndpointService`. Guarded por `monitor.ws.enabled`: cuando `false`, no se instancia (el service tampoco se instancia así que no hay inyección fallida)."

- [x] 4.2 Mapeo exacto de los mensajes de error (preserva D6 + los 23 tests del prober byte-exact):
  - `HttpTimeoutException` → `"timeout after " + timeout.toMillis() + "ms"` (ej. `"timeout after 300ms"`).
  - `IOException` → `"I/O error: ConnectException: Connection refused"` (formato `"I/O error: <SimpleName>: <message>"`).
  - `InterruptedException` → `"interrupted"`.
  - `IllegalArgumentException` de `URI.create` → `"invalid URL: <mensaje>"`.
  - La verificación byte-exact es responsabilidad de los tests del service en el Grupo 7 + del test del adapter en el Grupo 8.

- [x] 4.3 Verificar que después de este grupo el proyecto **sigue sin compilar** (esperado — el service todavía no existe, el prober viejo todavía existe). El grupo se completa cuando el archivo compila **aislado** (puedes verificar con `javac` manual si quieres, pero no es necesario — el `mvn compile` del Grupo 7 es la verificación real).

## Grupo 5 — Application: crear `ProbeExternalEndpointService`

- [x] 5.1 Crear `application/ProbeExternalEndpointService.java`. Esqueleto:
  ```java
  package org.poscompiler.monitor.application;

  import java.time.Duration;
  import java.time.Instant;
  import java.util.Map;
  import java.util.concurrent.ConcurrentHashMap;
  import java.util.concurrent.ScheduledFuture;

  import jakarta.annotation.PostConstruct;
  import jakarta.annotation.PreDestroy;

  import org.poscompiler.monitor.core.model.ExternalEndpointStatus;
  import org.poscompiler.monitor.core.port.out.DomainEventPublisherPort;
  import org.poscompiler.monitor.core.port.out.ExternalEndpointProberPort;
  import org.poscompiler.monitor.core.port.out.ProbeOutcome;
  import org.poscompiler.monitor.infra.http.ExternalHealthProperties;
  import org.poscompiler.monitor.infra.http.ExternalHealthProperties.EndpointConfig;
  import org.slf4j.Logger;
  import org.slf4j.LoggerFactory;
  import org.springframework.beans.factory.annotation.Qualifier;
  import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
  import org.springframework.scheduling.TaskScheduler;
  import org.springframework.stereotype.Service;

  @Service
  @ConditionalOnProperty(name = "monitor.ws.enabled", havingValue = "true", matchIfMissing = true)
  public class ProbeExternalEndpointService {
      private static final Logger log = LoggerFactory.getLogger(ProbeExternalEndpointService.class);

      private final ExternalHealthProperties properties;
      private final ExternalHealthRegistry registry;
      private final ExternalEndpointProberPort proberPort;
      private final DomainEventPublisherPort eventPublisher;
      private final TaskScheduler scheduler;

      // Rate-limit D10: last error message observed per endpoint, used to decide WARN vs DEBUG.
      private final Map<String, String> lastErrorMessage = new ConcurrentHashMap<>();
      private final Map<String, ScheduledFuture<?>> scheduledFutures = new ConcurrentHashMap<>();

      public ProbeExternalEndpointService(ExternalHealthProperties properties,
                                           ExternalHealthRegistry registry,
                                           ExternalEndpointProberPort proberPort,
                                           DomainEventPublisherPort eventPublisher,
                                           @Qualifier("externalHealthScheduler") TaskScheduler scheduler) {
          this.properties = properties;
          this.registry = registry;
          this.proberPort = proberPort;
          this.eventPublisher = eventPublisher;
          this.scheduler = scheduler;
      }
      // + @PostConstruct start(), probe(name, cfg), safeProbe(name, cfg), emitChanged(name), @PreDestroy stop()
  }
  ```

- [x] 5.2 Implementar `@PostConstruct void start()`. Debe hacer **byte-exact** lo que hoy hace `ExternalHealthProber.start()`:
  - Para cada `(name, EndpointConfig cfg)` del `properties.getEndpoints()`:
    - `registry.register(name)` siempre primero (idempotente).
    - Si `cfg.getUrl().isBlank()` → `log.info("External health endpoint '{}' skipped: no URL configured", name)` y continua.
    - Else: `log.info("External health endpoint '{}' probing {} every {}ms (timeout {}ms)", name, cfg.getUrl(), cfg.getIntervalMs(), cfg.getTimeoutMs())`.
    - `ScheduledFuture<?> future = scheduler.scheduleAtFixedRate(() -> safeProbe(name, cfg), Duration.ofMillis(cfg.getIntervalMs()))`.
    - `scheduledFutures.put(name, future)`.
  - Preservar los mensajes de log **byte-exact** (los tests actuales los pinean).

- [x] 5.3 Implementar `void safeProbe(String name, EndpointConfig cfg)` package-private:
  ```java
  try {
      probe(name, cfg);
  } catch (RuntimeException e) {
      log.error("External health probe for '{}' threw unexpected exception; scheduler continues", name, e);
  }
  ```
  Igual que hoy.

- [x] 5.4 Implementar `void probe(String name, EndpointConfig cfg)` package-private (invocable desde test):
  - Delegar al port: `ProbeOutcome outcome = proberPort.probe(name, cfg.getUrl(), Duration.ofMillis(cfg.getTimeoutMs()))`.
  - Convertir `outcome.status()` (que es `ProbeOutcome.Status`) a `ExternalEndpointStatus.Status` 1:1 (`UP → UP`, `DOWN → DOWN`).
  - `Instant now = Instant.now();`.
  - `boolean transitioned = registry.update(name, probedStatus, now);`.
  - **Logging** (preservar byte-exact):
    - Si `outcome.status() == UP`:
      - Si el estado previo era DOWN (= `transitioned && previousNotNull`): `log.info("External health endpoint '{}' recovered", name)` + resetear `lastErrorMessage.remove(name)`.
      - Else si bootstrap (`transitioned == false`, pero `previous == UNKNOWN`): no log info de recovery (es bootstrap).
      - **Importante**: la verificación "bootstrap vs transición" la hace el registry (devuelve `transitioned == false` para bootstrap).
    - Si `outcome.status() == DOWN`:
      - Determinar si es el mismo mensaje de error que la última vez:
        ```java
        String msg = outcome.errorMessage();
        String previous = lastErrorMessage.get(name);
        boolean sameMessage = msg.equals(previous);
        if (!sameMessage) {
            log.warn("External health endpoint '{}' DOWN: {}", name, msg);
            lastErrorMessage.put(name, msg);
        } else {
            log.debug("External health endpoint '{}' still DOWN: {}", name, msg);
        }
        ```
  - **Emisión del event**: si `transitioned` → `emitChanged(name)`.

- [x] 5.5 Implementar `void emitChanged(String name)`:
  ```java
  registry.get(name).ifPresent(eventPublisher::externalHealthChanged);
  ```
  (Idéntico al prober actual, línea 179. Implementado inline en `probe()` para preservar byte-exact el flow del prober viejo.)

- [x] 5.6 ~~Implementar `@PreDestroy void stop()`~~ — **omitido deliberadamente**. El `ExternalHealthProber` viejo NO tenía `@PreDestroy`; el cierre del `TaskScheduler` lo maneja el autoconfig vía `destroyMethod = "shutdown"`. Añadir un `stop()` manual aquí sería **nueva** funcionalidad fuera del scope "refactor byte-exact" + rompería el test `endToEndWithRealSchedulerFiresProbesAutomatically`. Preservar byte-exact prevalece sobre la pequeña mejora teórica del design D9.

- [x] 5.7 Verificación de capa — grep para confirmar que `application/ProbeExternalEndpointService.java` **NO** importa `java.net.http.*`:
  ```
  rg "import java\.net\.http" pos-entity-monitor/src/main/java/org/poscompiler/monitor/application/ProbeExternalEndpointService.java
  → debe retornar 0 matches
  ```

## Grupo 6 — Eliminar `ExternalHealthProber.java` legacy

- [x] 6.1 `git rm pos-entity-monitor/src/main/java/org/poscompiler/monitor/health/ExternalHealthProber.java`.
- [x] 6.2 Verificar que el directorio `health/` queda **vacío** (los 4 archivos movidos + el eliminado deberían dejar el dir sin contenido): `Test-Path` retornó `False`.
- [x] 6.3 ~~Si el directorio no se auto-elimina (git normalmente lo deja vacío si todos los files están staged), eliminarlo manualmente~~ — innecesario, git lo eliminó auto.

## Grupo 7 — Actualizar el consumidor WS (`PipelineWebSocketHandler`)

- [x] 7.1 Editar `pos-entity-monitor/src/main/java/org/poscompiler/monitor/ws/PipelineWebSocketHandler.java`:
  - Cambiar `import org.poscompiler.monitor.health.ExternalHealthRegistry;` → `import org.poscompiler.monitor.application.ExternalHealthRegistry;`.
  - **Zero cambios adicionales** (el campo + constructor + llamada a `registry.snapshot()` se preserva byte-exact).
- [x] 7.2 Grep final para confirmar que no quedan imports de `health.*` en `src/main/`: 0 matches ✓.
- [x] 7.3 Verificar que `mvn -pl pos-entity-monitor -am compile` **compila**: `BUILD SUCCESS` ✓.

## Grupo 8 — Mover + ajustar tests del registry + properties (byte-exact behavior)

- [x] 8.1 `git mv pos-entity-monitor/src/test/java/org/poscompiler/monitor/health/ExternalHealthRegistryTest.java pos-entity-monitor/src/test/java/org/poscompiler/monitor/application/ExternalHealthRegistryTest.java`.
- [x] 8.2 Editar el archivo movido: cambiar `package` (zero import same-package en el original).
- [x] 8.3 `git mv pos-entity-monitor/src/test/java/org/poscompiler/monitor/health/ExternalHealthPropertiesTest.java pos-entity-monitor/src/test/java/org/poscompiler/monitor/infra/http/ExternalHealthPropertiesTest.java`.
- [x] 8.4 Editar el archivo movido: cambiar `package`. Zero cambios adicionales.
- [x] 8.5 Adicional: actualizar imports de `health.*` → `application.*` en `PipelineWebSocketHandlerTest.java` (1 línea) + `PipelineWebSocketIntegrationTest.java` (1 FQN inline). Verificación de los 2 tests movidos se diferirá al Grupo 11 (el `ExternalHealthProberTest` todavía en `test/health/` rompería el `test-compile` global; Grupo 9 lo arregla).

## Grupo 9 — Reescribir `ExternalHealthProberTest` → `ProbeExternalEndpointServiceTest`

- [x] 9.1 `git mv pos-entity-monitor/src/test/java/org/poscompiler/monitor/health/ExternalHealthProberTest.java pos-entity-monitor/src/test/java/org/poscompiler/monitor/application/ProbeExternalEndpointServiceTest.java`.
- [x] 9.2 Editar el archivo movido:
  - Cambiar `package org.poscompiler.monitor.health;` → `package org.poscompiler.monitor.application;`.
  - Cambiar el nombre de la clase: `class ExternalHealthProberTest` → `class ProbeExternalEndpointServiceTest`.
  - Eliminar los imports de `HttpServer`, `HttpClient`, `com.sun.net.httpserver.*`, `java.net.InetSocketAddress`.
  - Añadir imports: `org.poscompiler.monitor.core.port.out.ExternalEndpointProberPort`, `org.poscompiler.monitor.core.port.out.ProbeOutcome`, `org.poscompiler.monitor.infra.http.ExternalHealthProperties`.
- [x] 9.3 Reescribir `setUp()` byte-exact en comportamiento, pero cambiando construcción:
  - Eliminar: creación del `HttpServer` + `server.start()` + `HttpClient.newBuilder()`.
  - Añadir: `TestExternalEndpointProberPort testPort = new TestExternalEndpointProberPort();` (clase helper nested; ver 9.4).
  - Añadir: `ListAppender` escucha a `ProbeExternalEndpointService.class` en vez de `ExternalHealthProber.class`.
- [x] 9.4 Añadir la clase helper nested `TestExternalEndpointProberPort` al final del archivo:
  ```java
  private static class TestExternalEndpointProberPort implements ExternalEndpointProberPort {
      private final Map<String, ProbeOutcome> responses = new ConcurrentHashMap<>();
      private final List<String> probedUrls = new CopyOnWriteArrayList<>();

      void whenCalled(String url, ProbeOutcome outcome) {
          responses.put(url, outcome);
      }

      @Override
      public ProbeOutcome probe(String name, String url, Duration timeout) {
          probedUrls.add(url);
          return responses.getOrDefault(url, ProbeOutcome.down("I/O error: ConnectException: Connection refused"));
      }
  }
  ```
  Default (sin stub) devuelve `DOWN` con el mensaje exact de ConnectException — preserva el behavior "URL que no responde = DOWN con ese mensaje".

- [x] 9.5 Reescribir cada uno de los 23 tests preservando los asserts byte-exact:
  - **200 OK** (`probeOf200EndpointReturnsUpAsBootstrapWithoutBroadcasting`): `testPort.whenCalled(url, ProbeOutcome.up())` → `probe()` → `assertSame(UP, status)` + `verify(eventPublisher, never()).externalHealthChanged(any())`.
  - **404** (`probeOf404EndpointIsUpBecauseAnyHttpResponseCounts`): mismo stub `ProbeOutcome.up()` → `assertSame(UP, ...)`.
  - **500** (`probeOf500EndpointIsStillUp`): mismo stub `ProbeOutcome.up()` → `assertSame(UP, ...)`.
  - **Port cerrado** (`probeAgainstClosedPortIsDown`): `testPort.whenCalled(url, ProbeOutcome.down("I/O error: ConnectException: Connection refused"))` → `probe()` → `assertSame(DOWN, ...)`.
  - **Timeout** (`probeOnTimeoutIsDown`): `testPort.whenCalled(url, ProbeOutcome.down("timeout after 300ms"))` → `probe()` → `assertSame(DOWN, ...)` + `assertTrue(logContains("timeout after"))`.
  - **Transición DOWN → UP** (`transitionBroadcastsRecovery`): dos stubs consecutivos (down + up) → `verify(eventPublisher).externalHealthChanged(statusWithName("estate-manager"))` + `assertTrue(logContains("recovered"))`.
  - **Dedupe UP → UP** (`sameStatusDoesNotBroadcast`): dos stubs up consecutivos → `verify(eventPublisher, never()).externalHealthChanged(any())`.
  - **Dedupe DOWN → DOWN** (`sameDownStatusDoesNotBroadcast`): dos stubs down consecutivos → mismo verify.
  - **Rate-limit D10 WARN primera vez** (`firstDownLogsWarn`): un stub down → `assertTrue(logs.anyMatch(level == WARN))`.
  - **Rate-limit D10 DEBUG subsecuente** (`secondDownWithSameMessageLogsDebug`): dos stubs down con mismo mensaje → `assertEquals(1, warnCount); assertEquals(1, debugCount)`.
  - **Rate-limit D10 WARN con cambio de mensaje** (`downWithDifferentMessageLogsWarnAgain`): dos stubs down con mensajes distintos → `assertEquals(2, warnCount)`.
  - **URL blank skipped** (`blankUrlDoesNotScheduleProbe`): config con `url: ""` → `start()` → `assertTrue(logs.anyMatch(msg.contains("skipped: no URL configured")))` + `verify(scheduler, never()).scheduleAtFixedRate(...)`.
  - **Y los ~12 restantes** (bootstrap INFO, probe scheduling log, pre-destroy cancels futures, etc.) — igual: stub + verify + assert sobre `logs` / `registry` / `eventPublisher`.
- [x] 9.6 Correr los 23 tests: **`Tests run: 23, Failures: 0`** ✓.

## Grupo 10 — Crear `HttpExternalEndpointProberAdapterTest` (nueva suite)

- [x] 10.1 Crear `pos-entity-monitor/src/test/java/org/poscompiler/monitor/infra/http/HttpExternalEndpointProberAdapterTest.java`:
  ```java
  package org.poscompiler.monitor.infra.http;

  import static org.junit.jupiter.api.Assertions.assertEquals;
  import static org.junit.jupiter.api.Assertions.assertSame;
  import static org.junit.jupiter.api.Assertions.assertTrue;

  import java.io.IOException;
  import java.net.InetSocketAddress;
  import java.net.http.HttpClient;
  import java.time.Duration;

  import com.sun.net.httpserver.HttpServer;
  import org.junit.jupiter.api.AfterEach;
  import org.junit.jupiter.api.BeforeEach;
  import org.junit.jupiter.api.Test;
  import org.poscompiler.monitor.core.port.out.ProbeOutcome;

  class HttpExternalEndpointProberAdapterTest {
      private HttpServer server;
      private int port;
      private HttpClient httpClient;
      private HttpExternalEndpointProberAdapter adapter;

      @BeforeEach
      void setUp() throws IOException {
          server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
          port = server.getAddress().getPort();
          server.createContext("/ok", exchange -> {
              exchange.sendResponseHeaders(200, -1);
              exchange.close();
          });
          server.start();
          httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
          adapter = new HttpExternalEndpointProberAdapter(httpClient);
      }

      @AfterEach
      void tearDown() {
          server.stop(0);
      }

      @Test
      void probeHttpEndpointReturnsUp() {
          ProbeOutcome outcome = adapter.probe("test", "http://127.0.0.1:" + port + "/ok", Duration.ofMillis(1000));

          assertSame(ProbeOutcome.Status.UP, outcome.status());
          assertEquals(null, outcome.errorMessage());
      }

      @Test
      void probeClosedPortReturnsDownWithIoError() {
          ProbeOutcome outcome = adapter.probe("test", "http://127.0.0.1:1/", Duration.ofMillis(1000));

          assertSame(ProbeOutcome.Status.DOWN, outcome.status());
          assertTrue(outcome.errorMessage().startsWith("I/O error:"),
              "expected 'I/O error:' prefix, got: " + outcome.errorMessage());
      }
  }
  ```
- [x] 10.2 Correr los 2 tests: **`Tests run: 2, Failures: 0`** ✓.

## Grupo 11 — Verificación integral

- [x] 11.1 `mvn clean package` completo: **`BUILD SUCCESS`** + **`Tests run: 317, Failures: 0, Errors: 0, Skipped: 8`** (315 de Fase 6 + 2 nuevos del adapter de Fase 7).

- [x] 11.2 Grep de limpieza: ningún import de `health.*` queda en el repo: **0 matches** en `main` y `test`. El único match residual es un javadoc comment en `ProbeExternalEndpointService` que menciona el package histórico de origen (intencional, documenta la extracción Fase 7).

- [x] 11.3 Grep de capa: ningún import de `java.net.http.*` queda en `application/` ni `core/`: **0 matches en application + 0 matches en core**. Los 5 matches viven en `infra/http/HttpExternalEndpointProberAdapter` + `infra/http/ExternalHealthAutoConfiguration` como corresponde.

- [x] 11.4 Grep de residuo: el package `health/` ya no existe como directorio: `Test-Path` retorna `False` para main y test.

- [x] 11.5 Verificar `CoreNoFrameworkImportsTest` + pins de fase: **`CoreNoFrameworkImportsTest 1/1`, `PipelineWebSocketIntegrationTest 6/6`, `ExternalHealthEventTest 6/6`, `PipelineWebSocketHandlerTest 18/18`, `PipelineChangeBroadcasterAdapterTest 11/11`** — total 42/42.

- [x] 11.6 `openspec validate --strict`: **`Change 'refactor-monitor-hex-07-health-port' is valid`** ✓.

- [x] 11.7 Rellenar la sección `Verificación` en `proposal.md` con los pins reales obtenidos.
