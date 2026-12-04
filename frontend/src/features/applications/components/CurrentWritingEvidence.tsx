import { useRef, useState } from "react";
import WritingConfirmation from "./WritingConfirmation";
import { passageDeletionPreview } from "./writingPassageDeletion";
export interface ClaimDiagnostic {
  text: string;
  reason: string;
  start: number;
  end: number;
  classification: string;
  kind: string;
  resolution: string;
}
export interface PassageAction {
  type: "EDIT_PASSAGE";
  issueId: string;
  applicationId: number;
  workspaceId: number;
  revisionId: number;
  anchor: { start: number; end: number; state: string };
  passage: string;
  explanation: string;
  evidenceIds: string[];
  candidateKey: string | null;
  targetedRepairWithheld: boolean;
  context?: string;
  diagnostics?: ClaimDiagnostic[];
  validation?: unknown;
}
export interface EvidenceReview {
  revisionId: number;
  evidenceReviewId?: number;
  passageActions?: PassageAction[];
  authority: {
    materialId: number;
    version: string | null;
    checksum: string;
    extractionId: number;
    state: string;
  };
  fingerprint: string;
  draftIssues: Array<{ passage: string; status: string; explanation: string }>;
  proposals: Array<{
    key: string;
    suggestionId: number | null;
    category: string;
    original: string;
    anchoredOriginal: string | null;
    replacement: string;
    reason: string;
    provider: string;
    model: string;
    anchorState: string;
    validationStatus: string;
    actionable: boolean;
    claims: Array<{ text: string; status: string; kind: string; explanation: string }>;
    evidence: string[];
    technicalRecord: string;
  }>;
}
function explanation(status: string) {
  return status === "SUPERSEDED"
    ? "This passage no longer matches your current résumé."
    : status === "PARTIALLY_SUPPORTED"
      ? "This passage makes claims your current evidence does not fully establish."
      : "Review this passage for factual accuracy.";
}
function targeted(p: EvidenceReview["proposals"][number]) {
  try {
    return (
      JSON.parse(p.technicalRecord).historicalRequest?.capability === "TARGETED_PASSAGE_REPAIR"
    );
  } catch {
    return false;
  }
}
export interface PassageDeletion {
  operation: "DELETE_PASSAGE";
  revisionId: number;
  passage: string;
  operationId: string;
  issueId: string;
  start: number;
  end: number;
  confirmed: true;
}
export interface PassageActions {
  facts: (passage: string) => Promise<string[] | { facts: string[]; guidance: string[] }>;
  save: (revision: number, passage: string, replacement: string) => Promise<void>;
  generate: (revision: number, passage: string) => Promise<void>;
  remove?: (command: PassageDeletion) => Promise<void>;
  fullLetter?: () => Promise<void> | void;
  editing?: (active: boolean) => void;
}
interface Letter {
  revisionId: number;
  content: string;
}
// Compatibility for an already-open old DTO. It uses durable issue/proposal fields,
// never DOM text. There is no full-document navigation fallback.
function passageActions(review: EvidenceReview): PassageAction[] {
  if (review.passageActions) {
    return review.passageActions;
  }
  const active = review.proposals.filter((p) => p.actionable);
  const items = [
    ...review.draftIssues,
    ...active
      .filter(
        (p) =>
          !review.draftIssues.some((i) => i.passage.includes(p.anchoredOriginal ?? p.original)),
      )
      .map((p) => ({
        passage: p.anchoredOriginal ?? p.original,
        status: "SUPPORTED",
        explanation: "Review this suggested improvement.",
      })),
  ];
  return items.map((i) => {
    const matching = review.proposals.filter(
      (p) =>
        i.passage.includes(p.anchoredOriginal ?? p.original) ||
        (p.anchoredOriginal ?? p.original).includes(i.passage),
    );
    return {
      type: "EDIT_PASSAGE",
      issueId: "PASSAGE:" + i.passage,
      applicationId: 0,
      workspaceId: 0,
      revisionId: review.revisionId,
      anchor: { start: -1, end: -1, state: "LEGACY_DTO" },
      passage: i.passage,
      explanation:
        i.explanation.startsWith("Your project evidence") || i.explanation.startsWith("Your edit")
          ? i.explanation
          : explanation(i.status),
      evidenceIds: [],
      candidateKey: matching.find((p) => p.actionable)?.key ?? null,
      targetedRepairWithheld: matching.some(targeted),
    };
  });
}
export default function CurrentWritingEvidence({
  review,
  busy,
  onRecover,
  onDecision,
  passages,
  document,
}: {
  review: EvidenceReview;
  busy: boolean;
  onRecover: () => void;
  onDecision: (id: number, disposition: string, edited?: string) => void;
  onEdit?: () => void;
  passages?: PassageActions;
  document?: Letter;
}) {
  const actions = passageActions(review),
    count = actions.length,
    bodyRequired = review.draftIssues.some((issue) => issue.status === "BODY_REQUIRED");
  return (
    <section aria-label="Current improvements">
      <p>
        {bodyRequired
          ? "Add your letter’s main content before final review."
          : count
            ? count + " passages need your review."
            : "Improvements complete. Your writing is ready for Final Draft."}
      </p>
      {actions.map((action) => (
        <Issue
          key={action.issueId}
          issueId={action.issueId}
          attempted={action.targetedRepairWithheld}
          revision={action.revisionId}
          passage={action.passage}
          context={action.context}
          diagnostics={action.diagnostics ?? []}
          anchor={action.anchor}
          document={document}
          attention={action.explanation}
          candidate={review.proposals.find((p) => p.key === action.candidateKey)}
          busy={busy}
          onDecision={onDecision}
          passages={passages}
        />
      ))}
      <button disabled={busy} onClick={onRecover}>
        Check saved improvements
      </button>
    </section>
  );
}
function Issue({
  issueId,
  passage,
  context,
  diagnostics,
  anchor,
  document,
  attention,
  candidate: p,
  busy,
  onDecision,
  passages,
  revision,
  attempted = false,
}: {
  issueId: string;
  passage: string;
  context?: string;
  diagnostics: ClaimDiagnostic[];
  anchor: PassageAction["anchor"];
  document?: Letter;
  attention: string;
  candidate?: EvidenceReview["proposals"][number];
  busy: boolean;
  onDecision: (id: number, disposition: string, edited?: string) => void;
  passages?: PassageActions;
  revision: number;
  attempted?: boolean;
}) {
  const [edit, setEdit] = useState(false),
    [text, setText] = useState(p?.replacement ?? passage);
  const [manual, setManual] = useState<{
      revision: number;
      passage: string;
      letter: string | null;
      start: number;
      end: number;
    } | null>(null),
    [facts, setFacts] = useState<string[]>([]),
    [guidance, setGuidance] = useState<string[]>([]),
    [showLetter, setShowLetter] = useState(false),
    [confirm, setConfirm] = useState(false),
    [error, setError] = useState(""),
    [pending, setPending] = useState(false),
    [requested, setRequested] = useState(false);
  const [deletion, setDeletion] = useState<PassageDeletion | null>(null),
    [leave, setLeave] = useState(false);
  const deleting = useRef(false);
  const safeDeletion =
    manual !== null &&
    manual.letter !== null &&
    manual.revision === revision &&
    document?.revisionId === revision &&
    document.content === manual.letter &&
    anchor.state !== "LEGACY_DTO" &&
    manual.start === anchor.start &&
    manual.end === anchor.end &&
    manual.letter.indexOf(manual.passage) === manual.start &&
    manual.letter.indexOf(manual.passage, manual.start + 1) < 0;
  async function fullLetter() {
    if (!passages?.fullLetter) {
      return;
    }
    try {
      await passages.fullLetter();
      passages.editing?.(false);
      setManual(null);
      setLeave(false);
      setShowLetter(false);
    } catch (reason) {
      setError(
        reason instanceof Error
          ? reason.message
          : "The full letter could not be opened. Your unsaved passage is retained.",
      );
    }
  }
  async function remove() {
    if (!deletion || !passages?.remove || deleting.current || !safeDeletion || busy) {
      return;
    }
    deleting.current = true;
    setPending(true);
    setError("");
    try {
      await passages.remove(deletion);
      passages.editing?.(false);
      setManual(null);
      setDeletion(null);
    } catch (reason) {
      setError(
        reason instanceof Error
          ? reason.message
          : "The passage was not deleted. Open the full letter to make the change.",
      );
    } finally {
      deleting.current = false;
      setPending(false);
    }
  }
  async function openManual() {
    passages?.editing?.(true);
    setEdit(false);
    setShowLetter(false);
    setError("");
    setText(passage);
    let start = anchor.start,
      end = anchor.end;
    if (document && start < 0) {
      start = document.content.indexOf(passage);
      end = start + passage.length;
      if (document.content.indexOf(passage, start + 1) >= 0) {
        start = -1;
      }
    }
    const valid =
      document?.revisionId === revision &&
      start >= 0 &&
      document.content.substring(start, end) === passage;
    setManual({ revision, passage, letter: valid ? document!.content : null, start, end });
    setFacts([]);
    setGuidance([]);
    try {
      if (!passages) {
        throw new Error();
      }
      const value = await passages.facts(passage);
      if (Array.isArray(value)) {
        setFacts(value);
      } else if (value && Array.isArray(value.facts)) {
        setFacts(value.facts);
        setGuidance(value.guidance ?? []);
      } else {
        throw new Error();
      }
    } catch {
      setError("Verified facts could not be loaded. Your text has not been changed.");
    }
  }
  async function save() {
    if (!manual || !passages) {
      return;
    }
    if (!text.trim()) {
      setError("To remove this passage entirely, use Delete passage.");
      return;
    }
    setPending(true);
    setError("");
    try {
      await passages.save(manual.revision, manual.passage, text);
      passages.editing?.(false);
      setManual(null);
    } catch (reason) {
      setError(
        reason instanceof Error
          ? reason.message
          : "Your edit was not saved. Review newer wording; your unsaved text is retained.",
      );
    } finally {
      setPending(false);
    }
  }
  async function generate() {
    if (!passages || !revision || requested) {
      return;
    }
    setPending(true);
    setError("");
    setRequested(true);
    setConfirm(false);
    try {
      await passages.generate(revision, passage);
    } catch {
      setError(
        "CareerOS could not verify a corrected suggestion. Your wording is unchanged. You can edit it yourself; no retry was performed.",
      );
    } finally {
      setPending(false);
    }
  }
  return (
    <article className="writing-improvement-card">
      <h5>What needs attention</h5>
      <p>{attention}</p>
      {diagnostics.map((claim, index) => (
        <section key={index} aria-label="Claim needing clarification">
          <strong>Needs clarification</strong>
          <blockquote>{claim.text}</blockquote>
          <strong>Why</strong>
          <p>{claim.reason}</p>
        </section>
      ))}
      {context && (
        <>
          <strong>Passage context</strong>
          <blockquote>{context}</blockquote>
        </>
      )}
      <strong>Current wording</strong>
      <blockquote>{passage}</blockquote>
      {p && (
        <>
          <strong>Suggested wording</strong>
          <blockquote>{p.replacement}</blockquote>
          <strong>Why</strong>
          <p>{p.reason}</p>
          <button
            disabled={busy || !p.suggestionId}
            onClick={() => onDecision(p.suggestionId!, "ACCEPTED")}
          >
            Use suggestion
          </button>
        </>
      )}
      {!p && !diagnostics.length && (
        <p>Why: No fully verified replacement is available. Edit this passage in your own words.</p>
      )}
      {p && (
        <button
          disabled={busy || pending}
          onClick={() => {
            passages?.editing?.(false);
            setManual(null);
            setText(p.replacement);
            setEdit(true);
          }}
        >
          Edit suggestion
        </button>
      )}
      {!p && passages && (
        <button
          disabled={busy || pending || requested || attempted}
          onClick={() => setConfirm(true)}
        >
          Get a corrected suggestion
        </button>
      )}
      <button disabled={busy || pending} onClick={() => void openManual()}>
        Edit myself
      </button>
      {confirm && (
        <section role="dialog" aria-label="Correct this passage">
          <h5>Correct this passage</h5>
          <p>
            CareerOS will use only this passage and relevant verified facts to propose a correction.
            Your letter will not change unless you choose to use the result.
          </p>
          <button disabled={busy || pending} onClick={() => void generate()}>
            Generate corrected suggestion
          </button>
          <button disabled={pending} onClick={() => setConfirm(false)}>
            Cancel
          </button>
        </section>
      )}
      {manual && (
        <section aria-label="Passage editor">
          <h4>Edit this passage</h4>
          <h5>Current passage</h5>
          <label>
            Your passage
            <textarea value={text} onChange={(e) => setText(e.target.value)} />
          </label>
          <button
            aria-expanded={showLetter}
            disabled={manual.letter === null}
            onClick={() => setShowLetter((value) => !value)}
          >
            {showLetter ? "Hide full letter" : "View in full letter"}
          </button>
          {!text.trim() && (
            <p role="status">To remove this passage entirely, use Delete passage.</p>
          )}
          {showLetter && manual.letter !== null && (
            <section aria-label="Full-letter preview" className="writing-context-preview">
              <h5>Full letter — read-only preview with your unsaved passage</h5>
              {text.trim() ? (
                <div style={{ whiteSpace: "pre-wrap" }}>
                  <span>{manual.letter.substring(0, manual.start)}</span>
                  <section aria-label="Passage being edited" className="writing-context-highlight">
                    <strong>Passage being edited — unsaved</strong>
                    <p>{text}</p>
                  </section>
                  <span>{manual.letter.substring(manual.end)}</span>
                </div>
              ) : (
                <>
                  <p role="status">Passage marked for deletion — not saved</p>
                  <div style={{ whiteSpace: "pre-wrap" }}>
                    {passageDeletionPreview(manual.letter, manual.start, manual.end)}
                  </div>
                </>
              )}
              <p>Your saved letter has not changed. Only the focused passage field is editable.</p>
            </section>
          )}
          <h5>Why it needs attention</h5>
          <p>{attention}</p>
          <h5>Verified facts for this passage</h5>
          {facts.length ? (
            <ul>
              {facts.map((fact, index) => (
                <li key={index}>{fact}</li>
              ))}
            </ul>
          ) : (
            <p>Loading verified facts…</p>
          )}
          {guidance.length > 0 && (
            <>
              <h5>Be careful with</h5>
              <ul>
                {guidance.map((line, index) => (
                  <li key={index}>{line}</li>
                ))}
              </ul>
            </>
          )}
          {manual.revision !== revision && (
            <p role="alert">
              Newer wording is available. Your unsaved text is retained; cancel and review it before
              saving.
            </p>
          )}
          {passages?.remove && !safeDeletion && (
            <p role="alert">
              CareerOS couldn't safely identify this passage in the latest version. Open the full
              letter to make the change.
            </p>
          )}
          <button
            disabled={!passages || busy || pending || manual.revision !== revision || !text.trim()}
            onClick={() => void save()}
          >
            Save edit
          </button>
          {passages?.remove && (
            <button
              disabled={busy || pending || !safeDeletion}
              onClick={() =>
                setDeletion({
                  operation: "DELETE_PASSAGE",
                  operationId: crypto.randomUUID(),
                  issueId,
                  revisionId: manual.revision,
                  passage: manual.passage,
                  start: manual.start,
                  end: manual.end,
                  confirmed: true,
                })
              }
            >
              Delete passage
            </button>
          )}
          {passages?.fullLetter && (
            <button
              disabled={pending}
              onClick={() => {
                if (text !== manual.passage) {
                  setLeave(true);
                } else {
                  void fullLetter();
                }
              }}
            >
              Edit full letter
            </button>
          )}
          <button
            disabled={pending}
            onClick={() => {
              passages?.editing?.(false);
              setManual(null);
              setShowLetter(false);
              setError("");
            }}
          >
            Cancel
          </button>
        </section>
      )}
      {deletion && (
        <WritingConfirmation
          title="Delete this passage?"
          onCancel={() => {
            if (!pending) {
              setDeletion(null);
            }
          }}
        >
          <p>The following text will be removed from your writing:</p>
          <blockquote>{deletion.passage}</blockquote>
          <p>
            Your other writing will remain unchanged. You can recover an earlier version through
            Writing History.
          </p>
          {error && <p role="alert">{error}</p>}
          <button disabled={busy || pending || !safeDeletion} onClick={() => void remove()}>
            {pending ? "Deleting passage…" : "Delete passage"}
          </button>
          <button data-writing-cancel disabled={pending} onClick={() => setDeletion(null)}>
            Keep passage
          </button>
        </WritingConfirmation>
      )}
      {leave && (
        <WritingConfirmation
          title="You have unsaved passage changes"
          onCancel={() => setLeave(false)}
        >
          <p>
            Choose whether to keep editing this passage or discard the unsaved changes and open the
            full letter.
          </p>
          <button data-writing-cancel onClick={() => setLeave(false)}>
            Keep editing
          </button>
          <button onClick={() => void fullLetter()}>Discard changes and edit full letter</button>
        </WritingConfirmation>
      )}
      {error && <p role="alert">{error}</p>}
      {(requested || attempted) && !pending && !p && !error && (
        <p>
          A corrected suggestion was already attempted and could not be verified. Your current
          passage still needs attention; edit it yourself.
        </p>
      )}
      {edit && p && (
        <>
          <label>
            Your replacement
            <textarea value={text} onChange={(e) => setText(e.target.value)} />
          </label>
          <button
            disabled={busy || !p.suggestionId}
            onClick={() => onDecision(p.suggestionId!, "EDITED", text)}
          >
            Use my edited suggestion
          </button>
        </>
      )}
    </article>
  );
}
