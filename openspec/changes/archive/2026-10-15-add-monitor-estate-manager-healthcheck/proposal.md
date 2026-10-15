# Proposal

## Why

Cuando `worker-messaging` publica un mensaje saliente, el destino real es un API externo — hoy el único configurado es **Estate Manager** (`https://ema-cu-dev.liverpool.com.mx/WebRestApi/` en dev). Si ese API está caído (ventana de mantenimiento, incidente de red corporativa, DNS roto, VPN colgada), el flujo entero del pipeline se queda silenciosamente atascado en `IN_PROGRESS` sin que el operador tenga forma de saber dónde está el problema. El síntoma visible desde la UI es "los contadores no avanzan"; el diagnóstico real sólo se obtiene correlacionando logs del worker-messaging (que no son nuestros) con el estado de responses faltantes en Mongo.

Este cambio **no asume responsabilidad** sobre reintentar los mensajes ni sobre tolerar la caída (eso es trabajo del `worker-messaging` upstream, que ya tiene su propia política de reintentos). Lo único que hace es **dar visibilidad al operador del monitor**: si el destino externo no está contestando a un probe sencillo, mostrar un indicador rojo claro en la UI para que el operador sepa dónde mirar primero. Estate Manager en particular **no expone un health-check propio** — ni `/health` ni `/actuator/health`, ni documentación de qué path pingar — así que el probe es un `GET` al root del `/WebRestApi/` tratado como un "¿el servidor contesta algo HTTP?". Cualquier respuesta HTTP (incluyendo `404`/`405`) prueba que el server está vivo; sólo timeouts y errores de red cuentan como caída.

El diseño es intencionalmente **genérico desde el día uno**: la primera y única entrada configurada es Estate Manager, pero el framework recibe su lista de endpoints por YAML + env vars para que cualquier futuro destino externo (otro API, otro worker downstream, un servicio de identidad) se añada con una entrada más de config sin tocar código.

## What Changes

- **Backend (`pos-entity-monitor`)**:
  - Nuevo paquete `org.poscompiler.monitor.health` con un framework genérico `ExternalHealthProber` que lee una lista de endpoints desde `application.yml` (`monitor.external-health.endpoints.*`) y, por cada entrada, programa un `GET` recurrente con `java.net.http.HttpClient` del JDK.
  - La primera (y única por ahora) entrada registrada es `estate-manager`, seedeada por env vars: `ESTATE_MANAGER_HEALTH_URL` (sin default; requerida sólo cuando el feature está activo), `ESTATE_MANAGER_HEALTH_INTERVAL_MS` (default `30000`), `ESTATE_MANAGER_HEALTH_TIMEOUT_MS` (default `5000`).
  - Semántica del probe: **cualquier respuesta HTTP** (`2xx`/`3xx`/`4xx`/`5xx`) cuenta como `UP`; sólo `java.net.http.HttpTimeoutException` y `IOException` de red (connect/DNS/SSL) cuentan como `DOWN`. Deliberado: Estate Manager responde `404` al `GET /` y el framework no debe falsamente marcarlo como caído por eso.
  - Un endpoint arranca en estado `UNKNOWN` hasta el primer probe. El resultado del primer probe no se considera transición (no se emite evento), pero sí queda disponible para el snapshot inicial de los clientes que se suscriban después.
  - Se **extiende el canal WebSocket existente `/ws/pipeline`** con un nuevo topic `external-health`:
    - Al momento del `subscribe`, el servidor envía un snapshot: `{"type":"external-health.snapshot","endpoints":[{"name":"estate-manager","status":"UP"|"DOWN"|"UNKNOWN","lastCheckedAt":"<iso>"}]}` con el estado actual de todos los endpoints registrados.
    - En cada **transición de status** (UP→DOWN o DOWN→UP; nunca UP→UP ni DOWN→DOWN), el servidor broadcastea `{"type":"external-health.changed","name":"<name>","status":"<status>","changedAt":"<iso>","lastCheckedAt":"<iso>"}` a todas las sesiones suscritas al topic.
  - El feature flag maestro es el mismo `MONITOR_WS_ENABLED` que ya gate-ea el canal WS: si está `false`, el prober NO arranca (cero overhead), el topic no existe. No se añade un flag nuevo por separado — ambos features comparten su "modo degradado" (sin WS = sin visibilidad en vivo del health). Si se necesita apagar el prober manteniendo el WS vivo, se vacía la lista de endpoints en el YAML.

