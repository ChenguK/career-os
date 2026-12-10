import { useEffect, useLayoutEffect, useImperativeHandle, useRef, useState, type Ref } from "react";
import type { ReviewItem, ReviewPacket } from "./questionReviewApi";
import {
  getClarification,
  getWritingStatus,
  confirmExperience,
  recheckWriting,
  suggestClarification,
  confirmClarification,
  suggestContextualAnswer,
  suggestGeneralAnswer,
  type ClarificationDecision,
  type ClarificationSuggestion,
  type ExperienceContext,
  type AnswerStyle,
  type WritingStatus,
  type SavedTestimony,
  type DraftFinding,
} from "./applicantClarificationApi";
import WritingProgress from "./WritingProgress";

/** Native disclosure keeps focus and expanded state while the answer is edited. */
function ExperienceEvidence({
  references,
  known = [],
}: {
  references?: { id: string; kind: string; text: string }[];
  known?: string[];
}) {
  const entries = references?.length
    ? references
    : known.map((text, index) => ({ id: String(index), kind: "Saved information", text }));
  if (!entries.length) {
    return null;
  }
  const entryView = (entry: (typeof entries)[number]) => {
    const boundary = entry.text.indexOf(". "),
      first = boundary > 0 ? entry.text.slice(0, boundary + 1) : entry.text;
    const end = first.length > 180 ? Math.max(first.lastIndexOf(" ", 180), 120) : first.length;
    const summary = entry.text.slice(0, end) + (end < first.length ? "…" : "");
    return (
      <li key={entry.id}>
        {summary}
        <details>
          <summary>Source and details</summary>
          <p>{entry.text.slice(end).trim() || "From your saved applicant information."}</p>
          <p>{entry.kind.replaceAll("_", " ").toLowerCase()}</p>
        </details>
      </li>
    );
  };
  return (
    <details>
      <summary>Show experience CareerOS found</summary>
      <ul>{entries.slice(0, 3).map(entryView)}</ul>
      {entries.length > 3 && (
        <details>
          <summary>More saved experience</summary>
          <ul>{entries.slice(3).map(entryView)}</ul>
        </details>
      )}
    </details>
  );
}

