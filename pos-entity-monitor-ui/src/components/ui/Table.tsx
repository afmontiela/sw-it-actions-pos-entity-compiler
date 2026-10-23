import { clsx } from "clsx";
import { motion } from "framer-motion";
import type { HTMLAttributes, PropsWithChildren, ReactNode } from "react";
import { stagger } from "@/theme/motion";

export interface Column<T> {
  key: string;
  header: ReactNode;
  cell: (row: T) => ReactNode;
  className?: string;
  headerClassName?: string;
}

interface TableProps<T> extends HTMLAttributes<HTMLTableElement> {
  columns: Column<T>[];
  rows: T[];
  getRowKey: (row: T) => string;
  onRowClick?: (row: T) => void;
  emptyState?: ReactNode;
}

export function Table<T>({
  columns,
  rows,
  getRowKey,
  onRowClick,
  emptyState,
  className,
  ...rest
}: TableProps<T>) {
  if (rows.length === 0 && emptyState) {
    return <>{emptyState}</>;
  }

  return (
    <div className="overflow-x-auto">
      <table
        {...rest}
        className={clsx(
          "w-full border-collapse text-left text-sm",
          className,
        )}
      >
        <thead>
          <tr className="border-b border-border-contrast">
            {columns.map((c) => (
              <th
                key={c.key}
                scope="col"
                className={clsx(
                  "px-5 py-3 text-[11px] font-semibold uppercase tracking-wider text-foreground-subtle",
                  c.headerClassName,
                )}
              >
                {c.header}
              </th>
            ))}
          </tr>
        </thead>
        <motion.tbody
          variants={stagger.container}
          initial="hidden"
          animate="visible"
        >
          {rows.map((row) => (
            <motion.tr
              key={getRowKey(row)}
              layout
              variants={stagger.item}
              className={clsx(
                "border-b border-border-contrast-soft last:border-b-0 transition-all",
                onRowClick &&
                  "cursor-pointer hover:bg-primary-soft focus:bg-primary-soft focus:outline-none " +
                    // Barra violeta a la izquierda en hover — guía la lectura.
                    "border-l-2 border-l-transparent hover:border-l-primary focus:border-l-primary",
              )}
              onClick={onRowClick ? () => onRowClick(row) : undefined}
              tabIndex={onRowClick ? 0 : undefined}
              onKeyDown={
                onRowClick
                  ? (e) => {
                      if (e.key === "Enter" || e.key === " ") {
                        e.preventDefault();
                        onRowClick(row);
                      }
                    }
                  : undefined
              }
            >
              {columns.map((c) => (
                <td
                  key={c.key}
                  className={clsx(
                    "px-5 py-3.5 align-middle text-foreground",
                    c.className,
                  )}
                >
                  {c.cell(row)}
                </td>
              ))}
            </motion.tr>
          ))}
        </motion.tbody>
      </table>
    </div>
  );
}

export function TableCaption({
  children,
  className,
}: PropsWithChildren<{ className?: string }>) {
  return (
    <div
      className={clsx(
        "px-4 py-2 text-xs text-foreground-subtle",
        className,
      )}
    >
      {children}
    </div>
  );
}