- **Frontend (`pos-entity-monitor-ui`)**:
  - Nuevo slice `src/features/health/externalHealthSlice.ts` con shape `{endpoints: Record<name, {status, lastCheckedAt, changedAt}>}` donde `status` es `"UP" | "DOWN" | "UNKNOWN"`.
  - Nuevo hook `useExternalHealthSubscription()` montado una sola vez en `AppShell` (al lado del `useRealtimeInvalidation`). Suscribe al topic `external-health`, aplica el snapshot inicial y actualiza por cada `external-health.changed` recibido.
  - **Nuevo nodo "Estate Manager" en el `PipelineDiagram`** después del nodo `response`, con un edge punteado desde `response` indicando que es un destino externo (no un paso de la pipeline Pub/Sub). El nodo cambia de color según el status: verde `UP`, rojo `DOWN`, gris `UNKNOWN`. La métrica mostrada es `lastCheckedAt` (relativo) + el nombre del endpoint.
  - **Nuevo chip en el topbar** `ExternalHealthChip` al lado del `RealtimeStatusChip` existente. Muestra "Estate Manager: UP" (verde), "Estate Manager: DOWN" (rojo + animación `animate-pulse`), o "Estate Manager: ?" (gris) según el estado agregado. Si en el futuro hay N endpoints, el chip se vuelve `"N/M arriba"` + hover con detalle.
  - Si el WS está caído (chip de realtime en `polling` o `reconnecting`), el chip de health muestra el **último estado conocido** con un indicador visual sutil de "stale" (opacidad reducida + tooltip "última verificación hace Xs"). No hay fallback a polling REST para el health porque no existe REST endpoint para el health externo en esta fase.

- **Decisión deliberada** — NO se crea un endpoint REST paralelo (`GET /api/pipeline/external-health`): el único consumidor es el UI y el único transporte es WS. Esto evita duplicar superficie, mantiene el REST estrictamente para datos de pipeline (`runs`/`items`/`events`), y simplifica el testing. Si en el futuro infra necesita el health externo para probes de Kubernetes, se añade un component en `/actuator/health` (siguiente issue, no este change).

## Capabilities

### New Capabilities

Ninguna. El health-check de endpoints externos es una extensión del canal de observabilidad del monitor y de la UI de visualización — vive sobre el mismo endpoint WebSocket, el mismo diagrama, el mismo topbar. No es una capacidad separada.

### Modified Capabilities

- `pos-entity-monitor`: se añaden requirements para (a) el framework genérico `ExternalHealthProber` con lista configurable de endpoints, (b) la primera entrada `estate-manager` seedeada por env vars, (c) la semántica `UP`/`DOWN`/`UNKNOWN` del probe y qué respuestas cuentan como cada una, (d) la extensión del protocolo WS con el topic `external-health` + los frames `snapshot` y `changed`, (e) el acoplamiento del prober al flag `MONITOR_WS_ENABLED`.
- `pos-entity-monitor-ui`: se añaden requirements para (a) la suscripción automática al topic `external-health` desde el `AppShell`, (b) el slice de estado `externalHealth`, (c) el nuevo nodo "Estate Manager" en el `PipelineDiagram` con mapeo visual status → color, (d) el nuevo chip en el topbar, (e) el fallback de UI al "último estado conocido" cuando el canal WS está caído.

## Impact

- **Nuevas dependencias**:
  - Maven (`pos-entity-monitor`): **cero**. `java.net.http.HttpClient` ya es parte del JDK 21 (ya usado en los tests del change `add-monitor-realtime-websocket`), y el scheduling se hace con `@EnableScheduling` + `ThreadPoolTaskScheduler` del propio Spring Boot (ya transitivamente disponible via `spring-boot-starter`).
  - Node (`pos-entity-monitor-ui`): **cero**. El slice usa Redux Toolkit (ya instalado); el chip usa Tailwind + tokens existentes.
