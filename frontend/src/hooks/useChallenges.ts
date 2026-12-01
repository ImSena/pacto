import { useEffect, useState } from "react";
import { apiErrorMessage } from "../api/errors";

import { getChallenges } from "../api/challenge";

import type { UUID, ChallengeViewResponse } from "../api/types";

export type ChallengesState =
  | {
      status: "loading";
    }
  | {
      status: "error";
      message: string;
    }
  | {
      status: "ready";
    };

interface ChallengesResult {
  actorId: UUID;
  attempt: number;
  refresh: number;
  state: ChallengesState;
  challenges: ChallengeViewResponse[] | null;
}

export function useChallenges(actorId: UUID, refresh: number) {
  const [result, setResult] = useState<ChallengesResult | null>(null);

  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    const controller = new AbortController();

    async function loadChallenges() {
      try {
        const { data } = await getChallenges(actorId, controller.signal);

        if (controller.signal.aborted) {
          return;
        }

        setResult({
          actorId,
          attempt,
          refresh,
          state: { status: "ready" },
          challenges: data,
        });
      } catch (error) {
        if (controller.signal.aborted) {
          return;
        }

        setResult((previous) => ({
          actorId,
          attempt,
          refresh,
          state: { status: "error", message: apiErrorMessage(error) },
          challenges: previous?.actorId === actorId ? previous.challenges : null,
        }));
      }
    }

    void loadChallenges();

    return () => controller.abort();
  }, [actorId, attempt, refresh]);

  const state: ChallengesState =
    result !== null && result.actorId === actorId && result.attempt === attempt && result.refresh === refresh
      ? result.state
      : { status: "loading" };

  function reload() {
    setAttempt((current) => current + 1);
  }

  return {
    state,
    challenges: result?.actorId === actorId ? result.challenges : null,
    reload,
  };
}
