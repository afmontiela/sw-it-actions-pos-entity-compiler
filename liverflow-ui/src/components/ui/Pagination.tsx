import { Button } from "./Button";

interface PaginationProps {
  page: number;
  pageSize: number;
  totalCount: number;
  onPageChange: (nextPage: number) => void;
}

export function Pagination({
  page,
  pageSize,
  totalCount,
  onPageChange,
}: PaginationProps) {
  const totalPages = Math.max(1, Math.ceil(totalCount / pageSize));
  const current = Math.max(0, page);
  const canPrev = current > 0;
  const canNext = current + 1 < totalPages;

  const first = totalCount === 0 ? 0 : current * pageSize + 1;
  const last = Math.min(totalCount, (current + 1) * pageSize);

  return (
    <div className="flex items-center justify-between gap-4 px-4 py-3 text-sm text-foreground-muted">
      <div>
        {totalCount === 0
          ? "0 resultados"
          : `${first.toLocaleString()}–${last.toLocaleString()} de ${totalCount.toLocaleString()}`}
      </div>
      <div className="flex items-center gap-2">
        <span>
          Página <span className="font-semibold text-foreground">{current + 1}</span> de{" "}
          {totalPages}
        </span>
        <Button
          size="sm"
          variant="ghost"
          disabled={!canPrev}
          onClick={() => onPageChange(current - 1)}
          aria-label="Página anterior"
        >
          ← Anterior
        </Button>
        <Button
          size="sm"
          variant="ghost"
          disabled={!canNext}
          onClick={() => onPageChange(current + 1)}
          aria-label="Página siguiente"
        >
          Siguiente →
        </Button>
      </div>
    </div>
  );
}