- **Backend**:
  - Nuevo paquete `org.poscompiler.monitor.health` con 4-5 clases: `ExternalHealthProber` (`@Component`, implementa `SmartInitializingSingleton` para arrancar los schedulers tras construcción), `ExternalHealthProperties` (`@ConfigurationProperties("monitor.external-health")`), `ExternalEndpointStatus` (record inmutable con `name`/`status`/`lastCheckedAt`/`changedAt`), `ExternalHealthRegistry` (`@Component` thread-safe con `ConcurrentHashMap<String, ExternalEndpointStatus>` + API de read + emisión al broadcaster en transiciones), `ExternalHealthScheduledProbe` (helper interno con el método `probe(endpoint)` que hace el `HttpClient.send(...)` y decide UP/DOWN).
  - Extensión del `PipelineWebSocketHandler`: aceptar `topic: "external-health"` en subscribe; al suscribirse enviar el frame snapshot leyendo el estado actual del `ExternalHealthRegistry`.
  - Extensión del `PipelineChangeBroadcaster`: nuevo método `externalHealthChanged(name, newStatus, changedAt, lastCheckedAt)` que fan-out solo a sesiones del topic `external-health`.
  - Extensión del `PipelineChangeEvent`: nuevos factory methods `externalHealthSnapshot(List<ExternalEndpointStatus>)` y `externalHealthChanged(...)` + un nuevo valor en el enum de topics.
  - Nuevo `application.yml`:
    ```yaml
    monitor:
      external-health:
        endpoints:
          estate-manager:
            url: ${ESTATE_MANAGER_HEALTH_URL:}
            interval-ms: ${ESTATE_MANAGER_HEALTH_INTERVAL_MS:30000}
            timeout-ms: ${ESTATE_MANAGER_HEALTH_TIMEOUT_MS:5000}
    ```
    Una entrada con `url` vacío se ignora silenciosamente al arranque (log INFO: `External health endpoint 'estate-manager' skipped: no URL configured`). Esto permite que un entorno sin Estate Manager (p.ej. tests) arranque sin fallar.
  - Nuevos tests: `ExternalHealthProberTest` (probe UP con mock 200/404/500, probe DOWN con `HttpTimeoutException`/`ConnectException`, transición y no-transición), `ExternalHealthRegistryTest` (dedupe de no-cambio, emisión al broadcaster), `PipelineChangeBroadcasterTest` extendido con el nuevo método, `PipelineWebSocketHandlerTest` extendido con el snapshot al suscribirse al nuevo topic, test de integración `ExternalHealthIntegrationTest` que levanta un `com.sun.net.httpserver.HttpServer` local y verifica que el prober detecta UP y DOWN end-to-end.
- **Frontend**:
  - Nuevo archivo `src/features/health/externalHealthSlice.ts` + registro en `app/store.ts`.
  - Nuevo archivo `src/features/health/useExternalHealthSubscription.ts` (hook de wire-up, patrón idéntico a `useRealtimeInvalidation`).
  - Nuevo archivo `src/components/layout/ExternalHealthChip.tsx` + montaje en el topbar del `AppShell`.
  - Modificación de `src/components/pipeline/PipelineDiagram.tsx`: añadir el 5º nodo `estate-manager` + edge dashed desde `response`. Mapeo status→color usando los tokens existentes (`status-success`, `status-danger`, `status-neutral`).
  - Modificación del `api/realtime.ts`: añadir `"external-health"` a los topics válidos del protocolo. El singleton no necesita cambios internos (es agnóstico al topic name).
  - Nuevo file de tipos TS para los frames `external-health.snapshot` / `external-health.changed` (extiende `PipelineChangeFrame`).
  - Nuevos tests Vitest: `externalHealthSlice.test.ts`, `useExternalHealthSubscription.test.ts` (patrón de `dispatchInvalidationsFor`), `ExternalHealthChip.test.ts` (pure mapping como se hizo con `RealtimeStatusChip`).
- **Sin BREAKING changes**:
  - El canal WS sigue siendo compatible: los topics `runs` + `items` se comportan exactamente igual, el topic `external-health` es ADDITIVO.
  - El `PipelineDiagram` acepta el nuevo nodo pero no requiere que el consumer pase props nuevos (lee del slice de health internamente); vistas que no lo usan no se afectan.
  - Env vars del Estate Manager son todas opcionales (si `ESTATE_MANAGER_HEALTH_URL` queda vacío, el prober simplemente no corre para esa entrada; el UI muestra el chip en estado `UNKNOWN` indefinidamente). Esto permite rolling-out el change sin forzar a cada entorno a configurar la URL inmediatamente.
- **Operación**:
  - Nuevas env vars backend (todas opcionales): `ESTATE_MANAGER_HEALTH_URL`, `ESTATE_MANAGER_HEALTH_INTERVAL_MS`, `ESTATE_MANAGER_HEALTH_TIMEOUT_MS`. Si la URL requiere pasar por VPN/proxy corporativo que el jar del monitor no tiene acceso, el chip del UI mostrará `DOWN` permanentemente — eso es la señal correcta, no un bug.
  - El `GET` al root de Estate Manager se hace **sin autenticación** (Basic/token). Si el `/WebRestApi/` responde `401`/`403`, igualmente cuenta como `UP` por diseño (el server contestó HTTP). Si en el futuro Estate Manager empieza a cerrar conexiones TCP para requests no autenticados, el probe empezará a marcar `DOWN` y habrá que ajustar el framework para enviar `Authorization: Basic ...` (fuera de scope de este change).
  - No se agregan dashboards de Grafana ni alertas de Prometheus (fuera de scope). El único canal de observabilidad del health externo es la UI del monitor.
