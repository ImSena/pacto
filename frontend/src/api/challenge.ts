import { post } from "./client";

import type {
  UUID,
  ChallengeResponse,
  CommandContext,
  CreateChallengeRequest,
  ConfirmChallengeRequest,
} from "./types";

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
