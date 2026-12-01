export type UUID = string;

export type ChallengeStatus =
  | "OPEN"
  | "ACCEPTED"
  | "AWAITING_RESULT"
  | "SETTLED"
  | "DISPUTED"
  | "CANCELLED";

export type LedgerTransactionKind = "INITIAL_GRANT" | "RESERVE" | "SETTLE";

export type LedgerAccountType =
  | "USER_AVAILABLE"
  | "CHALLENGE_ESCROW"
  | "SYSTEM_ISSUANCE";

export interface WalletBalanceResponse {
  userId: UUID;
  walletId: UUID;
  availableBalance: number;
  reservedBalance: number;
  totalBalance: number;
}

export interface WalletStatementEntryResponse {
  entryId: UUID;
  transactionId: UUID;
  kind: LedgerTransactionKind;
  accountType: LedgerAccountType;
  delta: number;
  createdAt: string;
}

export interface WalletStatementResponse {
  content: WalletStatementEntryResponse[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface ChallengeResponse {
  id: UUID;
  creatorId: UUID;
  inviteeId: UUID;
  title: string;
  description: string | null;
  stakePerParticipant: number;
  status: ChallengeStatus;
  createdAt: string;
  acceptedAt: string | null;
  settledAt: string | null;
}

export interface CreateChallengeRequest {
  inviteeId: UUID;
  title: string;
  description: string | null;
  stakePerParticipant: number;
}

export interface ConfirmChallengeRequest {
  winnerId: UUID;
}

export interface ProblemDetail {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  instance?: string;
}

export interface CommandContext {
  actorId: UUID;
  idempotencyKey: string;
}

export interface UserResponse {
  id: UUID;
  displayName: string;
}

export interface ConfirmationResponse {
  participantId: UUID;
  winnerId: UUID;
  createdAt: string;
}

export interface ChallengeViewResponse {
  challenge: ChallengeResponse;
  confirmations: ConfirmationResponse[];
  winnerId: UUID | null;
}
