# 6. entity-compiler

Convierte archivos planos (CSV, DAT, TXT) de SAP u otros sistemas en el XML de importación de **Enactor** y, si se pide, lo envía a la REST API de Estate Manager. Es Spring Boot 4.1 sobre Java 21.

Es la vía **manual** para cargar datos. La carga automática la hacen los workers de Servicios Retail, que no pasan por aquí. Por eso las cargas del compiler **no aparecen en el monitor**.

## Dos modos de ejecución

`Main` decide el modo según los argumentos:

- **Con `-Dentity=...`: CLI.** Convierte un archivo y termina (`WebApplicationType.NONE` y `System.exit`).
- **Sin `-Dentity`: servidor REST.** Levanta Tomcat y expone `/api/convert/**`. Es lo que usa la UI.

Ejecuta siempre **desde `entity-compiler/`**: `springboot4-dotenv` busca el `.env` en el directorio actual.

### CLI

```bash
cd entity-compiler
java -jar target/entity-compiler-1.0.0.jar -Dentity=exchangerate <entrada> <xsd> <carpetaSalida>
java -jar target/entity-compiler-1.0.0.jar -Dentity=exchangerate rates.dat schema/exchangerate-schema.xsd output -Dpost=true
```

- Los tres argumentos posicionales son obligatorios. Pasa un XSD vacío para no validar.
- La carpeta de salida **tiene que existir**; el CLI no la crea.
- La salida queda en `<carpetaSalida>/<prefijo>_<yyyyMMdd_HHmmss>.xml`.
- `-Dpost=true` envía el XML a Enactor.
- No existe `-Dentity=all`; cada entidad se corre por separado.

### REST

| Método y ruta | Qué hace |
| :--- | :--- |
| `GET /api/convert` | Lista de entidades disponibles. |
| `POST /api/convert/{entity}` | El cuerpo es el contenido del archivo. Responde el XML (`application/xml`). Con `?post=true` también lo envía a Enactor. |

```bash
curl -X POST -H "Content-Type: text/plain" --data-binary @rates.dat \
  "http://localhost:8087/api/convert/exchangerate"
```

| Respuesta | Cuándo |
| :--- | :--- |
| 200 | XML generado (y enviado, si `post=true`). |
| 400 | Cuerpo vacío o argumento inválido. |
| 401 | Auth activada y el header `Authorization` no coincide. |
| 404 | Entidad desconocida. |
| 422 | Error de datos (`InvalidUserDataException`, `InvalidCsvFileException`). |
| 502 | Enactor rechazó el envío o no respondió. El JSON trae `url`, `statusCode`, `responseBody` y la causa. |

El modo REST copia los XSD incluidos en el JAR a `app.schema.dir` (`./schema`) al arrancar, porque el validador JAXB sólo acepta rutas de archivo. También crea `app.output.dir` (`./output`).

## Entidades

Siete entidades están conectadas. El nombre del bean es el valor de `-Dentity` y de `{entity}` en la URL.

| Entidad | Formato | Separador | Encabezado | Campos | Prefijo de salida | XSD |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `user` | CSV (o carpeta de CSV) | `,` | se omite | 15 | `users` | `user-schema.xsd` |
| `store` | DAT/TXT | `\|` | se omite | 20 | `stores` | `store-schema.xsd` |
| `exchangerate` | DAT | `,` (quita comillas) | no | 3 | `exchangerates` | `exchangerate-schema.xsd` |
| `commercialhierarchy` | DAT | `\|` | se omite | 6 | `mmgroups` | `commercialhierarchy-schema.xsd` |
| `letters` | DAT | `\|` | no | 2 | `letters` | `letters-schema.xsd` |
| `employee` | DAT | `\|` | no | 3 | `employees` | `employee-schema.xsd` |
| `subbrand` | DAT | `\|` | no | 2 | `subbrands` | `brand-schema.xsd` |

Los paquetes `prices` y `suppliers` tienen modelo y XSD, pero **no están conectados**: no hay bean y no se pueden invocar.

### Reglas de negocio fijas

Los mappers contienen reglas de Enactor que **no hay que "simplificar"**:

- **exchangerate:** traduce códigos de moneda SAP a ISO; moneda destino siempre MXN; vigencia desde ahora hasta 9999-12-01.
- **commercialhierarchy:** nivel 4 si `descDireccion == "HOMBRE"`, si no 3; quita ceros a la izquierda de `direccion`; país `MX`, idioma `es`, jerarquía `MMG-EPL`.
- **letters:** jerarquía `LETTERS`, tipo `productGroup`, nivel 1.
- **user:** cada fila necesita exactamente 15 columnas. En modo carpeta, un CSV con error sólo se reporta y el resto continúa.

