import type { UserResponse } from "../api/types";

import { useUser } from "../hooks/useUser";
import { useWalletBalance } from "../hooks/useWalletBalance";

import { WalletOverview } from "../components/wallet/WalletOverview";
import { WalletStatementPanel } from "../components/wallet/WalletStatementPanel";

import "../styles/wallet.css";

interface WalletContentProps {
  activeUser: UserResponse;
}

function WalletContent({ activeUser }: WalletContentProps) {
  const { state, reload } = useWalletBalance(activeUser.id);

  return (
    <>
      <div className="wallet-page-header">
        <section className="page-introduction">
          <span className="eyebrow">{activeUser.displayName} — Wallet</span>

          <h1 className="page-title">Minha carteira</h1>

          <p className="page-description">
            Acompanhe seus créditos disponíveis, valores reservados e
            movimentações.
          </p>
        </section>

        <button
          className="wallet-refresh-button"
          type="button"
          onClick={reload}
          disabled={state.status !== "ready"}
        >
          Atualizar saldo
        </button>
      </div>

      {state.status === "loading" && (
        <section className="placeholder-panel" role="status">
          <h2>Carregando saldo...</h2>

          <p>Consultando sua carteira.</p>
        </section>
      )}

      {state.status === "error" && (
        <section
          className="status-panel status-panel--error"
          style={{ marginTop: 32 }}
        >
          <h2>Não foi possível consultar o saldo</h2>

          <p role="alert">{state.message}</p>

          <button className="primary-button" type="button" onClick={reload}>
            Tentar novamente
          </button>
        </section>
      )}

      {state.status === "ready" && <WalletOverview balance={state.balance} />}

      <WalletStatementPanel userId={activeUser.id} />
    </>
  );
}

export function WalletPage() {
  const { state } = useUser();

  if (state.status !== "ready") {
    return null;
  }

  return (
    <WalletContent key={state.activeUser.id} activeUser={state.activeUser} />
  );
}
