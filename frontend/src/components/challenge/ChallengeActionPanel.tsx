import type { UserResponse } from "../../api/types";

import type { ChallengeActionsResult } from "../../hooks/useChallengeActions";

import type { ChallengeWriteAction } from "../../utils/pendingChallengeAction";

import { getUserName } from "../../utils/challenge";

interface ChallengeActionPanelProps {
  actions: ChallengeActionsResult;
  users: UserResponse[];
}

const actionTitles: Record<ChallengeWriteAction, string> = {
  accept: "Aceitar desafio",
  cancel: "Cancelar desafio",
  confirm: "Confirmar resultado",
};

const actionDescriptions: Record<ChallengeWriteAction, string> = {
  accept:
    "Ao aceitar, os créditos de ambos os participantes serão reservados em custódia.",

  cancel:
    "O desafio será encerrado sem movimentação de créditos. Essa ação não poderá ser desfeita.",

  confirm:
    "Selecione o vencedor do desafio. Sua confirmação será definitiva e não poderá ser alterada após o registro.",
};

const submitLabels: Record<ChallengeWriteAction, string> = {
  accept: "Confirmar aceite",
  cancel: "Confirmar cancelamento",
  confirm: "Registrar resultado",
};

export function ChallengeActionPanel({
  actions,
  users,
}: ChallengeActionPanelProps) {
  const {
    currentAction,
    hasPending,
    submitting,
    error,
    success,
    storageError,
    selectWinner,
    dismissSelection,
    execute,
  } = actions;

  if (
    currentAction === null &&
    error === null &&
    success === null &&
    storageError === null
  ) {
    return null;
  }

  const missingWinner =
    currentAction?.action === "confirm" && currentAction.winnerId === null;

  return (
    <div className="challenge-action-container">
      {storageError !== null && (
        <div
          className="challenge-form-feedback challenge-form-feedback--error"
          role="alert"
        >
          {storageError} Recarregue a página antes de iniciar outra operação.
        </div>
      )}

      {success !== null && (
        <div
          className="challenge-form-feedback challenge-form-feedback--success"
          role="status"
        >
          {success}
        </div>
      )}

      {error !== null && (
        <div
          className="challenge-form-feedback challenge-form-feedback--error"
          role="alert"
        >
          {error}
        </div>
      )}

      {currentAction !== null && (
        <section
          className="challenge-action-panel"
          aria-labelledby="challenge-action-title"
          aria-busy={submitting}
        >
          <h2 id="challenge-action-title">
            {actionTitles[currentAction.action]}
          </h2>

          <strong className="challenge-action-name">
            {currentAction.title}
          </strong>

          <p>{actionDescriptions[currentAction.action]}</p>

          {currentAction.action === "confirm" && (
            <>
              <div className="challenge-form-field">
                <label htmlFor="challenge-winner">Vencedor do desafio</label>

                <select
                  id="challenge-winner"
                  value={currentAction.winnerId ?? ""}
                  disabled={submitting || hasPending}
                  onChange={(event) => selectWinner(event.target.value)}
                >
                  <option value="" disabled>
                    Selecione o vencedor
                  </option>

                  <option value={currentAction.creatorId}>
                    {getUserName(currentAction.creatorId, users)}
                  </option>

                  <option value={currentAction.inviteeId}>
                    {getUserName(currentAction.inviteeId, users)}
                  </option>
                </select>
              </div>

              <div className="challenge-form-feedback challenge-form-feedback--warning">
                Se os dois participantes indicarem o mesmo vencedor, os créditos
                serão liquidados. Caso contrário, o desafio entrará em disputa e
                os créditos permanecerão em custódia.
              </div>
            </>
          )}

          {hasPending && !submitting && (
            <div
              className="challenge-form-feedback challenge-form-feedback--warning"
              role="status"
            >
              Existe uma operação pendente. A próxima tentativa utilizará a
              mesma chave de idempotência e os mesmos dados.
            </div>
          )}

          <div className="challenge-form-actions">
            <button
              className="challenge-secondary-button"
              type="button"
              disabled={submitting || hasPending}
              onClick={dismissSelection}
            >
              Voltar
            </button>

            <button
              className={
                currentAction.action === "cancel"
                  ? "challenge-danger-button"
                  : "primary-button"
              }
              type="button"
              disabled={submitting || storageError !== null || missingWinner}
              onClick={() => void execute()}
            >
              {submitting
                ? "Processando..."
                : hasPending
                  ? "Tentar novamente"
                  : submitLabels[currentAction.action]}
            </button>
          </div>
        </section>
      )}
    </div>
  );
}
