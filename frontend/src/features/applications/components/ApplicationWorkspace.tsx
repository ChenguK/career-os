import { useEffect, useImperativeHandle, useRef, useState, type ReactNode, type Ref } from "react";

/** Presentation only. Closing or resizing never starts, cancels or replaces application work. */
export type ApplicationWorkspaceHandle = { close: () => void };
export default function ApplicationWorkspace({
  title,
  children,
  ref,
  initialOpen = false,
}: {
  title: string;
  children: ReactNode;
  ref?: Ref<ApplicationWorkspaceHandle>;
  initialOpen?: boolean;
}) {
  const dialog = useRef<HTMLDialogElement>(null);
  const trigger = useRef<HTMLButtonElement>(null);
  const [expanded, setExpanded] = useState(false);
  useEffect(() => {
    const element = dialog.current;
    const restore = () => trigger.current?.focus();
    element?.addEventListener("close", restore);
    return () => element?.removeEventListener("close", restore);
  }, []);
  function open() {
    if (dialog.current?.showModal) {
      dialog.current.showModal();
    } else {
      dialog.current?.setAttribute("open", "");
    }
  }
  function close() {
    dialog.current?.close?.();
    dialog.current?.removeAttribute("open");
    trigger.current?.focus();
  }
  useEffect(() => {
    if (initialOpen) {
      open();
    }
  }, [initialOpen]);
  useImperativeHandle(ref, () => ({ close }));
  return (
    <>
      <button ref={trigger} type="button" onClick={open}>
        Open Application Workspace
      </button>
      <dialog
        ref={dialog}
        className={`add-application-drawer application-workspace${expanded ? " expanded" : ""}`}
        aria-labelledby="application-workspace-heading"
        onCancel={(event) => {
          event.preventDefault();
          close();
        }}
      >
        <header>
          <h2 id="application-workspace-heading">Application Workspace</h2>
          <button
            type="button"
            aria-expanded={expanded}
            onClick={() => setExpanded((value) => !value)}
          >
            {expanded ? "Restore size" : "Expand"}
          </button>
          <button type="button" onClick={close}>
            Close workspace
          </button>
        </header>
        <p>{title}</p>
        {children}
      </dialog>
    </>
  );
}
