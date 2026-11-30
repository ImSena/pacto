import { useEffect, useState } from "react";

import { getWalletBalance } from "../api/wallet";

import type { UUID, WalletBalanceResponse } from "../api/types";

export type WalletBalanceState =
  | {
      status: "loading";
    }
  | {
      status: "error";
      message: string;
    }
  | {
      status: "ready";
      balance: WalletBalanceResponse;
    };

interface WalletBalanceResult {
  userId: UUID;
  attempt: number;
  state: WalletBalanceState;
}

export function useWalletBalance(userId: UUID) {
  const [result, setResult] = useState<WalletBalanceResult | null>(null);

  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    const controller = new AbortController();

    async function loadBalance() {
      try {
        const { data } = await getWalletBalance(userId, controller.signal);

        if (controller.signal.aborted) {
          return;
        }

        setResult({
          userId,
          attempt,
          state: {
            status: "ready",
            balance: data,
          },
        });
      } catch (error) {
        if (controller.signal.aborted) {
          return;
        }

        setResult({
          userId,
          attempt,
          state: {
            status: "error",
            message:
              error instanceof Error
                ? error.message
                : "Unable to load wallet balance",
          },
        });
      }
    }

    void loadBalance();

    return () => controller.abort();
  }, [userId, attempt]);

  const state: WalletBalanceState =
    result !== null && result.userId === userId && result.attempt === attempt
      ? result.state
      : { status: "loading" };

  function reload() {
    setAttempt((current) => current + 1);
  }

  return {
    state,
    reload,
  };
}
