import { useUser } from "../../hooks/useUser";
import { UserSelector } from "./UserSelector";

export function Header() {
  const { state, selectUser } = useUser();

  return (
    <header className="app-header">
      <div className="header-content">
        <div className="brand">
          <div className="brand-symbol" aria-hidden="true">
            P
          </div>

          <div className="brand-content">
            <span className="brand-name">PACTO</span>

            <span className="brand-description">Desafios e créditos</span>
          </div>
        </div>

        {state.status === "ready" && (
          <UserSelector
            users={state.users}
            activeUser={state.activeUser}
            onSelect={selectUser}
          />
        )}
      </div>
    </header>
  );
}
