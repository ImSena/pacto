import { useRef, useState } from "react";
import type { FormEvent } from "react";

import { ApiError } from "../../api/client";
import { createChallenge } from "../../api/challenge";

import type { UserResponse, CreateChallengeRequest } from "../../api/types";

import {
  readPendingCreate,
  savePendingCreate,
  clearPendingCreate,
} from "../../utils/pendingCreate";

import type { PendingCreateCommand } from "../../utils/pendingCreate";

import { formatCredits } from "../../utils/formatters";

interface CreateChallengeFormProps {
  activeUser: UserResponse;
  users: UserResponse[];
  onCreated: () => void;
}

function restorePendingCommand(actorId: string) {
  try {
    return {
      pending: readPendingCreate(actorId),
      error: null,
    };
  } catch {
    return {
      pending: null,
      error:
        "Não foi possível recuperar o armazenamento de operações pendentes.",
    };
  }
}

export function CreateChallengeForm({
  activeUser,
  users,
  onCreated,
}: CreateChallengeFormProps) {
  const invitees = users.filter((user) => user.id !== activeUser.id);

  const [initial] = useState(() => restorePendingCommand(activeUser.id));

  const [pending, setPending] = useState<PendingCreateCommand | null>(
    initial.pending,
  );

  const [isOpen, setIsOpen] = useState(initial.pending !== null);

  const [inviteeId, setInviteeId] = useState(
    initial.pending?.request.inviteeId ?? invitees[0]?.id ?? "",
  );

  const [title, setTitle] = useState(initial.pending?.request.title ?? "");

  const [description, setDescription] = useState(
    initial.pending?.request.description ?? "",
  );

  const [stake, setStake] = useState(
    initial.pending ? String(initial.pending.request.stakePerParticipant) : "",
  );

  const [submitting, setSubmitting] = useState(false);

  const [error, setError] = useState<string | null>(null);

  const [success, setSuccess] = useState<string | null>(null);

  const inFlight = useRef(false);

  const stakeValue = Number(stake);

  const validStake =
    Number.isSafeInteger(stakeValue) &&
    stakeValue > 0 &&
    Number.isSafeInteger(stakeValue * 2);

  function resetForm() {
    setInviteeId(invitees[0]?.id ?? "");
    setTitle("");
    setDescription("");
    setStake("");
  }

  async function executeCommand(
    command: PendingCreateCommand,
    firstAttempt: boolean,
  ) {
    if (inFlight.current) {
      return;
    }

    inFlight.current = true;

    setSubmitting(true);
    setError(null);
    setSuccess(null);

    try {
      await createChallenge(command.request, command.context);
    } catch (cause) {
      const message =
        cause instanceof Error
          ? cause.message
          : "Não foi possível criar o desafio.";

      const definitiveRejection =
        firstAttempt &&
        cause instanceof ApiError &&
        (cause.status === 400 || cause.status === 403);

      if (definitiveRejection) {
        try {
          clearPendingCreate(command.context);
          setPending(null);
          setError(message);
        } catch {
          setError(`${message}. Não foi possível limpar a operação pendente.`);
        }
      } else {
        setError(message);
      }

      inFlight.current = false;
      setSubmitting(false);

      return;
    }

    try {
      clearPendingCreate(command.context);

      setPending(null);
      resetForm();
      setIsOpen(false);

      setSuccess("Desafio criado com sucesso.");
    } catch {
      setError(
        "O servidor confirmou a criação, mas não foi possível limpar a operação pendente. Tente novamente com a mesma chave.",
      );
    } finally {
      inFlight.current = false;
      setSubmitting(false);
    }

    onCreated();
  }

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();

    if (inFlight.current || initial.error !== null) {
      return;
    }

    if (pending !== null) {
      void executeCommand(pending, false);
      return;
    }

    const normalizedTitle = title.trim();
    const normalizedDescription = description.trim();

    const validInvitee = invitees.some((user) => user.id === inviteeId);

    if (!validInvitee) {
      setError("Selecione um convidado válido.");
      return;
    }

    if (normalizedTitle.length === 0 || normalizedTitle.length > 160) {
      setError("O título deve conter entre 1 e 160 caracteres.");

      return;
    }

    if (!validStake) {
      setError(
        "Informe uma quantidade inteira e positiva de créditos dentro do limite suportado.",
      );

      return;
    }

    const request: CreateChallengeRequest = {
      inviteeId,
      title: normalizedTitle,
      description: normalizedDescription || null,
      stakePerParticipant: stakeValue,
    };

    let command: PendingCreateCommand;

    try {
      command = {
        context: {
          actorId: activeUser.id,
          idempotencyKey: crypto.randomUUID(),
        },
        request,
      };

      savePendingCreate(command);
    } catch {
      setError(
        "Não foi possível preparar a operação com segurança. Nenhuma requisição foi enviada. Recarregue a página e tente novamente.",
      );

      return;
    }

    setPending(command);

    void executeCommand(command, true);
  }

  function closeForm() {
    if (pending !== null || inFlight.current) {
      return;
    }

    setError(null);
    setIsOpen(false);
    resetForm();
  }

  return (
    <div className="challenge-create-container">
      {initial.error !== null && (
        <div
          className="challenge-form-feedback challenge-form-feedback--error"
          role="alert"
        >
          {initial.error} Recarregue a página antes de iniciar uma nova
          operação.
        </div>
      )}

      {success !== null && (
        <div
          className="challenge-form-feedback challenge-form-feedback--success"
          role="status"
        >
          {success}
        </div>
      )}

      {!isOpen && (
        <button
          className="primary-button"
          type="button"
          disabled={initial.error !== null || invitees.length === 0}
          onClick={() => {
            setSuccess(null);
            setIsOpen(true);
          }}
        >
          + Novo desafio
        </button>
      )}

      {isOpen && (
        <section
          className="challenge-create-panel"
          aria-labelledby="create-challenge-title"
        >
          <div className="challenge-form-heading">
            <h2 id="create-challenge-title">Novo desafio</h2>

            <p>Defina um compromisso com outro participante.</p>
          </div>

          {pending !== null && !submitting && (
            <div
              className="challenge-form-feedback challenge-form-feedback--warning"
              role="status"
            >
              Existe uma operação pendente. Uma nova tentativa utilizará a mesma
              chave de idempotência e os mesmos dados.
            </div>
          )}

          {error !== null && (
            <div
              className="challenge-form-feedback challenge-form-feedback--error"
              role="alert"
            >
              {error}
            </div>
          )}

          <form
            className="challenge-form"
            onSubmit={handleSubmit}
            aria-busy={submitting}
          >
            <fieldset
              className="challenge-form-fields"
              disabled={submitting || pending !== null}
            >
              <div className="challenge-form-field">
                <label htmlFor="challenge-creator">Criador</label>

                <input
                  id="challenge-creator"
                  value={activeUser.displayName}
                  readOnly
                />
              </div>

              <div className="challenge-form-field">
                <label htmlFor="challenge-invitee">Convidado</label>

                <select
                  id="challenge-invitee"
                  value={inviteeId}
                  required
                  onChange={(event) => setInviteeId(event.target.value)}
                >
                  <option value="">Selecione um participante</option>

                  {invitees.map((user) => (
                    <option key={user.id} value={user.id}>
                      {user.displayName}
                    </option>
                  ))}
                </select>
              </div>

              <div className="challenge-form-field">
                <label htmlFor="challenge-title">Título</label>

                <input
                  id="challenge-title"
                  value={title}
                  maxLength={160}
                  required
                  placeholder="Ex.: Desafio de programação"
                  onChange={(event) => setTitle(event.target.value)}
                />

                <span className="challenge-form-hint">
                  {title.length}/160 caracteres
                </span>
              </div>

              <div className="challenge-form-field">
                <label htmlFor="challenge-description">
                  Descrição (opcional)
                </label>

                <textarea
                  id="challenge-description"
                  value={description}
                  rows={4}
                  placeholder="Descreva as condições do desafio."
                  onChange={(event) => setDescription(event.target.value)}
                />
              </div>

              <div className="challenge-form-field">
                <label htmlFor="challenge-stake">
                  Créditos por participante
                </label>

                <input
                  id="challenge-stake"
                  type="number"
                  min={1}
                  max={Math.floor(Number.MAX_SAFE_INTEGER / 2)}
                  step={1}
                  required
                  value={stake}
                  placeholder="20"
                  onChange={(event) => setStake(event.target.value)}
                />
              </div>
            </fieldset>

            <div className="challenge-form-summary">
              <div className="challenge-form-summary-row">
                <span>Contribuição individual</span>

                <strong>
                  {validStake ? formatCredits(stakeValue) : "—"} créditos
                </strong>
              </div>

              <div className="challenge-form-summary-total">
                <span>Valor total do desafio</span>

                <strong>
                  {validStake ? formatCredits(stakeValue * 2) : "—"} créditos
                </strong>
              </div>

              <p>
                Os créditos somente serão reservados após o aceite do convidado.
              </p>
            </div>

            <div className="challenge-form-actions">
              <button
                className="challenge-secondary-button"
                type="button"
                onClick={closeForm}
                disabled={submitting || pending !== null}
              >
                Fechar
              </button>

              <button
                className="primary-button"
                type="submit"
                disabled={submitting}
              >
                {submitting
                  ? "Enviando..."
                  : pending !== null
                    ? "Tentar novamente"
                    : "Criar desafio"}
              </button>
            </div>
          </form>
        </section>
      )}
    </div>
  );
}