const contexts: { value: ExperienceContext; label: string }[] = [
  { value: "PROFESSIONAL_UNSPECIFIED", label: "Professional experience; details not specified" },
  { value: "UNSPECIFIED_EXPERIENCE", label: "General experience; details not specified" },
  { value: "PAID_EMPLOYMENT", label: "Paid employment" },
  { value: "PAID_FREELANCE_CONTRACT", label: "Paid freelance or contract work" },
  { value: "UNPAID_PROFESSIONAL", label: "Unpaid professional engagement" },
  { value: "PERSONAL_PROJECT", label: "Personal project" },
  { value: "OPEN_SOURCE", label: "Open-source contributions" },
  { value: "BOOTCAMP_PROJECT", label: "Bootcamp projects" },
  { value: "INDEPENDENT_LEARNING", label: "Independent learning" },
  { value: "HANDS_ON_TOTAL", label: "Total hands-on experience" },
  { value: "COMMERCIAL_PRODUCTION", label: "Commercial or production experience" },
  { value: "TRAINING_COURSEWORK", label: "Training or coursework" },
  { value: "VOLUNTEER", label: "Volunteer experience" },
];
function highlightDraft(text: string, findings: DraftFinding[]) {
  const highlights = findings
    .filter(
      (finding) =>
        finding.start !== null &&
        finding.end !== null &&
        finding.start >= 0 &&
        finding.end > finding.start &&
        text.slice(finding.start, finding.end) === finding.quote,
    )
    .sort((left, right) => left.start! - right.start!);
  let cursor = 0;
  const parts = [];
  for (const finding of highlights) {
    const start = finding.start!,
      end = finding.end!;
    if (start < cursor) {
      continue;
    }
    parts.push(text.slice(cursor, start), <mark key={start}>{finding.quote}</mark>);
    cursor = end;
  }
  return [...parts, text.slice(cursor)];
}
type ReviewEdit = {
  id: string;
  text: string;
  originalText: string;
  originalAnswer: string;
  answerVersion: number;
};
export interface ClarificationEdits {
  reviewEdit?: ReviewEdit | null;
  dismissedReview?: string | null;
  testimony?: {
    open: boolean;
    topic: string;
    statement: string;
    context: ExperienceContext;
    reusable: boolean;
    id?: number | null;
    initialized?: boolean;
  };
  duration: string;
  context: ExperienceContext | "";
  approximate: boolean;
  description: string;
  organization: string;
  engagement: string;
  notes: string;
  suggestion: ClarificationSuggestion | null;
  contextMessage: string;
  dirty: boolean;
  style?: AnswerStyle;
  hasVerifiedDraft?: boolean;
  stylePending?: boolean;
  previousAnswer?: string | null;
  operation?: WritingStatus | null;
}
export interface ClarificationHandle {
  save: (deferApproval?: boolean) => Promise<ReviewPacket | null>;
  snapshot: () => ClarificationEdits;
}
/** Save & Continue confirms local facts and the answer through the existing approval service. */
export default function ApplicantClarification({
  applicationId,
  item,
  answer,
  answerVersion = 0,
  onDraft,
  onPending,
  onUnsaved,
  onHandling,
  restored,
  ref,
}: {
  restored?: ClarificationEdits;
  ref?: Ref<ClarificationHandle>;
  applicationId: number;
  item: ReviewItem;
  answer: string;
  answerVersion?: number;
  onDraft: (text: string) => void;
  onPending: (pending: boolean) => void;
  onUnsaved?: (dirty: boolean) => void;
  onHandling?: (key: string, value: ClarificationDecision | null) => void;
}) {
  const externalId = item.externalId,
    fingerprint = item.fingerprint;
  const [selectedStyle, setSelectedStyle] = useState<AnswerStyle | undefined>(restored?.style),
    [hasVerifiedDraft, setHasVerifiedDraft] = useState(
      restored?.hasVerifiedDraft ?? !!restored?.suggestion?.generated,
    ),
    [stylePending, setStylePending] = useState(restored?.stylePending ?? false);

  const answerNow = useRef(answer);
  const answerVersionNow = useRef(answerVersion);
  const approvedNow = useRef(item.state === "APPROVED");
  const editsVersion = useRef(0),
    alive = useRef(true),
    inFlight = useRef(false),
    requestVersion = useRef(0);
  useEffect(() => {
    alive.current = true;
    inFlight.current = false;
    requestVersion.current++;
    return () => {
      alive.current = false;
    };
  }, [applicationId, externalId, fingerprint]);
  const [addingExperience, setAddingExperience] = useState(restored?.testimony?.open ?? false),
    [experienceTopic, setExperienceTopic] = useState(restored?.testimony?.topic ?? ""),
    [experienceStatement, setExperienceStatement] = useState(restored?.testimony?.statement ?? ""),
    [experienceContext, setExperienceContext] = useState<ExperienceContext>(
      restored?.testimony?.context ?? "UNSPECIFIED_EXPERIENCE",
    ),
    [reuseExperience, setReuseExperience] = useState(restored?.testimony?.reusable ?? false),
    [experienceMessage, setExperienceMessage] = useState("");
  const [testimonyId, setTestimonyId] = useState(restored?.testimony?.id ?? null);
  const [testimonyInitialized, setTestimonyInitialized] = useState(
    restored?.testimony?.initialized ?? false,
  );
  const [reviewEdit, setReviewEdit] = useState<ReviewEdit | null>(restored?.reviewEdit ?? null);
  const [dismissedReview, setDismissedReview] = useState<string | null>(
    restored?.dismissedReview ?? null,
  );
  const [previousAnswer, setPreviousAnswer] = useState<string | null>(
    restored?.previousAnswer ?? null,
  );
  const [retryNow, setRetryNow] = useState(() => Date.now()),
    [retryAt, setRetryAt] = useState<string | null>(restored?.suggestion?.retryAt ?? null);
  const [decision, setDecision] = useState<ClarificationDecision | null>(null),
    [duration, setDuration] = useState(restored?.duration ?? ""),
    [context, setContext] = useState<ExperienceContext | "">(restored?.context ?? "");
  const [approximate, setApproximate] = useState(restored?.approximate ?? true),
    [description, setDescription] = useState(restored?.description ?? ""),
    [organization, setOrganization] = useState(restored?.organization ?? ""),
    [engagement, setEngagement] = useState(restored?.engagement ?? "");
  const [notes, setNotes] = useState(restored?.notes ?? ""),
    [loadError, setLoadError] = useState(""),
    [reload, setReload] = useState(0);
  const [contextMessage, setContextMessage] = useState(restored?.contextMessage ?? "");
  const [localDirty, setLocalDirty] = useState(restored?.dirty ?? false);
  const workKey = applicationId + ":" + externalId + "@" + fingerprint;
  const [suggestion, setSuggestion] = useState<ClarificationSuggestion | null>(
      restored?.suggestion ?? null,
    ),
    [busyFor, setBusyFor] = useState<string | null>(null),
    [error, setError] = useState(""),
    [deliveryUnavailable, setDeliveryUnavailable] = useState(false);
  const [operation, setOperation] = useState<WritingStatus | null>(restored?.operation ?? null),
    [pollVersion, setPollVersion] = useState(0),
    [progressProblem, setProgressProblem] = useState("");
  const [retainedResult, setRetainedResult] = useState<string | null>(null);
  const [separateCandidate, setSeparateCandidate] = useState<string | null>(null);
  const lostStart = useRef<{
    previousId: string | undefined;
    answer: string;
    facts: number;
    answerVersion: number;
  } | null>(null);
  const operationStart = useRef<{ id: string; facts: number; answerVersion: number } | null>(null),
    delivered = useRef(new Set<string>()),
    styleNow = useRef(selectedStyle);
  useLayoutEffect(() => {
    answerNow.current = answer;
    answerVersionNow.current = answerVersion;
    approvedNow.current = item.state === "APPROVED";
    styleNow.current = selectedStyle;
  }, [answer, answerVersion, item.state, selectedStyle]);
  const activeWriting = !!operation && ["QUEUED", "RUNNING", "WAITING"].includes(operation.state);
  const busy = busyFor === workKey;
  function setBusy(value: boolean) {
    setBusyFor(value ? workKey : null);
  }
  useEffect(() => {
    let active = true;
    Promise.resolve(getClarification(applicationId, { externalId, fingerprint }))
      .then((value) => {
        if (!active) {
          return;
        }
        if (!value || !value.kind || !Array.isArray(value.known)) {
          throw new Error("Question guidance unavailable");
        }
        setDecision(value);
        onHandling?.(externalId + "@" + fingerprint, value);
        if (value.handling?.hasVerifiedDraft || value.handling?.savedDraft) {
          setHasVerifiedDraft(true);
        }
        if (!restored?.style) {
          setSelectedStyle(value.handling?.selectedStyle ?? value.handling?.recommendedStyle);
        }
        if (restored) {
          onUnsaved?.(restored.dirty);
          return;
        }
        if (value.handling?.savedNotes) {
          setNotes(value.handling.savedNotes);
        }
        if (
          value.handling?.format === "CONTEXTUAL_DURATION" &&
          !value.handling.savedNotes &&
          !value.experience &&
          /^\d+(?:\.\d+)?$/.test(answer)
        ) {
          if (value.topic) {
            setDuration(answer);
          } else {
            setNotes(answer);
          }
        }
        if (value.handling?.savedNotes && value.handling.proposedFactId) {
          setSuggestion({
            knowledgeId: value.handling.proposedFactId,
            text: value.handling.savedDraft ?? "",
            message: "Your saved factual notes will be confirmed with Save & Continue.",
            generated: !!value.handling.savedDraft,
            provider: null,
            model: null,
            requiresFactConfirmation: true,
          });
        }
        if (
          value.handling?.savedNotes &&
          !item.answer &&
          ["NUMBER", "DATE", "SHORT_TEXT"].includes(value.handling.format)
        ) {
          onDraft(value.handling.savedNotes);
        }
        if (value.handling?.savedDraft && !item.answer && !answerNow.current) {
          onDraft(value.handling.savedDraft);
          if (value.handling.proposedFactId) {
            setSuggestion({
              knowledgeId: value.handling.proposedFactId,
              text: value.handling.savedDraft,
              message:
                "Saved suggested answer. Review your factual notes and answer before confirming.",
              generated: true,
              provider: null,
              model: null,
              requiresFactConfirmation: true,
            });
          }
        }
        const progress = value.handling?.writingProgress;
        if (progress?.retryAt) {
          setRetryAt(progress.retryAt);
        }
        if (progress && progress.state !== "VERIFIED") {
          setSuggestion({
            knowledgeId: value.handling?.proposedFactId ?? null,
            text: "",
            message: progress.message,
            generated: false,
            provider: null,
            model: null,
            requiresFactConfirmation: !!value.handling?.proposedFactId,
            failureCategory:
              progress.state === "SUPERSEDED"
                ? "WRITING_CONTEXT_CHANGED"
                : progress.state === "REJECTED"
                  ? "ANSWER_VALIDATION_REJECTED"
                  : "INTELLIGENCE_RATE_LIMITED",
            retryable: ["VERIFICATION_PENDING", "GENERATION_FAILED"].includes(progress.state),
            writingState: progress.state,
            retryAt: progress.retryAt,
          });
        }
        if (value.experience) {
          setDuration(String(value.experience.duration));
          setContext(value.experience.context);
          setApproximate(value.experience.approximate);
          setDescription(value.experience.workDescription ?? "");
          setOrganization(value.experience.organization ?? "");
          setEngagement(
            value.experience.engagementRevisionId
              ? String(value.experience.engagementRevisionId)
              : "",
          );
        }
      })
      .catch(() => {
        if (active) {
          setDecision(null);
          onHandling?.(externalId + "@" + fingerprint, null);
          setLoadError(
            "CareerOS could not load question guidance. Your saved answer is unchanged. Retry guidance before preparing this answer.",
          );
        }
      });
    return () => {
      active = false;
    };
    // Draft updates stay in the wizard; a guidance refresh must not rerun when it changes.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [applicationId, externalId, fingerprint, reload, onHandling]);
  useEffect(() => {
    onPending(
      busy ||
        (!decision &&
          !loadError &&
          !["BOOLEAN", "SINGLE_SELECT", "MULTI_SELECT"].includes(item.answerType)),
    );
    return () => onPending(false);
  }, [busy, decision, loadError, item.answerType, onPending]);
  useEffect(() => () => onUnsaved?.(false), [onUnsaved]);
  function changed() {
    editsVersion.current++;
    setLocalDirty(true);
    onUnsaved?.(true);
    setSuggestion(null);
    setError("");
  }
  const coolingDown = !!retryAt && Date.parse(retryAt) > retryNow;
  useEffect(() => {
    if (!retryAt) {
      return;
    }
    const remaining = Date.parse(retryAt) - Date.now();
    const timer = setTimeout(
      () => setRetryNow(Date.now()),
      Math.min(Math.max(0, remaining + 50), 2147483647),
    );
    return () => clearTimeout(timer);
  }, [retryAt]);
  async function readSavedWriting(version = requestVersion.current) {
    try {
      const value = await getClarification(applicationId, { externalId, fingerprint });
      if (!alive.current || version !== requestVersion.current) {
        return;
      }
      const progress = value.handling?.writingProgress;
      if (!progress) {
        throw new Error("No saved writing status");
      }
      setDecision(value);
      setRetryAt(progress.retryAt ?? null);
      setContextMessage("");
      setError("");
      setDeliveryUnavailable(false);
      setSuggestion({
        knowledgeId: value.handling?.proposedFactId ?? null,
        text: "",
        message:
          progress.state === "VERIFIED"
            ? "Your checked answer is saved. Use saved answer to review it."
            : progress.message,
        generated: false,
        provider: null,
        model: null,
        requiresFactConfirmation: !!value.handling?.proposedFactId,
        failureCategory:
          progress.state === "SUPERSEDED"
            ? "WRITING_CONTEXT_CHANGED"
            : progress.state === "REJECTED"
              ? "ANSWER_VALIDATION_REJECTED"
              : progress.state === "VERIFIED"
                ? undefined
                : "INTELLIGENCE_RATE_LIMITED",
        retryable: ["VERIFICATION_PENDING", "GENERATION_FAILED"].includes(progress.state),
        writingState: progress.state,
        retryAt: progress.retryAt,
      });
      if (progress.state === "VERIFIED") {
        setHasVerifiedDraft(true);
      }
    } catch {
      if (alive.current && version === requestVersion.current) {
        setSuggestion(null);
        setContextMessage("");
        setDeliveryUnavailable(true);
        setError(
          "CareerOS couldn't retrieve the writing result. Your previous answer is safe. Check saved progress before requesting another rewrite.",
        );
      }
    }
  }
  const receiveOperation = useRef((value: WritingStatus) => {
    void value;
  });
  useLayoutEffect(() => {
    receiveOperation.current = (value) => {
      setOperation(value);
      setRetryNow(Date.now());
      if (value.factualAnswer) {
        setDecision((old) =>
          old?.handling && old.handling.factualAnswer !== value.factualAnswer
            ? { ...old, handling: { ...old.handling, factualAnswer: value.factualAnswer } }
            : old,
        );
      }
      setRetryAt(null);
      setProgressProblem("");
      setError("");
      setDeliveryUnavailable(false);
      setContextMessage("");
      if (value.state === "PAUSED") {
        setSuggestion({
          knowledgeId: null,
          text: "",
          message: value.message,
          generated: false,
          provider: null,
          model: null,
          retryable: true,
        });
      }
      if (
        !decision ||
        !value.result ||
        !["COMPLETED", "REJECTED"].includes(value.state) ||
        delivered.current.has(value.id)
      ) {
        return;
      }
      delivered.current.add(value.id);
      const result = value.result;
      setSuggestion(result);
      if (result.generated || result.writingState === "UNCHANGED") {
        setHasVerifiedDraft(true);
      }
      if (
        result.generated &&
        result.writingState === "VERIFIED" &&
        !value.staleEvidence &&
        decision.aiAllowed
      ) {
        setHasVerifiedDraft(true);
        setDecision((old) =>
          old?.handling
            ? {
                ...old,
                handling: { ...old.handling, savedDraft: result.text, hasVerifiedDraft: true },
              }
            : old,
        );
        const target = operationStart.current;
        const sameVersion = target
          ? target.id === value.id &&
            target.facts === editsVersion.current &&
            target.answerVersion === answerVersionNow.current
          : !localDirty && answerVersionNow.current === 0;
        const canReplace =
          !value.targetChanged &&
          reviewEdit?.id !== value.id &&
          item.state !== "APPROVED" &&
          answerNow.current === (value.answerAtStart ?? "") &&
          sameVersion &&
          (!styleNow.current || styleNow.current === value.style);
        setRetainedResult(canReplace ? null : value.id);
        if (!canReplace) {
          setPreviousAnswer(null);
        } else {
          if (answerNow.current && answerNow.current !== result.text) {
            setPreviousAnswer(answerNow.current);
          }
          onDraft(result.text);
        }
      }
    };
  });
  useEffect(() => {
    let active = true;
    if (decision && operation && (operation.result || operation.factualAnswer)) {
      queueMicrotask(() => {
        if (active && !delivered.current.has(operation.id)) {
          receiveOperation.current(operation);
        }
      });
    }
    return () => {
      active = false;
    };
  }, [decision, operation]);
  useEffect(() => {
    let active = true,
      timer: ReturnType<typeof setTimeout> | undefined,
      failures = 0;
    async function read() {
      const version = requestVersion.current;
      try {
        const value = await getWritingStatus(applicationId, { externalId, fingerprint });
        if (!active || version !== requestVersion.current || inFlight.current) {
          return;
        }
        if (value) {
          const lost = lostStart.current;
          if (lost && value.id !== lost.previousId && value.answerAtStart === lost.answer) {
            operationStart.current = {
              id: value.id,
              facts: lost.facts,
              answerVersion: lost.answerVersion,
            };
            lostStart.current = null;
          }
          receiveOperation.current(value);
          if (["QUEUED", "RUNNING", "WAITING"].includes(value.state)) {
            timer = setTimeout(() => void read(), 3000);
          }
        }
        failures = 0;
      } catch {
        if (!active || version !== requestVersion.current) {
          return;
        }
        if (++failures < 20) {
          timer = setTimeout(() => void read(), 3000);
        }
        setProgressProblem(
          "Writing progress is temporarily unavailable. Your saved work remains in CareerOS.",
        );
      }
    }
    void read();
    return () => {
      active = false;
      if (timer) {
        clearTimeout(timer);
      }
    };
  }, [applicationId, externalId, fingerprint, pollVersion]);
  async function requestSuggestion(
    request: () => Promise<ClarificationSuggestion>,
    generate = true,
    contextual = false,
  ) {
    if (activeWriting || inFlight.current || (coolingDown && selectedStyle !== "DIRECT")) {
      return;
    }
    inFlight.current = true;
    lostStart.current = null;
    setStylePending(false);
    const version = ++requestVersion.current,
      startAnswer = answerNow.current,
      startFacts = editsVersion.current,
      startAnswerVersion = answerVersionNow.current;
    setBusy(true);
    setError("");
    setDeliveryUnavailable(false);
    try {
      const result = await request();
      if (!alive.current || version !== requestVersion.current) {
        return;
      }
      if (result.operation) {
        operationStart.current = {
          id: result.operation.id,
          facts: startFacts,
          answerVersion: startAnswerVersion,
        };
        if (startFacts === editsVersion.current) {
          setLocalDirty(false);
        }
        receiveOperation.current(result.operation);
        setPollVersion((v) => v + 1);
        return;
      }
      setOperation(null);
      setRetryAt(result.retryAt ?? null);
      if (startFacts !== editsVersion.current) {
        setError(
          "Your details changed while writing. They were kept. Write again using your current details.",
        );
        return;
      }
      if (result.generated || result.writingState === "UNCHANGED") {
        setHasVerifiedDraft(true);
      }
      const verified =
        result.generated && (!result.writingState || result.writingState === "VERIFIED");
      const newerAnswer =
        answerNow.current !== startAnswer || answerVersionNow.current !== startAnswerVersion;
      setSeparateCandidate(verified && (newerAnswer || approvedNow.current) ? result.text : null);
      setSuggestion(
        newerAnswer && verified
          ? {
              ...result,
              text: "",
              message: "Your checked answer is saved. Your newer edits were kept.",
            }
          : result,
      );
      onUnsaved?.(false);
      if (contextual) {
        setContextMessage(
          newerAnswer && verified
            ? "Your checked answer is saved. Your newer edits were kept."
            : result.message,
        );
      }
      if (
        verified &&
        !newerAnswer &&
        !approvedNow.current &&
        startAnswer &&
        result.text !== startAnswer
      ) {
        setPreviousAnswer(startAnswer);
      }
      if (
        result.text &&
        !newerAnswer &&
        ((verified && !approvedNow.current) ||
          ((selectedStyle === "DIRECT" || !generate) &&
            !result.failureCategory &&
            !result.writingState))
      ) {
        onDraft(result.text);
      }
    } catch {
      if (alive.current && version === requestVersion.current) {
        if (generate) {
          lostStart.current = {
            previousId: operation?.id,
            answer: startAnswer,
            facts: startFacts,
            answerVersion: startAnswerVersion,
          };
        }
        inFlight.current = false;
        setPollVersion((v) => v + 1);
        await readSavedWriting(version);
      }
    } finally {
      if (alive.current && version === requestVersion.current) {
        inFlight.current = false;
        setBusy(false);
      }
    }
  }
  const resumeWriting = operation?.state === "PAUSED" && !stylePending && !operation.staleEvidence;
  const rewrite =
    (hasVerifiedDraft || !!operation?.draftReview) &&
    !resumeWriting &&
    (!suggestion?.retryable || stylePending);
  const fresh =
    rewrite ||
    stylePending ||
    !!operation?.staleEvidence ||
    suggestion?.failureCategory === "WRITING_CONTEXT_CHANGED" ||
    suggestion?.failureCategory === "WRITING_EVIDENCE_CHANGED";
  const writingLabel = activeWriting
    ? "Writing in CareerOS…"
    : resumeWriting
      ? "Resume AI writing"
      : busy
        ? suggestion?.retryable
          ? "Checking your saved answer…"
          : "Writing and checking…"
        : selectedStyle === "DIRECT"
          ? "Use direct answer"
          : suggestion?.retryable && !stylePending
            ? "Try again"
            : hasVerifiedDraft || operation?.draftReview
              ? "Rewrite with AI"
              : suggestion?.failureCategory === "WRITING_CONTEXT_CHANGED" ||
                  suggestion?.failureCategory === "WRITING_EVIDENCE_CHANGED"
                ? "Write a new answer"
                : "Write my answer with AI";
  const styleLabels: Record<AnswerStyle, string> = {
    DIRECT: "Direct — just the answer",
    FACTUAL: "Factual — brief and specific",
    CONCISE: "Concise — short, with relevant context",
    PROFESSIONAL: "Professional — polished and balanced",
    NARRATIVE: "Narrative — more explanation when appropriate",
  };
  const styleSelector =
    decision?.handling?.answerStyles &&
    decision.handling.answerStyles.length > 1 &&
    decision.aiAllowed ? (
      <>
        <label>
          How should AI write your answer?{" "}
          <select
            style={{ maxWidth: "100%" }}
            value={selectedStyle ?? decision.handling.recommendedStyle}
            onChange={(event) => {
              setSelectedStyle(event.target.value as AnswerStyle);
              setStylePending(true);
              editsVersion.current++;
              setLocalDirty(true);
              onUnsaved?.(true);
            }}
          >
            {decision.handling.answerStyles.map((value) => (
              <option key={value} value={value}>
                {styleLabels[value]}
                {value === decision.handling?.recommendedStyle ? " (Recommended)" : ""}
              </option>
            ))}
          </select>
        </label>
        {stylePending && (
          <p>
            Your current answer is kept.{" "}
            {selectedStyle === "DIRECT"
              ? "Use the direct answer to apply this choice."
              : `${hasVerifiedDraft ? "Rewrite with AI" : "Write my answer with AI"} to apply this style.`}
          </p>
        )}
      </>
    ) : null;
  const factualAction =
    decision?.handling?.factualAnswer && answer !== decision.handling.factualAnswer ? (
      <button
        type="button"
        disabled={busy}
        onClick={() => {
          onDraft(decision.handling!.factualAnswer!);
          changed();
        }}
      >
        Use factual answer
      </button>
    ) : null;
  const checkedCandidate =
    operation && retainedResult === operation.id && !operation.staleEvidence
      ? operation.result?.text
      : !operation
        ? separateCandidate
        : null;
  const checkedPreview =
    checkedCandidate && checkedCandidate !== answer ? (
      <section aria-label="Checked AI draft">
        <h4>Checked AI draft</h4>
        <p style={{ whiteSpace: "pre-wrap", overflowWrap: "anywhere" }}>{checkedCandidate}</p>
      </section>
    ) : null;
  const restoreAction =
    previousAnswer !== null ? (
      <button
        type="button"
        disabled={busy}
        onClick={() => {
          onDraft(previousAnswer);
          setPreviousAnswer(null);
          setSuggestion(null);
        }}
      >
        Keep previous answer
      </button>
    ) : !operation?.staleEvidence &&
      (checkedCandidate || decision?.handling?.savedDraft) &&
      answer !== (checkedCandidate || decision?.handling?.savedDraft) ? (
      <button
        type="button"
        disabled={busy}
        onClick={() => {
          onDraft((checkedCandidate || decision?.handling?.savedDraft)!);
          setSuggestion(null);
        }}
      >
        Use saved answer
      </button>
    ) : null;
  async function suggest() {
    if (!decision || !duration.trim()) {
      return;
    }
    const generate =
      (decision.narrative || decision.handling?.format === "CONTEXTUAL_DURATION") &&
      decision.aiAllowed &&
      decision.writingAvailable;
    await requestSuggestion(() => experienceSuggestion(duration, generate), generate);
  }
  async function experienceSuggestion(value: string, generate = true) {
    return suggestClarification(applicationId, {
      externalId: item.externalId,
      expectedFingerprint: item.fingerprint,
      duration: Number(value),
      unit: decision?.experience?.unit ?? (/months/i.test(item.questionText) ? "MONTHS" : "YEARS"),
      approximate,
      context: context || null,
      organization: organization || null,
      workDescription: description,
      scope: decision?.experience?.scope ?? "GLOBAL",
      startDate: decision?.experience?.startDate ?? null,
      endDate: decision?.experience?.endDate ?? null,
      engagementRevisionId: engagement ? Number(engagement) : null,
      parentRevisionId: decision?.knowledgeId ?? null,
      generate,
      ...(generate
        ? { style: selectedStyle, fresh, rewrite, previousAnswer: answerNow.current }
        : {}),
    });
  }

  // The wizard owns the single approval action and its navigation/duplicate-click guard.
  useImperativeHandle(ref, () => ({
    snapshot: () => ({
      reviewEdit,
      dismissedReview,
      testimony: {
        open: addingExperience,
        topic: experienceTopic,
        statement: experienceStatement,
        context: experienceContext,
        reusable: reuseExperience,
        id: testimonyId,
        initialized: testimonyInitialized,
      },
      operation,
      duration,
      context,
      approximate,
      description,
      organization,
      engagement,
      notes,
      suggestion,
      contextMessage,
      dirty: localDirty,
      style: selectedStyle,
      hasVerifiedDraft,
      stylePending,
      previousAnswer,
    }),
    save: async (deferApproval = false) => {
      if (addingExperience) {
        throw new Error(
          "Confirm or cancel the experience entry before saving your application answer.",
        );
      }
      if (!decision) {
        if (["BOOLEAN", "SINGLE_SELECT", "MULTI_SELECT"].includes(item.answerType)) {
          return null;
        }
        throw new Error("Load question guidance before saving.");
      }
      const format =
        decision.handling?.format ??
        (decision.topic ? (decision.narrative ? "NARRATIVE" : "NUMBER") : item.answerType);
      const direct =
        (decision.kind === "ANSWER_KNOWN" && !decision.topic) ||
        ["APPLICANT_DECISION", "EXPLICIT_DISCLOSURE", "BROWSER_INTERACTION", "UNCLEAR"].includes(
          decision.kind,
        ) ||
        ["BOOLEAN", "SINGLE_SELECT", "MULTI_SELECT"].includes(format);
      const unchangedDuration =
        format === "CONTEXTUAL_DURATION" &&
        (decision.topic
          ? !!decision.experience && Number(duration) === decision.experience.duration
          : notes === decision.handling?.savedNotes);
      if (
        direct ||
        (item.state === "APPROVED" &&
          answer === item.answer &&
          !suggestion &&
          (!notes.trim() || unchangedDuration))
      ) {
        return null;
      }
      let prepared = suggestion;
      if (format === "CONTEXTUAL_DURATION") {
        const fact = decision.topic ? duration : notes;
        if (!fact.trim() || !Number.isFinite(Number(fact)) || Number(fact) < 0) {
          throw new Error("Provide the factual duration separately from the optional wording.");
        }
        prepared = decision.topic
          ? await experienceSuggestion(fact, false)
          : await suggestGeneralAnswer(applicationId, item, fact, false);
        if (prepared.knowledgeId == null) {
          throw new Error(
            "CareerOS could not retain the factual duration. Your answer remains here.",
          );
        }
        return confirmClarification(
          applicationId,
          item,
          prepared.knowledgeId,
          answer,
          prepared.requiresFactConfirmation !== false,
          ...(deferApproval ? ([true] as const) : ([] as const)),
        );
      }
      if (!decision.topic) {
        if (["NUMBER", "DATE", "SHORT_TEXT"].includes(format)) {
          prepared = await suggestGeneralAnswer(applicationId, item, answer, false);
        } else if (notes.trim() && (!prepared || notes !== decision.handling?.savedNotes)) {
          prepared = await suggestGeneralAnswer(applicationId, item, notes, false);
        }
      } else if (format === "NUMBER") {
        if (
          decision.experience &&
          Number(answer) === decision.experience.duration &&
          !description &&
          !organization &&
          !engagement
        ) {
          return null;
        }
        prepared = await experienceSuggestion(answer, false);
      } else if (!prepared && duration.trim() && !decision.summary?.narrativeAvailable) {
        prepared = await experienceSuggestion(duration, false);
      }
      if (prepared?.knowledgeId != null) {
        return confirmClarification(
          applicationId,
          item,
          prepared.knowledgeId,
          answer,
          prepared.requiresFactConfirmation !== false,
          ...(deferApproval ? ([true] as const) : ([] as const)),
        );
      }
      return null;
    },
  }));
  async function enrich() {
    await requestSuggestion(
      () =>
        suggestContextualAnswer(
          applicationId,
          item,
          fresh,
          selectedStyle,
          rewrite,
          answerNow.current,
        ),
      true,
      true,
    );
  }
  async function prepareGeneral(generate = true) {
    await requestSuggestion(
      () =>
        suggestGeneralAnswer(
          applicationId,
          item,
          notes,
          generate,
          fresh,
          selectedStyle,
          rewrite,
          answerNow.current,
        ),
      generate,
    );
  }
  async function saveExperience() {
    if (busy || activeWriting) {
      return;
    }
    setBusy(true);
    setError("");
    try {
      const saved = await confirmExperience(
        applicationId,
        item,
        experienceTopic,
        experienceStatement,
        experienceContext,
        reuseExperience,
        ...(testimonyId === null ? [] : [testimonyId]),
      );
      setTestimonyId(saved.id);
      editsVersion.current++;
      setLocalDirty(false);
      onUnsaved?.(false);
      setAddingExperience(false);
      setExperienceMessage(
        reuseExperience
          ? "Your experience was saved as applicant-confirmed information for future applications."
          : "Your experience was saved for this application question only.",
      );
      setStylePending(true);
      setReload((v) => v + 1);
      setPollVersion((v) => v + 1);
    } catch (e) {
      setError(
        e instanceof Error
          ? e.message
          : "Your experience could not be saved. Your answer was kept.",
      );
    } finally {
      setBusy(false);
    }
  }
  const localRecheck =
    operation?.state === "REJECTED" &&
    !operation.draftReview &&
    !operation.staleEvidence &&
    decision?.aiAllowed ? (
      <button
        type="button"
        disabled={busy}
        onClick={() => {
          setBusy(true);
          void recheckWriting(applicationId, item)
            .then((value) => {
              delivered.current.delete(value.id);
              receiveOperation.current(value);
            })
            .catch((e) =>
              setError(
                e instanceof Error
                  ? e.message
                  : "Saved wording could not be rechecked. Your answer was kept.",
              ),
            )
            .finally(() => setBusy(false));
        }}
      >
        Recheck saved wording
      </button>
    ) : null;
  const edit = reviewEdit?.id === operation?.id ? reviewEdit : null;
  const newerReviewAnswer =
    !!edit && (answer !== edit.originalAnswer || answerVersion !== edit.answerVersion);
  const review =
    operation?.draftReview ??
    (edit ? { text: edit.originalText, issues: [], correction: null, findings: [] } : null);
  const progressMessage =
    operation && retainedResult === operation.id
      ? item.state === "APPROVED"
        ? "The checked draft is saved separately. Your approved answer was kept."
        : "The checked draft is saved separately. Your current answer or writing choices changed, so it was kept."
      : progressProblem;
  const reviewPanel =
    review && operation && dismissedReview !== operation.id ? (
      <section aria-label="AI draft needs review">
        <h4>AI draft needs review</h4>
        <p style={{ whiteSpace: "pre-wrap", overflowWrap: "anywhere" }}>
          {highlightDraft(review.text, review.findings ?? [])}
        </p>
        <ul>
          {review.issues.map((issue) => (
            <li key={issue}>{issue}</li>
          ))}
        </ul>
        {review.findings?.map((finding, index) => (
          <div key={index}>
            <p>
              <strong>
                {finding.type === "FACTUAL_SUPPORT" ? "Factual support" : "AI review"}
              </strong>{" "}
              {finding.explanation}
            </p>
            {finding.locallyProposed &&
              finding.suggestion &&
              decision?.aiAllowed &&
              !operation.staleEvidence &&
              item.state !== "APPROVED" &&
              !edit && (
                <>
                  <p>Suggested edit. This wording still needs your review.</p>
                  <p>{finding.suggestion}</p>
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() =>
                      setReviewEdit({
                        id: operation.id,
                        text: finding.suggestion!,
                        originalText: review.text,
                        originalAnswer: answerNow.current,
                        answerVersion: answerVersionNow.current,
                      })
                    }
                  >
                    Review suggested edit
                  </button>
                </>
              )}
          </div>
        ))}
        {review.correction &&
          item.state !== "APPROVED" &&
          decision?.aiAllowed &&
          operation.state === "REJECTED" && (
            <div>
              <p>
                <strong>Suggested correction</strong>
              </p>
              <p style={{ whiteSpace: "pre-wrap", overflowWrap: "anywhere" }}>
                {review.correction}
              </p>
              <button
                type="button"
                disabled={busy || !!edit}
                onClick={() => {
                  const originalAnswer = answerNow.current,
                    originalVersion = answerVersionNow.current,
                    version = requestVersion.current;
                  setBusy(true);
                  void recheckWriting(applicationId, item, operation.id)
                    .then((value) => {
                      if (!alive.current || requestVersion.current !== version) {
                        return;
                      }
                      // Suppress automatic delivery so only this explicit action can copy the checked correction.
                      delivered.current.add(value.id);
                      receiveOperation.current(value);
                      if (
                        value.state === "COMPLETED" &&
                        value.result?.generated &&
                        !value.staleEvidence
                      ) {
                        if (
                          !value.targetChanged &&
                          !approvedNow.current &&
                          answerNow.current === originalAnswer &&
                          answerVersionNow.current === originalVersion
                        ) {
                          setPreviousAnswer(originalAnswer);
                          onDraft(value.result.text);
                          changed();
                        } else {
                          setError(
                            "Your answer changed while checking. Use the saved answer to review the correction.",
                          );
                        }
                        setDecision((old) =>
                          old?.handling
                            ? {
                                ...old,
                                handling: { ...old.handling, savedDraft: value.result!.text },
                              }
                            : old,
                        );
                      }
                    })
                    .catch((e) =>
                      setError(
                        e instanceof Error ? e.message : "The correction could not be checked.",
                      ),
                    )
                    .finally(() => setBusy(false));
                }}
              >
                Apply suggested correction
              </button>
            </div>
          )}
        {decision?.aiAllowed &&
          item.state !== "APPROVED" &&
          !operation.staleEvidence &&
          (edit ? (
            <div>
              <label>
                Edit AI draft
                <textarea
                  aria-label="Edit AI draft"
                  value={edit.text}
                  onChange={(event) => {
                    setReviewEdit({ ...edit, text: event.target.value });
                    onUnsaved?.(true);
                  }}
                />
              </label>
              <button
                type="button"
                disabled={
                  busy ||
                  !edit.text.trim() ||
                  edit.text.trim() === review.text.trim() ||
                  newerReviewAnswer
                }
                onClick={() => {
                  setPreviousAnswer(answerNow.current);
                  onDraft(edit.text);
                  changed();
                  setDismissedReview(operation.id);
                  setReviewEdit(null);
                }}
              >
                Use my edited wording
              </button>
              {newerReviewAnswer && (
                <p>Your current answer changed. Reopen draft editing before copying wording.</p>
              )}
              <button
                type="button"
                onClick={() => {
                  setReviewEdit(null);
                  onUnsaved?.(localDirty);
                }}
              >
                Cancel draft edit
              </button>
            </div>
          ) : (
            <button
              type="button"
              disabled={busy}
              onClick={() =>
                setReviewEdit({
                  id: operation.id,
                  text: review.text,
                  originalText: review.text,
                  originalAnswer: answerNow.current,
                  answerVersion: answerVersionNow.current,
                })
              }
            >
              Edit draft
            </button>
          ))}
        <button
          type="button"
          onClick={() => {
            setDismissedReview(operation.id);
            setReviewEdit(null);
          }}
        >
          Keep current answer
        </button>
      </section>
    ) : review && operation ? (
      <>
        <p role="status">Your current answer was kept.</p>
        <button type="button" onClick={() => setDismissedReview(null)}>
          Show AI draft
        </button>
      </>
    ) : null;
  const savedTestimony = decision?.handling?.savedTestimony ?? [];
  function loadTestimony(record?: SavedTestimony) {
    setTestimonyId(record?.id ?? null);
    setExperienceTopic(record?.topic ?? decision?.topic ?? "");
    setExperienceStatement(record?.statement ?? "");
    setExperienceContext(record?.context ?? "UNSPECIFIED_EXPERIENCE");
    setReuseExperience(record?.reusable ?? false);
    setTestimonyInitialized(true);
  }
  const experienceIntake = (
    <section aria-label="Add your experience">
      {!addingExperience ? (
        <button
          type="button"
          disabled={busy || activeWriting}
          onClick={() => {
            if (!testimonyInitialized) {
              loadTestimony(savedTestimony.length === 1 ? savedTestimony[0] : undefined);
            }
            setAddingExperience(true);
            changed();
            setExperienceMessage("");
          }}
        >
          Add or correct my experience
        </button>
      ) : (
        <>
          <p>
            Tell CareerOS what you have done. No résumé match or external proof is required. Your
            answer below stays unchanged.
          </p>
          {savedTestimony.length > 0 && (
            <label>
              Saved experience
              <select
                value={testimonyId ?? ""}
                onChange={(event) => {
                  loadTestimony(
                    savedTestimony.find((record) => String(record.id) === event.target.value),
                  );
                  changed();
                }}
              >
                <option value="">New experience</option>
                {savedTestimony.map((record) => (
                  <option key={record.id} value={record.id}>
                    {record.topic} · {record.statement.slice(0, 55)}
                  </option>
                ))}
              </select>
            </label>
          )}
          {testimonyId === null && answer && (
            <button
              type="button"
              onClick={() => {
                setExperienceStatement(answer);
                changed();
              }}
            >
              Use current answer as a starting point
            </button>
          )}
          <label>
            Skill or responsibility
            <input
              readOnly={testimonyId !== null}
              aria-label="Skill or responsibility"
              value={experienceTopic}
              onChange={(e) => {
                setExperienceTopic(e.target.value);
                changed();
              }}
            />
          </label>
          <label>
            Your experience
            <textarea
              aria-label="Your experience"
              maxLength={1500}
              value={experienceStatement}
              onChange={(e) => {
                setExperienceStatement(e.target.value);
                changed();
              }}
            />
          </label>
          <label>
            Experience category
            <select
              aria-label="Experience category"
              value={experienceContext}
              onChange={(e) => {
                setExperienceContext(e.target.value as ExperienceContext);
                changed();
              }}
            >
              <option value="UNSPECIFIED_EXPERIENCE">
                General experience; details not specified
              </option>
              {contexts
                .filter((c) => c.value !== "UNSPECIFIED_EXPERIENCE")
                .map((c) => (
                  <option key={c.value} value={c.value}>
                    {c.label}
                  </option>
                ))}
            </select>
          </label>
          <label>
            <input
              type="checkbox"
              checked={reuseExperience}
              onChange={(e) => {
                setReuseExperience(e.target.checked);
                changed();
              }}
            />
            Use this information for future applications
          </label>
          <p>
            Project experience does not change your professional duration. Save &amp; Continue still
            approves this application answer.
          </p>
          <button
            type="button"
            disabled={
              busy || activeWriting || !experienceTopic.trim() || !experienceStatement.trim()
            }
            onClick={() => void saveExperience()}
          >
            Confirm my experience
          </button>
          <button type="button" disabled={busy} onClick={() => setAddingExperience(false)}>
            Cancel
          </button>
        </>
      )}
      {experienceMessage && <p role="status">{experienceMessage}</p>}
      {localRecheck}
    </section>
  );
  if (!decision) {
    return (
      <section aria-label="Question guidance">
        {loadError ? (
          <>
            <p>{loadError}</p>
            <button
              type="button"
              onClick={() => {
                setLoadError("");
                setReload((v) => v + 1);
              }}
            >
              Retry question guidance
            </button>
          </>
        ) : (
          <p>Checking saved facts and question requirements…</p>
        )}
      </section>
    );
  }
  if (decision.handling?.format === "CONTEXTUAL_DURATION") {
    const fact = decision.topic ? duration : notes;
    const valid = !!fact.trim() && Number.isFinite(Number(fact)) && Number(fact) >= 0;
    const known = decision.summary?.supporting.map((e) => e.text) ?? decision.handling.known;
    return (
      <section aria-label="Question guidance">
        <p>{decision.handling.prompt}</p>
        <p>
          You can add wording based on your saved experience. CareerOS will check whether the
          employer’s form accepts it before entering it.
        </p>
        <label>
          {/months/i.test(item.questionText) ? "How many months?" : "How many years?"}{" "}
          <input
            type="number"
            min="0"
            step="any"
            value={fact}
            onChange={(e) => {
              if (decision.topic) {
                setDuration(e.target.value);
              } else {
                setNotes(e.target.value);
              }
              if (!answer || answer === fact) {
                onDraft(e.target.value);
              }
              changed();
            }}
          />
        </label>
        <ExperienceEvidence
          references={decision.handling.references ?? decision.summary?.supporting}
          known={known}
        />
        {experienceIntake}
        {decision.handling.message &&
          (!valid ||
            decision.handling.contextAvailable === false ||
            !decision.aiAllowed ||
            !decision.writingAvailable) && <p>{decision.handling.message}</p>}
        {styleSelector}
        {factualAction}
        {operation && (
          <WritingProgress operation={operation} now={retryNow} problem={progressMessage} />
        )}
        {checkedPreview}
        {reviewPanel}
        {decision.aiAllowed && decision.writingAvailable && (
          <button
            type="button"
            disabled={
              activeWriting || busy || (coolingDown && selectedStyle !== "DIRECT") || !valid
            }
            onClick={() => void (decision.topic ? suggest() : prepareGeneral())}
          >
            {writingLabel}
          </button>
        )}
        <button
          type="button"
          disabled={busy || !valid}
          onClick={() => {
            onDraft(fact);
            changed();
          }}
        >
          Use just the number
        </button>
        {!operation && !busy && !error && suggestion && (
          <p role={suggestion.failureCategory ? "alert" : "status"}>{suggestion.message}</p>
        )}
        {coolingDown && (
          <p role="status">You can try again after {new Date(retryAt!).toLocaleTimeString()}.</p>
        )}
        {restoreAction}
        {error && <p role="alert">{error}</p>}
        {(deliveryUnavailable || progressProblem) && (
          <button
            type="button"
            disabled={busy}
            onClick={() => {
              if (operation) {
                setPollVersion((v) => v + 1);
              } else {
                void readSavedWriting();
              }
            }}
          >
            Check saved progress
          </button>
        )}
      </section>
    );
  }
  if (
    !decision.topic ||
    ["BROWSER_INTERACTION", "EXPLICIT_DISCLOSURE", "UNCLEAR"].includes(decision.kind)
  ) {
    const handling = decision.handling,
      format = handling?.format ?? item.answerType;
    const choice = ["BOOLEAN", "SINGLE_SELECT", "MULTI_SELECT"].includes(format);
    const narrative = format === "NARRATIVE";
    const direct =
      choice ||
      [
        "ANSWER_KNOWN",
        "APPLICANT_DECISION",
        "EXPLICIT_DISCLOSURE",
        "BROWSER_INTERACTION",
        "UNCLEAR",
      ].includes(decision.kind);
    return (
      <section aria-label="Question guidance">
        <h4>
          {decision.kind === "BROWSER_INTERACTION"
            ? "Browser assistance"
            : decision.kind === "UNCLEAR"
              ? "Question identification needed"
              : decision.kind === "EXPLICIT_DISCLOSURE"
                ? "Your explicit choice"
                : decision.kind === "APPLICANT_DECISION"
                  ? "Your decision"
                  : narrative
                    ? "Prepare your response"
                    : "What we still need"}
        </h4>
        <p>{handling?.prompt ?? decision.prompt}</p>
        <ExperienceEvidence
          references={handling?.references}
          known={handling?.known ?? decision.known}
        />
        {!direct && experienceIntake}
        {handling?.message && <p>{handling.message}</p>}
        {format === "NUMBER" && (
          <p>
            Use the factual number for this field. Optional writing is unavailable for the observed
            control.
          </p>
        )}
        {narrative &&
          decision.aiAllowed &&
          decision.writingAvailable &&
          handling?.writingEligible && (
            <p>CareerOS can draft a professional answer using your verified information.</p>
          )}
        {decision.kind === "UNCLEAR" && (
          <p>
            Use Refresh Employer Form below, or return to CareerOS for help identifying the
            question. No answer will be guessed.
          </p>
        )}
        {choice && (
          <p>
            Choose one of the employer’s actual options below. No generated paragraph or inferred
            consent is used.
          </p>
        )}
        {!direct && narrative && (
          <>
            <label>
              Missing factual details (optional)
              <textarea
                value={notes}
                maxLength={3000}
                onChange={(e) => {
                  setNotes(e.target.value);
                  changed();
                }}
              />
            </label>
            <p>Short factual notes are enough. Save & Continue confirms them with your answer.</p>
            {styleSelector}
            {factualAction}
            {operation && (
              <WritingProgress operation={operation} now={retryNow} problem={progressMessage} />
            )}
            {checkedPreview}
            {reviewPanel}
            {decision.aiAllowed && decision.writingAvailable && (
              <button
                type="button"
                disabled={
                  activeWriting ||
                  busy ||
                  (coolingDown && selectedStyle !== "DIRECT") ||
                  (!handling?.writingEligible && !notes.trim())
                }
                onClick={() => void prepareGeneral()}
              >
                {writingLabel}
              </button>
            )}
            <button
              type="button"
              disabled={busy || !notes.trim()}
              onClick={() => void prepareGeneral(false)}
            >
              Save factual notes
            </button>
            {coolingDown && (
              <p role="status">
                You can try again after {new Date(retryAt!).toLocaleTimeString()}.
              </p>
            )}
            {!operation && !busy && !error && suggestion && (
              <>
                <p role={suggestion.failureCategory ? "alert" : "status"}>{suggestion.message}</p>
                {!restoreAction && (
                  <button
                    type="button"
                    onClick={() => {
                      setSuggestion(null);
                      onDraft(item.answer ?? "");
                    }}
                  >
                    Keep my saved answer
                  </button>
                )}
              </>
            )}
          </>
        )}
        {restoreAction}
        {error && <p role="alert">{error}</p>}
        {(deliveryUnavailable || progressProblem) && (
          <button
            type="button"
            disabled={busy}
            onClick={() => {
              if (operation) {
                setPollVersion((v) => v + 1);
              } else {
                void readSavedWriting();
              }
            }}
          >
            Check saved progress
          </button>
        )}
      </section>
    );
  }

  const summary = decision.summary;
  const numeric =
    (decision.handling?.format ?? (decision.narrative ? "NARRATIVE" : "NUMBER")) === "NUMBER";
  const showClarification =
    item.state !== "APPROVED" &&
    !summary?.narrativeAvailable &&
    summary?.requestedCategory !== "PROJECT";
  return (
    <section aria-label="Clarify your experience">
      {operation && (
        <WritingProgress operation={operation} now={retryNow} problem={progressMessage} />
      )}
      {checkedPreview}
      {reviewPanel}
      {decision.handling?.message && <p>{decision.handling.message}</p>}
      {!numeric && decision.narrative && !decision.writingAvailable && (
        <p>
          Drafting is temporarily unavailable. Your factual notes and manual answer remain
          available.
        </p>
      )}
      {summary && (
        <section aria-label="Experience summary">
          <h4>
            {summary.requestedCategory === "PROFESSIONAL"
              ? "Professional experience"
              : summary.requestedCategory === "COMMERCIAL"
                ? "Commercial or production experience"
                : summary.requestedCategory === "PROJECT"
                  ? "Project experience"
                  : "Total hands-on experience"}
          </h4>
          {summary.requestedValue !== null && (
            <p>
              {summary.requestedValue} {/months/i.test(item.questionText) ? "months" : "years"} —
              confirmed by applicant.
            </p>
          )}
          <ExperienceEvidence references={summary.supporting} />
          <p>{summary.explanation}</p>
          {styleSelector}
          {summary.narrativeAvailable && decision.aiAllowed && decision.writingAvailable && (
            <button
              type="button"
              disabled={activeWriting || busy || (coolingDown && selectedStyle !== "DIRECT")}
              onClick={() => void enrich()}
            >
              {writingLabel}
            </button>
          )}
          {!operation &&
            !busy &&
            !error &&
            !showClarification &&
            (suggestion?.message || contextMessage) && (
              <p role={suggestion?.failureCategory ? "alert" : "status"}>
                {suggestion?.message || contextMessage}
              </p>
            )}
          {coolingDown && (
            <p role="status">You can try again after {new Date(retryAt!).toLocaleTimeString()}.</p>
          )}
        </section>
      )}
      {!numeric && experienceIntake}
      {numeric && (
        <p>
          Use the factual number for this field. Optional writing is unavailable for the observed
          control.
        </p>
      )}
      {showClarification && (
        <>
          {numeric && (
            <p>
              Enter your duration in “Your answer” below. Save & Continue confirms the fact and
              answer together.
            </p>
          )}
          {!numeric && (
            <>
              <ExperienceEvidence known={decision.known} />
              <h4>{decision.prompt}</h4>
              <p>
                Confirm your own duration. CareerOS will not calculate it from project dates or add
                overlapping engagements together.
              </p>
            </>
          )}
          <fieldset disabled={busy}>
            <legend>
              {numeric ? "Additional experience context (optional)" : "Missing experience details"}
            </legend>
            {!numeric && (
              <label>
                Experience duration
                <input
                  type="number"
                  min="0"
                  step="any"
                  value={duration}
                  onChange={(event) => {
                    setDuration(event.target.value);
                    changed();
                  }}
                />
              </label>
            )}
            <label>
              <input
                type="checkbox"
                checked={approximate}
                onChange={(event) => {
                  setApproximate(event.target.checked);
                  changed();
                }}
              />
              This duration is approximate
            </label>
            <label>
              Experience context (optional)
              <select
                value={context}
                onChange={(event) => {
                  setContext(event.target.value as ExperienceContext);
                  changed();
                }}
              >
                <option value="">Not specified</option>
                {contexts.map((value) => (
                  <option key={value.value} value={value.value}>
                    {value.label}
                  </option>
                ))}
              </select>
            </label>
            {decision.engagements.length > 0 && (
              <label>
                Use a saved engagement (optional)
                <select
                  value={engagement}
                  onChange={(event) => {
                    setEngagement(event.target.value);
                    changed();
                  }}
                >
                  <option value="">Describe a different engagement</option>
                  {decision.engagements.map((value) => (
                    <option key={value.id} value={value.id}>
                      {value.description}
                    </option>
                  ))}
                </select>
              </label>
            )}
            <label>
              Employer or client (optional)
              <input
                value={organization}
                maxLength={200}
                onChange={(event) => {
                  setOrganization(event.target.value);
                  changed();
                }}
              />
            </label>
            <label>
              What did you do? (optional)
              <textarea
                value={description}
                maxLength={3000}
                onChange={(event) => {
                  setDescription(event.target.value);
                  changed();
                }}
              />
            </label>
            {!decision.narrative && (
              <p>
                The employer asks for a duration. CareerOS will format a factual value without
                generating an essay.
              </p>
            )}
            {decision.narrative && !decision.aiAllowed && (
              <p>
                The employer requires human-authored writing. Your factual notes can be saved, and
                you can write your own answer.
              </p>
            )}
            {!numeric && styleSelector}
            {!numeric && (
              <button
                type="button"
                disabled={
                  activeWriting ||
                  busy ||
                  (coolingDown && selectedStyle !== "DIRECT") ||
                  !duration.trim()
                }
                onClick={() => void suggest()}
              >
                {decision.narrative && decision.aiAllowed && decision.writingAvailable
                  ? writingLabel
                  : busy
                    ? "Preparing answer…"
                    : "Save factual details"}
              </button>
            )}
          </fieldset>
          {coolingDown && (
            <p role="status">You can try again after {new Date(retryAt!).toLocaleTimeString()}.</p>
          )}
          {!operation && !busy && !error && suggestion && (
            <>
              <p role={suggestion.failureCategory ? "alert" : "status"}>{suggestion.message}</p>
              <p>Review your answer, then Save & Continue to confirm your facts and answer.</p>
              {!restoreAction && (
                <button
                  type="button"
                  disabled={busy}
                  onClick={() => {
                    setSuggestion(null);
                    onDraft(item.answer ?? "");
                  }}
                >
                  Keep my saved answer
                </button>
              )}
            </>
          )}
        </>
      )}
      {restoreAction}
      {error && <p role="alert">{error}</p>}
      {(deliveryUnavailable || progressProblem) && (
        <button
          type="button"
          disabled={busy}
          onClick={() => {
            if (operation) {
              setPollVersion((v) => v + 1);
            } else {
              void readSavedWriting();
            }
          }}
        >
          Check saved progress
        </button>
      )}
    </section>
  );
}
