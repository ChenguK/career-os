import type { ReactNode } from "react";
/** Workflow actions stay visible. Disclosures contain supplementary information only. */
export default function WorkflowActions({
  children,
  label = "Workflow actions",
}: {
  children: ReactNode;
  label?: string;
}) {
  return (
    <div
      role="group"
      aria-label={label}
      style={{ display: "flex", flexWrap: "wrap", gap: 8, marginBlock: 12 }}
    >
      {children}
    </div>
  );
}
