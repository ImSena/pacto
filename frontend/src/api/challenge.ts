import { get, post } from "./client";
import { isChallenge, isChallengeList, isChallengeView } from "./responseValidation";

import type {
  UUID,
  CommandContext,
  CreateChallengeRequest,
  ConfirmChallengeRequest,
} from "./types";

export function getChallenges(actorId: UUID, signal?: AbortSignal) {
  return get("/api/challenges", isChallengeList, signal, {
    "X-Actor-Id": actorId,
  });
}

export function getChallengeById(
  challengeId: UUID,
  actorId: UUID,
  signal?: AbortSignal,
) {
  return get(`/api/challenges/${challengeId}`, isChallengeView, signal, {
    "X-Actor-Id": actorId,
  });
}

export function createChallenge(
  request: CreateChallengeRequest,
  context: CommandContext,
) {
  return post("/api/challenges", isChallenge, context, request);
}

export function acceptChallenge(challengeId: UUID, context: CommandContext) {
  return post(
    `/api/challenges/${challengeId}/accept`,
    isChallenge,
    context,
  );
}

export function confirmChallenge(
  challengeId: UUID,
  request: ConfirmChallengeRequest,
  context: CommandContext,
) {
  return post(
    `/api/challenges/${challengeId}/confirm`,
    isChallenge,
    context,
    request,
  );
}

export function cancelChallenge(challengeId: UUID, context: CommandContext) {
  return post(
    `/api/challenges/${challengeId}/cancel`,
    isChallenge,
    context,
  );
}
