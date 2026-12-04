import { useEffect, useRef, type ReactNode } from "react";

/** Native modal supplies keyboard containment, Escape cancellation and focus restoration. */
export default function WritingConfirmation({
  title,
  children,
  onCancel,
}: {
  title: string;
  children: ReactNode;
  onCancel: () => void;
}) {
  const dialog = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const element = dialog.current;
    if (!element) {
      return;
    }
    const previous = document.activeElement as HTMLElement | null;
    if (element.showModal) {
      element.showModal();
    } else {
      element.setAttribute("open", "");
    }
    element.querySelector<HTMLButtonElement>("[data-writing-cancel]")?.focus();
    return () => {
      if (element.close) {
        element.close();
      }
      previous?.focus();
    };
  }, []);
  return (
    <dialog
      className="writing-confirmation"
      ref={dialog}
      aria-label={title}
      aria-modal="true"
      onCancel={(event) => {
        event.preventDefault();
        onCancel();
      }}
    >
      <h4>{title}</h4>
      {children}
    </dialog>
  );
}
