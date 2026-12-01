import type { CommandContext, UUID } from "../api/types";

export type ChallengeWriteAction = "accept" | "cancel" | "confirm";

interface BaseActionSelection {
  challengeId: UUID;
  title: string;
}

interface BasicActionSelection extends BaseActionSelection {
  action: "accept" | "cancel";
}

interface ConfirmActionSelection extends BaseActionSelection {
  action: "confirm";
  creatorId: UUID;
  inviteeId: UUID;
  winnerId: UUID | null;
}

export type ChallengeActionSelection =
  | BasicActionSelection
  | ConfirmActionSelection;

export type PendingChallengeAction = (
  | BasicActionSelection
  | (Omit<ConfirmActionSelection, "winnerId"> & {
      winnerId: UUID;
    })
) & {
  context: CommandContext;
};

function getStorageKey(actorId: UUID): string {
  return `pacto:pending:challenge-action:${actorId}`;
}

export function readPendingChallengeAction(
  actorId: UUID,
): PendingChallengeAction | null {
  const raw = sessionStorage.getItem(getStorageKey(actorId));

  if (raw === null) {
    return null;
  }

  const command = JSON.parse(raw) as PendingChallengeAction;

  if (
    !command ||
    command.context?.actorId !== actorId ||
    typeof command.context.idempotencyKey !== "string" ||
    command.context.idempotencyKey.length === 0 ||
    typeof command.challengeId !== "string" ||
    command.challengeId.length === 0 ||
    typeof command.title !== "string" ||
    (command.action !== "accept" &&
      command.action !== "cancel" &&
      command.action !== "confirm")
  ) {
    throw new Error("Invalid pending challenge action");
  }

  if (command.action === "confirm") {
    const validParticipants =
      typeof command.creatorId === "string" &&
      typeof command.inviteeId === "string" &&
      command.creatorId.length > 0 &&
      command.inviteeId.length > 0 &&
      command.creatorId !== command.inviteeId;

    const validActor =
      actorId === command.creatorId || actorId === command.inviteeId;

    const validWinner =
      command.winnerId === command.creatorId ||
      command.winnerId === command.inviteeId;

    if (!validParticipants || !validActor || !validWinner) {
      throw new Error("Invalid pending confirmation command");
    }
  }

  return command;
}

export function savePendingChallengeAction(
  command: PendingChallengeAction,
): void {
  const actorId = command.context.actorId;

  const current = readPendingChallengeAction(actorId);

  if (current !== null) {
    const sameCommand =
      current.context.idempotencyKey === command.context.idempotencyKey &&
      current.challengeId === command.challengeId &&
      current.action === command.action;

    if (!sameCommand) {
      throw new Error("Another pending challenge action already exists");
    }

    if (
      current.action === "confirm" &&
      command.action === "confirm" &&
      (current.winnerId !== command.winnerId ||
        current.creatorId !== command.creatorId ||
        current.inviteeId !== command.inviteeId)
    ) {
      throw new Error("Pending confirmation payload cannot be changed");
    }

    return;
  }

  sessionStorage.setItem(getStorageKey(actorId), JSON.stringify(command));
}

export function clearPendingChallengeAction(context: CommandContext): void {
  const current = readPendingChallengeAction(context.actorId);

  if (
    current !== null &&
    current.context.idempotencyKey === context.idempotencyKey
  ) {
    sessionStorage.removeItem(getStorageKey(context.actorId));
  }
}
