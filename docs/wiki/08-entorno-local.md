# 8. Entorno local

Cómo levantar los tres módulos en tu máquina. Los ejemplos son para PowerShell en Windows, que es el entorno del equipo.

## Requisitos

| Herramienta | Versión | Nota |
| :--- | :--- | :--- |
| JDK | 21 | |
| Maven | 3.9+ | Si `mvn` no está en el PATH, usa el que trae IntelliJ: `C:\Program Files\JetBrains\IntelliJ IDEA 2026.1\plugins\maven\lib\maven3\bin\mvn.cmd`. |
| Node.js | 20+ | Para `liverflow-ui`. |
| Acceso al Artifactory corporativo | — | Maven descarga de ahí; algunas versiones nuevas no están (ver [Cómo contribuir](09-como-contribuir.md#dependencias)). |
| MongoDB | 7 | Local o un clúster de desarrollo. El monitor no crea la base; debe existir y tener permisos de escritura. |
| Cuenta de servicio de GCP | — | `roles/pubsub.subscriber` en las suscripciones del monitor; `roles/pubsub.publisher` en el tópico de reenvío DLQ. |
| Docker | Opcional | Sólo para las pruebas con Testcontainers. |

Pide a infraestructura los nombres de las suscripciones del monitor. **Nunca uses la suscripción de un worker**: le quitarías mensajes.

## Compilar

Desde la raíz del repositorio:

```powershell
mvn clean package                          # los dos módulos Java, con pruebas
mvn -pl liverflow-backend -am clean package
mvn -pl entity-compiler -am clean package
```

Resultado:

- `liverflow-backend/target/liverflow-backend-0.1.0-SNAPSHOT.jar`
- `entity-compiler/target/entity-compiler-1.0.0.jar`

La UI se compila aparte, desde `liverflow-ui/`, con `npm install` y `npm run build`.

## liverflow-backend

Copia `liverflow-backend/.env.example` a `liverflow-backend/.env` y llena los valores. **El monitor no lee el `.env` por sí solo**: las variables tienen que estar en el entorno del proceso.

### Obligatorias

Si falta una, el arranque falla con `Could not resolve placeholder`.

| Variable | Valor |
| :--- | :--- |
| `GCP_PROJECT_ID` | Proyecto de GCP con las suscripciones. |
| `GOOGLE_APPLICATION_CREDENTIALS` | Ruta absoluta al JSON de la cuenta de servicio. En GKE con Workload Identity puede quedar vacía. |
| `GCS_UPLOAD_SUBSCRIPTION_ID` | Suscripción a notificaciones del bucket. |
| `ORCHESTRATOR_CONTROL_SUBSCRIPTION_ID` | Suscripción al tópico de control del orchestrator. |
| `ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID` | Órdenes de tipos de cambio. |
| `ORCHESTRATOR_PRICES_SUBSCRIPTION_ID` | Órdenes de precios. |
| `ORCHESTRATOR_PRICES_DLQ_SUBSCRIPTION_ID` | DLQ de precios. |
| `ORCHESTRATOR_PRICES_TOPIC_ID` | Tópico al que se reenvían los mensajes de la DLQ. |
| `WORKER_PARSER_TELEMETRY_SUBSCRIPTION_ID` | Telemetría de los parsers. |
| `WORKER_PERSISTENCE_SUBSCRIPTION_ID` | Persistencia de los workers. |
| `WORKER_MESSAGING_REQUEST_SUBSCRIPTION_ID` | XML hacia Estate Manager. |
| `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID` | Respuestas de Estate Manager. |
| `MONGODB_URI` | URI completa, con base y credenciales. |

### Opcionales

| Variable | Por defecto | Uso |
| :--- | :--- | :--- |
| `MONITOR_API_CORS_ORIGINS` | vacío | **En desarrollo, `http://localhost:5173`.** Controla CORS del REST y el `Origin` del WebSocket. |
| `MONITOR_WS_ENABLED` | `true` | `false` apaga el WebSocket y el sondeo de salud. |
| `ESTATE_MANAGER_HEALTH_URL` | vacío | URL que se sondea. Vacío = estado UNKNOWN. |
| `ESTATE_MANAGER_HEALTH_INTERVAL_MS` / `_TIMEOUT_MS` | `30000` / `5000` | Frecuencia y timeout del sondeo. |
| `PRICES_BATCHES_COLLECTION` / `PRICES_ITEMS_COLLECTION` | `priceBatches` / `prices` | Colecciones del worker de precios. |
| `PRICES_NO_CHANGES_GRACE_MS` | `15000` | Espera antes de cerrar una corrida de precios sin lotes. |
| `TIMEZONE_ORCHESTRATOR_PRICES` | `America/Mexico_City` | Zona para el normalizador de fechas. Hoy no tiene efecto ([detalle](03-recorrido-de-una-corrida.md#fechas-y-zonas-horarias)). |
| `MONITOR_API_DEFAULT_PAGE_SIZE` / `_MAX_PAGE_SIZE` | `50` / `200` | Paginación. |

### Arrancar

Carga el `.env` en la sesión de PowerShell y ejecuta el JAR:

```powershell
Get-Content liverflow-backend/.env |
  Where-Object { $_ -match '^\s*[^#].*=' } |
  ForEach-Object {
    $name, $value = $_ -split '=', 2
    Set-Item -Path "env:$($name.Trim())" -Value $value.Trim()
  }

java -jar liverflow-backend/target/liverflow-backend-0.1.0-SNAPSHOT.jar
```

En IntelliJ, define las variables en la configuración de ejecución o usa un plugin que cargue `.env`.

Comprueba:

```powershell
curl http://localhost:8081/actuator/health      # {"status":"UP"}
curl "http://localhost:8081/api/pipeline/runs?pageSize=5"
```

En el log debe aparecer una línea `Started listener name=... subscriptionId=...` por cada una de las nueve suscripciones, `WebSocket endpoint enabled on /ws/pipeline` y la creación de índices.

## entity-compiler

Copia `entity-compiler/.env.example` a `entity-compiler/.env`. Este módulo **sí** lee el `.env`, pero sólo si arrancas desde `entity-compiler/`.

| Variable | Valor en desarrollo |
| :--- | :--- |
| `API_ENACTOR_URL` | URL de la REST API de Enactor. Obligatoria aunque no vayas a enviar nada. |
| `API_AUTH` | `Basic <base64(usuario:contraseña)>`, sólo para enviar a Enactor. |
| `ENTITY_COMPILER_CORS_ORIGINS` | `http://localhost:5173` para que la UI pueda llamarlo. |
| `SERVER_PORT` | `8080` si quieres que coincida con el valor por defecto de la UI. Sin esta variable escucha en 8087. |
| `ENTITY_COMPILER_AUTH_TOKEN` | Vacío, salvo que quieras probar la autenticación. |

```powershell
cd entity-compiler
java -jar target/entity-compiler-1.0.0.jar
```

En un clon limpio faltan los XSD de `src/main/resources/schema/` (están fuera de git por una regla del `.gitignore`). Pídelos al equipo antes de compilar; ver [problemas conocidos](06-entity-compiler.md#problemas-conocidos).

## liverflow-ui

```powershell
cd liverflow-ui
Copy-Item .env.example .env
npm install
npm run dev        # http://localhost:5173
```

| Variable | Valor en desarrollo |
| :--- | :--- |
| `VITE_API_BASE_URL` | `http://localhost:8081` |
| `VITE_ENTITY_COMPILER_URL` | La URL donde escucha el compiler: `http://localhost:8087`, o `8080` si definiste `SERVER_PORT=8080`. |
| `VITE_POLLING_INTERVAL_MS` | `5000` (`0` lo apaga) |
| `VITE_REALTIME_WS_URL` | Vacío; se calcula desde `VITE_API_BASE_URL`. |
| `VITE_REALTIME_FALLBACK_THRESHOLD_MS` | `10000` |
| `VITE_ENTITY_COMPILER_AUTH_TOKEN` | El mismo valor que `ENTITY_COMPILER_AUTH_TOKEN`, o vacío. |

Vite lee el `.env` al arrancar: si lo cambias, reinicia `npm run dev`.

## Orden recomendado

1. MongoDB accesible.
2. `liverflow-backend` con `MONITOR_API_CORS_ORIGINS=http://localhost:5173`.
3. `entity-compiler` con `ENTITY_COMPILER_CORS_ORIGINS=http://localhost:5173`, si vas a usar la ingesta manual.
4. `liverflow-ui`.

## Problemas frecuentes

| Síntoma | Causa probable | Solución |
| :--- | :--- | :--- |
| La UI no muestra datos, el chip dice "polling" y hay un aviso "No se pudo contactar al monitor". `curl` al backend sí responde. | Falta `MONITOR_API_CORS_ORIGINS`. | Defínela y reinicia el backend. En DevTools, las respuestas deben traer `Access-Control-Allow-Origin`. |
| En `/ingestion`: "No se pudo contactar al compilador". | Falta `ENTITY_COMPILER_CORS_ORIGINS`, o el puerto no coincide (8080 contra 8087). | Revisa ambas cosas. |
| 401 en cada llamada al compiler. | `VITE_ENTITY_COMPILER_AUTH_TOKEN` distinto de `ENTITY_COMPILER_AUTH_TOKEN` (incluido el prefijo `Basic `). | Igualarlos o dejar ambos vacíos. |
| `Could not resolve placeholder 'X'` al arrancar. | Falta una variable obligatoria. | Agrégala al entorno. |
| El log de Mongo muestra `hosts=[localhost:27017]` y `db=test` aunque `MONGODB_URI` está bien. | La URI quedó bajo `spring.data.mongodb.uri`. | En Boot 4.1 va en `spring.mongodb.uri`. |
| `MongoSocketOpenException` al arrancar. | Mongo no responde. | Revisa la URI y la red. El mensaje muestra la URI sin contraseña. |
| `Listener '...' failed to reach RUNNING` o `failed to start for subscription`. | Credenciales o permisos de Pub/Sub, o la suscripción no existe. | Revisa `GOOGLE_APPLICATION_CREDENTIALS` y el rol de la cuenta. |
| No llegan eventos de una etapa. | Suscripción vacía, equivocada o compartida con un worker. | Busca el `Started listener` de esa etapa en el log y confirma con infraestructura. |
| Un ítem nunca pasa de "Esperando" aunque Estate Manager respondió. | La respuesta trae otro `fileName`. | Compara el `x-file-name` del request con el `fileName` de la respuesta en el explorador de eventos. |
| El compiler falla con `Bundled schema not found`. | Faltan XSD en `src/main/resources/schema/`. | Ver sección del compiler arriba. |
| La UI se ve sin estilos, toda blanca. | Alguien puso colores en `tailwind.config.ts`. | Los tokens van en `src/index.css`, dentro de `@theme`. |
| Un ítem con punto en el nombre muestra NotFound. | Ruta con `:fileName+`. | Usa `:fileName`. |
