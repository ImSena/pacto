import { get } from "./client";

import type {
  UUID,
  WalletBalanceResponse,
  WalletStatementResponse,
} from "./types";

export function getWalletBalance(userId: UUID, signal?: AbortSignal) {
  return get<WalletBalanceResponse>(
    `/api/users/${userId}/wallet/balance`,
    signal,
  );
}

export function getWalletStatement(
  userId: UUID,
  page = 0,
  size = 20,
  signal?: AbortSignal,
) {
  const params = new URLSearchParams({
    page: String(page),
    size: String(size),
  });

  return get<WalletStatementResponse>(
    `/api/users/${userId}/wallet/statement?${params}`,
    signal,
  );
}
