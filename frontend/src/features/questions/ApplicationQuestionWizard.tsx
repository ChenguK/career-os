import { lazy, Suspense } from "react";
const HumanReviewPanel = lazy(() => import("../applications/components/HumanReviewPanel"));
import { getActiveSupervisedBrowserSession } from "../applications/api/applicationsApi";
import type { ClarificationDecision } from "./applicantClarificationApi";
import ApplicantClarification, {
  type ClarificationHandle,
  type ClarificationEdits,
} from "./ApplicantClarification";
import { useCallback } from "react";
import { apiRequest } from "../../shared/api/apiClient";
import { useEffect, useRef, useState, type ReactNode } from "react";
import {
  getQuestionReview,
  saveReviewAnswer,
  approveReviewAnswer,
  skipReviewQuestion,
  type ReviewItem,
  type ReviewPacket,
} from "./questionReviewApi";

const unresolved = (q: ReviewItem) => !["APPROVED", "SKIPPED"].includes(q.state);
const key = (q: ReviewItem) => q.externalId + "@" + q.fingerprint;
export default function ApplicationQuestionWizard({
  applicationId,
  initial,
  onChanged,
  onExit,
  evidence,
  showEmployer = true,
}: {
  applicationId: number;
  initial?: ReviewPacket;
  showEmployer?: boolean;
  onChanged?: (packet: ReviewPacket) => void;
  onExit?: () => void;
  evidence?: (externalId: string) => ReactNode;
}) {
  const [browserHelp, setBrowserHelp] = useState(false);
  const [browserAvailability, setBrowserAvailability] = useState<
    "CHECKING" | "AVAILABLE" | "UNAVAILABLE"
  >("CHECKING");
  const [packet, setPacket] = useState<ReviewPacket | null>(initial ?? null),
    [index, setIndex] = useState<number | null>(() =>
      initial
        ? initial.items.findIndex(unresolved) < 0
          ? null
          : initial.items.findIndex(unresolved)
        : 0,
    );
  const [answerVersions, setAnswerVersions] = useState<Record<string, number>>({});
  const [drafts, setDrafts] = useState<Record<string, string>>({}),
    [error, setError] = useState(""),
    [busy, setBusy] = useState(false),
    [pending, setPending] = useState<number | null | undefined>(undefined);
  const [guidance, setGuidance] = useState<Record<string, ClarificationDecision | null>>({});
  const receivedGuidance = useCallback(
    (id: string, value: ClarificationDecision | null) =>
      setGuidance((state) => ({ ...state, [id]: value })),
    [],
  );
  const [clarificationPending, setClarificationPending] = useState(false),
    [clarificationDirty, setClarificationDirty] = useState(false);
  const pendingClarification = useCallback(
    (pending: boolean) => setClarificationPending(pending),
    [],
  );
  const unsavedClarification = useCallback((dirty: boolean) => setClarificationDirty(dirty), []);
  const clarification = useRef<ClarificationHandle>(null);
  const sending = useRef(false),
    heading = useRef<HTMLHeadingElement>(null);
  const [refreshing, setRefreshing] = useState(false),
    [observationRevision, setObservationRevision] = useState(0);
  const [restored, setRestored] = useState<{ key: string; edits: ClarificationEdits } | null>(null);
  const [refreshConflict, setRefreshConflict] = useState<{
    fresh: ReviewPacket;
    original: ReviewItem;
    answer: string;
    edits?: ClarificationEdits;
  } | null>(null);
  const [retainedWork, setRetainedWork] = useState<{
    answer: string;
    edits?: ClarificationEdits;
  } | null>(null);
  const [refreshMessage, setRefreshMessage] = useState("");
  const current = index === null ? null : (packet?.items[index] ?? null);
  const value = current ? (drafts[key(current)] ?? current.answer ?? "") : "";
  function editAnswer(question: ReviewItem, text: string) {
    const id = key(question);
    setDrafts((previous) => ({ ...previous, [id]: text }));
    setAnswerVersions((previous) => ({ ...previous, [id]: (previous[id] ?? 0) + 1 }));
  }
  useEffect(() => {
    if (!current?.employerSelectionRequired) {
      return;
    }
    let live = true;
    Promise.resolve()
      .then(() => getActiveSupervisedBrowserSession(applicationId))
      .then((session) => {
        if (live) {
          setBrowserAvailability(
            session?.active && session.applicationId === applicationId
              ? "AVAILABLE"
              : "UNAVAILABLE",
          );
        }
      })
      .catch(() => {
        if (live) {
          setBrowserAvailability("UNAVAILABLE");
        }
      });
    return () => {
      live = false;
    };
  }, [applicationId, current?.externalId, current?.employerSelectionRequired]);
  const format = current
    ? (guidance[key(current)]?.handling?.format ??
      (guidance[key(current)]?.topic
        ? guidance[key(current)]?.narrative
          ? "NARRATIVE"
          : "NUMBER"
        : current.answerType === "TEXT"
          ? null
          : current.answerType))
    : null;
  const missingChoices =
    !!current &&
    !current.employerSelectionRequired &&
    ["SINGLE_SELECT", "MULTI_SELECT"].includes(current.answerType) &&
    current.factualAnswerType !== "BOOLEAN" &&
    current.options.length === 0;
  const localBoolean =
    current?.answerType === "SINGLE_SELECT" &&
    current.factualAnswerType === "BOOLEAN" &&
    current.options.length === 0;
  const invalidNumeric = format === "NUMBER" && (!value.trim() || !Number.isFinite(Number(value)));
  const legacyNumeric =
    !!current?.answer && format === "NUMBER" && !Number.isFinite(Number(current.answer));
  const guidanceBlocked =
    current?.answerType === "TEXT" &&
    (format === null || format === "UNKNOWN" || format === "BROWSER");
  const unidentified =
    !!current &&
    (/^(?:name|id):/.test(current.questionText) ||
      current.questionText === "Question text could not be identified.");
  const dirty =
    !!retainedWork ||
    clarificationDirty ||
    (!!current && restored?.key === key(current) && restored.edits.dirty) ||
    (!!current && value !== (current.answer ?? ""));
  useEffect(() => {
    if (initial) {
      return;
    }
    let active = true;
    getQuestionReview(applicationId)
      .then((p) => {
        if (active) {
          setPacket(p);
          setIndex(p.items.findIndex(unresolved) < 0 ? null : p.items.findIndex(unresolved));
        }
      })
      .catch((e) => {
        if (active) {
          setError(e instanceof Error ? e.message : "Question review could not load.");
        }
      });
    return () => {
      active = false;
    };
  }, [applicationId, initial]);
  useEffect(() => {
    if (!dirty) {
      return;
    }
    const guard = (e: BeforeUnloadEvent) => {
      e.preventDefault();
      e.returnValue = "";
    };
    window.addEventListener("beforeunload", guard);
    return () => window.removeEventListener("beforeunload", guard);
  }, [dirty]);
  useEffect(() => {
    heading.current?.focus();
  }, [index]);
  function accept(p: ReviewPacket) {
    setPacket(p);
    onChanged?.(p);
  }
  function move(next: number | null) {
    if (busy || clarificationPending) {
      return;
    }
    if (dirty) {
      setPending(next);
      return;
    }
    setIndex(next);
    setError("");
  }
  function advance(p: ReviewPacket, from: number) {
    const needsAnswer = (q: ReviewItem) => unresolved(q) && q.state !== "INTERACTION_REQUIRED";
    const next = p.items.findIndex((q, i) => i > from && needsAnswer(q));
    const earlier = p.items.findIndex(needsAnswer);
    const assistance = p.items.findIndex(unresolved);
    setIndex(next >= 0 ? next : earlier >= 0 ? earlier : assistance >= 0 ? assistance : null);
  }
  async function save(destination?: number | null) {
    if (!packet || !current || sending.current || refreshConflict || missingChoices) {
      return;
    }
    sending.current = true;
    setBusy(true);
    setError("");
    let persisted = false;
    try {
      const clarified = await clarification.current?.save();
      if (!clarified && (current.state !== "APPROVED" || dirty)) {
        const saved = await saveReviewAnswer(applicationId, current, value);
        if (
          saved.observedFingerprint !== current.fingerprint ||
          !["ANSWERED", "APPROVED"].includes(saved.status)
        ) {
          throw new Error("CareerOS could not confirm the saved question version.");
        }
        persisted = true;
        setPacket((p) =>
          p
            ? {
                ...p,
                items: p.items.map((q) =>
                  q.externalId === current.externalId
                    ? {
                        ...q,
                        questionId: saved.id,
                        state: saved.status === "APPROVED" ? "APPROVED" : "DRAFT",
                        answer: value,
                      }
                    : q,
                ),
              }
            : p,
        );
        const approved = await approveReviewAnswer(applicationId, current, value);
        if (
          approved.status !== "APPROVED" ||
          approved.observedFingerprint !== current.fingerprint
        ) {
          throw new Error("CareerOS could not confirm approval.");
        }
      }
      const fresh = clarified ?? (await getQuestionReview(applicationId));
      const confirmed = fresh.items.find((q) => q.externalId === current.externalId);
      if (
        !confirmed ||
        confirmed.fingerprint !== current.fingerprint ||
        !["APPROVED", "INTERACTION_REQUIRED"].includes(confirmed.state)
      ) {
        throw new Error("Approval could not be confirmed in the current review. Reload and retry.");
      }
      accept(fresh);
      setDrafts((d) => {
        const next = { ...d };
        delete next[key(current)];
        return next;
      });
      setClarificationDirty(false);
      setRestored(null);
      setPending(undefined);
      if (destination !== undefined) {
        setIndex(destination);
      } else {
        advance(fresh, index ?? 0);
      }
      return true;
    } catch (e) {
      setError(
        `${persisted ? "Answer saved. Approval still needs confirmation. " : ""}${e instanceof Error ? e.message : "The answer could not be saved. Please retry."}`,
      );
      return false;
    } finally {
      sending.current = false;
      setBusy(false);
    }
  }
  async function skip() {
    if (!packet || !current || sending.current) {
      return;
    }
    if (dirty) {
      setError("Save your edited answer or discard it before skipping.");
      return;
    }
    sending.current = true;
    setBusy(true);
    setError("");
    try {
      const fresh = await skipReviewQuestion(applicationId, current);
      accept(fresh);
      advance(fresh, index ?? 0);
    } catch (e) {
      setError(e instanceof Error ? e.message : "The skip could not be saved.");
    } finally {
      sending.current = false;
      setBusy(false);
    }
  }
  async function refreshForm() {
    if (busy || sending.current || clarificationPending || refreshConflict) {
      return;
    }
    const original = current,
      answer = value,
      edits = clarification.current?.snapshot();
    sending.current = true;
    setBusy(true);
    setRefreshing(true);
    setError("");
    setRefreshMessage("");
    try {
      await apiRequest(`/api/applications/${applicationId}/preparation/observations/reinspect`, {
        method: "POST",
      });
      const fresh = await getQuestionReview(applicationId);
      const matched = original
        ? fresh.items.find((q) => q.externalId === original.externalId)
        : null;
      if (
        original &&
        dirty &&
        (!matched ||
          matched.fingerprint !== original.fingerprint ||
          matched.answerType !== original.answerType ||
          matched.questionText !== original.questionText ||
          JSON.stringify(matched.options) !== JSON.stringify(original.options))
      ) {
        setRefreshConflict({ fresh, original, answer, edits });
        return;
      }
      if (original && matched) {
        setRestored(edits ? { key: key(matched), edits } : null);
        setIndex(fresh.items.indexOf(matched));
      } else {
        setIndex(fresh.items.findIndex(unresolved) < 0 ? null : fresh.items.findIndex(unresolved));
      }
      setGuidance((state) => {
        const next = { ...state };
        if (matched) {
          delete next[key(matched)];
        }
        return next;
      });
      setPacket(fresh);
      setObservationRevision((v) => v + 1);
      setRefreshMessage(
        "Employer form refreshed. Your unsaved work is preserved; nothing was approved.",
      );
    } catch (e) {
      setError(
        `${e instanceof Error ? e.message : "The employer form could not be refreshed."} Your unsaved work is still here. Retry when ready.`,
      );
    } finally {
      sending.current = false;
      setBusy(false);
      setRefreshing(false);
    }
  }
  function reviewRefreshed() {
    if (!refreshConflict) {
      return;
    }
    const { fresh, original, answer, edits } = refreshConflict;
    const matched = fresh.items.find((q) => q.externalId === original.externalId);
    setRetainedWork({ answer, edits });
    if (matched) {
      // Explicit review carries text only between text controls, never into a new choice or number control.
      if (matched.answerType === "TEXT" && original.answerType === "TEXT") {
        setDrafts((d) => ({ ...d, [key(matched)]: answer }));
        setRestored(
          edits
            ? {
                key: key(matched),
                edits: { ...edits, suggestion: null, contextMessage: "", dirty: true },
              }
            : null,
        );
      } else {
        setRestored(null);
      }
      setIndex(fresh.items.indexOf(matched));
    } else {
      setRestored(null);
      setIndex(fresh.items.findIndex(unresolved) < 0 ? null : fresh.items.findIndex(unresolved));
    }
    setGuidance((state) => {
      const next = { ...state };
      if (matched) {
        delete next[key(matched)];
      }
      return next;
    });
    setPacket(fresh);
    setObservationRevision((v) => v + 1);
    setRefreshConflict(null);
    setRefreshMessage(
      "Review the refreshed requirements and your retained work before approving an answer.",
    );
  }
  function exit() {
    if (busy || clarificationPending) {
      return;
    }
    if (dirty) {
      setPending(-1);
      return;
    }
    onExit?.();
  }
  if (!packet) {
    return (
      <section aria-label="Question review">
        {error ? <p role="alert">{error}</p> : <p role="status">Loading current questions…</p>}
      </section>
    );
  }
  if (browserHelp) {
    return (
      <section aria-label="Connected browser assistance">
        <button type="button" onClick={() => setBrowserHelp(false)}>
          Back to application questions
        </button>
        <Suspense fallback={<p role="status">Checking application requirements…</p>}>
          <HumanReviewPanel
            companion
            applicationId={applicationId}
            onClose={() => setBrowserHelp(false)}
            onResolved={() => {
              setBrowserHelp(false);
              void getQuestionReview(applicationId).then((next) => {
                setPacket(next);
                onChanged?.(next);
              });
            }}
          />
        </Suspense>
      </section>
    );
  }
  const summary = (
    <p role="status">
      {packet.approved + (packet.automaticallyResolved ?? 0) + (packet.interactionRequired ?? 0)}{" "}
      answers available · {packet.unresolved} answers need review
      {!!packet.interactionRequired &&
        ` · ${packet.interactionRequired} employer interactions need assistance`}
      {packet.skipped ? ` · ${packet.skipped} optional skipped` : ""}
    </p>
  );
  return (
    <section className="question-review-wizard" aria-label="Application question review">
      <header>
        {showEmployer && (
          <>
            <h1>{packet.company}</h1>
            <p>{packet.role}</p>
          </>
        )}
        <h2 ref={heading} tabIndex={-1}>
          Current Step: Application Questions
        </h2>
        {summary}
      </header>
      {(packet.automaticallyResolved ?? 0) > 0 && (
        <p>
          <span>
            {packet.automaticallyResolved} answers ready from your saved information. No new
            approval needed.
          </span>{" "}
          These are separate from the questions under review.
        </p>
      )}
      {packet.historicalUncertain && (
        <p className="review-safety">
          Earlier employer outcome uncertain. Local review does not authorize execution.
        </p>
      )}
      {current ? (
        <article key={key(current)}>
          <p className="review-position">
            Question {(index ?? 0) + 1} of {packet.items.length} ·{" "}
            {current.context?.classification === "SURVEY" ? "Employer survey" : "Application"} ·{" "}
            {current.required ? "Required" : "Optional"}
          </p>
          <h3>
            {/^(?:name|id):/.test(current.questionText)
              ? "Question text could not be identified."
              : current.questionText}
          </h3>
          {current.context?.sectionLabel && <p>{current.context.sectionLabel}</p>}
          <p>
            {current.state === "APPROVED"
              ? "Approved for this question version"
              : current.state === "INTERACTION_REQUIRED"
                ? "Answer available; employer selection has not been verified"
                : current.state === "DRAFT"
                  ? "Draft saved; approval needed"
                  : current.state === "CHANGED"
                    ? "Question or answer changed; renewed approval needed"
                    : current.state === "SKIPPED"
                      ? "Optional question deliberately skipped"
                      : "Your answer is required only when marked required."}
          </p>
          {current.employerSelectionRequired && (
            <>
              <p>Your answer is ready, but this employer field needs browser assistance.</p>
              {current.referenceAnswer && (
                <p>
                  Saved information:{" "}
                  {current.referenceAnswer === "true"
                    ? "Yes"
                    : current.referenceAnswer === "false"
                      ? "No"
                      : current.referenceAnswer}
                </p>
              )}
              <p>{current.reason}</p>
              {browserAvailability === "CHECKING" ? (
                <p role="status">Checking application requirements…</p>
              ) : browserAvailability === "AVAILABLE" ? (
                <button type="button" onClick={() => setBrowserHelp(true)}>
                  Open employer browser assistance
                </button>
              ) : (
                <p>
                  Employer browser unavailable. Use Refresh Employer Form below to establish a
                  current form. Your answer is retained; no employer selection has been verified.
                </p>
              )}
            </>
          )}
          <fieldset disabled={refreshing} style={{ border: 0, padding: 0, margin: 0, minWidth: 0 }}>
            {!current.employerSelectionRequired && !localBoolean && (
              <ApplicantClarification
                restored={restored?.key === key(current) ? restored.edits : undefined}
                ref={clarification}
                key={key(current) + ":" + observationRevision}
                applicationId={applicationId}
                item={current}
                answer={value}
                answerVersion={answerVersions[key(current)] ?? 0}
                onHandling={receivedGuidance}
                onPending={pendingClarification}
                onUnsaved={unsavedClarification}
                onDraft={(text) => setDrafts((d) => ({ ...d, [key(current)]: text }))}
              />
            )}
          </fieldset>
          {localBoolean && !current.employerSelectionRequired && (
            <p>
              Choose Yes or No for CareerOS. CareerOS will verify the employer’s matching option
              before entering it.
            </p>
          )}
          {(legacyNumeric || (guidanceBlocked && value)) && (
            <section
              aria-label={value === current.answer ? "Previously saved answer" : "Retained answer"}
            >
              <h4>
                {value === current.answer ? "Previously saved answer" : "Your retained answer"}
              </h4>
              <p>{guidanceBlocked ? value : current.answer}</p>
              <p>
                {guidanceBlocked
                  ? "Your answer is retained. Verify the current field requirements before editing it."
                  : "The current employer field expects a number. Your earlier answer remains saved; enter a number only if you want to approve a replacement for this field."}
              </p>
            </section>
          )}
          <fieldset
            aria-label="Application answer"
            hidden={current.employerSelectionRequired || guidanceBlocked || missingChoices}
            disabled={
              busy ||
              unidentified ||
              current.employerSelectionRequired ||
              current.state === "BLOCKED" ||
              current.context?.classification === "UNKNOWN"
            }
          >
            {current.factualAnswerType === "BOOLEAN" ||
            current.answerType === "BOOLEAN" ||
            format === "BOOLEAN" ? (
              <fieldset>
                <legend>Your answer</legend>
                {["true", "false"].map((choice) => (
                  <label key={choice}>
                    <input
                      type="radio"
                      name={key(current)}
                      value={choice}
                      checked={value === choice}
                      onChange={() => editAnswer(current, choice)}
                    />
                    {choice === "true" ? "Yes" : "No"}
                  </label>
                ))}
              </fieldset>
            ) : current.answerType === "SINGLE_SELECT" ? (
              <label>
                Your answer
                <select value={value} onChange={(e) => editAnswer(current, e.target.value)}>
                  <option value="">Choose an answer</option>
                  {current.options.map((o) => (
                    <option key={o.value} value={o.value}>
                      {o.label}
                    </option>
                  ))}
                </select>
              </label>
            ) : current.answerType === "MULTI_SELECT" ? (
              <label>
                Your answer
                <select
                  multiple
                  value={(() => {
                    try {
                      return JSON.parse(value || "[]") as string[];
                    } catch {
                      return [];
                    }
                  })()}
                  onChange={(e) =>
                    editAnswer(
                      current,
                      JSON.stringify(Array.from(e.target.selectedOptions, (o) => o.value)),
                    )
                  }
                >
                  {current.options.map((o) => (
                    <option key={o.value} value={o.value}>
                      {o.label}
                    </option>
                  ))}
                </select>
              </label>
            ) : (
              <label>
                Your answer
                {format === "NUMBER" || format === "DATE" || format === "SHORT_TEXT" ? (
                  <input
                    aria-label="Your answer"
                    type={format === "NUMBER" ? "number" : format === "DATE" ? "date" : "text"}
                    step="any"
                    value={format === "NUMBER" && invalidNumeric ? "" : value}
                    onChange={(e) => editAnswer(current, e.target.value)}
                  />
                ) : (
                  <textarea
                    aria-label="Your answer"
                    value={value}
                    onChange={(e) => editAnswer(current, e.target.value)}
                  />
                )}
              </label>
            )}
          </fieldset>
          {missingChoices && (
            <section aria-label="Employer choices unavailable">
              <p>
                CareerOS has not captured this question’s choices yet. Read the employer’s current
                choices before answering.
              </p>
              <button
                type="button"
                disabled={busy || clarificationPending || !!refreshConflict}
                onClick={() => void refreshForm()}
              >
                {refreshing ? "Reading employer choices…" : "Load employer choices"}
              </button>
              <p>This reads the form without choosing answers, uploading files or submitting.</p>
            </section>
          )}
          {evidence && (
            <details>
              <summary>Evidence and help</summary>
              {evidence(current.externalId)}
            </details>
          )}
          {error && <p role="alert">{error}</p>}
          <div className="review-navigation">
            <button
              type="button"
              disabled={busy || clarificationPending || index === 0}
              onClick={() => move((index ?? 0) - 1)}
            >
              Previous
            </button>
            <button
              className="primary-action"
              type="button"
              disabled={
                busy ||
                !!refreshConflict ||
                guidanceBlocked ||
                missingChoices ||
                clarificationPending ||
                invalidNumeric ||
                unidentified ||
                current?.employerSelectionRequired ||
                !value.trim() ||
                value === "[]" ||
                current.state === "BLOCKED" ||
                current.context?.classification === "UNKNOWN"
              }
              onClick={() => void save()}
            >
              {busy && !refreshing ? "Saving…" : "Save & Continue"}
            </button>
            <button
              type="button"
              disabled={busy || clarificationPending}
              onClick={() => move((index ?? 0) + 1 < packet.items.length ? (index ?? 0) + 1 : null)}
            >
              Next
            </button>
          </div>
          <p className="review-safety">
            Save &amp; Continue saves and approves your selected answer in CareerOS only.
          </p>
          {!current.required && current.state !== "APPROVED" && (
            <button
              type="button"
              disabled={
                busy ||
                unidentified ||
                current.employerSelectionRequired ||
                current.state === "BLOCKED" ||
                current.context?.classification === "UNKNOWN"
              }
              onClick={() => void skip()}
            >
              Skip optional question
            </button>
          )}
        </article>
      ) : (
        <section aria-label="Question review summary">
          <h3>
            {packet.unresolved || packet.interactionRequired
              ? "Question review paused"
              : "Local question review complete"}
          </h3>
          <p>
            Your answers are saved. CareerOS will check current permissions and any remaining
            requirements before continuing.
          </p>
          {(packet.unresolved > 0 || (packet.interactionRequired ?? 0) > 0) && (
            <button type="button" onClick={() => setIndex(packet.items.findIndex(unresolved))}>
              Resume unresolved questions
            </button>
          )}
          {packet.items.length > 0 && (
            <button type="button" onClick={() => setIndex(0)}>
              Review saved answers
            </button>
          )}
        </section>
      )}
      {refreshConflict && (
        <section role="alert">
          <p>
            The employer question or field requirements changed. Your unsaved work is preserved and
            has not been approved.
          </p>
          <p>
            Refreshed question:{" "}
            {refreshConflict.fresh.items.find(
              (q) => q.externalId === refreshConflict.original.externalId,
            )?.questionText ?? "The original question is no longer present."}
          </p>
          <button type="button" onClick={reviewRefreshed}>
            Review refreshed question
          </button>
        </section>
      )}
      {retainedWork && (
        <section aria-label="Work retained before form change">
          <h4>Your earlier unsaved work</h4>
          <p>{retainedWork.answer || "No answer entered."}</p>
          {retainedWork.edits && (
            <>
              {retainedWork.edits.duration && (
                <p>Factual duration: {retainedWork.edits.duration}</p>
              )}
              {retainedWork.edits.notes && <p>Factual notes: {retainedWork.edits.notes}</p>}
              {retainedWork.edits.organization && (
                <p>Employer or client: {retainedWork.edits.organization}</p>
              )}
              {retainedWork.edits.description && (
                <p>Experience details: {retainedWork.edits.description}</p>
              )}
            </>
          )}
          <button type="button" onClick={() => setRetainedWork(null)}>
            Dismiss retained reference
          </button>
        </section>
      )}
      {refreshMessage && <p role="status">{refreshMessage}</p>}
      {!missingChoices && (
        <>
          <button
            type="button"
            disabled={busy || clarificationPending || !!refreshConflict}
            onClick={() => void refreshForm()}
          >
            {refreshing ? "Reading employer form…" : "Refresh Employer Form"}
          </button>
          <p>
            This reads the employer’s current form without filling answers, uploading files, or
            submitting.
          </p>
        </>
      )}
      {onExit && (
        <button type="button" disabled={busy} onClick={exit}>
          Back to application
        </button>
      )}
      {pending !== undefined && (
        <section role="dialog" aria-label="Unsaved answer">
          <p>
            {clarificationDirty
              ? "Your clarification has unsaved details. Save and approve the answer with these facts, or discard this edit."
              : "Save and approve this answer before leaving, or discard this edit?"}
          </p>
          <button
            disabled={
              busy ||
              !!refreshConflict ||
              guidanceBlocked ||
              clarificationPending ||
              invalidNumeric ||
              unidentified ||
              current?.employerSelectionRequired ||
              !value.trim()
            }
            onClick={() =>
              void save(pending === -1 ? undefined : pending).then((success) => {
                if (success && pending === -1) {
                  onExit?.();
                }
              })
            }
          >
            Save &amp; approve
          </button>
          <button
            disabled={busy}
            onClick={() => {
              if (current) {
                setDrafts((d) => ({ ...d, [key(current)]: current.answer ?? "" }));
              }
              const next = pending;
              setRestored(null);
              setRetainedWork(null);
              setPending(undefined);
              if (next === -1) {
                onExit?.();
              } else {
                setIndex(next);
              }
            }}
          >
            Discard edit
          </button>
          <button disabled={busy} onClick={() => setPending(undefined)}>
            Stay here
          </button>
        </section>
      )}
    </section>
  );
}
