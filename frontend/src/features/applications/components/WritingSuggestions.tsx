import { useState } from "react";
export interface WritingSuggestion {
  id: number;
  revisionId: number;
  key: string;
  original: string;
  replacement: string;
  reason: string;
  checker: string;
  disposition: string | null;
  chosenText?: string | null;
  successorRevisionId?: number | null;
  suggestionType?: "MECHANICAL" | "SEMANTIC";
  provider?: string;
  model?: string;
  evidenceJson?: string;
  validationJson?: string;
  category?: string;
  sourceSuggestionId?: number;
}
export default function WritingSuggestions({
  suggestions,
  busy,
  onDecision,
}: {
  suggestions: WritingSuggestion[];
  busy: boolean;
  onDecision: (id: number, disposition: string, editedText?: string) => void;
}) {
  const semantic = suggestions.some((s) => s.suggestionType === "SEMANTIC");
  return (
    <section aria-label="CareerOS review suggestions">
      <h4>
        CareerOS found {suggestions.filter((s) => !s.disposition).length}{" "}
        {semantic ? "writing" : "formatting"} improvements
      </h4>
      <p>
        Review the original passage and suggested wording. Nothing changes until you choose. Keeping
        a passage does not approve the letter.
      </p>
      {suggestions.length ? (
        suggestions.map((s) => (
          <Suggestion key={s.id} suggestion={s} busy={busy} onDecision={onDecision} />
        ))
      ) : (
        <p>No formatting replacements are available for this revision.</p>
      )}
    </section>
  );
}
function Suggestion({
  suggestion: s,
  busy,
  onDecision,
}: {
  suggestion: WritingSuggestion;
  busy: boolean;
  onDecision: (id: number, disposition: string, text?: string) => void;
}) {
  const [editing, setEditing] = useState(false),
    [replacement, setReplacement] = useState(s.replacement);
  return (
    <article>
      <h5>Writing improvement</h5>
      <p>
        {s.suggestionType === "SEMANTIC"
          ? "Suggested writing improvement"
          : "Formatting suggestion"}
      </p>
      <p>
        <strong>Original passage</strong>
      </p>
      <pre style={{ whiteSpace: "pre-wrap" }}>{s.original}</pre>
      <p>
        <strong>Why flagged</strong>: {s.reason}
      </p>
      <p>
        <strong>Suggested version</strong>
      </p>
      <pre style={{ whiteSpace: "pre-wrap" }}>{s.replacement}</pre>
      {
        <details>
          <summary>Technical Details — suggestion</summary>
          <p>
            {s.provider} ({s.model}) · Checker {s.checker} · Suggestion {s.id} · Revision ID{" "}
            {s.revisionId}
          </p>
          <p>
            Evidence-reference checks are not semantic proof. Review factual meaning before
            accepting.
          </p>
          <pre style={{ whiteSpace: "pre-wrap" }}>{s.validationJson}</pre>
          <pre style={{ whiteSpace: "pre-wrap" }}>{s.evidenceJson}</pre>
          {s.sourceSuggestionId && (
            <p>Carried forward from unchanged passage in suggestion {s.sourceSuggestionId}.</p>
          )}
        </details>
      }
      {s.disposition ? (
        <p role="status">Recorded: {s.disposition.toLowerCase()}. Original retained.</p>
      ) : (
        <>
          <button disabled={busy} onClick={() => onDecision(s.id, "ACCEPTED")}>
            Use suggestion
          </button>
          <button disabled={busy} onClick={() => onDecision(s.id, "REJECTED")}>
            Keep mine
          </button>
          <button disabled={busy} onClick={() => setEditing(true)}>
            Edit suggestion
          </button>
          {editing && (
            <>
              <label>
                Your replacement
                <textarea value={replacement} onChange={(e) => setReplacement(e.target.value)} />
              </label>
              <button disabled={busy} onClick={() => onDecision(s.id, "EDITED", replacement)}>
                Use my edited suggestion
              </button>
            </>
          )}
        </>
      )}
    </article>
  );
}
