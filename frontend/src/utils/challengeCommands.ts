import { acceptChallenge, cancelChallenge, confirmChallenge, createChallenge } from "../api/challenge";
import { ApiError, InvalidResponseError } from "../api/client";
import { apiErrorMessage, isDefinitiveRejection, retryDeadline } from "../api/errors";
import type { UUID } from "../api/types";
import { commandStorageKey, decodePendingCommand } from "./pendingCommand";
import type { CommandSlot, CommandDraft, PendingCommand } from "./pendingCommand";

export interface CommandState {
  pending: PendingCommand | null;
  submitting: boolean;
  storageError: string | null;
  error: string | null;
  success: string | null;
  refresh: number;
  confirmations: number;
}

const successMessages: Record<CommandDraft["action"], string> = {
  create: "Desafio criado com sucesso.",
  accept: "Desafio aceito com sucesso.",
  cancel: "Desafio cancelado com sucesso.",
  confirm: "Resultado registrado com sucesso.",
};

const snapshots = new Map<string, CommandState>();
let revision = 0;
const listeners = new Set<() => void>();

export function subscribeToCommands(listener: () => void) {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

export function commandSnapshot(key: string) {
  return snapshots.get(key);
}

export function commandRevision() {
  return revision;
}

function publish(key: string, state: CommandState) {
  snapshots.set(key, state);
  revision += 1;
  listeners.forEach((listener) => listener());
}

function readCommand(key: string, actorId: UUID, slot: CommandSlot) {
  const raw = sessionStorage.getItem(key);
  return raw === null ? null : decodePendingCommand(raw, actorId, slot);
}

const recoveryError = "Não foi possível recuperar o registro de operações desta sessão.";

export const idleCommand: CommandState = {
  pending: null,
  submitting: false,
  storageError: null,
  error: null,
  success: null,
  refresh: 0,
  confirmations: 0,
};

function locateCommand(actorId: UUID, slot: CommandSlot, challengeId?: UUID) {
  const key = commandStorageKey(actorId, slot, challengeId);
  const pending = readCommand(key, actorId, slot);
  if (challengeId === undefined) return { key, pending };

  // A legacy record stays at its original key until this challenge is resolved.
  const legacyKey = commandStorageKey(actorId, "action");
  const legacy = readCommand(legacyKey, actorId, "action");
  if (pending && (pending.action === "create" || pending.challengeId !== challengeId)) {
    throw new Error("Pending command does not match its challenge");
  }
  if (legacy && legacy.action !== "create" && legacy.challengeId === challengeId) {
    if (pending) throw new Error("Conflicting pending command records");
    return { key: legacyKey, pending: legacy };
  }

  return { key, pending };
}

export function restoreCommand(actorId: UUID, slot: CommandSlot, challengeId?: UUID): CommandState {
  try {
    return { ...idleCommand, pending: locateCommand(actorId, slot, challengeId).pending };
  } catch {
    return { ...idleCommand, storageError: recoveryError };
  }
}

export function restoreActionCommands(actorId: UUID) {
  const states = new Map<UUID, CommandState>();
  const base = commandStorageKey(actorId, "action");
  const prefix = `${base}:`;
  try {
    const legacy = readCommand(base, actorId, "action");
    if (legacy && legacy.action !== "create") {
      states.set(legacy.challengeId, restoreCommand(actorId, "action", legacy.challengeId));
    }
    for (let index = 0; index < sessionStorage.length; index += 1) {
      const key = sessionStorage.key(index);
      if (key?.startsWith(prefix)) {
        const challengeId = key.slice(prefix.length);
        states.set(challengeId, restoreCommand(actorId, "action", challengeId));
      }
    }
    return { states, storageError: null };
  } catch {
    return { states, storageError: recoveryError };
  }
}

export function actionCommandSnapshots(actorId: UUID) {
  const prefix = `${commandStorageKey(actorId, "action")}:`;
  const states = new Map<UUID, CommandState>();
  for (const [key, state] of snapshots) {
    if (key.startsWith(prefix)) states.set(key.slice(prefix.length), state);
  }
  return states;
}

async function send(command: PendingCommand) {
  const { context } = command;
  if (command.action === "create") {
    const response = await createChallenge(command.request, context);
    if (response.status !== 201 || response.data.creatorId !== context.actorId ||
        response.data.inviteeId !== command.request.inviteeId) {
      throw new InvalidResponseError();
    }
    return;
  }

  const { challengeId } = command;
  const response = await (command.action === "confirm"
    ? confirmChallenge(challengeId, { winnerId: command.winnerId }, context)
    : command.action === "accept"
      ? acceptChallenge(challengeId, context)
      : cancelChallenge(challengeId, context));
  if (response.status !== 200 || response.data.id !== challengeId) {
    throw new InvalidResponseError();
  }
}

function sameCommand(left: PendingCommand, right: PendingCommand) {
  return JSON.stringify({ ...left, retryAt: 0 }) === JSON.stringify({ ...right, retryAt: 0 });
}

export async function executeCommand(
  actorId: UUID,
  slot: CommandSlot,
  visibleState: CommandState,
  draft?: CommandDraft,
  challengeId?: UUID,
) {
  const key = commandStorageKey(actorId, slot, challengeId);
  const state = commandSnapshot(key) ?? visibleState;
  if (state !== visibleState || state.submitting ||
      (state.pending?.retryAt ?? 0) > Date.now()) return;

  let command: PendingCommand;
  let storageKey: string;
  const firstAttempt = state.pending === null;
  try {
    const { key: locatedKey, pending: stored } = locateCommand(actorId, slot, challengeId);
    storageKey = locatedKey;
    if (state.pending !== null) {
      // The persisted payload stays authoritative across mounts and attempts.
      if (!stored || !sameCommand(stored, state.pending) || stored.retryAt > Date.now()) {
        throw new Error("Pending command changed");
      }
      command = stored;
    } else {
      if (stored !== null || !draft || (draft.action === "create") !== (slot === "create") ||
          (challengeId !== undefined && (draft.action === "create" || draft.challengeId !== challengeId))) {
        throw new Error("Cannot start a new command");
      }
      command = decodePendingCommand(JSON.stringify({
        ...draft,
        context: { actorId, idempotencyKey: crypto.randomUUID() },
      }), actorId, slot);
    }
    sessionStorage.setItem(storageKey, JSON.stringify(command));
  } catch {
    publish(key, {
      ...state,
      error: "Não foi possível preparar a operação com segurança. Nenhuma requisição foi enviada.",
      storageError: "Verifique o armazenamento da sessão e recarregue a página para recuperar o registro.",
    });
    return;
  }

  const submitting: CommandState = {
    ...state, pending: command, submitting: true, error: null, storageError: null,
    success: firstAttempt ? null : state.success,
  };
  publish(key, submitting);

  const result = await send(command).then(
    () => ({ ok: true as const }),
    (error: unknown) => ({ ok: false as const, error }),
  );

  const resolved = {
    ...submitting,
    submitting: false,
  };
  if (result.ok || isDefinitiveRejection(result.error, firstAttempt)) {
    resolved.refresh += 1;
    if (result.ok) {
      resolved.success = successMessages[command.action];
      if (!submitting.success) resolved.confirmations += 1;
    } else {
      resolved.error = apiErrorMessage(result.error);
    }

    try {
      const stored = readCommand(storageKey, actorId, slot);
      if (stored && !sameCommand(stored, command)) {
        throw new Error("Pending command changed before cleanup");
      }
      sessionStorage.removeItem(storageKey);
      resolved.pending = null;
    } catch {
      resolved.storageError = "Não foi possível remover o registro armazenado. A próxima tentativa usará a mesma chave.";
    }
  } else {
    resolved.error = apiErrorMessage(result.error);
    const retryAt = result.error instanceof ApiError ? retryDeadline(result.error.retryAfter) : 0;
    if (retryAt > 0) {
      resolved.pending = { ...command, retryAt };
      try {
        const stored = readCommand(storageKey, actorId, slot);
        if (!stored || !sameCommand(stored, command)) {
          throw new Error("Pending command changed before saving cooldown");
        }
        sessionStorage.setItem(storageKey, JSON.stringify(resolved.pending));
      } catch {
        resolved.storageError = "O prazo do retry só pôde ser mantido nesta página.";
      }
    }
  }

  publish(key, resolved);
}

export function clearCommandFeedback(actorId: UUID, slot: CommandSlot, challengeId?: UUID) {
  const key = commandStorageKey(actorId, slot, challengeId);
  const state = commandSnapshot(key);
  if (state && !state.pending && !state.submitting) {
    publish(key, { ...state, error: null, success: null });
  }
}
