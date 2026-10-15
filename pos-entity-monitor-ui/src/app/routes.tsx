import { Routes, Route, useLocation } from "react-router-dom";
import { AnimatePresence, motion } from "framer-motion";
import type { PropsWithChildren } from "react";
import { AppShell } from "@/components/layout/AppShell";
import { NotFound } from "@/components/layout/NotFound";
import { RunsDashboard } from "@/features/runs/RunsDashboard";
import { RunDetail } from "@/features/runs/RunDetail";
import { ItemDetail } from "@/features/items/ItemDetail";
import { EventsExplorer } from "@/features/events/EventsExplorer";
import { EventDetail } from "@/features/events/EventDetail";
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

export function AppRoutes() {
  const location = useLocation();

  return (
    <Routes location={location}>
      <Route path="/" element={<AppShell />}>
        <Route
          index
          element={
            <AnimatePresence mode="wait">
              <RouteTransition key="runs">
                <RunsDashboard />
              </RouteTransition>
            </AnimatePresence>
          }
        />
        <Route
          path="runs/:correlationId"
          element={
            <AnimatePresence mode="wait">
              <RouteTransition key="run-detail">
                <RunDetail />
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
          path="items/:fileName"
          element={
            <AnimatePresence mode="wait">
              <RouteTransition key="item-detail">
                <ItemDetail />
              </RouteTransition>
            </AnimatePresence>
          }
        />
        <Route
          path="events"
          element={
            <AnimatePresence mode="wait">
              <RouteTransition key="events">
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
          path="events/:eventId"
          element={
            <AnimatePresence mode="wait">
              <RouteTransition key="event-detail">
                <EventDetail />
              </RouteTransition>
            </AnimatePresence>
          }
        />
        <Route path="*" element={<NotFound />} />
      </Route>
    </Routes>
  );
}
