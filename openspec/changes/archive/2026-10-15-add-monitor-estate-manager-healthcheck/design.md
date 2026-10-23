# Design — add-monitor-estate-manager-healthcheck

## Context

El canal WebSocket `/ws/pipeline` del change `add-monitor-realtime-websocket` ya está en producción y funciona bien para notificar cambios de `pipelineRuns` y `pipelineItems` al UI. Este change extiende ese canal con un nuevo topic `external-health` que lleva señales de "este endpoint externo responde / dejó de responder". Toda la implementación backend se asienta sobre pilares que ya existen: `PipelineChangeBroadcaster`, `PipelineWebSocketHandler`, `PipelineChangeEvent`. En el frontend se replica el patrón de `realtimeSlice` + `useRealtimeInvalidation` para el nuevo state y hook.

El dominio es sencillo pero tiene varios matices operativos que motivan decisiones explícitas: qué cuenta como "arriba", cómo evitar inundar el log de WARN cuando un endpoint lleva horas caído, cómo mantener el UI funcional cuando el WS está caído, qué hacer con el estado "antes del primer probe", y cómo encajar un bloque nuevo en el `PipelineDiagram` existente sin romper el layout.

## Decisions

### D1 — Framework genérico de N endpoints desde el día uno, con una sola entrada seedeada

**Problema**: El operador quiere ver Estate Manager, pero el patrón se repite — mañana vamos a querer verificar otro API del partner, el servicio de identidad, un segundo Estate Manager (producción + QA en paralelo). Hacer una implementación ad-hoc para Estate Manager y después refactorizarla cuando aparezca el segundo caso es siempre más caro que diseñar el framework al principio con una sola entrada.

**Decisión**: Framework genérico con lista de endpoints bajo `monitor.external-health.endpoints.*` como `Map<String, ExternalEndpointConfig>` en `ExternalHealthProperties`. La única entrada en el `application.yml` comiteado es `estate-manager`, seedeada por 3 env vars opcionales (URL, interval, timeout). Añadir un nuevo endpoint requiere SOLO una entrada más en el YAML + 3 env vars adicionales.

**Alternativas evaluadas**:
- **Hardcode Estate Manager en `EstateManagerProber`**: menos código HOY, pero el refactor al 2º endpoint cuesta más (hay que extraer la abstracción retroactivamente y migrar tests). Rechazado.
- **Framework completamente dinámico con reload en runtime**: podríamos añadir/quitar endpoints vía API REST sin restart. Overkill — operación acepta restart para cambios de config; no hay demanda real. Rechazado.
- **Scheduled annotation con intervalos hardcoded**: `@Scheduled(fixedRate = 30000)` sobre un método por entrada. No permite config dinámica por endpoint ni intervalos distintos. Rechazado — usar `TaskScheduler` manual.

**Impacto**: El `.openspec.yaml` modificado + 1 clase de properties + 1 registry + 1 prober genérico. Para el segundo endpoint en el futuro, solo config.

### D2 — WS push sin REST paralelo; snapshot al suscribirse resuelve el "initial state"

**Problema**: Si solo hay WS push de transiciones (UP↔DOWN), un cliente que abre el UI en medio de un período estable no se entera del estado — espera hasta la próxima transición, que puede no venir nunca. La solución natural es un REST paralelo (`GET /api/pipeline/external-health`) para pintar el inicial + WS para refrescos.

**Decisión**: El servidor envía un **snapshot inmediato** al momento del `subscribe` ("hola, acá está el estado de todos los endpoints registrados"). Después, solo frames `external-health.changed` en cada transición. Esto cumple el "pintar el inicial" sin agregar superficie REST.

```
UI → {"type":"subscribe","topic":"external-health"}
WS ← {"type":"external-health.snapshot","endpoints":[{"name":"estate-manager","status":"UP","lastCheckedAt":"...","changedAt":"..."}]}
(... tiempo pasa ...)
WS ← {"type":"external-health.changed","name":"estate-manager","status":"DOWN","changedAt":"...","lastCheckedAt":"..."}
```

