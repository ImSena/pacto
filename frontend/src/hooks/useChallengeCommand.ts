import { useEffect, useState, useSyncExternalStore } from "react";
import type { UUID } from "../api/types";
import {
  clearCommandFeedback, commandSnapshot, executeCommand, restoreCommand, subscribeToCommands,
} from "../utils/challengeCommands";
import { commandStorageKey } from "../utils/pendingCommand";
import type { CommandState } from "../utils/challengeCommands";
import type { CommandDraft, CommandSlot } from "../utils/pendingCommand";

// The caller is keyed by actor. In-flight commands outlive the mounted view.
export function useChallengeCommand(actorId: UUID, slot: CommandSlot) {
  const key = commandStorageKey(actorId, slot);
  const [initial] = useState(() => restoreCommand(actorId, slot));
  const state = useSyncExternalStore(
    subscribeToCommands,
    () => commandSnapshot(key) ?? initial,
  );
  return useCommandControls(actorId, slot, state);
}

export function useCommandControls(
  actorId: UUID,
  slot: CommandSlot,
  state: CommandState,
  challengeId?: UUID,
) {
  const retryAt = state.pending?.retryAt ?? 0;
  const [elapsedDeadline, setElapsedDeadline] = useState(0);

  useEffect(() => {
    if (retryAt === 0) return;

    let timer: ReturnType<typeof setTimeout>;
    function checkDeadline() {
      const remaining = retryAt - Date.now();
      if (remaining <= 0) {
        setElapsedDeadline(retryAt);
      } else {
        timer = setTimeout(checkDeadline, Math.min(remaining, 2_147_483_647));
      }
    }
    timer = setTimeout(checkDeadline, 0);
    return () => clearTimeout(timer);
  }, [retryAt]);

  return {
    ...state,
    coolingDown: retryAt > 0 && retryAt !== elapsedDeadline,
    execute: (draft?: CommandDraft) => executeCommand(actorId, slot, state, draft, challengeId),
    clearFeedback: () => clearCommandFeedback(actorId, slot, challengeId),
  };
}

export type ChallengeCommand = ReturnType<typeof useChallengeCommand>;
