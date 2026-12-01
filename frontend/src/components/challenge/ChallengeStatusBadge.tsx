import type { ChallengeStatus } from "../../api/types";

import { challengeStatusLabels } from "../../utils/challenge";

interface ChallengeStatusBadgeProps {
  status: ChallengeStatus;
}

export function ChallengeStatusBadge({ status }: ChallengeStatusBadgeProps) {
  const statusClass = status.toLowerCase().replaceAll("_", "-");

  return (
    <span className={`challenge-status challenge-status--${statusClass}`}>
      <span className="challenge-status-indicator" aria-hidden="true" />

      {challengeStatusLabels[status] ?? status}
    </span>
  );
}