**Alternativas evaluadas**:
- **REST para inicial + WS para changes**: duplica superficie (nuevo endpoint `/api/pipeline/external-health`, nuevo controller, nuevo DTO, nuevo test de CORS), requiere coordinar racing (¿qué pasa si llega un `external-health.changed` entre el REST GET y el `subscribe` del WS?). Rechazado.
- **Solo frames `changed` + UI mantiene último conocido en localStorage**: dejar el UI en responsabilidad de recordar el estado entre sesiones. Fallo cuando el navegador se abre fresco. Rechazado.
- **Push cada N segundos aunque no haya cambio (heartbeat)**: resuelve el initial-state al costo de inundar el canal con no-eventos. Rechazado.

**Impacto**: El `PipelineWebSocketHandler` necesita, al aceptar `subscribe` para el topic `external-health`, consultar al `ExternalHealthRegistry` y enviar el snapshot DENTRO del mismo callback de `handleTextMessage`. Es un comportamiento ligeramente distinto de `runs`/`items` (que no envían snapshot — asumen que el cliente ya tiene datos vía REST), pero el patrón es simétrico (el servidor sabe el estado y lo manda al suscribirse).

### D3 — "UP" = cualquier respuesta HTTP; "DOWN" = cualquier excepción pre-respuesta

**Problema**: Estate Manager responde `404` al `GET /WebRestApi/` porque ese root no tiene handler. Si tratamos `404` como DOWN, el chip estará permanentemente rojo aunque el servidor esté sano. Si tratamos `5xx` como DOWN, no detectamos el caso real (el servidor está vivo pero mal configurado — igual el worker-messaging va a fallar).

**Decisión**: Cualquier status code HTTP (`100`-`599`) cuenta como `UP`. Solo cuentan como `DOWN`:
- `HttpTimeoutException` (no respondió en `timeout-ms`)
- `UnknownHostException` (DNS no resolvió)
- `ConnectException` (TCP rechazado)
- `SSLHandshakeException` (certificado inválido / TLS roto)
- Cualquier otra `IOException` que ocurra antes de recibir headers

Esto refleja la intención real del probe: **"¿el servidor está vivo y accesible desde esta máquina?"**. No es "¿Estate Manager está sano?" — eso lo mediría un probe que entiende el protocolo de negocio, que ya no es un ejercicio de health-check genérico.

**Alternativas evaluadas**:
- **Lista de status codes aceptados configurables** (p.ej. `accept-statuses: [200, 404]`): más expresivo, pero el valor agregado es marginal — el patrón "cualquier respuesta HTTP" cubre el 100% del caso real. YAGNI. Rechazado.
- **Solo 2xx**: estricto, pero marcaría permanentemente DOWN al Estate Manager. Falso negativo garantizado. Rechazado.
- **Solo 2xx y 3xx**: sigue sufriendo del `404` del root. Rechazado.

**Impacto**: La lógica del `probe` queda trivial: `try { client.send(...); return UP; } catch (IOException | InterruptedException e) { return DOWN; }`. Fácil de testear con un `HttpServer` local que responde statuses distintos.

### D4 — El nuevo nodo en el `PipelineDiagram` va después de `response` con edge dashed

**Problema**: El `PipelineDiagram` actual tiene 4 nodos horizontales (`gcs → orchestrator → parser → response`) que representan las 4 stages del pipeline Pub/Sub. Estate Manager no es una stage del pipeline — es un destino externo DESPUÉS de la stage `response`. Visualmente, meterlo "en línea" como un 5º nodo con flecha sólida sería engañoso (implicaría que forma parte del flujo de mensajes del monitor, cuando realmente es algo que `worker-messaging` consulta, no el monitor).

**Decisión**: Añadir el nodo "Estate Manager" **después** del nodo `response`, pero con un edge visualmente distinto (dashed `strokeDasharray: "5,5"`), con un ícono / sub-label que diga "destino externo", y con comportamiento visual gobernado por `status` en vez de por `state` (como las stages). El nodo NO reacciona a las métricas del pipeline (`gcs.state`, etc.) — es independiente.

```
┌─────┐    ┌──────────────┐    ┌────────┐    ┌──────────┐
│ GCS │──▶│ Orchestrator │──▶│ Parser │──▶│ Response │╌╌╌▶ ┌───────────────┐
└─────┘    └──────────────┘    └────────┘    └──────────┘    │ Estate Manager│
                                                              │   (UP|DOWN)   │
                                                              └───────────────┘
```

