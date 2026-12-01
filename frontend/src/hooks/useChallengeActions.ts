import { useRef, useState } from "react";

import { ApiError } from "../api/client";

import {
  acceptChallenge,
  cancelChallenge,
  confirmChallenge,
} from "../api/challenge";

import type { UUID, ChallengeViewResponse, CommandContext } from "../api/types";

import { getChallengeAction } from "../utils/challenge";

import {
  readPendingChallengeAction,
  savePendingChallengeAction,
  clearPendingChallengeAction,
} from "../utils/pendingChallengeAction";

import type {
  ChallengeWriteAction,
  ChallengeActionSelection,
  PendingChallengeAction,
} from "../utils/pendingChallengeAction";

export interface ChallengeActionsResult {
  currentAction: ChallengeActionSelection | null;
  hasPending: boolean;
  submitting: boolean;
  error: string | null;
  success: string | null;
  storageError: string | null;
  actionsDisabled: boolean;

  selectAction: (
    view: ChallengeViewResponse,
    action: ChallengeWriteAction,
  ) => void;

  selectWinner: (winnerId: UUID) => void;

  dismissSelection: () => void;

  execute: () => Promise<void>;
}

interface InitialState {
  pending: PendingChallengeAction | null;
  error: string | null;
}

const successMessages: Record<ChallengeWriteAction, string> = {
  accept: "Desafio aceito com sucesso.",
  cancel: "Desafio cancelado com sucesso.",
  confirm: "Resultado registrado com sucesso.",
};

function restorePendingAction(actorId: UUID): InitialState {
  try {
    return {
      pending: readPendingChallengeAction(actorId),
      error: null,
    };
  } catch {
    return {
      pending: null,
      error: "Não foi possível recuperar as ações pendentes.",
    };
  }
}

async function sendCommand(command: PendingChallengeAction): Promise<void> {
  switch (command.action) {
    case "accept":
      await acceptChallenge(command.challengeId, command.context);

      return;

    case "cancel":
      await cancelChallenge(command.challengeId, command.context);

      return;

    case "confirm":
      await confirmChallenge(
        command.challengeId,
        {
          winnerId: command.winnerId,
        },
        command.context,
      );

      return;
  }
}

export function useChallengeActions(
  actorId: UUID,
  onChanged: () => void,
): ChallengeActionsResult {
  const [initial] = useState<InitialState>(() => restorePendingAction(actorId));

  const [pending, setPending] = useState<PendingChallengeAction | null>(
    initial.pending,
  );

  const [selection, setSelection] = useState<ChallengeActionSelection | null>(
    null,
  );

  const [submitting, setSubmitting] = useState(false);

  const [error, setError] = useState<string | null>(null);

  const [success, setSuccess] = useState<string | null>(null);

  const inFlight = useRef(false);

  const currentAction = pending ?? selection;

  function selectAction(
    view: ChallengeViewResponse,
    action: ChallengeWriteAction,
  ): void {
    if (
      inFlight.current ||
      pending !== null ||
      selection !== null ||
      initial.error !== null
    ) {
      return;
    }

    if (getChallengeAction(view, actorId) !== action) {
      return;
    }

    const { challenge } = view;

    setError(null);
    setSuccess(null);

    if (action === "confirm") {
      setSelection({
        challengeId: challenge.id,
        title: challenge.title,
        action,
        creatorId: challenge.creatorId,
        inviteeId: challenge.inviteeId,
        winnerId: null,
      });

      return;
    }

    setSelection({
      challengeId: challenge.id,
      title: challenge.title,
      action,
    });
  }

  function selectWinner(winnerId: UUID): void {
    if (
      inFlight.current ||
      pending !== null ||
      selection === null ||
      selection.action !== "confirm"
    ) {
      return;
    }

    const validWinner =
      winnerId === selection.creatorId || winnerId === selection.inviteeId;

    if (!validWinner) {
      return;
    }

    setError(null);

    setSelection({
      ...selection,
      winnerId,
    });
  }

  function dismissSelection(): void {
    if (inFlight.current || pending !== null) {
      return;
    }

    setSelection(null);
    setError(null);
  }

  async function execute(): Promise<void> {
    if (inFlight.current || currentAction === null || initial.error !== null) {
      return;
    }

    if (currentAction.action === "confirm" && currentAction.winnerId === null) {
      setError("Selecione o vencedor antes de confirmar.");

      return;
    }

    inFlight.current = true;

    setSubmitting(true);
    setError(null);
    setSuccess(null);

    const firstAttempt = pending === null;

    try {
      let command: PendingChallengeAction;

      try {
        if (pending !== null) {
          command = pending;
        } else {
          const context: CommandContext = {
            actorId,
            idempotencyKey: crypto.randomUUID(),
          };

          if (currentAction.action === "confirm") {
            const winnerId = currentAction.winnerId;

            if (winnerId === null) {
              setError("Selecione um vencedor.");
              return;
            }

            command = {
              ...currentAction,
              winnerId,
              context,
            };
          } else {
            command = {
              ...currentAction,
              context,
            };
          }
        }

        savePendingChallengeAction(command);

        setPending(command);
        setSelection(null);
      } catch {
        setError(
          "Não foi possível preparar a operação com segurança. Nenhuma requisição foi enviada. Recarregue a página.",
        );

        return;
      }

      try {
        await sendCommand(command);
      } catch (cause) {
        const message =
          cause instanceof Error
            ? cause.message
            : "Não foi possível executar a operação.";

        const definitiveRejection =
          firstAttempt &&
          cause instanceof ApiError &&
          [400, 403, 404, 409].includes(cause.status);

        if (definitiveRejection) {
          try {
            clearPendingChallengeAction(command.context);

            setPending(null);
            setError(message);
          } catch {
            setError(
              `${message}. Não foi possível limpar a operação pendente.`,
            );
          }

          onChanged();
        } else {
          setError(message);
        }

        return;
      }

      try {
        clearPendingChallengeAction(command.context);

        setPending(null);

        setSuccess(successMessages[command.action]);
      } catch {
        setError(
          "O servidor confirmou a operação, mas não foi possível limpar o registro pendente. Tente novamente com a mesma chave.",
        );
      }

      onChanged();
    } finally {
      inFlight.current = false;
      setSubmitting(false);
    }
  }

  return {
    currentAction,
    hasPending: pending !== null,
    submitting,
    error,
    success,
    storageError: initial.error,

    actionsDisabled:
      currentAction !== null || submitting || initial.error !== null,

    selectAction,
    selectWinner,
    dismissSelection,
    execute,
  };
}
