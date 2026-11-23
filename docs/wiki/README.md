# Wiki de LiverFlow y POS Entity Compiler

Esta wiki explica cómo funciona el monorepo `sw-it-actions-pos-entity-compiler`: qué hace cada módulo, cómo se comunican entre sí y cómo conviven con la plataforma de **Servicios Retail** que lleva entidades de SAP/BigQuery hasta el punto de venta **Enactor (Estate Manager)**.

Está pensada para quien llega al proyecto. Si sólo lees una página, lee [Qué es y cómo encaja](01-que-es-y-como-encaja.md).

## Páginas

| Página | Qué responde |
| :--- | :--- |
| [1. Qué es y cómo encaja](01-que-es-y-como-encaja.md) | Qué problema resuelve, qué es Servicios Retail, qué son los tres módulos y cuáles son sus límites. |
| [2. Arquitectura](02-arquitectura.md) | Vista de sistema, canales de comunicación, puertos, principios de diseño. |
| [3. Recorrido de una corrida](03-recorrido-de-una-corrida.md) | Qué pasa, paso a paso, desde que cae un archivo al bucket hasta que Enactor responde, y cómo lo ve el monitor. Estados y reglas de cierre. |
| [4. liverflow-backend](04-liverflow-backend.md) | Paquetes por feature, arquitectura hexagonal, ingesta, consultas, tiempo real, salud externa, MongoDB. |
| [5. liverflow-ui](05-liverflow-ui.md) | Rutas, capa de datos (REST + WebSocket), diagrama del pipeline, reglas de tema. |
| [6. entity-compiler](06-entity-compiler.md) | Compilación de archivos planos a XML de Enactor, por CLI o REST, y envío directo. |
| [7. Contratos](07-contratos.md) | Tópicos y atributos de Pub/Sub, endpoints REST, frames WebSocket. |
| [8. Entorno local](08-entorno-local.md) | Requisitos, variables de entorno, cómo levantar los tres módulos, problemas frecuentes. |
| [9. Cómo contribuir](09-como-contribuir.md) | Recetas (nuevo listener, nueva entidad, nuevo endpoint), pruebas, OpenSpec, convenciones de commits. |
| [10. Glosario](10-glosario.md) | Términos del dominio y del código. |

## Rutas de lectura sugeridas

- **Backend Java:** 1 → 2 → 3 → 4 → 7 → 9.
- **Frontend:** 1 → 2 → 3 (sección de estados) → 5 → 7 (REST y WebSocket).
- **Infraestructura / SRE:** 1 → 2 → 7 (Pub/Sub) → 8 y el capítulo [`11-requerimientos-infraestructura-gcp.md`](../11-requerimientos-infraestructura-gcp.md).
- **Quien sólo opera el monitor:** 1 → 3 → la sección de pantallas en 5.

## Relación con el resto de `docs/`

Los capítulos numerados en [`docs/`](../README.md) (01 a 11) y el documento maestro son la presentación del prototipo del 4 de noviembre de 2026. Siguen siendo útiles como contexto, pero describen 6 listeners de Pub/Sub; el monitor hoy consume 9. **Esta wiki es la referencia vigente.** Si algo no coincide, manda el código y luego esta wiki.

## Mantener la wiki al día

Un cambio que altera un contrato (tópico, endpoint, frame WebSocket, variable de entorno) o un estado de corrida debe actualizar la página correspondiente en el mismo PR.