**Alternativas evaluadas**:
- **Nodo "flotante" en una esquina sin edge al diagrama**: no comunica la relación con `response` (que es el que depende de EM responder). Rechazado.
- **Reemplazar el nodo `response` con "Response ← Estate Manager" combinado**: pierde la distinción entre "respuesta llegó al tópico de GCP" (lo que el monitor sabe) vs "Estate Manager contestó HTTP" (lo que el prober mide). Son dos cosas diferentes. Rechazado.
- **Nodo encima o debajo del flujo, con línea perpendicular**: cambia el layout horizontal responsive. Rechazado.

**Impacto**: `PipelineDiagram.tsx` gana un 5º nodo condicional (solo si hay endpoints externos registrados) + 1 edge dashed. El layout horizontal usa el mismo `HORIZONTAL_SPACING` existente. Para el modo `narrow` (mobile) el nodo cae debajo del `response` siguiendo el patrón vertical existente.

### D5 — Scheduler engine: `TaskScheduler` manual (no `@Scheduled`), 1 schedule por endpoint

**Problema**: Spring provee dos primitivas: `@Scheduled(fixedRate = N)` (declarativo, pero el valor debe ser una constante o SpEL evaluado al arranque — no puede variar por endpoint), y `TaskScheduler` (imperativo, se programa en código). El segundo soporta un `interval-ms` distinto por entrada; el primero obliga a un intervalo compartido.

**Decisión**: Usar `TaskScheduler` (más específicamente, `ThreadPoolTaskScheduler`) y programar un `scheduleAtFixedRate(() -> probe(endpoint), interval)` por cada entrada activa en `ExternalHealthProber.afterSingletonsInstantiated()`. Un único thread pool compartido (default 2 threads, suficiente para N ≤ 10 endpoints con probes rápidos). Si un probe se cuelga (no debería porque hay timeout), el thread se bloquea pero el pool tiene otro.

**Alternativas evaluadas**:
- **1 `@Scheduled` por endpoint**: requiere generar métodos dinámicamente o declararlos a mano (lo que mataría el "framework genérico"). Rechazado.
- **Un solo `@Scheduled(fixedRate = 1000)` que itera sobre todas las entradas**: pierde granularidad del `interval-ms` por entrada. Rechazado.
- **Virtual threads (JDK 21)**: `Executors.newVirtualThreadPerTaskExecutor()` + loop con `Thread.sleep(interval)` por endpoint. Más idiomático en Java 21, pero introduce un patrón nuevo que no se usa en el resto del módulo. Para 1-10 endpoints, el beneficio es marginal. Rechazado por consistencia.

**Impacto**: 1 bean `ThreadPoolTaskScheduler` en `ExternalHealthProber` (o reutilizar el que Spring Boot ya provee autoconfigurado). Shutdown: `@PreDestroy` llama `scheduler.shutdown()` para cancelar probes pendientes.

### D6 — Cliente HTTP: `java.net.http.HttpClient` del JDK, sin dependencia nueva

**Problema**: Para hacer el `GET` necesitamos un cliente HTTP. Spring Boot 4.1 provee `RestClient` (reemplazo moderno de `RestTemplate`) y `WebClient` reactivo. Pero cualquier dependencia nueva de Spring es sospechosa — ya probamos los dolores del Artifactory corporativo con libs incompletas (`testcontainers-bom` 1.20.x, dependencias truncadas, etc.).

**Decisión**: Usar `java.net.http.HttpClient` nativo del JDK 21. Ya está disponible, es el mismo cliente que ya usamos en los tests de integración WebSocket (`HttpClient.newWebSocketBuilder()`), es sync (lo que se adecua al patrón "disparar probe en el scheduler, bloquear, retornar"), y no agrega dependencias ni superficie para que el Artifactory nos muerda.

**Alternativas evaluadas**:
- **`RestClient` de Spring Framework 6.2+**: idiomático de Spring, pero obliga a tirar de más bootstrap (`RestClient.Builder`) + manejar el `WebClient` que arrastra reactor-core transitivamente. Rechazado.
- **OkHttp (`com.squareup.okhttp3`)**: lib excelente pero nueva dependencia a verificar en Artifactory, cuyo valor agregado sobre `HttpClient` JDK es nulo para GET simples. Rechazado.
- **`RestTemplate`**: deprecated en Spring Framework 6, no vamos a introducirlo en código nuevo. Rechazado.

**Impacto**: 1 `HttpClient.Builder` statically en `ExternalHealthProber` (puede ser compartido, `HttpClient` es thread-safe). Timeouts se configuran por request vía `HttpRequest.Builder.timeout(Duration.ofMillis(timeoutMs))`. Testing con `com.sun.net.httpserver.HttpServer` del JDK (también nativo) para integration.

