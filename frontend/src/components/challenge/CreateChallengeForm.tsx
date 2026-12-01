import { useState } from "react";
import type { FormEvent } from "react";

import type { UserResponse } from "../../api/types";
import type { ChallengeCommand } from "../../hooks/useChallengeCommand";
import { ChallengeDialog } from "./ChallengeDialog";
import { CommandFeedback } from "./CommandFeedback";

import { formatCredits } from "../../utils/formatters";

interface CreateChallengeFormProps {
  activeUser: UserResponse;
  users: UserResponse[];
  command: ChallengeCommand;
}

export function CreateChallengeForm({
  activeUser,
  users,
  command,
}: CreateChallengeFormProps) {
  const invitees = users.filter((user) => user.id !== activeUser.id);

  const { submitting, success, storageError, coolingDown } = command;
  const pending = command.pending?.action === "create" ? command.pending : null;
  const [trigger, setTrigger] = useState<HTMLButtonElement | null>(null);
  const [draftInvitee, setInviteeId] = useState(invitees[0]?.id ?? "");
  const [draftTitle, setTitle] = useState("");
  const [draftDescription, setDescription] = useState("");
  const [draftStake, setStake] = useState("");
  const [error, setError] = useState<string | null>(null);

  const inviteeId = pending?.request.inviteeId ?? draftInvitee;
  const title = pending?.request.title ?? draftTitle;
  const description = pending ? pending.request.description ?? "" : draftDescription;
  const stake = pending ? String(pending.request.stakePerParticipant) : draftStake;
  const showForm = success === null || pending !== null;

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

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (submitting || coolingDown) return;

    setError(null);
    if (pending !== null) {
      void command.execute();
      return;
    }

    if (storageError !== null) return;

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

    void command.execute({
      action: "create",
      request: {
        inviteeId,
        title: normalizedTitle,
        description: normalizedDescription || null,
        stakePerParticipant: stakeValue,
      },
    });
  }

  function closeForm() {
    setTrigger(null);
    setError(null);
    if (pending === null) resetForm();
  }

  return (
    <div className="challenge-create-container">
      {trigger === null && <CommandFeedback command={command} />}

      <button
        className="primary-button"
        type="button"
        aria-haspopup="dialog"
        disabled={pending === null && (storageError !== null || invitees.length === 0)}
        onClick={(event) => {
          if (pending === null) command.clearFeedback();
          setTrigger(event.currentTarget);
        }}
      >
        {pending ? "Retomar criação" : "+ Novo desafio"}
      </button>

      {trigger !== null && (
        <ChallengeDialog
          titleId="create-challenge-title"
          title="Novo desafio"
          returnFocus={trigger}
          onDismiss={closeForm}
        >
          <CommandFeedback command={command} showSuccess />
          {error !== null && (
            <div
              className="challenge-form-feedback challenge-form-feedback--error"
              role="alert"
            >
              {error}
            </div>
          )}

          {showForm ? (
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
                >
                  Fechar
                </button>

                <button
                  className="primary-button"
                  type="submit"
                  disabled={submitting || coolingDown || (pending === null && storageError !== null)}
                >
                  {submitting
                    ? "Enviando..."
                    : pending !== null
                      ? "Tentar novamente"
                      : "Criar desafio"}
                </button>
              </div>
            </form>
          ) : (
            <div className="challenge-form-actions">
              <button className="primary-button" type="button" onClick={closeForm}>
                Fechar
              </button>
            </div>
          )}
        </ChallengeDialog>
      )}
    </div>
  );
}
