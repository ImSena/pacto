import type { ChallengeViewResponse } from "../../api/types";

import { matchesChallengeFilter } from "../../utils/challenge";

import type { ChallengeFilter } from "../../utils/challenge";

interface ChallengeFiltersProps {
  challenges: ChallengeViewResponse[];
  activeFilter: ChallengeFilter;
  onChange: (filter: ChallengeFilter) => void;
}

const filters: {
  value: ChallengeFilter;
  label: string;
}[] = [
  {
    value: "all",
    label: "Todos",
  },
  {
    value: "open",
    label: "Abertos",
  },
  {
    value: "in-progress",
    label: "Em andamento",
  },
  {
    value: "finished",
    label: "Finalizados",
  },
  {
    value: "disputed",
    label: "Em disputa",
  },
];

export function ChallengeFilters({
  challenges,
  activeFilter,
  onChange,
}: ChallengeFiltersProps) {
  return (
    <div
      className="challenge-filters"
      role="group"
      aria-label="Filtrar desafios"
    >
      {filters.map((filter) => {
        const count = challenges.filter((view) =>
          matchesChallengeFilter(view.challenge.status, filter.value),
        ).length;

        return (
          <button
            key={filter.value}
            type="button"
            className={
              activeFilter === filter.value
                ? "challenge-filter challenge-filter--active"
                : "challenge-filter"
            }
            aria-pressed={activeFilter === filter.value}
            onClick={() => onChange(filter.value)}
          >
            {filter.label}

            <span className="challenge-filter-count">{count}</span>
          </button>
        );
      })}
    </div>
  );
}