### D7 — Estado `UNKNOWN` inicial + no-transición en el primer probe

**Problema**: Un cliente que se conecta antes de que el primer probe se complete tiene que ver algo en el chip. Si marcamos `UNKNOWN` como "no está UP" y por lo tanto DOWN, mostramos un falso rojo al abrir la UI por primera vez. Si tratamos `UNKNOWN` como UP, mentimos (no sabemos).

**Decisión**: `UNKNOWN` es un valor explícito del enum (no un synonym de ninguno de los otros). Color gris neutral en el UI, con label "? sin datos". El primer probe resuelve `UNKNOWN → UP` o `UNKNOWN → DOWN` sin broadcastear un `external-health.changed` (porque no es una transición real — fue el bootstrap del estado). A partir del segundo probe, las transiciones reales (UP↔DOWN) sí emiten frame.

**Alternativas evaluadas**:
- **No existe `UNKNOWN`; arrancar en `DOWN` por defecto**: visualmente agresivo (chip rojo al arrancar aunque no haya pasado nada). Rechazado.
- **No existe `UNKNOWN`; arrancar en `UP` por defecto (optimista)**: miente al operador. Rechazado.
- **`UNKNOWN` que SÍ emite `changed` cuando se resuelve**: implica que la primera entrega del snapshot y la primera transición se solapan (snapshot envía `UNKNOWN`, 100ms después llega `changed` con `UP`). Añade complejidad racing-sensitive sin beneficio real. Rechazado.

**Impacto**: El enum `ExternalEndpointStatus.Status` tiene 3 valores. El UI mapea `UNKNOWN → gris + "sin datos"`. El `ExternalHealthRegistry.update(name, newStatus)` solo emite al broadcaster si `oldStatus != UNKNOWN && oldStatus != newStatus`.

### D8 — Dedupe de transiciones: solo emitir si cambió el status

**Problema**: Si Estate Manager está UP y hacemos un probe cada 30s, no queremos broadcastear un `external-health.changed` cada 30s. El UI no necesita saber "sigue arriba, sigue arriba" — solo le interesa saber cuando el estado se mueve.

**Decisión**: El `ExternalHealthRegistry.update(name, probedStatus)` compara el nuevo valor contra el previo. Solo si son distintos, (a) actualiza `changedAt`, (b) llama al broadcaster. Independientemente, (c) actualiza `lastCheckedAt` siempre (es info útil que viaja en el próximo snapshot). Esto es el equivalente in-memory del "write-then-notify" del change de realtime: solo emito si realmente hubo cambio observable.

**Alternativas evaluadas**:
- **Siempre emitir `external-health.changed`**: inunda el canal + hace que el UI tenga que dedupe en client-side. Rechazado.
- **Emitir cada N probes aunque no haya cambio ("heartbeat")**: útil si quisiéramos detectar que el prober backend está vivo (en vez de solo el externo), pero esa señal ya la provee el `connected` flag del `realtimeSlice`. Rechazado por redundante.

**Impacto**: Trivial — un `if (!newStatus.equals(oldStatus))` en el registry.

### D9 — No se soporta reload de config en runtime; cambio de endpoint = restart del monitor

**Problema**: Si se agrega un nuevo endpoint al YAML o se cambia la URL de uno existente, ¿el monitor lo detecta en caliente, o requiere restart?

**Decisión**: Requiere restart. El `ExternalHealthProber` lee la config al arranque, registra los schedulers, y nunca más vuelve a leer la config. Esto se alinea con el resto del módulo: los listeners de Pub/Sub, las propiedades del REST, las vars de Mongo — todo se lee una vez al arranque y requiere restart si cambia. Spring provee `@RefreshScope` para hacer reload, pero introducirlo en un módulo chico es overkill.

**Alternativas evaluadas**:
- **Reload automático con `@RefreshScope` + spring-cloud-starter-context**: añade una dependencia significativa (`spring-cloud-context`) para resolver un problema que no tenemos. Rechazado.
- **Endpoint admin manual (`POST /actuator/refresh-health`)**: mejor que lo anterior pero sigue siendo overkill. Rechazado.

**Impacto**: Nada que implementar. Documentar en AGENTS.md: "cambio de la lista de endpoints externos requiere restart del monitor".