## Cómo está construido

```text
org.poscompiler
  core/
    config/     un @Configuration por entidad + HttpClient, Console, Rest, CORS y auth
    controller/ ConsoleController (CommandLineRunner del CLI)
    rest/       ConversionRestController, ApiExceptionHandler, BundledSchemaProvider
    service/    EntityService, lectores, marshaller, XmlPoster
    mapper/     AbstractBatchMapper y contratos
    factory/    ReaderFactory (formato de cada archivo), MarshallerFactory
  <entidad>/    dto, mapper y binding JAXB de cada entidad
  httpclient/   cliente HTTP hacia Enactor
```

Cada entidad se arma igual: **lector → mapper de registro → mapper de lote → marshaller JAXB → `EntityService`**. Todos los `EntityService` se inyectan como `Map<String, EntityService>` con el nombre del bean como clave; así el CLI y el REST encuentran la entidad.

Los beans genéricos (lectores, marshallers) necesitan **nombres distintos** por entidad (`storeTxtReader`, `mmGroupMarshaller`…); si no, Spring falla por ambigüedad.

### Agregar una entidad

1. Paquete `org.poscompiler.<entidad>` con DTO, mapper de registro y clases JAXB.
2. Método en `ReaderFactory` con separador, encabezado y número de campos.
3. Marshaller en `MarshallerFactory`.
4. `<Entidad>ConverterConfig` copiando uno existente (por ejemplo `SubbrandsConverterConfig`); el bean `EntityService` se llama como la entidad.
5. XSD en `src/main/resources/schema/` y entrada en `BundledSchemaProvider`.
6. Metadatos de la tarjeta en `liverflow-ui/src/features/ingestion/entityMetadata.ts`.

## Envío a Enactor

`XmlPoster` hace `POST <API_ENACTOR_URL>/configuration/import/<archivo>?async=false` con `Authorization: <API_AUTH>`. Si falla, lanza `XmlPostException`, que el REST traduce a 502.

## Configuración

| Variable | Obligatoria | Uso |
| :--- | :--- | :--- |
| `API_ENACTOR_URL` | **Sí**, incluso para pruebas | URL base de la REST API de Enactor. Sin ella el contexto no arranca. |
| `API_AUTH` | Para enviar | Header `Authorization` hacia Enactor (`Basic ...`). |
| `SERVER_PORT` | No | Puerto del modo REST. |
| `APP_OUTPUT_DIR`, `APP_SCHEMA_DIR` | No | Carpetas de salida y de XSD (`./output`, `./schema`). |
| `ENTITY_COMPILER_CORS_ORIGINS` | Para la UI | Orígenes permitidos en `/api/convert/**`, por ejemplo `http://localhost:5173`. Vacío = sin CORS. |
| `ENTITY_COMPILER_AUTH_TOKEN` | No | Si tiene valor, toda petición a `/api/convert/**` debe traer exactamente ese `Authorization`. La UI debe tener el mismo valor en `VITE_ENTITY_COMPILER_AUTH_TOKEN`. |

Las variables van en `entity-compiler/.env` (copia de `.env.example`) o en el entorno del sistema. Si arrancas desde IntelliJ con el directorio de trabajo en la raíz del repo, el `.env` no se lee; define las variables en la configuración de ejecución.

## Problemas conocidos

- **Puerto.** `application.properties` fija `server.port=8087`, pero `.env.example` y la UI (`VITE_ENTITY_COMPILER_URL`) asumen 8080. Elige uno: pon `SERVER_PORT=8080` en el `.env` del compiler o `VITE_ENTITY_COMPILER_URL=http://localhost:8087` en el de la UI.
- **XSD fuera de git.** La regla `schema/` del `.gitignore` también excluye `src/main/resources/schema/`. En un clon limpio faltan los XSD incluidos en el JAR y el modo REST falla al arrancar con `Bundled schema not found`. Pide los archivos a alguien del equipo hasta que se corrija la regla.
- **Colisión de nombres.** El nombre de salida tiene resolución de segundos; dos conversiones de la misma entidad en el mismo segundo se sobrescriben.
- **`entity-compiler/README.md` está desactualizado** (menciona `-Dentity=all` y clases que ya no existen). Usa esta página.
- Versiones de JAXB (4.0.0) y opencsv (5.7.1) están fijas por debajo de la última porque el Artifactory corporativo no tiene las nuevas.
- Lombok es `provided`: el IDE necesita el plugin de Lombok.
