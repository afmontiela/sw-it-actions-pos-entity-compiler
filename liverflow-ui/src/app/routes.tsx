import { Navigate, Routes, Route, useLocation } from "react-router-dom";
import { AnimatePresence, motion } from "framer-motion";
import type { PropsWithChildren } from "react";
import { AppShell } from "@/components/layout/AppShell";
import { NotFound } from "@/components/layout/NotFound";
import { DomainDetailPage } from "@/app/DomainDetailPage";
import { HomePage } from "@/app/HomePage";
import { RunsDashboard } from "@/features/runs/RunsDashboard";
import { RunDetail } from "@/features/runs/RunDetail";
import { RunWorkerEventsPage } from "@/features/runs/RunWorkerEventsPage";
import { ItemDetail } from "@/features/items/ItemDetail";
import { EventsExplorer } from "@/features/events/EventsExplorer";
import { EventDetail } from "@/features/events/EventDetail";
import { DlqDashboard } from "@/features/dlq/DlqDashboard";
import { IngestionLandingPage } from "@/features/ingestion/IngestionLandingPage";
import { EntityIngestionPage } from "@/features/ingestion/EntityIngestionPage";
import { fadeIn } from "@/theme/motion";

/**
 * Wrapper que anima la entrada/salida de cada vista con `AnimatePresence`.
 * El `key` del Fragment es el `pathname` para que React/Framer re-monte
 * el children cuando cambia la ruta.
 */
function RouteTransition({ children }: PropsWithChildren) {
  return (
    <motion.div
      variants={fadeIn}
      initial="hidden"
      animate="visible"
      exit="exit"
    >
      {children}
    </motion.div>
  );
}

/**
 * Construye la ruta canónica al detalle de un ítem contextualizado por su corrida:
 * `/monitoring/runs/:correlationId/items/:fileName`.
 */
export function buildRunItemRoutePath(
  correlationId: string,
  fileName: string,
): string {
  return `/monitoring/runs/${encodeURIComponent(correlationId)}/items/${encodeURIComponent(fileName)}`;
}

