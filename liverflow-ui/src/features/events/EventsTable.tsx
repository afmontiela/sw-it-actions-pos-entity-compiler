import { Fragment, useState } from "react";
import { Link } from "react-router-dom";
import { motion, AnimatePresence } from "framer-motion";
import { clsx } from "clsx";
import type { PipelineEventResponse } from "@/api/types";
import { formatRelative, formatUtc } from "@/utils/formatTimestamp";
import { Badge } from "@/components/ui/Badge";

interface EventsTableProps {
  rows: PipelineEventResponse[];
}

export function EventsTable({ rows }: EventsTableProps) {
  const [expanded, setExpanded] = useState<string | null>(null);

  return (
    <div className="overflow-x-auto">
      <table className="w-full border-collapse text-left text-sm">
        <thead>
          <tr className="border-b border-border-contrast">
            <th
              scope="col"
              className="px-5 py-3 text-[11px] font-semibold uppercase tracking-wider text-foreground-subtle"
            >
              publishTime
            </th>
            <th
              scope="col"
              className="px-5 py-3 text-[11px] font-semibold uppercase tracking-wider text-foreground-subtle"
            >
              listener
            </th>
            <th
              scope="col"
              className="px-5 py-3 text-[11px] font-semibold uppercase tracking-wider text-foreground-subtle"
            >
              stage
            </th>
            <th
              scope="col"
              className="px-5 py-3 text-[11px] font-semibold uppercase tracking-wider text-foreground-subtle"
            >
              messageId
            </th>
            <th
              scope="col"
              className="px-5 py-3 text-right text-[11px] font-semibold uppercase tracking-wider text-foreground-subtle"
            >
              detalle
            </th>
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => {
            const isOpen = expanded === row.id;
            const isDlq = row.stage === "DLQ";
            return (
              <Fragment key={row.id}>
                <tr
                  className={clsx(
                    "border-b border-border-contrast-soft transition-all",
                    "cursor-pointer hover:bg-primary-soft",
                    "border-l-2 border-l-transparent hover:border-l-primary",
                  )}
                  onClick={() => setExpanded(isOpen ? null : row.id)}
                >
                  <td className="px-5 py-3.5 align-top">
                    <div className="flex flex-col text-xs">
                      <span className="text-foreground">
                        {formatUtc(row.publishTime)}
                      </span>
                      <span className="text-foreground-subtle">
                        {formatRelative(row.publishTime)}
                      </span>
                    </div>
                  </td>
                  <td className="px-5 py-3.5 align-top">
                    <span className="font-mono text-xs text-foreground">
                      {row.listener}
                    </span>
                  </td>
                  <td className="px-5 py-3.5 align-top">
                    <Badge kind={isDlq ? "danger" : "primary"}>
                      {row.stage}
                    </Badge>
                  </td>
                  <td className="px-5 py-3.5 align-top">
                    <span className="font-mono text-xs text-foreground break-all">
                      {row.messageId}
                    </span>
                  </td>
                  <td className="px-5 py-3.5 align-top text-right">
                    <div className="inline-flex items-center gap-3">
                      <Link
                        to={`/monitoring/events/${encodeURIComponent(row.id)}`}
                        onClick={(e) => e.stopPropagation()}
                        className="font-mono text-xs font-medium text-primary hover:underline"
                      >
                        Abrir ↗
                      </Link>
                      <span
                        aria-hidden
                        className={clsx(
                          "inline-block text-foreground-muted transition-transform",
                          isOpen && "rotate-90",
                        )}
                      >
                        ›
                      </span>
                    </div>
                  </td>
                </tr>
                <AnimatePresence initial={false}>
                  {isOpen && (
                    <motion.tr
                      key={`${row.id}-detail`}
                      initial={{ opacity: 0 }}
                      animate={{ opacity: 1 }}
                      exit={{ opacity: 0 }}
                      className="border-b border-border-contrast-soft bg-background-sunken"
                    >
                      <td colSpan={5} className="px-5 py-4">
                        <div className="grid grid-cols-1 gap-4 lg:grid-cols-2">
                          <section>
                            <h4 className="mb-2 text-xs font-semibold uppercase tracking-wide text-foreground-muted">
                              Attributes
                            </h4>
                            {Object.keys(row.attributes).length === 0 ? (
                              <p className="text-xs text-foreground-subtle">
                                sin attributes
                              </p>
                            ) : (
                              <dl className="divide-y divide-border-contrast-soft text-xs">
                                {Object.entries(row.attributes).map(
                                  ([k, v]) => (
                                    <div
                                      key={k}
                                      className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 py-1.5"
                                    >
                                      <dt className="font-mono text-foreground-muted">
                                        {k}
                                      </dt>
                                      <dd className="font-mono text-foreground break-all">
                                        {v}
                                      </dd>
                                    </div>
                                  ),
                                )}
                              </dl>
                            )}
                          </section>
                          <section>
                            <h4 className="mb-2 text-xs font-semibold uppercase tracking-wide text-foreground-muted">
                              payloadRaw
                            </h4>
                            <pre className="max-h-80 overflow-auto rounded-xl border border-border-contrast bg-background-raised p-4 text-[11px] leading-relaxed text-foreground-muted">
                              {row.payloadRaw ?? "(vacío)"}
                            </pre>
                          </section>
                        </div>
                      </td>
                    </motion.tr>
                  )}
                </AnimatePresence>
              </Fragment>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}
