import type { WalletBalanceResponse } from "../../api/types";

import { formatCredits } from "../../utils/formatters";
import { BalanceCard } from "./BalanceCard";

interface WalletOverviewProps {
  balance: WalletBalanceResponse;
}

export function WalletOverview({ balance }: WalletOverviewProps) {
  const { availableBalance, reservedBalance, totalBalance } = balance;

  const availablePercentage =
    totalBalance > 0 ? (availableBalance / totalBalance) * 100 : 0;

  const reservedPercentage =
    totalBalance > 0 ? (reservedBalance / totalBalance) * 100 : 0;

  return (
    <section className="wallet-overview" aria-label="Visão geral da carteira">
      <article className="wallet-total-card">
        <div className="wallet-total-header">
          <h2>Saldo total</h2>

          <span className="wallet-credit-label">Créditos fictícios</span>
        </div>

        <div className="wallet-total-amount">
          <strong>{formatCredits(totalBalance)}</strong>

          <span>créditos</span>
        </div>

        <div className="wallet-distribution" aria-hidden="true">
          <div
            className="wallet-distribution-available"
            style={{
              width: `${availablePercentage}%`,
            }}
          />

          <div
            className="wallet-distribution-reserved"
            style={{
              width: `${reservedPercentage}%`,
            }}
          />
        </div>

        <div className="wallet-distribution-legend">
          <span className="wallet-legend-available">
            {Math.round(availablePercentage)}% disponível
          </span>

          <span className="wallet-legend-reserved">
            {Math.round(reservedPercentage)}% reservado
          </span>
        </div>
      </article>

      <div className="wallet-balance-grid">
        <BalanceCard
          label="Disponível"
          value={availableBalance}
          description="Créditos livres para novos desafios."
          variant="available"
        />

        <BalanceCard
          label="Reservado"
          value={reservedBalance}
          description="Créditos mantidos em custódia."
          variant="reserved"
        />
      </div>
    </section>
  );
}
