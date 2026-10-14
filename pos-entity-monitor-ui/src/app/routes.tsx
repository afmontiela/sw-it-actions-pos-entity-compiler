import { Routes, Route, useLocation } from "react-router-dom";
import { AnimatePresence, motion } from "framer-motion";
import type { PropsWithChildren } from "react";
import { AppShell } from "@/components/layout/AppShell";
import { NotFound } from "@/components/layout/NotFound";
import { RunsDashboard } from "@/features/runs/RunsDashboard";
import { RunDetail } from "@/features/runs/RunDetail";
import { ItemDetail } from "@/features/items/ItemDetail";
import { EventsExplorer } from "@/features/events/EventsExplorer";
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
         * `:fileName+` preserva el `.xml` final — sin el `+` React Router
         * truncaría en el punto por el mismo gotcha de Spring MVC.
         */}
        <Route
          path="items/:fileName+"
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
        <Route path="*" element={<NotFound />} />
      </Route>
    </Routes>
  );
}
