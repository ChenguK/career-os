import type { WritingWorkspace } from "../api/applicationsApi";

export default function WritingRevisionSource({
  data,
  unsaved,
}: {
  data: WritingWorkspace;
  unsaved: boolean;
}) {
  const source = data.source;
  const prohibited = data.aiPolicy === "AI_PROHIBITED";
  const eligible = data.authorship === "USER_AUTHORED";
  const assisted = ["AI_GENERATED", "AI_ASSISTED", "AI_GENERATED_USER_EDITED"].includes(
    data.authorship,
  );
  return (
    <section aria-label="Current writing source">
      <h4>{data.requestType === "STANDARD_COVER_LETTER" ? "Your cover letter" : "Your writing"}</h4>
      <p>Revision {data.revisionNumber}</p>
      <p>{unsaved ? "Your latest changes are being saved." : "Your latest changes are saved."}</p>
      {prohibited && (
        <p role="status">
          This employer requires applicant-written responses.{" "}
          {eligible
            ? "This version was written entirely by you and is eligible to use."
            : assisted
              ? "This version includes assisted wording and should not be submitted for this application."
              : "CareerOS cannot verify that this version was written entirely by you. Start an independent applicant-written version before using it."}
        </p>
      )}
      {!prohibited && (
        <p>
          {source?.kind === "SYSTEM_TEMPLATE"
            ? source.userEdited
              ? "Your edited draft started from a template."
              : "Starting template — add your letter’s main content."
            : source?.kind === "ASSISTED"
              ? source.userEdited
                ? "Your edits to an assisted draft — review its wording and facts."
                : "Assisted draft — review its wording and facts."
              : source?.kind === "BASIC"
                ? "Basic CareerOS draft — review before use."
                : source?.kind === "USER_AUTHORED"
                  ? "Applicant-written version."
                  : "Original source not recorded."}
        </p>
      )}
    </section>
  );
}
