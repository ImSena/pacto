import type { ChallengeCommand } from "../../hooks/useChallengeCommand";

interface CommandFeedbackProps {
  command: ChallengeCommand;
  showSuccess?: boolean;
}

export function CommandFeedback({ command, showSuccess = false }: CommandFeedbackProps) {
  return (
    <>
      {showSuccess && command.success && (
        <div className="challenge-form-feedback challenge-form-feedback--success" role="status">
          {command.success}
        </div>
      )}
      {command.error && (
        <div className="challenge-form-feedback challenge-form-feedback--error" role="alert">
          {command.error}
        </div>
      )}
      {command.storageError && (
        <div className="challenge-form-feedback challenge-form-feedback--error" role="alert">
          {command.storageError}
        </div>
      )}
      {command.pending && !command.submitting && (
        <div className="challenge-form-feedback challenge-form-feedback--warning" role="status">
          {!command.success && "O resultado da operação pendente permanece desconhecido. "}
          {command.coolingDown
            ? "Aguarde o intervalo informado pelo servidor para tentar novamente."
            : "Uma nova tentativa usará a mesma chave e os mesmos dados. Você também pode atualizar a listagem para consultar o estado atual."}
        </div>
      )}
    </>
  );
}
