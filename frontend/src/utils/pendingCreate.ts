import type {
  UUID,
  CommandContext,
  CreateChallengeRequest,
} from "../api/types";

export interface PendingCreateCommand {
  context: CommandContext;
  request: CreateChallengeRequest;
}

function getStorageKey(actorId: UUID): string {
  return `pacto:pending:create-challenge:${actorId}`;
}

export function readPendingCreate(actorId: UUID): PendingCreateCommand | null {
  const raw = sessionStorage.getItem(getStorageKey(actorId));

  if (raw === null) {
    return null;
  }

  const command = JSON.parse(raw) as PendingCreateCommand;

  if (
    !command ||
    command.context?.actorId !== actorId ||
    typeof command.context.idempotencyKey !== "string" ||
    command.context.idempotencyKey.length === 0 ||
    !command.request ||
    typeof command.request.inviteeId !== "string" ||
    command.request.inviteeId === actorId ||
    typeof command.request.title !== "string" ||
    command.request.title.trim().length === 0 ||
    command.request.title.length > 160 ||
    (command.request.description !== null &&
      typeof command.request.description !== "string") ||
    !Number.isSafeInteger(command.request.stakePerParticipant) ||
    command.request.stakePerParticipant <= 0
  ) {
    throw new Error("Invalid pending create command");
  }

  return command;
}

export function savePendingCreate(command: PendingCreateCommand): void {
  const { actorId } = command.context;

  if (readPendingCreate(actorId) !== null) {
    throw new Error("A pending create command already exists");
  }

  sessionStorage.setItem(getStorageKey(actorId), JSON.stringify(command));
}

export function clearPendingCreate(context: CommandContext): void {
  const current = readPendingCreate(context.actorId);

  if (
    current !== null &&
    current.context.idempotencyKey === context.idempotencyKey
  ) {
    sessionStorage.removeItem(getStorageKey(context.actorId));
  }
}
