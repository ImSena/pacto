interface StatementPaginationProps {
  page: number;
  totalPages: number | null;
  canGoPrevious: boolean;
  canGoNext: boolean;
  onPrevious: () => void;
  onNext: () => void;
}

export function StatementPagination({
  page,
  totalPages,
  canGoPrevious,
  canGoNext,
  onPrevious,
  onNext,
}: StatementPaginationProps) {
  if (totalPages === 0 && !canGoPrevious) {
    return null;
  }

  return (
    <nav className="statement-pagination" aria-label="Paginação do extrato">
      <button
        className="pagination-button"
        type="button"
        onClick={onPrevious}
        disabled={!canGoPrevious}
      >
        ← Anterior
      </button>

      <span className="pagination-information" aria-live="polite">
        {totalPages !== null && totalPages > 0 && page < totalPages
          ? `Página ${page + 1} de ${totalPages}`
          : `Página ${page + 1}`}
      </span>

      <button
        className="pagination-button"
        type="button"
        onClick={onNext}
        disabled={!canGoNext}
      >
        Próxima →
      </button>
    </nav>
  );
}