### D10 — Rate limit de logs cuando un endpoint lleva horas DOWN

**Problema**: Si Estate Manager está caído durante una ventana de mantenimiento de 4 horas, con un probe cada 30s eso son 480 WARN en los logs — cada uno diciendo esencialmente lo mismo ("`timeout after 5000ms`"). Esto satura los logs y oculta otros errores reales.

**Decisión**: El log del probe emite WARN **solo en la transición UP→DOWN y en cada probe subsecuente que siga DOWN pero cuyo mensaje de excepción cambie**. Mientras el status permanezca DOWN con el mismo tipo de excepción, se emiten DEBUG en los subsecuentes. Esto reduce el ruido a 1 log por cambio de condición. Si en el futuro queremos un emisor más sofisticado (ej. "emit WARN 1 vez cada 10 minutos"), es un refactor localizado.

**Alternativas evaluadas**:
- **Siempre WARN**: inunda. Rechazado.
- **Nunca WARN, solo DEBUG**: operador no se entera por los logs. Rechazado — el UI es el canal principal, pero logs al menos deben marcar la caída inicial.
- **WARN 1 vez cada N probes consecutivos del mismo tipo**: lógica de "último WARN hace Xms", suma complejidad. Rechazado por YAGNI.

**Impacto**: El `ExternalHealthScheduledProbe` guarda el `last error message` y compara.

## Risks / Trade-offs

### R1 — Un endpoint externo mal configurado puede saturar sus propios logs al arranque

**Riesgo**: Si `ESTATE_MANAGER_HEALTH_URL=https://typo.example.com` (DNS no existe), el primer probe falla con `UnknownHostException`. Por D7 este no es transición (bootstrap), pero por D10 debe loguear como WARN la primera vez. OK — el operador ve 1 WARN al arranque, lo lee, corrige la URL, reinicia. **Mitigación**: ninguna extra necesaria.

### R2 — El `HttpClient` del JDK mantiene conexiones persistentes; si Estate Manager cambia su cert mid-flight, puede dar errores no capturados

**Riesgo**: El cliente HTTP mantiene un pool interno de conexiones. Si Estate Manager rota su cert durante el día, el próximo probe puede dar `SSLException` cuando la lib intenta reusar una conexión vieja. El SSL exception se captura como `IOException` y marca DOWN correctamente, pero el `last error message` del `ExternalHealthScheduledProbe` cambia y re-emite WARN — que es el comportamiento deseado. **Mitigación**: ninguna extra; D10 lo cubre.

### R3 — No es un health-check de negocio; un `404` puede ocultar un server mal configurado

**Riesgo**: Estate Manager puede estar respondiendo `404 Not Found` al root porque el deployment está roto a nivel aplicación aunque el server HTTP esté vivo. Nuestro probe marca `UP` y el chip del operador dice que todo está bien. **Trade-off aceptado**: para esta fase, el probe mide "¿el server está accesible?", no "¿Estate Manager puede procesar un mensaje?". Un health de negocio requeriría conocer un endpoint específico y autenticación, lo que convierte este framework en algo bastante más grande (y acoplado al partner). Documentado en el proposal como limitación conocida.

### R4 — Un cliente que abre el UI justo entre el probe y el broadcast puede ver el status "viejo"

**Riesgo**: Si en t=10.000 el probe detecta la transición UP→DOWN, el servidor broadcastea en t=10.050, y un cliente nuevo se suscribe en t=10.020, teóricamente el snapshot que reciba puede todavía mostrar UP (porque el registry no se actualizó aún en t=10.020). **Mitigación**: el `ExternalHealthRegistry.update()` es atómico (actualiza el valor antes de llamar al broadcaster). El snapshot y el broadcast consumen el mismo estado — si el cliente entra entre la actualización y el broadcast, su snapshot verá DOWN y nunca recibirá un `changed` para ese event (porque ya era parte del snapshot). Correcto.

### R5 — El fallback de UI al "último estado conocido" puede mostrar info stale sin aviso suficiente

**Riesgo**: Si el canal WS está caído por horas y Estate Manager pasó de UP a DOWN en el medio, el UI sigue mostrando "UP" (último conocido). El operador puede creer erróneamente que todo está bien. **Mitigación**: el chip pierde opacidad (60%) + el tooltip indica el tiempo desde la última verificación. El `RealtimeStatusChip` separado muestra "polling" o "reconectando" como señal paralela de "no confíes en los datos realtime". Es la mejor señal visual sin introducir alertas intrusivas (banner rojo global).

