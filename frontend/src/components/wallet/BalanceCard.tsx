import { formatCredits } from "../../utils/formatters";

type BalanceVariant = "available" | "reserved";

interface BalanceCardProps {
  label: string;
  value: number;
  description: string;
  variant: BalanceVariant;
}

export function BalanceCard({
  label,
  value,
  description,
  variant,
}: BalanceCardProps) {
  return (
    <article className={`balance-card balance-card--${variant}`}>
      <div className="balance-card-header">
        <span className="balance-card-indicator" />

        <h2 className="balance-card-label">{label}</h2>
      </div>

      <div className="balance-card-amount">
        <strong className="balance-card-value">{formatCredits(value)}</strong>

        <span className="balance-card-unit">créditos</span>
      </div>

      <p className="balance-card-description">{description}</p>
    </article>
  );
}
