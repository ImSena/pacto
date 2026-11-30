import { useEffect, useState } from "react";

import { getWalletStatement } from "../api/wallet";

import type { UUID, WalletStatementResponse } from "../api/types";

const PAGE_SIZE = 10;

export type WalletStatementState =
  | {
      status: "loading";
    }
  | {
      status: "error";
      message: string;
    }
  | {
      status: "ready";
      statement: WalletStatementResponse;
    };

interface StatementQuery {
  page: number;
  attempt: number;
}

interface WalletStatementResult {
  userId: UUID;
  query: StatementQuery;
  state: WalletStatementState;
}

export function useWalletStatement(userId: UUID) {
  const [query, setQuery] = useState<StatementQuery>({
    page: 0,
    attempt: 0,
  });

  const [result, setResult] = useState<WalletStatementResult | null>(null);

  useEffect(() => {
    const controller = new AbortController();

    async function loadStatement() {
      try {
        const { data } = await getWalletStatement(
          userId,
          query.page,
          PAGE_SIZE,
          controller.signal,
        );

        if (controller.signal.aborted) {
          return;
        }

        setResult({
          userId,
          query,
          state: {
            status: "ready",
            statement: data,
          },
        });
      } catch (error) {
        if (controller.signal.aborted) {
          return;
        }

        setResult({
          userId,
          query,
          state: {
            status: "error",
            message:
              error instanceof Error
                ? error.message
                : "Unable to load wallet statement",
          },
        });
      }
    }

    void loadStatement();

    return () => controller.abort();
  }, [userId, query]);

  const state: WalletStatementState =
    result !== null && result.userId === userId && result.query === query
      ? result.state
      : { status: "loading" };

  function goToPage(page: number) {
    if (!Number.isSafeInteger(page) || page < 0) {
      return;
    }

    setQuery((current) =>
      current.page === page
        ? current
        : {
            page,
            attempt: current.attempt + 1,
          },
    );
  }

  function reload() {
    setQuery((current) => ({
      ...current,
      attempt: current.attempt + 1,
    }));
  }

  const canGoPrevious = query.page > 0;

  const canGoNext =
    state.status === "ready" && query.page + 1 < state.statement.totalPages;

  function previousPage() {
    if (canGoPrevious) {
      goToPage(query.page - 1);
    }
  }

  function nextPage() {
    if (canGoNext) {
      goToPage(query.page + 1);
    }
  }

  return {
    state,
    page: query.page,
    pageSize: PAGE_SIZE,
    canGoPrevious,
    canGoNext,
    previousPage,
    nextPage,
    reload,
  };
}
