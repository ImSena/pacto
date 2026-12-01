import type {
  ChallengeStatus,
  ChallengeViewResponse,
  UUID,
  UserResponse,
} from "../api/types";

import type { ChallengeWriteAction } from "./pendingCommand";

export type ChallengeFilter =
  | "all"
  | "open"
  | "in-progress"
  | "finished"
  | "disputed";

export const challengeStatusLabels: Record<ChallengeStatus, string> = {
  OPEN: "Aguardando aceite",
  ACCEPTED: "Aceito",
  AWAITING_RESULT: "Aguardando resultado",
  SETTLED: "Liquidado",
  DISPUTED: "Em disputa",
  CANCELLED: "Cancelado",
};

export function getUserName(userId: UUID, users: UserResponse[]): string {
  return (
    users.find((user) => user.id === userId)?.displayName ??
    "Participante desconhecido"
  );
}

export function hasConfirmed(
  view: ChallengeViewResponse,
  actorId: UUID,
): boolean {
  return view.confirmations.some(
    (confirmation) => confirmation.participantId === actorId,
  );
}

export function getChallengeAction(
  view: ChallengeViewResponse,
  actorId: UUID,
): ChallengeWriteAction | null {
  const { challenge } = view;

  const isCreator = challenge.creatorId === actorId;
  const isInvitee = challenge.inviteeId === actorId;

  if (!isCreator && !isInvitee) {
    return null;
  }

  switch (challenge.status) {
    case "OPEN":
      return isCreator ? "cancel" : "accept";

    case "ACCEPTED":
    case "AWAITING_RESULT":
      return hasConfirmed(view, actorId) ? null : "confirm";

    case "SETTLED":
    case "DISPUTED":
    case "CANCELLED":
      return null;
  }
}

export function matchesChallengeFilter(
  status: ChallengeStatus,
  filter: ChallengeFilter,
): boolean {
  switch (filter) {
    case "all":
      return true;

    case "open":
      return status === "OPEN";

    case "in-progress":
      return status === "ACCEPTED" || status === "AWAITING_RESULT";

    case "finished":
      return status === "SETTLED" || status === "CANCELLED";

    case "disputed":
      return status === "DISPUTED";
  }
}
