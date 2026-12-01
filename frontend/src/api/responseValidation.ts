import type {
  ChallengeResponse, ChallengeViewResponse, UserResponse,
  WalletBalanceResponse, WalletStatementResponse,
} from "./types";

function record(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function text(value: unknown): value is string {
  return typeof value === "string";
}

function nullableText(value: unknown): value is string | null {
  return value === null || text(value);
}

export function isChallenge(value: unknown): value is ChallengeResponse {
  return record(value) && text(value.id) && text(value.creatorId) &&
    text(value.inviteeId) && text(value.title) && nullableText(value.description) &&
    Number.isInteger(value.stakePerParticipant) && text(value.createdAt) &&
    nullableText(value.acceptedAt) && nullableText(value.settledAt) &&
    ["OPEN", "ACCEPTED", "AWAITING_RESULT", "SETTLED", "DISPUTED", "CANCELLED"]
      .some((status) => status === value.status);
}

export function isChallengeView(value: unknown): value is ChallengeViewResponse {
  return record(value) && isChallenge(value.challenge) && nullableText(value.winnerId) &&
    Array.isArray(value.confirmations) && value.confirmations.every(
      (item: unknown) => record(item) && text(item.participantId) &&
        text(item.winnerId) && text(item.createdAt),
    );
}

export function isChallengeList(value: unknown): value is ChallengeViewResponse[] {
  return Array.isArray(value) && value.every(isChallengeView);
}

export function isUserList(value: unknown): value is UserResponse[] {
  return Array.isArray(value) && value.every(
    (user: unknown) => record(user) && text(user.id) && text(user.displayName),
  );
}

export function isWalletBalance(value: unknown): value is WalletBalanceResponse {
  return record(value) && text(value.userId) && text(value.walletId) &&
    [value.availableBalance, value.reservedBalance, value.totalBalance].every(Number.isInteger);
}

export function isWalletStatement(value: unknown): value is WalletStatementResponse {
  return record(value) &&
    [value.page, value.size, value.totalElements, value.totalPages].every(Number.isInteger) &&
    Array.isArray(value.content) && value.content.every(
      (item: unknown) => record(item) && text(item.entryId) && text(item.transactionId) &&
        Number.isInteger(item.delta) && text(item.createdAt) &&
        ["INITIAL_GRANT", "RESERVE", "SETTLE"].some((kind) => kind === item.kind) &&
        ["USER_AVAILABLE", "CHALLENGE_ESCROW", "SYSTEM_ISSUANCE"]
          .some((type) => type === item.accountType),
    );
}
