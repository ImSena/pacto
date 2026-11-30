import type { UUID } from "../../api/types";

import { useWalletStatement } from "../../hooks/useWalletStatement";
import { formatCredits } from "../../utils/formatters";

import { StatementTable } from "./StatementTable";
import { StatementPagination } from "./StatementPagination";

interface WalletStatementPanelProps {
  userId: UUID;
}

export function WalletStatementPanel({ userId }: WalletStatementPanelProps) {
  const {
    state,
    page,
    canGoPrevious,
    canGoNext,
    previousPage,
    nextPage,
    reload,
  } = useWalletStatement(userId);

  return (
    <section
      className="statement-panel"
      aria-labelledby="statement-title"
      aria-busy={state.status === "loading"}
    >
      <div className="statement-header">
        <div className="statement-heading">
          <h2 id="statement-title">Extrato contábil</h2>

          {state.status === "ready" ? (
            <p>
              {formatCredits(state.statement.totalElements)}{" "}
              {state.statement.totalElements === 1
                ? "lançamento registrado"
                : "lançamentos registrados"}
            </p>
          ) : (
            <p>Histórico de movimentações.</p>
          )}
        </div>

        <button
          className="wallet-refresh-button"
          type="button"
          onClick={reload}
          disabled={state.status === "loading"}
        >
          Atualizar extrato
        </button>
      </div>

      {state.status === "loading" && (
        <div className="statement-status" role="status">
          <h3>Carregando movimentações</h3>

          <p>Consultando o histórico contábil.</p>
        </div>
      )}

      {state.status === "error" && (
        <div className="statement-status statement-status--error">
          <h3>Não foi possível consultar o extrato</h3>

          <p role="alert">{state.message}</p>

          <button className="primary-button" type="button" onClick={reload}>
            Tentar novamente
          </button>
        </div>
      )}

      {state.status === "ready" && (
        <>
          {state.statement.content.length === 0 ? (
            <div className="statement-status">
              <h3>Nenhuma movimentação</h3>

              <p>
                {state.statement.totalElements === 0
                  ? "Sua carteira ainda não possui lançamentos."
                  : "Não existem lançamentos nesta página."}
              </p>
            </div>
          ) : (
            <StatementTable entries={state.statement.content} />
          )}
        </>
      )}

      <StatementPagination
        page={page}
        totalPages={
          state.status === "ready" ? state.statement.totalPages : null
        }
        canGoPrevious={canGoPrevious}
        canGoNext={canGoNext}
        onPrevious={previousPage}
        onNext={nextPage}
      />
    </section>
  );
}
