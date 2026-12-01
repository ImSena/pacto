import { get } from "./client";
import { isWalletBalance, isWalletStatement } from "./responseValidation";

import type { UUID } from "./types";

export function getWalletBalance(userId: UUID, signal?: AbortSignal) {
  return get(
    `/api/users/${userId}/wallet/balance`,
    isWalletBalance,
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

  return get(
    `/api/users/${userId}/wallet/statement?${params}`,
    isWalletStatement,
    signal,
  );
}
