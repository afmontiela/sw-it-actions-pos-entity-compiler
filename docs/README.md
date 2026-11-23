# LiverFlow — Documentación Técnica y Funcional del Prototipo

> **Para trabajar en el proyecto, usa la [wiki](wiki/README.md).** Estos capítulos son la presentación del prototipo del 4 de noviembre de 2026 y no se actualizan: describen 6 listeners de Pub/Sub (hoy son 9) y el compiler en el puerto 8080 (hoy 8087).

Bienvenido al repositorio documental de **LiverFlow**, el prototipo funcional de observabilidad, trazabilidad y monitoreo en tiempo real para el pipeline asíncrono de ingesta de entidades de **Servicios Retail** hacia el sistema de punto de venta **Enactor (Estate Manager)**.

---

## Propósito de esta Documentación

Esta suite documental ha sido elaborada a partir de una **inspección estática y exhaustiva del código fuente real** de los módulos que integran la solución dentro del monorepo `sw-it-actions-pos-entity-compiler`:

- **`liverflow-backend` (`:8081`)**: Microservicio en Java 21 y Spring Boot 4.1 que implementa el patrón *Wiretap* (Observador Pasivo) sobre Google Cloud Pub/Sub, correlaciona eventos asíncronos en MongoDB, ejecuta sondas activas de salud contra Enactor y transmite actualizaciones en vivo mediante WebSockets.
- **`liverflow-ui` (`:5173`)**: Aplicación web reactiva en React 18, TypeScript 5, Tailwind CSS v4, Redux Toolkit (RTK Query) y React Flow para la visualización de extremo a extremo de corridas, inspección de lotes XML/SKUs, recuperación de mensajes en Dead-Letter Queue (DLQ) e ingesta manual de contingencia.
- **`entity-compiler` (`:8080` / CLI)**: Servicio complementario de compilación y envío directo de archivos planos (`.dat`, `.csv`, `.txt`) hacia Enactor, integrado en el módulo de ingesta manual del frontend.

---

## Mapa de Navegación de la Documentación

Si deseas consultar un documento único consolidado para presentaciones ejecutivas o técnicas, dirígete directamente al documento maestro:

- **[`LiverFlow-Documentacion-del-Prototipo.md`](./LiverFlow-Documentacion-del-Prototipo.md)** — **Documento Maestro Consolidado (Secciones 1 a 18)**, incluyendo la guía exacta de lugares donde insertar capturas de pantalla.

Para consulta modular por especialidad, la documentación está organizada en los siguientes 11 capítulos:

| Archivo | Contenido Principal | Audiencia Recomendada |
| :--- | :--- | :--- |
| **[`01-resumen-ejecutivo.md`](./01-resumen-ejecutivo.md)** | Resumen ejecutivo, problemática operativa, objetivos del prototipo, matriz de alcance (implementado vs. parcial vs. futuro) y valor de negocio. | Líderes de Negocio, Product Owners, Arquitectos |
| **[`02-arquitectura-general.md`](./02-arquitectura-general.md)** | Patrón *Wiretap*, relación con Servicios Retail, los 6 listeners de GCP Pub/Sub y diagramas de arquitectura y secuencia extremo a extremo. | Arquitectos de Software, Infraestructura / SRE |
| **[`03-backend.md`](./03-backend.md)** | Arquitectura hexagonal vertical (`ingestion`, `query`, `probing`, `realtime`, `shared`), motor de proyección, persistencia, WebSockets y manejo de errores. | Desarrolladores Backend, Arquitectos |
| **[`04-frontend.md`](./04-frontend.md)** | Arquitectura React/TypeScript, rutas, estado con Redux Toolkit + RTK Query, grafo interactivo en React Flow, sincronización WebSocket + fallback polling y guía de pantallas. | Desarrolladores Frontend, UX/UI, Product Owners |
| **[`05-modelo-de-datos.md`](./05-modelo-de-datos.md)** | Esquema detallado de las 5 colecciones de MongoDB (`pipelineEvents`, `pipelineRuns`, `pipelineItems`, `priceBatches`, `prices`), sus 13 índices y relaciones lógicas. | Arquitectos de Datos, DBAs, Desarrolladores Backend |
| **[`06-api-y-comunicacion.md`](./06-api-y-comunicacion.md)** | Catálogo completo de los 12 endpoints REST (`:8081` y `:8080`) y protocolo de eventos WebSocket (`/ws/pipeline`) con DTOs reales extraídos del código. | Desarrolladores Full-Stack, QA, Integradores |
| **[`07-reglas-de-negocio.md`](./07-reglas-de-negocio.md)** | Mecanismos de confiabilidad en sistemas distribuidos: idempotencia estricta, tolerancia a eventos fuera de orden, reconciliación de precios sin cambios, DLQ y healthcheck. | Arquitectos, Ingenieros de Confiabilidad (SRE) |
| **[`08-seguridad-y-operacion.md`](./08-seguridad-y-operacion.md)** | Stack tecnológico, variables de entorno fail-fast, autenticación, CORS, validación de origen en WebSockets, credenciales GCP/MongoDB y recomendaciones productivas. | DevSecOps, SRE, Infraestructura |
| **[`09-estado-y-evolucion.md`](./09-estado-y-evolucion.md)** | Evaluación transparente de madurez del prototipo, discrepancias detectadas respecto al diseño conceptual y hoja de ruta (roadmap) hacia producción. | Tech Leads, Product Owners, Stakeholders |
| **[`10-conclusiones.md`](./10-conclusiones.md)** | Síntesis del valor demostrado por el prototipo, capacidades técnicas validadas y potencial como plataforma corporativa de observabilidad. | Dirección de TI, Stakeholders Ejecutivos |
| **[`11-requerimientos-infraestructura-gcp.md`](./11-requerimientos-infraestructura-gcp.md)** | Guía puntual para el equipo de Infraestructura / Cloud: las 6 suscripciones espejo de Pub/Sub, el tópico de reenvío DLQ, roles IAM y red. | Infraestructura, Cloud / GCP, DevOps, SRE |

---

## Guía Rápida de Ejecución Local

### 1. Requisitos Previos
- **Java 21** y **Maven 3.9+** (en el entorno local se incluye el wrapper de IntelliJ o `mvn`).
- **Node.js 20+** y `npm` para el frontend (`liverflow-ui`).
- Instancia accesible de **MongoDB** y credenciales de **Google Cloud Pub/Sub** (`Application Default Credentials`).

### 2. Compilación del Monorepo Backend
Desde la raíz del repositorio:

```bash
mvn clean package
```

Esto genera los artefactos ejecutables:
- `liverflow-backend/target/liverflow-backend-0.1.0-SNAPSHOT.jar` (Puerto `:8081`)
- `entity-compiler/target/entity-compiler-1.0.0.jar` (Puerto `:8080` en modo servidor REST)

### 3. Ejecución del Frontend (`liverflow-ui`)
```bash
cd liverflow-ui
npm install
npm run dev
```
La interfaz gráfica estará disponible en `http://localhost:5173`.
