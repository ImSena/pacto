import { useState } from "react";
import type { UUID, ChallengeViewResponse } from "../api/types";
import { getChallengeAction } from "../utils/challenge";
import type { ChallengeActionSelection, ChallengeWriteAction } from "../utils/pendingCommand";
import type { ChallengeCommand } from "./useChallengeCommand";

export type ChallengeActionsResult = ReturnType<typeof useChallengeActions>;

export function useChallengeActions(actorId: UUID, command: ChallengeCommand) {
  const [selection, setSelection] = useState<ChallengeActionSelection | null>(null);
  const pending = command.pending?.action === "create" ? null : command.pending;
  const currentAction = pending ?? selection;
  const actionsDisabled = currentAction !== null || command.submitting || command.storageError !== null;

  function selectAction(view: ChallengeViewResponse, action: ChallengeWriteAction) {
    if (actionsDisabled || getChallengeAction(view, actorId) !== action) return;

    const { id: challengeId, title, creatorId, inviteeId } = view.challenge;
    command.clearFeedback();
    setSelection(action === "confirm"
      ? { action, challengeId, title, creatorId, inviteeId, winnerId: null }
      : { action, challengeId, title });
  }

  function selectWinner(winnerId: UUID) {
    if (!pending && !command.submitting && selection?.action === "confirm" &&
        (winnerId === selection.creatorId || winnerId === selection.inviteeId)) {
      setSelection({ ...selection, winnerId });
    }
  }

  function dismissSelection() {
    if (!command.submitting && !pending) setSelection(null);
  }

  async function execute() {
    if (pending) {
      await command.execute();
    } else if (selection?.action === "confirm") {
      if (selection.winnerId === null) return;
      setSelection(null);
      await command.execute({ ...selection, winnerId: selection.winnerId });
    } else if (selection) {
      setSelection(null);
      await command.execute(selection);
    }
  }

  return {
    command, currentAction, hasPending: pending !== null, actionsDisabled,
    selectAction, selectWinner, dismissSelection, execute,
  };
}
