import { get, post } from "./client";

import type {
  UUID,
  ChallengeResponse,
  ChallengeViewResponse,
  CommandContext,
  CreateChallengeRequest,
  ConfirmChallengeRequest,
} from "./types";

export function getChallenges(actorId: UUID, signal?: AbortSignal) {
  return get<ChallengeViewResponse[]>("/api/challenges", signal, {
    "X-Actor-Id": actorId,
  });
}

export function getChallengeById(
  challengeId: UUID,
  actorId: UUID,
  signal?: AbortSignal,
) {
  return get<ChallengeViewResponse>(`/api/challenges/${challengeId}`, signal, {
    "X-Actor-Id": actorId,
  });
}

export function createChallenge(
  request: CreateChallengeRequest,
  context: CommandContext,
) {
  return post<ChallengeResponse>("/api/challenges", context, request);
}

export function acceptChallenge(challengeId: UUID, context: CommandContext) {
  return post<ChallengeResponse>(
    `/api/challenges/${challengeId}/accept`,
    context,
  );
}

export function confirmChallenge(
  challengeId: UUID,
  request: ConfirmChallengeRequest,
  context: CommandContext,
) {
  return post<ChallengeResponse>(
    `/api/challenges/${challengeId}/confirm`,
    context,
    request,
  );
}

export function cancelChallenge(challengeId: UUID, context: CommandContext) {
  return post<ChallengeResponse>(
    `/api/challenges/${challengeId}/cancel`,
    context,
  );
}
