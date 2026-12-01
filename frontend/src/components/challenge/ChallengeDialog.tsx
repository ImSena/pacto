import { useLayoutEffect, useRef } from "react";
import type { ReactNode } from "react";

interface ChallengeDialogProps {
  titleId: string;
  title: string;
  returnFocus: HTMLElement | null;
  onDismiss: () => void;
  children: ReactNode;
}

export function ChallengeDialog({
  titleId, title, returnFocus, onDismiss, children,
}: ChallengeDialogProps) {
  const dialogRef = useRef<HTMLDialogElement>(null);
  const titleRef = useRef<HTMLHeadingElement>(null);

  useLayoutEffect(() => {
    const dialog = dialogRef.current;
    if (!dialog) return;

    const card = returnFocus?.closest<HTMLElement>("article");
    dialog.showModal();
    titleRef.current?.focus({ preventScroll: true });

    return () => {
      dialog.close();
      const target = returnFocus?.isConnected && !returnFocus.matches(":disabled")
        ? returnFocus
        : card;
      target?.focus({ preventScroll: true });
    };
  }, [returnFocus]);

  return (
    <dialog
      ref={dialogRef}
      className="challenge-dialog"
      aria-labelledby={titleId}
      onCancel={(event) => {
        event.preventDefault();
        onDismiss();
      }}
    >
      <header className="challenge-dialog-header">
        <h2 id={titleId} ref={titleRef} tabIndex={-1}>{title}</h2>
        <button
          type="button"
          className="challenge-secondary-button challenge-dialog-close"
          aria-label="Fechar janela"
          onClick={onDismiss}
        >
          <span aria-hidden="true">×</span>
        </button>
      </header>
      <div className="challenge-dialog-body">{children}</div>
    </dialog>
  );
}
