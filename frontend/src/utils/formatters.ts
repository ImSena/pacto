const creditFormatter = new Intl.NumberFormat("pt-BR", {
  maximumFractionDigits: 0,
});

const signedCreditFormatter = new Intl.NumberFormat("pt-BR", {
  maximumFractionDigits: 0,
  signDisplay: "exceptZero",
});

const dateTimeFormatter = new Intl.DateTimeFormat("pt-BR", {
  dateStyle: "short",
  timeStyle: "short",
});

export function formatCredits(value: number): string {
  return creditFormatter.format(value);
}

export function formatSignedCredits(value: number): string {
  return signedCreditFormatter.format(value);
}

export function formatDateTime(value: string): string {
  const date = new Date(value);

  if (Number.isNaN(date.getTime())) {
    return "Data indisponível";
  }

  return dateTimeFormatter.format(date);
}
