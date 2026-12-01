import { ApiError, InvalidResponseError, NetworkError } from "./client";

const imfFixdate = /^[A-Z][a-z]{2}, (\d{2}) ([A-Z][a-z]{2}) (\d{4}) (\d{2}:\d{2}:\d{2}) GMT$/;
const rfc850 = /^[A-Z][a-z]+, (\d{2})-([A-Z][a-z]{2})-(\d{2}) (\d{2}:\d{2}:\d{2}) GMT$/;
const asctime = /^[A-Z][a-z]{2} ([A-Z][a-z]{2}) ( \d|\d{2}) (\d{2}:\d{2}:\d{2}) (\d{4})$/;

function parseHttpDate(input: string, now: number): number {
  const legacy = asctime.exec(input);
  const match = imfFixdate.exec(input) ?? rfc850.exec(input);
  if (!match && !legacy) return NaN;

  const [, day, month, year, time] = match ?? [
    "", legacy?.[2], legacy?.[1], legacy?.[4], legacy?.[3],
  ];
  const date = (fullYear: number) => Date.parse(`${month} ${day} ${fullYear} ${time} GMT`);
  let fullYear = Number(year);
  if (year?.length === 2) {
    const upperLimit = new Date(now);
    upperLimit.setUTCFullYear(upperLimit.getUTCFullYear() + 50);
    const upperYear = upperLimit.getUTCFullYear();
    fullYear += Math.floor(upperYear / 100) * 100;
    if (fullYear > upperYear || date(fullYear) > upperLimit.getTime()) fullYear -= 100;
  }

  const timestamp = date(fullYear);
  return new Date(timestamp).getUTCDate() === Number(day) ? timestamp : NaN;
}

export function retryDeadline(value: string | null, now = Date.now()): number {
  const input = value?.trim() ?? "";
  if (/^\d+$/.test(input)) {
    const seconds = Number(input);
    return seconds === 0 ? 0 : Math.min(now + seconds * 1000, Number.MAX_SAFE_INTEGER);
  }
  const date = parseHttpDate(input, now);
  return Number.isFinite(date) && date > now ? date : 0;
}

export function isDefinitiveRejection(error: unknown, firstAttempt: boolean) {
  return firstAttempt && error instanceof ApiError &&
    error.problem?.type === "about:blank" && error.problem.status === error.status &&
    [400, 403, 404, 409].includes(error.status);
}

export function apiErrorMessage(error: unknown): string {
  if (error instanceof NetworkError) return "Falha de comunicação com o servidor.";
  if (error instanceof InvalidResponseError) return "O servidor retornou uma resposta inválida.";
  if (!(error instanceof ApiError)) return "Ocorreu uma falha inesperada.";

  switch (error.status) {
    case 400: return "O servidor rejeitou os dados enviados.";
    case 403: return "Participante inválido ou sem permissão para esta operação.";
    case 404: return "O recurso solicitado não foi encontrado.";
    case 409:
      // The backend uses about:blank for every conflict. Detail is presentation only.
      return conflictMessage(error.problem?.detail);
    case 429:
    case 502:
    case 503:
    case 504:
      return "O serviço está temporariamente indisponível.";
    default:
      return "O servidor retornou um erro inesperado.";
  }
}

function conflictMessage(detail: string | undefined): string {
  if (detail === "Insufficient available balance to accept challenge") {
    return "Saldo disponível insuficiente para aceitar o desafio.";
  }
  if (detail === "Idempotency-Key has already been used with a different payload") {
    return "A chave de idempotência já está associada a outros dados.";
  }
  if (detail?.startsWith("Cannot transtion challenge from ")) {
    return "O estado atual do desafio impede esta operação.";
  }
  if (/^Participant [\da-f-]+ has already confirmed challenge [\da-f-]+$/i.test(detail ?? "")) {
    return "O participante já confirmou o resultado deste desafio.";
  }
  return "O servidor retornou um conflito. Atualize a listagem para consultar o estado do desafio.";
}