export function AppRoutes() {
  const location = useLocation();

  return (
    <Routes location={location}>
      <Route path="/" element={<AppShell />}>
        {/* === Root: HomePage con dashboard de dominios === */}
        <Route
          index
          element={
            <AnimatePresence mode="wait">
              <RouteTransition key="home">
                <HomePage />
              </RouteTransition>
            </AnimatePresence>
          }
        />

        {/* === Página específica de un dominio (/domains/:domainId) === */}
        <Route
          path="domains/:domainId"
          element={
            <AnimatePresence mode="wait">
              <RouteTransition key="domain-detail">
                <DomainDetailPage />
              </RouteTransition>
            </AnimatePresence>
          }
        />

        {/* === Ingesta Manual (nueva sección) === */}
        <Route
          path="ingestion"
          element={
            <AnimatePresence mode="wait">
              <RouteTransition key="ingestion-landing">
                <IngestionLandingPage />
              </RouteTransition>
            </AnimatePresence>
          }
        />
        <Route
          path="ingestion/:entity"
          element={
            <AnimatePresence mode="wait">
              <RouteTransition key="ingestion-entity">
                <EntityIngestionPage />
              </RouteTransition>
            </AnimatePresence>
          }
        />

        {/* === Monitoreo (rebase bajo /monitoring/*) === */}
        <Route
          path="monitoring"
          element={
            <AnimatePresence mode="wait">
              <RouteTransition key="monitoring-runs">
                <RunsDashboard />
              </RouteTransition>
            </AnimatePresence>
          }
        />
        <Route
          path="monitoring/dlq"
          element={
            <AnimatePresence mode="wait">
              <RouteTransition key="monitoring-dlq">
                <DlqDashboard />
              </RouteTransition>
            </AnimatePresence>
          }
        />
        <Route
          path="monitoring/runs/:correlationId/worker-events"
          element={
            <AnimatePresence mode="wait">
              <RouteTransition key="monitoring-run-worker-events">
                <RunWorkerEventsPage />
              </RouteTransition>
            </AnimatePresence>
          }
        />
        <Route
          path="monitoring/runs/:correlationId"
          element={
            <AnimatePresence mode="wait">
              <RouteTransition key="monitoring-run-detail">
                <RunDetail />
              </RouteTransition>
            </AnimatePresence>
          }
        />
        <Route
          path="monitoring/runs/:correlationId/items/:fileName"
          element={
            <AnimatePresence mode="wait">
              <RouteTransition key="monitoring-run-item-detail">
                <ItemDetail />
              </RouteTransition>
            </AnimatePresence>
          }
        />
        {/*
         * React Router v6 permite dots dentro de un segmento `:param`, así que
         * `items/:fileName` matchea `/items/exchangeRate-abc.xml` sin truncar.
         * El `+` modifier NO existe en React Router v6 (era sintaxis
         * path-to-regexp 1.x usada en v5). Si lo pones el route NO matchea y
         * cae silenciosamente al `*` → NotFound.
         */}
        <Route
          path="monitoring/items/:fileName"
          element={
            <AnimatePresence mode="wait">
              <RouteTransition key="monitoring-item-detail">
                <ItemDetail />
              </RouteTransition>
            </AnimatePresence>
          }
        />
        <Route
          path="monitoring/events"
          element={
            <AnimatePresence mode="wait">
              <RouteTransition key="monitoring-events">
                <EventsExplorer />
              </RouteTransition>
            </AnimatePresence>
          }
        />
        {/*
         * Detalle de un evento Pub/Sub por `_id` de Mongo (24-char hex). El
         * eventId nunca contiene puntos — es puro hex de 24 chars — así que
         * no requiere consideraciones extra.
         */}
        <Route
          path="monitoring/events/:eventId"
          element={
            <AnimatePresence mode="wait">
              <RouteTransition key="monitoring-event-detail">
                <EventDetail />
              </RouteTransition>
            </AnimatePresence>
          }
        />

        {/*
         * === Redirects de retrocompat ===
         * Los deep-links viejos (`/runs/:cid`, `/items/:fileName`, `/events`,
         * `/events/:eventId`, `/dlq`) siguen funcionando mediante un redirect a la
         * nueva ruta `/monitoring/...`. Preservamos la querystring para que
         * los filtros de `/events?correlationId=xxx` sobrevivan.
         *
         * Se mantendrán al menos 1 release antes de evaluar remover; cuando
         * se remuevan, estos bloques desaparecen y los links viejos caen
         * al 404 estándar. Documentado en el AGENTS.md.
         */}
        <Route
          path="dlq"
          element={<RedirectWithPathPrefix prefix="/monitoring" />}
        />
        <Route
          path="runs/:correlationId"
          element={<RedirectWithPathPrefix prefix="/monitoring" />}
        />
        <Route
          path="runs/:correlationId/items/:fileName"
          element={<RedirectWithPathPrefix prefix="/monitoring" />}
        />
        <Route
          path="items/:fileName"
          element={<RedirectWithPathPrefix prefix="/monitoring" />}
        />
        <Route
          path="events"
          element={<RedirectWithPathPrefix prefix="/monitoring" />}
        />
        <Route
          path="events/:eventId"
          element={<RedirectWithPathPrefix prefix="/monitoring" />}
        />

        <Route path="*" element={<NotFound />} />
      </Route>
    </Routes>
  );
}

/**
 * Redirecciona `/<rest>` → `/<prefix><rest>` conservando querystring.
 * Útil para los redirects legacy sin repetir boilerplate.
 *
 * Export para test unitario del contrato (pure helper abajo).
 */
export function RedirectWithPathPrefix({ prefix }: { prefix: string }) {
  const location = useLocation();
  const newPath = buildPrefixedRedirect(prefix, location.pathname, location.search);
  return <Navigate to={newPath} replace />;
}

/**
 * Helper puro para construir el redirect target. Separado del componente
 * para que los unit tests (vitest env=node) puedan afirmar la shape sin
 * montar React Router.
 */
export function buildPrefixedRedirect(
  prefix: string,
  pathname: string,
  search: string,
): string {
  const cleanPrefix = prefix.replace(/\/$/, "");
  const cleanPath = pathname.startsWith("/") ? pathname : `/${pathname}`;
  return `${cleanPrefix}${cleanPath}${search}`;
}
