import type { CommandContext, CreateChallengeRequest, UUID } from "../api/types";

interface ChallengeTarget {
  challengeId: UUID;
  title: string;
}

interface BasicAction extends ChallengeTarget {
  action: "accept" | "cancel";
}

interface ConfirmAction extends ChallengeTarget {
  action: "confirm";
  creatorId: UUID;
  inviteeId: UUID;
}

export type ChallengeActionSelection =
  | BasicAction
  | (ConfirmAction & { winnerId: UUID | null });

export type CreateCommand = { action: "create"; request: CreateChallengeRequest };
export type ActionCommand = BasicAction | (ConfirmAction & { winnerId: UUID });
export type ChallengeWriteAction = ActionCommand["action"];
export type CommandDraft = CreateCommand | ActionCommand;
export type PendingCommand = CommandDraft & {
  context: CommandContext;
  retryAt: number;
};

export type CommandSlot = "create" | "action";

export function commandStorageKey(actorId: UUID, slot: CommandSlot, challengeId?: UUID) {
  const base = `pacto:pending:${slot === "create" ? "create-challenge" : "challenge-action"}:${actorId}`;
  return challengeId === undefined ? base : `${base}:${challengeId}`;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function isId(value: unknown): value is UUID {
  return typeof value === "string" && /^[a-f\d]{8}(?:-[a-f\d]{4}){3}-[a-f\d]{12}$/i.test(value);
}

function invalidRecord(): never {
  throw new Error("Invalid pending command record");
}

export function decodePendingCommand(
  raw: string,
  actorId: UUID,
  slot: CommandSlot,
): PendingCommand {
  const value: unknown = JSON.parse(raw);
  if (!isRecord(value) || !isRecord(value.context)) invalidRecord();

  const { idempotencyKey } = value.context;
  const retryAt = "retryAt" in value ? value.retryAt : 0;
  if (value.context.actorId !== actorId || typeof idempotencyKey !== "string" ||
      !idempotencyKey.trim() || typeof retryAt !== "number" ||
      !Number.isSafeInteger(retryAt) || retryAt < 0) {
    invalidRecord();
  }

  const metadata = { context: { actorId, idempotencyKey }, retryAt };
  if (slot === "create") {
    // Older create records have no action discriminator.
    if (("action" in value && value.action !== "create") || !isRecord(value.request)) {
      invalidRecord();
    }

    const { inviteeId, title, description, stakePerParticipant } = value.request;
    if (!isId(inviteeId) || inviteeId === actorId ||
        typeof title !== "string" || !title.trim() || title.length > 160 ||
        (description !== null && typeof description !== "string") ||
        typeof stakePerParticipant !== "number" ||
        !Number.isSafeInteger(stakePerParticipant) || stakePerParticipant <= 0) {
      invalidRecord();
    }

    return {
      ...metadata,
      action: "create",
      request: { inviteeId, title, description, stakePerParticipant },
    };
  }

  const { action, challengeId, title, creatorId, inviteeId, winnerId } = value;
  if (!isId(challengeId) || typeof title !== "string") invalidRecord();

  if (action === "accept" || action === "cancel") {
    return { ...metadata, action, challengeId, title };
  }

  if (action !== "confirm" || !isId(creatorId) || !isId(inviteeId) ||
      creatorId === inviteeId || (actorId !== creatorId && actorId !== inviteeId) ||
      (winnerId !== creatorId && winnerId !== inviteeId)) {
    invalidRecord();
  }

  return { ...metadata, action, challengeId, title, creatorId, inviteeId, winnerId };
}
