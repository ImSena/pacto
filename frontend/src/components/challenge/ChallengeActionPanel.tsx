import { ChallengeDialog } from "./ChallengeDialog";
import { CommandFeedback } from "./CommandFeedback";
import type { UserResponse } from "../../api/types";

import type { ChallengeActionsResult } from "../../hooks/useChallengeActions";

import type { ChallengeWriteAction } from "../../utils/pendingCommand";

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
    actionTrigger,
    resumeAction,
    command,
    selectWinner,
    dismissSelection,
    execute,
  } = actions;

  const { submitting, success, storageError, coolingDown } = command;

  if (currentAction === null || actionTrigger === null) {
    if (!actions.storageError && actions.pendingActions.size === 0) return null;
    return (
      <div className="challenge-action-container">
        {actions.storageError && (
          <div className="challenge-form-feedback challenge-form-feedback--error" role="alert">
            {actions.storageError}
          </div>
        )}
        {[...actions.pendingActions].map(([challengeId, pending]) => (
          <div key={challengeId}>
            <button
              className="challenge-secondary-button"
              type="button"
              aria-haspopup="dialog"
              onClick={(event) => resumeAction(challengeId, event.currentTarget)}
            >
              {actionTitles[pending.action]} — retomar em {pending.title}
            </button>
          </div>
        ))}
      </div>
    );
  }

  const { action } = currentAction;
  const canSubmit = success === null || hasPending;
  const missingWinner = action === "confirm" && currentAction.winnerId === null;

  return (
    <ChallengeDialog
      titleId="challenge-action-title"
      title={actionTitles[action]}
      returnFocus={actionTrigger}
      onDismiss={dismissSelection}
    >
      <div className="challenge-action-form" aria-busy={submitting}>
        <strong className="challenge-action-name">{currentAction.title}</strong>
        <CommandFeedback command={command} showSuccess />
        {canSubmit && <p>{actionDescriptions[action]}</p>}
        {canSubmit && action === "confirm" && (
          <>
            <div className="challenge-form-field">
              <label htmlFor="challenge-winner">Vencedor do desafio</label>
              <select
                id="challenge-winner"
                value={currentAction.winnerId ?? ""}
                disabled={submitting || hasPending}
                onChange={(event) => selectWinner(event.target.value)}
              >
                <option value="" disabled>Selecione o vencedor</option>
                <option value={currentAction.creatorId}>
                  {getUserName(currentAction.creatorId, users)}
                </option>
                <option value={currentAction.inviteeId}>
                  {getUserName(currentAction.inviteeId, users)}
                </option>
              </select>
            </div>
            <p className="challenge-form-feedback challenge-form-feedback--warning">
              Se os participantes concordarem, os créditos serão liquidados.
              Se indicarem vencedores diferentes, o desafio entrará em disputa
              e os créditos permanecerão em custódia.
            </p>
          </>
        )}
        <div className="challenge-form-actions">
          <button
            className="challenge-secondary-button"
            type="button"
            onClick={dismissSelection}
          >
            Fechar
          </button>
          {canSubmit && (
            <button
              className={action === "cancel" ? "challenge-danger-button" : "primary-button"}
              type="button"
              disabled={submitting || coolingDown || missingWinner ||
                (!hasPending && storageError !== null)}
              onClick={() => void execute()}
            >
              {submitting ? "Processando..." : hasPending ? "Tentar novamente" : submitLabels[action]}
            </button>
          )}
        </div>
      </div>
    </ChallengeDialog>
  );
}
