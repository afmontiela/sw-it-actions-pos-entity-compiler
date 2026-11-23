# sw-it-actions-pos-entity-compiler

Monorepo de **LiverFlow**, el monitor del pipeline que lleva entidades de SAP/BigQuery a **Enactor (Estate Manager)** a través de los servicios de **Servicios Retail**, y del **entity-compiler**, la herramienta de carga manual de esas entidades.

| Módulo | Qué es | Tecnología | Puerto |
| :--- | :--- | :--- | :--- |
| [`liverflow-backend`](liverflow-backend/) | Escucha Pub/Sub sin interferir, reconstruye cada corrida en MongoDB y la expone por REST y WebSocket. | Java 21, Spring Boot 4.1 | 8081 |
| [`liverflow-ui`](liverflow-ui/) | Interfaz de monitoreo e ingesta manual. | React 18, TypeScript, Vite | 5173 |
| [`entity-compiler`](entity-compiler/) | Convierte archivos planos en XML de Enactor y los envía. CLI o REST. | Java 21, Spring Boot 4.1 | 8087 |

## Documentación

**Empieza por la [wiki](docs/wiki/README.md).**

- [Qué es y cómo encaja](docs/wiki/01-que-es-y-como-encaja.md)
- [Arquitectura](docs/wiki/02-arquitectura.md)
- [Recorrido de una corrida](docs/wiki/03-recorrido-de-una-corrida.md)
- [Entorno local](docs/wiki/08-entorno-local.md)
- [Cómo contribuir](docs/wiki/09-como-contribuir.md)

## Inicio rápido

```powershell
mvn clean package                 # módulos Java (desde la raíz)

cd liverflow-ui
npm install
npm run dev                       # http://localhost:5173
```

Antes de arrancar los servicios necesitas sus variables de entorno; ver [Entorno local](docs/wiki/08-entorno-local.md).
