import { useEffect, useState } from "react";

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
      challenges: ChallengeViewResponse[];
    };

interface ChallengesResult {
  actorId: UUID;
  attempt: number;
  state: ChallengesState;
}

export function useChallenges(actorId: UUID) {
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
          state: {
            status: "ready",
            challenges: data,
          },
        });
      } catch (error) {
        if (controller.signal.aborted) {
          return;
        }

        setResult({
          actorId,
          attempt,
          state: {
            status: "error",
            message:
              error instanceof Error
                ? error.message
                : "Unable to load challenges",
          },
        });
      }
    }

    void loadChallenges();

    return () => controller.abort();
  }, [actorId, attempt]);

  const state: ChallengesState =
    result !== null && result.actorId === actorId && result.attempt === attempt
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
