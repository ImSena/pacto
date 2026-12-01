import { useState, useSyncExternalStore } from "react";
import type { UUID, ChallengeViewResponse } from "../api/types";
import { getChallengeAction } from "../utils/challenge";
import {
  actionCommandSnapshots, clearCommandFeedback, commandRevision, idleCommand,
  restoreActionCommands, subscribeToCommands,
} from "../utils/challengeCommands";
import type { ActionCommand, ChallengeActionSelection, ChallengeWriteAction } from "../utils/pendingCommand";
import { useCommandControls } from "./useChallengeCommand";

export type ChallengeActionsResult = ReturnType<typeof useChallengeActions>;

export function useChallengeActions(actorId: UUID) {
  const [selection, setSelection] = useState<ChallengeActionSelection | null>(null);
  const [actionTrigger, setActionTrigger] = useState<HTMLElement | null>(null);
  const [restored] = useState(() => restoreActionCommands(actorId));
  useSyncExternalStore(subscribeToCommands, commandRevision);

  const states = new Map([...restored.states, ...actionCommandSnapshots(actorId)]);
  const selectedId = selection?.challengeId;
  const selectedState = selectedId === undefined ? idleCommand : states.get(selectedId) ?? idleCommand;
  const command = useCommandControls(actorId, "action", selectedState, selectedId);
  const pending = command.pending?.action === "create" ? null : command.pending;
  const currentAction = pending ?? selection;

  const pendingActions = new Map<UUID, ActionCommand>();
  for (const [challengeId, state] of states) {
    if (state.pending && state.pending.action !== "create") {
      pendingActions.set(challengeId, state.pending);
    }
  }

  function isBlocked(challengeId: UUID) {
    return restored.storageError !== null || Boolean(states.get(challengeId)?.storageError);
  }

  function resumeAction(challengeId: UUID, trigger: HTMLElement) {
    const stored = pendingActions.get(challengeId);
    if (!stored) return;
    setSelection(stored);
    setActionTrigger(trigger);
  }

  function selectAction(view: ChallengeViewResponse, action: ChallengeWriteAction, trigger: HTMLElement) {
    const { id: challengeId, title, creatorId, inviteeId } = view.challenge;
    if (pendingActions.get(challengeId)?.action === action) {
      resumeAction(challengeId, trigger);
      return;
    }

    if (isBlocked(challengeId) || getChallengeAction(view, actorId) !== action) return;

    clearCommandFeedback(actorId, "action", challengeId);
    setActionTrigger(trigger);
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
    setActionTrigger(null);
    setSelection(null);
  }

  async function execute() {
    if (pending) {
      await command.execute();
    } else if (selection?.action === "confirm") {
      if (selection.winnerId === null) return;
      await command.execute({ ...selection, winnerId: selection.winnerId });
    } else if (selection) {
      await command.execute(selection);
    }
  }

  return {
    command, currentAction, hasPending: pending !== null, pendingActions,
    storageError: restored.storageError ?? [...states.values()].find((state) => state.storageError)?.storageError,
    refresh: [...states.values()].reduce((total, state) => total + state.refresh, 0),
    isBlocked, actionTrigger, resumeAction,
    selectAction, selectWinner, dismissSelection, execute,
  };
}
