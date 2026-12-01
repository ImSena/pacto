import type {
  ChallengeViewResponse,
  UserResponse,
  UUID,
} from "../../api/types";

import type { ChallengeWriteAction } from "../../utils/pendingCommand";

import {
  getChallengeAction,
  getUserName,
  hasConfirmed,
} from "../../utils/challenge";

import { formatCredits, formatDateTime } from "../../utils/formatters";

import { ChallengeStatusBadge } from "./ChallengeStatusBadge";

interface ChallengeCardProps {
  view: ChallengeViewResponse;
  actorId: UUID;
  users: UserResponse[];
  actionsDisabled: boolean;
  pendingAction?: ChallengeWriteAction;

  onAction: (view: ChallengeViewResponse, action: ChallengeWriteAction, trigger: HTMLElement) => void;
}

const actionLabels: Record<ChallengeWriteAction, string> = {
  accept: "Aceitar desafio",
  cancel: "Cancelar desafio",
  confirm: "Confirmar resultado",
};

const pendingActionLabels: Record<ChallengeWriteAction, string> = {
  accept: "Retomar aceite",
  cancel: "Retomar cancelamento",
  confirm: "Retomar confirmação",
};

export function ChallengeCard({
  view,
  actorId,
  users,
  actionsDisabled,
  pendingAction,
  onAction,
}: ChallengeCardProps) {
  const { challenge, confirmations, winnerId } = view;

  const isCreator = challenge.creatorId === actorId;

  const action = pendingAction ?? getChallengeAction(view, actorId);

  const alreadyConfirmed = hasConfirmed(view, actorId);

  const creatorName = getUserName(challenge.creatorId, users);

  const inviteeName = getUserName(challenge.inviteeId, users);

  const showConfirmedResults =
    challenge.status === "SETTLED" || challenge.status === "DISPUTED";

  return (
    <article className="challenge-card" tabIndex={-1}>
      <div className="challenge-card-header">
        <ChallengeStatusBadge status={challenge.status} />

        <span className="challenge-role">
          {isCreator ? "Criador" : "Convidado"}
        </span>
      </div>

      <div className="challenge-card-heading">
        <h2>{challenge.title}</h2>

        {challenge.description && <p>{challenge.description}</p>}
      </div>

      <div className="challenge-participants">
        <div className="challenge-participant">
          <span>Criador</span>

          <strong>{creatorName}</strong>
        </div>

        <div className="challenge-participant">
          <span>Convidado</span>

          <strong>{inviteeName}</strong>
        </div>
      </div>

      <div className="challenge-stakes">
        <div className="challenge-stake">
          <span>Por participante</span>

          <strong>
            {formatCredits(challenge.stakePerParticipant)} créditos
          </strong>
        </div>

        <div className="challenge-stake">
          <span>Valor do desafio</span>

          <strong>
            {formatCredits(challenge.stakePerParticipant * 2)} créditos
          </strong>
        </div>
      </div>

      {challenge.status !== "OPEN" && challenge.status !== "CANCELLED" && (
        <div className="challenge-confirmations">
          <div className="challenge-confirmations-header">
            <span>Confirmações</span>

            <strong>{confirmations.length}/2</strong>
          </div>

          <div className="challenge-confirmation-grid">
            {[challenge.creatorId, challenge.inviteeId].map((participantId) => {
              const confirmation = confirmations.find(
                (item) => item.participantId === participantId,
              );

              const confirmed = confirmation !== undefined;

              return (
                <div className="challenge-confirmation" key={participantId}>
                  <span>{getUserName(participantId, users)}</span>

                  <strong
                    className={
                      confirmed
                        ? "confirmation-completed"
                        : "confirmation-pending"
                    }
                  >
                    {confirmed ? "Confirmado" : "Pendente"}
                  </strong>

                  {showConfirmedResults && confirmation && (
                    <span>
                      Vencedor indicado:{" "}
                      {getUserName(confirmation.winnerId, users)}
                    </span>
                  )}
                </div>
              );
            })}
          </div>
        </div>
      )}

      {challenge.status === "SETTLED" && winnerId && (
        <div className="challenge-result challenge-result--success">
          <span>Vencedor oficial</span>

          <strong>{getUserName(winnerId, users)}</strong>

          <p>
            Total liquidado: {formatCredits(challenge.stakePerParticipant * 2)}{" "}
            créditos.
          </p>

          {challenge.settledAt && (
            <span>
              Liquidado em{" "}
              <time dateTime={challenge.settledAt}>
                {formatDateTime(challenge.settledAt)}
              </time>
            </span>
          )}
        </div>
      )}

      {challenge.status === "DISPUTED" && (
        <div className="challenge-result challenge-result--danger">
          <strong>Resultados divergentes</strong>

          <p>
            Os participantes indicaram vencedores diferentes. Os créditos
            permanecem em custódia.
          </p>

          <p>
            Total em custódia:{" "}
            {formatCredits(challenge.stakePerParticipant * 2)} créditos.
          </p>
        </div>
      )}

      {challenge.status === "CANCELLED" && (
        <div className="challenge-result">
          <p>Desafio cancelado antes do aceite.</p>
        </div>
      )}

      {challenge.status === "AWAITING_RESULT" && alreadyConfirmed && (
        <div className="challenge-result">
          <p>Você já confirmou o resultado. Aguarde o outro participante.</p>
        </div>
      )}

      <div className="challenge-card-footer">
        <span className="challenge-created-at">
          Criado em{" "}
          <time dateTime={challenge.createdAt}>
            {formatDateTime(challenge.createdAt)}
          </time>
        </span>

        {action !== null && (
          <button
            className={
              action === "cancel" ? "challenge-danger-button" : "primary-button"
            }
            type="button"
            disabled={actionsDisabled && pendingAction === undefined}
            aria-haspopup="dialog"
            onClick={(event) => onAction(view, action, event.currentTarget)}
          >
            {pendingAction ? pendingActionLabels[pendingAction] : actionLabels[action]}
          </button>
        )}
      </div>
    </article>
  );
}
