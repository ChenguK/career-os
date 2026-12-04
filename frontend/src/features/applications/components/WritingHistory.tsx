import { useState } from "react";
import type { WritingSuggestion } from "./WritingSuggestions";
export interface HistoricalDraft {
  key: string;
  revisionNumber: number;
  label: string;
  text: string;
  supersededFacts: boolean;
}
export default function WritingHistory({
  drafts,
  decisions,
  revisionNumber,
  alternate,
  onResume,
  busy,
}: {
  drafts: HistoricalDraft[];
  decisions: WritingSuggestion[];
  revisionNumber: number;
  alternate?: { text: string; supersededFacts: boolean };
  onResume?: () => void;
  busy: boolean;
}) {
  const [view, setView] = useState<string | null>(null);
  return (
    <details>
      <summary>Writing History</summary>
      <ol>
        {drafts.length > 0 && <li>First draft created</li>}
        {decisions.map((d) => (
          <li key={d.id}>
            {d.disposition === "ACCEPTED"
              ? "You used a suggestion"
              : d.disposition === "EDITED"
                ? "You edited a passage"
                : "You kept your wording"}
          </li>
        ))}
        <li>Current draft · Revision {revisionNumber}</li>
      </ol>
      {drafts.map((d) => (
        <article key={d.key}>
          <p>
            {d.label}
            {d.revisionNumber > 0 ? " · Revision " + d.revisionNumber : ""}
          </p>
          <button onClick={() => setView(view === d.key ? null : d.key)}>
            {view === d.key ? "Close draft" : "View draft"}
          </button>
          {view === d.key && (
            <>
              {d.supersededFacts && (
                <p role="alert">
                  This older draft contains wording that no longer matches your current résumé.
                  Review it before reusing any text.
                </p>
              )}
              <pre style={{ whiteSpace: "pre-wrap" }}>{d.text}</pre>
            </>
          )}
        </article>
      ))}
      {alternate && (
        <article>
          <p>An unfinished alternate draft is available.</p>
          <button onClick={() => setView(view === "alternate" ? null : "alternate")}>View</button>
          {onResume && (
            <button disabled={busy} onClick={onResume}>
              Resume
            </button>
          )}
          {view === "alternate" && (
            <>
              {alternate.supersededFacts && (
                <p role="alert">
                  This older draft contains wording that no longer matches your current résumé.
                  Review it before reusing any text.
                </p>
              )}
              <pre style={{ whiteSpace: "pre-wrap" }}>{alternate.text}</pre>
            </>
          )}
        </article>
      )}
    </details>
  );
}
