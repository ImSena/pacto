import type {
  LedgerAccountType,
  LedgerTransactionKind,
  WalletStatementEntryResponse,
} from "../../api/types";

import { formatDateTime, formatSignedCredits } from "../../utils/formatters";

const transactionLabels: Record<LedgerTransactionKind, string> = {
  INITIAL_GRANT: "Concessão inicial",
  RESERVE: "Reserva de créditos",
  SETTLE: "Liquidação",
};

const accountLabels: Record<LedgerAccountType, string> = {
  USER_AVAILABLE: "Disponível",
  CHALLENGE_ESCROW: "Custódia",
  SYSTEM_ISSUANCE: "Emissão",
};

interface StatementTableProps {
  entries: WalletStatementEntryResponse[];
}

function getDeltaClass(delta: number): string {
  if (delta > 0) {
    return "statement-delta--positive";
  }

  if (delta < 0) {
    return "statement-delta--negative";
  }

  return "statement-delta--neutral";
}

export function StatementTable({ entries }: StatementTableProps) {
  return (
    <div className="statement-table-wrapper">
      <table className="statement-table" aria-label="Lançamentos contábeis">
        <thead>
          <tr>
            <th scope="col">Movimentação</th>
            <th scope="col">Conta</th>
            <th scope="col">Data e horário</th>

            <th scope="col" className="statement-value-column">
              Créditos
            </th>
          </tr>
        </thead>

        <tbody>
          {entries.map((entry) => (
            <tr key={entry.entryId}>
              <td className="statement-transaction">
                {transactionLabels[entry.kind] ?? entry.kind}
              </td>

              <td>
                <span
                  className={`statement-account statement-account--${entry.accountType.toLowerCase()}`}
                >
                  {accountLabels[entry.accountType] ?? entry.accountType}
                </span>
              </td>

              <td className="statement-date">
                <time dateTime={entry.createdAt}>
                  {formatDateTime(entry.createdAt)}
                </time>
              </td>

              <td className={`statement-delta ${getDeltaClass(entry.delta)}`}>
                {formatSignedCredits(entry.delta)}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
