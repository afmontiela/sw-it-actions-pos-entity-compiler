import { NavLink, Outlet } from "react-router-dom";
import { clsx } from "clsx";
import { motion } from "framer-motion";
import { ExternalHealthChip } from "@/components/layout/ExternalHealthChip";
import { RealtimeStatusChip } from "@/components/layout/RealtimeStatusChip";
import { ToastHost } from "@/components/ui/Toast";
import { useRealtimeInvalidation } from "@/features/realtime/useRealtimeInvalidation";

/**
 * Layout dashboard-friendly: sidebar violeta a la izquierda con íconos
 * redondos (patrón del dashboard de referencia) + área principal con fondo
 * claro + topbar sutil.
 *
 * Monta `useRealtimeInvalidation()` una vez — abre el singleton WebSocket y configura
 * las invalidaciones de RTK Query para que las vistas se refresquen al vuelo. Ningún
 * otro componente debe montar este hook; el singleton es idempotente pero conservamos
 * la convención "un solo call-site" para que la invalidación tenga ownership claro.
 */

type NavItem = {
  to: string;
  label: string;
  end?: boolean;
  icon: React.ReactNode;
};

const navItems: NavItem[] = [
  {
    to: "/",
    label: "Inicio",
    end: true,
    icon: (
      <svg
        xmlns="http://www.w3.org/2000/svg"
        viewBox="0 0 24 24"
        fill="none"
        stroke="currentColor"
        strokeWidth="2"
        strokeLinecap="round"
        strokeLinejoin="round"
        className="h-5 w-5"
      >
        <path d="M3 12 12 3l9 9" />
        <path d="M5 10v10h14V10" />
      </svg>
    ),
  },
  {
    to: "/ingestion",
    label: "Ingesta Manual",
    icon: (
      // Upload cloud icon — contrasta visualmente con el monitoreo.
      <svg
        xmlns="http://www.w3.org/2000/svg"
        viewBox="0 0 24 24"
        fill="none"
        stroke="currentColor"
        strokeWidth="2"
        strokeLinecap="round"
        strokeLinejoin="round"
        className="h-5 w-5"
      >
        <path d="M17 18a4 4 0 0 0-.9-7.9A5 5 0 0 0 6 10a5 5 0 0 0 .6 10H17z" />
        <path d="M12 12v8" />
        <path d="M8 16l4-4 4 4" />
      </svg>
    ),
  },
  {
    to: "/monitoring",
    label: "Monitoreo",
    icon: (
      // Grid/dashboard icon.
      <svg
        xmlns="http://www.w3.org/2000/svg"
        viewBox="0 0 24 24"
        fill="none"
        stroke="currentColor"
        strokeWidth="2"
        strokeLinecap="round"
        strokeLinejoin="round"
        className="h-5 w-5"
      >
        <rect x="3" y="3" width="7" height="9" rx="1.5" />
        <rect x="14" y="3" width="7" height="5" rx="1.5" />
        <rect x="14" y="12" width="7" height="9" rx="1.5" />
        <rect x="3" y="16" width="7" height="5" rx="1.5" />
      </svg>
    ),
  },
];

function sidebarLinkClass({ isActive }: { isActive: boolean }) {
  return clsx(
    "relative flex h-11 w-11 items-center justify-center rounded-xl transition-colors duration-200",
    isActive
      ? "bg-background-raised text-primary shadow-soft"
      // Blanco al 75% sobre dark violet → ~10:1 contraste; hover full white.
      : "text-white/75 hover:bg-white/15 hover:text-foreground-onPrimary",
  );
}

export function AppShell() {
  useRealtimeInvalidation();

  return (
    <div className="min-h-screen flex">
      {/* Sidebar violeta — fija a la izquierda */}
      <aside className="sticky top-0 flex h-screen w-20 flex-col items-center gap-3 bg-gradient-primary-dark py-6 shadow-lift">
        <motion.div
          aria-hidden
          whileHover={{ scale: 1.08, rotate: 6 }}
          className="mb-2 flex h-11 w-11 items-center justify-center rounded-xl bg-white/20 text-foreground-onPrimary font-black text-lg shadow-soft border border-white/15"
          title="pos-entity-monitor"
        >
          M
        </motion.div>

        <nav
          aria-label="Primary"
          className="flex flex-col items-center gap-2 pt-2"
        >
          {navItems.map((item) => (
            <NavLink
              key={item.to}
              to={item.to}
              end={item.end}
              className={sidebarLinkClass}
              title={item.label}
            >
              {({ isActive }) => (
                <>
                  {isActive && (
                    <motion.span
                      layoutId="sidebar-pill"
                      className="absolute inset-0 -z-10 rounded-xl bg-background-raised shadow-soft"
                      transition={{ type: "spring", stiffness: 400, damping: 32 }}
                    />
                  )}
                  <span className="sr-only">{item.label}</span>
                  {item.icon}
                </>
              )}
            </NavLink>
          ))}
        </nav>
      </aside>

      <div className="flex min-w-0 flex-1 flex-col">
        {/* Topbar: branding + descripción breve + indicador de canal realtime */}
        <header className="sticky top-0 z-10 border-b border-border-contrast-soft bg-background/80 backdrop-blur-xl">
          <div className="flex h-16 items-center justify-between px-6 lg:px-8">
            <div className="flex flex-col leading-tight">
              <span className="text-[11px] font-semibold uppercase tracking-widest text-primary-light">
                POS Entity
              </span>
              <span className="text-lg font-bold tracking-tight text-foreground">
                Compiler &amp; Monitor
              </span>
            </div>
            <div className="flex items-center gap-3">
              <ExternalHealthChip />
              <RealtimeStatusChip />
            </div>
          </div>
        </header>

        <main className="flex-1 px-6 py-6 lg:px-8 lg:py-8">
          <Outlet />
        </main>

        <footer className="border-t border-border-contrast-soft px-6 py-4 text-center text-xs text-foreground-subtle">
          pos-entity-monitor-ui · trazabilidad end-to-end · solo lectura
        </footer>
      </div>

      <ToastHost />
    </div>
  );
}
