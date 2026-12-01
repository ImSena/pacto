import { useState } from "react";

import type { UserResponse } from "../api/types";
import type { ChallengeFilter } from "../utils/challenge";

import { useUser } from "../hooks/useUser";
import { useChallenges } from "../hooks/useChallenges";
import { useChallengeActions } from "../hooks/useChallengeActions";

import { matchesChallengeFilter } from "../utils/challenge";

import { ChallengeCard } from "../components/challenge/ChallengeCard";
import { ChallengeFilters } from "../components/challenge/ChallengeFilters";
import { CreateChallengeForm } from "../components/challenge/CreateChallengeForm";
import { ChallengeActionPanel } from "../components/challenge/ChallengeActionPanel";

import "../styles/challenge.css";

interface ChallengesContentProps {
  activeUser: UserResponse;
  users: UserResponse[];
}

function ChallengesContent({ activeUser, users }: ChallengesContentProps) {
  const { state, reload } = useChallenges(activeUser.id);

  const [filter, setFilter] = useState<ChallengeFilter>("all");

  const actions = useChallengeActions(activeUser.id, reload);

  const challenges = state.status === "ready" ? state.challenges : [];

  const visibleChallenges = challenges.filter((view) =>
    matchesChallengeFilter(view.challenge.status, filter),
  );

  function handleChallengeCreated() {
    setFilter("all");
    reload();
  }

  return (
    <>
      <div className="challenges-page-header">
        <section className="page-introduction">
          <span className="eyebrow">{activeUser.displayName} — Challenges</span>

          <h1 className="page-title">Meus desafios</h1>

          <p className="page-description">
            Crie compromissos, acompanhe desafios e confirme seus resultados.
          </p>
        </section>

        <button
          className="challenge-secondary-button"
          type="button"
          onClick={reload}
          disabled={state.status === "loading"}
        >
          Atualizar desafios
        </button>
      </div>

      <CreateChallengeForm
        activeUser={activeUser}
        users={users}
        onCreated={handleChallengeCreated}
      />

      <ChallengeActionPanel actions={actions} users={users} />

      {state.status === "loading" && (
        <section className="challenge-empty-state" role="status">
          <h2>Carregando desafios</h2>

          <p>Consultando o servidor.</p>
        </section>
      )}

      {state.status === "error" && (
        <section className="challenge-empty-state challenge-empty-state--error">
          <h2>Não foi possível consultar os desafios</h2>

          <p role="alert">{state.message}</p>

          <button className="primary-button" type="button" onClick={reload}>
            Tentar novamente
          </button>
        </section>
      )}

      {state.status === "ready" && (
        <>
          <ChallengeFilters
            challenges={challenges}
            activeFilter={filter}
            onChange={setFilter}
          />

          {visibleChallenges.length === 0 ? (
            <section className="challenge-empty-state">
              <div className="challenge-empty-symbol" aria-hidden="true">
                P
              </div>

              <h2>
                {challenges.length === 0
                  ? "Nenhum desafio encontrado"
                  : "Nenhum desafio neste filtro"}
              </h2>

              <p>
                {challenges.length === 0
                  ? "Você ainda não possui desafios. Seus compromissos aparecerão aqui."
                  : "Não existem desafios correspondentes ao filtro selecionado."}
              </p>

              {challenges.length > 0 && (
                <button
                  className="challenge-secondary-button"
                  type="button"
                  onClick={() => setFilter("all")}
                >
                  Exibir todos
                </button>
              )}
            </section>
          ) : (
            <section className="challenge-grid" aria-label="Lista de desafios">
              {visibleChallenges.map((view) => (
                <ChallengeCard
                  key={view.challenge.id}
                  view={view}
                  actorId={activeUser.id}
                  users={users}
                  actionsDisabled={actions.actionsDisabled}
                  onAction={actions.selectAction}
                />
              ))}
            </section>
          )}
        </>
      )}
    </>
  );
}

export function ChallengesPage() {
  const { state } = useUser();

  if (state.status !== "ready") {
    return null;
  }

  return (
    <ChallengesContent
      key={state.activeUser.id}
      activeUser={state.activeUser}
      users={state.users}
    />
  );
}
