import { Link } from "react-router-dom";
import { useGetSupportedEntitiesQuery } from "@/api/entityCompiler";
import { Button } from "@/components/ui/Button";
import { ErrorBanner } from "@/components/ui/ErrorBanner";
import { Spinner } from "@/components/ui/Spinner";
import { EntityCard } from "@/features/ingestion/components/EntityCard";
import { resolveEntityMetadata } from "@/features/ingestion/entityMetadata";

/**
 * Landing de ingesta manual: discovery dinámica de entidades vía
 * `GET /api/convert` del {@code entity-compiler}. Cada entity → una
 * {@link EntityCard}.
 *
 * - Loading: spinner centered.
 * - Error: {@link ErrorBanner} con botón "Reintentar" cableado a `refetch`.
 * - Success empty: mensaje explicando que el compiler no reportó ninguna entidad.
 */
export function IngestionLandingPage() {
  const { data, isLoading, isError, refetch } = useGetSupportedEntitiesQuery();

  return (
    <div className="mx-auto max-w-6xl">
      <nav className="mb-4 text-xs text-foreground-subtle" aria-label="Breadcrumb">
        <Link to="/" className="hover:text-primary-light">
          Inicio
        </Link>
        <span className="mx-2">›</span>
        <span className="text-foreground-muted">Ingesta Manual</span>
      </nav>

      <header className="mb-8">
        <h1 className="text-3xl font-bold tracking-tight text-foreground">
          Ingesta Manual
        </h1>
        <p className="mt-2 text-base text-foreground-muted">
          Carga manual de archivos al compilador. Elige la entidad para empezar.
        </p>
      </header>

      {isLoading && (
        <div className="flex items-center justify-center py-20">
          <Spinner className="h-10 w-10" label="Cargando entidades" />
        </div>
      )}

      {isError && (
        <ErrorBanner
          kind="danger"
          title="No se pudo contactar al compilador"
          message="Verifica que el entity-compiler esté corriendo (puerto 8080 por default) y que ENTITY_COMPILER_CORS_ORIGINS incluya el origen del UI."
        >
          <div className="mt-3">
            <Button
              type="button"
              variant="secondary"
              size="sm"
              onClick={() => {
                void refetch();
              }}
            >
              Reintentar
            </Button>
          </div>
        </ErrorBanner>
      )}

      {!isLoading && !isError && data && data.length === 0 && (
        <ErrorBanner
          kind="warning"
          title="El compilador no reportó entidades"
          message="GET /api/convert devolvió una lista vacía. Verifica la configuración del compiler."
        />
      )}

      {!isLoading && !isError && data && data.length > 0 && (
        <div className="grid grid-cols-1 gap-5 sm:grid-cols-2 lg:grid-cols-3">
          {data.map((entityKey) => (
            <EntityCard
              key={entityKey}
              metadata={resolveEntityMetadata(entityKey)}
            />
          ))}
        </div>
      )}
    </div>
  );
}
