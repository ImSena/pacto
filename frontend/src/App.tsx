import { Route, Routes } from "react-router-dom";

import { AppShell } from "./components/layout/AppShell";
import { useUser } from "./hooks/useUser";

import { HomePage } from "./pages/HomePage";
import { WalletPage } from "./pages/WalletPage";
import { ChallengesPage } from "./pages/ChallengesPage";
import { NotFoundPage } from "./pages/NotFoundPage";

import "./styles/layout.css";

function App() {
  const { state, reload } = useUser();

  return (
    <AppShell>
      {state.status === "loading" && (
        <section className="status-panel" role="status">
          <h2>Carregando participantes</h2>

          <p>Estabelecendo comunicação com o servidor.</p>
        </section>
      )}

      {state.status === "error" && (
        <section className="status-panel status-panel--error">
          <h2>Não foi possível iniciar o PACTO</h2>

          <p role="alert">{state.message}</p>

          <button className="primary-button" type="button" onClick={reload}>
            Tentar novamente
          </button>
        </section>
      )}

      {state.status === "ready" && (
        <Routes>
          <Route
            path="/"
            element={<HomePage displayName={state.activeUser.displayName} />}
          />

          <Route path="/wallet" element={<WalletPage />} />

          <Route path="/challenges" element={<ChallengesPage />} />

          <Route path="*" element={<NotFoundPage />} />
        </Routes>
      )}
    </AppShell>
  );
}

export default App;