### R6 — El scheduler único puede atrasarse si N endpoints es grande o si los probes se cuelgan

**Riesgo**: Con 10 endpoints y timeout de 5s cada uno, el pool de 2 threads puede atrasarse. Un probe con timeout 5s que llega al deadline bloquea un thread durante 5s. **Mitigación**: ajustar `pool-size` en una propiedad `monitor.external-health.scheduler-pool-size` (default 2). Si hay N endpoints muy chatos, aumentar. Si solo hay 1 endpoint (hoy), 2 threads es más que suficiente.

### R7 — Si `MONITOR_WS_ENABLED=false` y el operador espera igual ver el health, se va a confundir

**Riesgo**: El coupling del prober al flag WS no es obvio. Un operador apagando el WS para hacer un rollback de ese feature puede esperar que el health siga funcionando. **Mitigación**: la línea de log al arranque es explícita (`External health probing DISABLED (MONITOR_WS_ENABLED=false)`) y documentada en AGENTS.md. Es un trade-off aceptado porque el prober sin WS no tiene transporte al UI — correrlo serviría solo para los logs del backend.

## Migration Plan

1. **Planificación** (este change): proposal + specs + design + tasks.
2. **Implementación backend**: añadir `ExternalHealthProperties`, `ExternalEndpointStatus`, `ExternalHealthRegistry`, `ExternalHealthProber`, extender `PipelineChangeEvent` + `PipelineChangeBroadcaster` + `PipelineWebSocketHandler` para el nuevo topic. Tests unitarios + integración con `com.sun.net.httpserver.HttpServer` local.
3. **Config y deployment**:
   - Añadir la entrada `monitor.external-health.endpoints.estate-manager` al `application.yml` comiteado.
   - Añadir `ESTATE_MANAGER_HEALTH_URL` + 2 opcionales al `.env.example` del monitor.
   - Documentar en el AGENTS.md raíz (sección "WebSocket / tiempo real" para el nuevo topic + nueva subsección "External health probing" para el prober backend).
4. **Implementación frontend**: `externalHealthSlice` + `useExternalHealthSubscription` + `ExternalHealthChip` + modificación del `PipelineDiagram` para el 5º nodo + edge dashed.
5. **Deploy del backend**: ninguna migración de datos. El change es puramente aditivo. Rollback = flipping `ESTATE_MANAGER_HEALTH_URL=` (vacío) para que el prober no corra; o rollback del jar.
6. **Deploy del frontend**: ninguna migración de state. Vistas que no abren el `PipelineDiagram` (ninguna hoy — solo `RunDetail` lo usa) no se afectan. Rollback = rollback del `dist/`.
7. **Observabilidad post-deploy**: verificar que los logs del backend muestran `External health endpoint 'estate-manager' probing <url>` al arranque + un primer resultado de probe. Verificar en el UI que el chip aparece y el nodo del diagrama se renderiza.

## Open Questions

Ninguna que bloquee implementación — las 5 decisiones materiales las resolvió el usuario en las preguntas iniciales. Posibles follow-ups (NO parte de este change):

- **Autenticación en el probe**: hoy el `GET` va sin headers. Si Estate Manager en algún entorno exige Basic auth y rechaza con TCP close (no HTTP), el probe falsamente va a marcar DOWN. Follow-up: añadir `auth-header` opcional por endpoint.
- **Health de negocio**: un probe que entiende el protocolo de Estate Manager (p.ej. "GET /ping con token X") medería más fidedignamente que worker-messaging puede operar. Requiere coordinación con el equipo del Estate Manager para que expongan un `/ping`.
- **Expose a `/actuator/health` custom component**: útil para que Kubernetes/GCP uptime checks del propio monitor incluyan la salud del Estate Manager como señal. Follow-up ligero.
- **Alertas**: no se emiten alertas (push notifications, email, Slack) en este change — toda la observabilidad es visual en la UI del monitor. Follow-up si se integra con el sistema de alerting corporativo.
- **Multi-instancia del monitor**: el `ExternalHealthRegistry` vive en memoria del proceso. En multi-instancia cada pod probaría independientemente al Estate Manager (duplicando tráfico contra el partner). Follow-up: coordinación vía Redis o reducir probes a 1 pod líder.
