import { useCallback, useEffect, useRef, useState } from "react";
import ApplicationConstraint from "./ApplicationConstraint";
import WritingHistory, { type HistoricalDraft } from "./WritingHistory";
import WritingArtifactDownload from "./WritingArtifactDownload";
import WritingConfirmation from "./WritingConfirmation";
import { hasSubstantiveBody } from "./writingReadiness";
import WritingRevisionSource from "./WritingRevisionSource";
import WritingSuggestions, { type WritingSuggestion } from "./WritingSuggestions";
import CurrentWritingEvidence, {
  type EvidenceReview,
  type PassageDeletion,
} from "./CurrentWritingEvidence";
import { apiRequest } from "../../../shared/api/apiClient";
import {
  approveWritingSample,
  approveWritingRevision,
  copyWritingSample,
  generateWritingArtifact,
  generateWritingDraft,
  generateBasicWritingDraft,
  openWritingWorkspace,
  runWritingCheck,
  saveWritingWorkspace,
  selectWritingArtifact,
  writingArtifactDownloadUrl,
  type WritingReference,
  type WritingWorkspace as Workspace,
} from "../api/applicationsApi";

export default function WritingWorkspace({
  applicationId,
  taskId,
  initialWorkspaceId,
  onReady,
}: {
  applicationId: number;
  taskId?: number;
  initialWorkspaceId?: number;
  onReady: () => void;
}) {
  const [data, setData] = useState<Workspace | null>(null),
    [text, setText] = useState("");
  const [error, setError] = useState(""),
    [busy, setBusy] = useState(false),
    [preview, setPreview] = useState(false),
    [saved, setSaved] = useState(true);
  const [sampleTitle, setSampleTitle] = useState(""),
    [archetypes, setArchetypes] = useState<string[]>([]);
  const [suggestions, setSuggestions] = useState<WritingSuggestion[] | null>(null);
  const [draftHistory, setDraftHistory] = useState<HistoricalDraft[]>([]);
  const [decisionHistory, setDecisionHistory] = useState<WritingSuggestion[]>([]);
  const [confirmFresh, setConfirmFresh] = useState(false);
  const [replacementArtifact, setReplacementArtifact] = useState<{
    id: number;
    format: string;
    filename: string;
    replaceMaterialId: number;
    currentFilename: string;
  } | null>(null);
  const [improvementReady, setImprovementReady] = useState(false);
  const [, setSemanticStatus] = useState<Array<{ status: string; detail: string | null }>>([]);
  const [semanticPreview, setSemanticPreview] = useState<{
    canGenerate: boolean;
    retryRequired: boolean;
    message: string;
    providerRequest: unknown;
  } | null>(null);
  const [currentEvidence, setCurrentEvidence] = useState<EvidenceReview | null>(null);
  const [incoming, setIncoming] = useState<Workspace | null>(null),
    [syncMessage, setSyncMessage] = useState("");
  const [taskResolved, setTaskResolved] = useState(false);
  const [stage, setStage] = useState<"draft" | "improvements" | "final" | "document">("draft");
  const saving = useRef(false);
  const passageEditing = useRef(false);
  const [focusedEditing, setFocusedEditing] = useState(false);
  const refreshing = useRef(false);
  const current = useRef({ data, text, busy, incoming });
  useEffect(() => {
    current.current = { data, text, busy, incoming };
  }, [data, text, busy, incoming]);
  const [progress, setProgress] = useState<{
    state: string;
    paused?: boolean;
    message?: string;
    firstDraft?: { text: string };
    provider?: string;
    model?: string;
  } | null>(null);
  const loadProgress = useCallback(async () => {
    try {
      setProgress(
        await apiRequest(`/api/applications/${applicationId}/writing-intelligence/progress`),
      );
    } catch {
      setProgress(null);
    }
  }, [applicationId]);
  useEffect(() => {
    let active = true;
    void apiRequest<typeof progress>(
      `/api/applications/${applicationId}/writing-intelligence/progress`,
    )
      .then((value) => {
        if (active) {
          setProgress(value);
        }
      })
      .catch(() => {
        if (active) {
          setProgress(null);
        }
      });
    return () => {
      active = false;
    };
  }, [applicationId]); // Read-only checkpoint lookup; never an inference or automatic retry.
  const loaded = useRef(false);
  const refresh = useCallback(async () => {
    const before = current.current;
    if (!before.data || before.busy || saving.current || refreshing.current) {
      return;
    }
    refreshing.current = true;
    try {
      const next = await apiRequest<Workspace>(
        `/api/applications/${applicationId}/writing/${before.data.id}`,
        { cache: "no-store" },
      );
      if (!next || next.id !== before.data.id || !next.revisionId) {
        return;
      }
      const [review, pipeline, tasks, history, facts, repairPreview] = await Promise.all([
        apiRequest<WritingSuggestion[]>(
          `/api/applications/${applicationId}/writing/${next.id}/review`,
          { cache: "no-store" },
        ),
        apiRequest<typeof progress>(
          `/api/applications/${applicationId}/writing-intelligence/progress`,
          { cache: "no-store" },
        ),
        apiRequest<Array<{ id: number; state: string }>>(
          `/api/applications/${applicationId}/human-review`,
          { cache: "no-store" },
        ),
        apiRequest<WritingSuggestion[]>(
          `/api/applications/${applicationId}/writing/${next.id}/review/history`,
          { cache: "no-store" },
        ),
        apiRequest<EvidenceReview>(
          `/api/applications/${applicationId}/writing/${next.id}/review/current-evidence`,
          { cache: "no-store" },
        ),
        apiRequest<typeof semanticPreview>(
          `/api/applications/${applicationId}/writing/${next.id}/review/semantic/preview`,
          { cache: "no-store" },
        ).catch((reason) => ({
          canGenerate: false,
          retryRequired: false,
          message: message(reason),
          providerRequest: null,
        })),
      ]);
      const now = current.current;
      if (
        now.busy ||
        saving.current ||
        now.data?.id !== before.data.id ||
        now.data.revisionId !== before.data.revisionId
      ) {
        return;
      }
      const dirty = now.text !== now.data.content || passageEditing.current;
      if (next.revisionId !== now.data.revisionId && dirty) {
        setIncoming(next);
        setSyncMessage(
          "Newer writing is available. Your unsaved text has not been replaced. Saving and approval are paused until you review the newer revision.",
        );
      } else if (!dirty) {
        setData(next);
        setText(next.content);
        setIncoming(null);
        setSaved(true);
        if (next.revisionStatus === "APPROVED") {
          setStage("document");
        }
        setSyncMessage("Current writing is synchronized with CareerOS.");
      }
      if (!dirty || next.revisionId === now.data.revisionId) {
        if (Array.isArray(review)) {
          setSuggestions(review.filter((s) => s.revisionId === next.revisionId));
        }
      }
      setProgress(pipeline);
      if (Array.isArray(history)) {
        setDecisionHistory(history);
      }
      if (
        facts?.revisionId === next.revisionId &&
        (!dirty || next.revisionId === now.data.revisionId)
      ) {
        setCurrentEvidence(facts);
      }
      setSemanticPreview(repairPreview);
      if (Array.isArray(tasks)) {
        const task = tasks.find((t) => t.id === taskId);
        if (task?.state === "RESOLVED") {
          setTaskResolved(true);
          setSyncMessage(
            "This writing task was completed elsewhere. Your editor text is retained; no approval was performed here.",
          );
        }
      }
    } catch {
      if (!passageEditing.current) {
        setCurrentEvidence(null);
      }
      setSemanticPreview(null);
      setSyncMessage(
        "CareerOS could not refresh current factual support. Your editor text is retained and no writing decision was made.",
      );
    } finally {
      refreshing.current = false;
    }
  }, [applicationId, taskId]);
  useEffect(() => {
    const timer = window.setInterval(() => void refresh(), 5000);
    const focus = () => void refresh();
    window.addEventListener("focus", focus);
    return () => {
      clearInterval(timer);
      window.removeEventListener("focus", focus);
    };
  }, [refresh]);
  const workspaceId = data?.id,
    reviewRevisionId = data?.revisionId;
  useEffect(() => {
    if (!workspaceId) {
      return;
    }
    let active = true;
    void apiRequest<HistoricalDraft[]>(
      `/api/applications/${applicationId}/writing/${workspaceId}/review/draft-history`,
      { cache: "no-store" },
    )
      .then((value) => {
        if (active && Array.isArray(value)) {
          setDraftHistory(value);
        }
      })
      .catch(() => {
        if (active) {
          setDraftHistory([]);
        }
      });
    return () => {
      active = false;
    };
  }, [applicationId, workspaceId, reviewRevisionId]);
  useEffect(() => {
    if (!workspaceId) {
      return;
    }
    let active = true;
    void apiRequest<EvidenceReview>(
      `/api/applications/${applicationId}/writing/${workspaceId}/review/current-evidence`,
      { cache: "no-store" },
    )
      .then((facts) => {
        if (active && facts?.revisionId === reviewRevisionId) {
          setCurrentEvidence(facts);
        }
      })
      .catch(() => {
        if (active) {
          setCurrentEvidence(null);
        }
      });
    return () => {
      active = false;
    };
  }, [applicationId, workspaceId, reviewRevisionId]);
  useEffect(() => {
    if (!workspaceId) {
      return;
    }
    let active = true;
    void Promise.all([
      apiRequest<WritingSuggestion[]>(
        `/api/applications/${applicationId}/writing/${workspaceId}/review`,
        { cache: "no-store" },
      ),
      apiRequest<WritingSuggestion[]>(
        `/api/applications/${applicationId}/writing/${workspaceId}/review/history`,
        { cache: "no-store" },
      ),
    ])
      .then(([value, history]) => {
        if (active) {
          setSuggestions(
            Array.isArray(value) ? value.filter((s) => s.revisionId === reviewRevisionId) : null,
          );
          if (Array.isArray(history)) {
            setDecisionHistory(history);
          }
        }
      })
      .catch(() => {
        if (active) {
          setSuggestions(null);
        }
      });
    return () => {
      active = false;
    };
  }, [applicationId, workspaceId, reviewRevisionId]);
  useEffect(() => {
    void (
      initialWorkspaceId
        ? apiRequest<Workspace>(`/api/applications/${applicationId}/writing/${initialWorkspaceId}`)
        : taskId
          ? openWritingWorkspace(applicationId, taskId)
          : Promise.reject(new Error("Open the current material task before writing."))
    )
      .then((value) => {
        setData(value);
        setText(value.content);
        if (value.revisionStatus === "APPROVED") {
          setStage("document");
        }
        loaded.current = true;
      })
      .catch((reason) => setError(message(reason)));
  }, [applicationId, taskId, initialWorkspaceId]);
  useEffect(() => {
    if (busy || incoming || taskResolved || !data || !loaded.current || text === data.content) {
      return;
    }
    setSaved(false);
    const timer = window.setTimeout(() => {
      saving.current = true;
      void saveWritingWorkspace(applicationId, data.id, text, data.revisionId)
        .then((value) => {
          current.current = { ...current.current, data: value };
          setData(value);
          setSaved(current.current.text === value.content);
        })
        .catch((reason) => {
          setError(message(reason));
        })
        .finally(() => {
          saving.current = false;
          void refresh();
        });
    }, 700);
    return () => window.clearTimeout(timer);
  }, [applicationId, busy, data, text, incoming, refresh, taskResolved]);
  async function persist() {
    if (taskResolved) {
      throw new Error(
        "This writing task was completed elsewhere; no new approval or material action is available here.",
      );
    }
    if (saving.current) {
      throw new Error(
        "Wait for your current edit to finish saving before choosing a writing action.",
      );
    }
    if (incoming) {
      throw new Error(
        "Newer writing is available. Review it before saving or approving; your unsaved text is retained.",
      );
    }
    if (!data) {
      return data;
    }
    const value =
      text === data.content
        ? data
        : await saveWritingWorkspace(applicationId, data.id, text, data.revisionId);
    setData(value);
    setSaved(true);
    return value;
  }
  async function action(work: (current: Workspace) => Promise<Workspace>) {
    setBusy(true);
    setError("");
    try {
      const current = await persist();
      if (current) {
        const next = await work(current);
        setData(next);
        setText(next.content);
        setSaved(true);
        return next;
      }
    } catch (reason) {
      setError(message(reason));
    } finally {
      setBusy(false);
      await loadProgress();
    }
  }
  async function improve(current: Workspace) {
    const checked = await runWritingCheck(applicationId, current.id);
    setSuggestions(
      await apiRequest<WritingSuggestion[]>(
        `/api/applications/${applicationId}/writing/${current.id}/review`,
        { method: "POST" },
      ),
    );
    setCurrentEvidence(
      await apiRequest<EvidenceReview>(
        `/api/applications/${applicationId}/writing/${current.id}/review/revalidate-saved`,
        { method: "POST" },
      ),
    );
    setSemanticStatus(
      await apiRequest(`/api/applications/${applicationId}/writing/${current.id}/review/semantic`, {
        cache: "no-store",
      }),
    );
    setSemanticPreview(
      await apiRequest<typeof semanticPreview>(
        `/api/applications/${applicationId}/writing/${current.id}/review/semantic/preview`,
        { cache: "no-store" },
      ).catch((reason) => ({
        canGenerate: false,
        retryRequired: false,
        message: message(reason),
        providerRequest: null,
      })),
    );
    setImprovementReady(true);
    setStage("improvements");
    return checked;
  }
  async function semantic(current: Workspace, retry = false) {
    try {
      setSuggestions(
        await apiRequest<WritingSuggestion[]>(
          `/api/applications/${applicationId}/writing/${current.id}/review/semantic`,
          {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ revisionId: current.revisionId, confirmInference: true, retry }),
          },
        ),
      );
      setCurrentEvidence(
        await apiRequest(
          `/api/applications/${applicationId}/writing/${current.id}/review/revalidate-saved`,
          { method: "POST" },
        ),
      );
      return current;
    } finally {
      setSemanticStatus(
        await apiRequest(
          `/api/applications/${applicationId}/writing/${current.id}/review/semantic`,
          { cache: "no-store" },
        ),
      );
      setSemanticPreview(
        await apiRequest(
          `/api/applications/${applicationId}/writing/${current.id}/review/semantic/preview`,
          { cache: "no-store" },
        ),
      );
    }
  }
  async function decide(id: number, disposition: string, editedText?: string) {
    const reviewedRevision = data?.revisionId;
    await action(async (current) => {
      if (current.revisionId !== reviewedRevision) {
        throw new Error(
          "Your edits created a new revision. Review current improvements before choosing a suggestion.",
        );
      }
      const next = await apiRequest<Workspace>(
        `/api/applications/${applicationId}/writing/${current.id}/review/${id}/decision`,
        {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ revisionId: current.revisionId, disposition, editedText }),
        },
      );
      const remaining = await apiRequest<WritingSuggestion[]>(
        `/api/applications/${applicationId}/writing/${current.id}/review`,
        { method: "POST" },
      );
      setSuggestions(remaining);
      const facts = await apiRequest<EvidenceReview>(
        `/api/applications/${applicationId}/writing/${current.id}/review/revalidate-saved`,
        { method: "POST" },
      );
      setCurrentEvidence(facts);
      setStage("improvements");
      return next;
    });
  }
  async function passageAction(revisionId: number, passage: string, replacement?: string) {
    if (!data || current.current.data?.revisionId !== revisionId) {
      throw new Error(
        "Newer wording is available. Your unsaved passage text is retained; review the current revision.",
      );
    }
    setBusy(true);
    setError("");
    try {
      const workspace = await persist();
      if (!workspace || workspace.revisionId !== revisionId) {
        throw new Error("The revision changed. Review the newer wording before saving.");
      }
      const path = `/api/applications/${applicationId}/writing/${workspace.id}/review`;
      const result = await apiRequest<Workspace | WritingSuggestion[]>(
        path + (replacement === undefined ? "/targeted" : "/passage"),
        {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify(
            replacement === undefined
              ? { revisionId, passage, confirmInference: true }
              : { revisionId, passage, replacement },
          ),
        },
      );
      if (replacement !== undefined) {
        const next = result as Workspace;
        setData(next);
        setText(next.content);
        setSaved(true);
      }
      setCurrentEvidence(
        await apiRequest<EvidenceReview>(path + "/revalidate-saved", { method: "POST" }),
      );
      setSuggestions(await apiRequest<WritingSuggestion[]>(path));
      setStage("improvements");
    } finally {
      setBusy(false);
    }
  }
  async function deletePassage(command: PassageDeletion) {
    if (
      saving.current ||
      current.current.busy ||
      !data ||
      text !== data.content ||
      incoming ||
      taskResolved
    ) {
      throw new Error(
        "Writing changed or is being saved. Open the full letter to review it before deleting.",
      );
    }
    setBusy(true);
    setError("");
    try {
      const path = `/api/applications/${applicationId}/writing/${data.id}/review`;
      const next = await apiRequest<Workspace>(path + "/passage", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(command),
      });
      passageEditing.current = false;
      setFocusedEditing(false);
      current.current = { ...current.current, data: next, text: next.content };
      setData(next);
      setText(next.content);
      setSaved(true);
      setStage("improvements");
      try {
        setCurrentEvidence(
          await apiRequest<EvidenceReview>(path + "/current-evidence", { cache: "no-store" }),
        );
        setSuggestions(await apiRequest<WritingSuggestion[]>(path));
      } catch {
        setCurrentEvidence(null);
        setError(
          "The passage was deleted and saved. CareerOS is refreshing the current writing review; no wording was approved.",
        );
      }
    } finally {
      setBusy(false);
    }
  }
  async function editFullLetter() {
    const before = current.current;
    if (!before.data || before.busy || saving.current || taskResolved) {
      throw new Error("Wait for current writing work to finish before opening the full letter.");
    }
    if (before.text !== before.data.content) {
      throw new Error("Wait for the full-letter changes to finish saving. Your text is retained.");
    }
    const next = await apiRequest<Workspace>(
      `/api/applications/${applicationId}/writing/${before.data.id}`,
      { cache: "no-store" },
    );
    if (
      current.current.data?.revisionId !== before.data.revisionId ||
      saving.current ||
      current.current.text !== before.text
    ) {
      throw new Error(
        "Writing changed while opening the full letter. Your text is retained; try again.",
      );
    }
    passageEditing.current = false;
    setFocusedEditing(false);
    current.current = { ...current.current, data: next, text: next.content, incoming: null };
    setData(next);
    setText(next.content);
    setIncoming(null);
    setSaved(true);
    setStage("draft");
    window.setTimeout(() => document.getElementById("writing-" + next.id)?.focus(), 0);
  }
  function chooseArtifact(artifact: { id: number; format: string; filename: string }) {
    if (!data || busy) {
      return;
    }
    const selected = data.selectedCoverLetter;
    if (selected?.selected && selected.materialId !== null && selected.artifactId !== artifact.id) {
      setReplacementArtifact({
        ...artifact,
        replaceMaterialId: selected.materialId,
        currentFilename:
          selected.deliveryFilename ?? selected.originalFilename ?? "Current cover letter",
      });
      return;
    }
    void action((current) => selectWritingArtifact(applicationId, current.id, artifact.id)).then(
      (next) => {
        if (next?.artifacts.some((value) => value.id === artifact.id && value.selected)) {
          onReady();
        }
      },
    );
  }
  if (!data) {
    return (
      <section className="writing-workspace">
        <p role={error ? "alert" : "status"}>{error || "Opening writing workspace…"}</p>
      </section>
    );
  }
  const prohibited = data.aiPolicy === "AI_PROHIBITED";
  const emptyBody = data.requestType === "STANDARD_COVER_LETTER" && !hasSubstantiveBody(text);
  const blocked =
    emptyBody ||
    (prohibited && data.authorship !== "USER_AUTHORED") ||
    currentEvidence?.revisionId !== data.revisionId ||
    !!currentEvidence?.draftIssues.length ||
    !!currentEvidence?.proposals.some((p) => p.actionable);
  const pending =
    suggestions?.filter((s) => s.suggestionType !== "SEMANTIC" && !s.disposition) ?? [];
  const needsSuggestions = currentEvidence?.draftIssues.some(
    (issue) =>
      !currentEvidence.proposals.some(
        (p) =>
          p.actionable &&
          (issue.passage.includes(p.anchoredOriginal ?? p.original) ||
            (p.anchoredOriginal ?? p.original).includes(issue.passage)),
      ),
  );
  const edit = () => {
    setStage("draft");
    window.setTimeout(() => document.getElementById("writing-" + data.id)?.focus(), 0);
  };
  const unfinished =
    progress?.firstDraft && !["READY_FOR_USER_REVIEW", "APPROVED"].includes(progress.state);
  const history = draftHistory.length
    ? draftHistory
    : [
        ...(data.source?.firstAssistedDraft
          ? [
              {
                key: "first",
                revisionNumber: 0,
                label: "First draft",
                text: data.source.firstAssistedDraft,
                supersededFacts: !!currentEvidence?.draftIssues.some(
                  (i) => i.status === "SUPERSEDED",
                ),
              },
            ]
          : []),
        ...(data.firstGeneratedDraft
          ? [
              {
                key: "basic",
                revisionNumber: 0,
                label: "Basic fallback draft",
                text: data.firstGeneratedDraft,
                supersededFacts: !!currentEvidence?.draftIssues.some(
                  (i) => i.status === "SUPERSEDED",
                ),
              },
            ]
          : []),
      ];
  const cleanDocument = stage === "final";
  return (
    <section className="writing-workspace" aria-label="Writing workspace">
      <ApplicationConstraint applicationId={applicationId} onSkip={onReady} />
      <header>
        {cleanDocument ? (
          <>
            <h4>Your cover letter</h4>
            <p>Revision {data.revisionNumber}</p>
          </>
        ) : (
          <WritingRevisionSource data={data} unsaved={text !== data.content} />
        )}
        <p role="status">{syncMessage || "Your writing is saved automatically."}</p>
        <nav aria-label="Writing stages">
          <ol>
            <li>Create Draft</li>
            <li aria-current={stage === "improvements" ? "step" : undefined}>
              {stage !== "draft" && !blocked ? "Review & Improve — completed" : "Review & Improve"}
            </li>
            <li>Final Review</li>
            <li>Generate &amp; Select Document</li>
          </ol>
        </nav>
        {progress?.message && <p role="status">{progress.message}</p>}
        {emptyBody && (
          <section aria-label="Draft needs content">
            <p>
              This template has no substantive letter body yet. Generate a draft, choose a basic
              draft, or write your own before final review.
            </p>
            {!prohibited && (
              <>
                <button
                  disabled={busy || taskResolved}
                  onClick={() =>
                    void action((current) => generateWritingDraft(applicationId, current.id))
                  }
                >
                  Generate Draft
                </button>
                <button
                  disabled={busy || taskResolved}
                  onClick={() =>
                    void action((current) => generateBasicWritingDraft(applicationId, current.id))
                  }
                >
                  Use Basic Draft
                </button>
              </>
            )}
            <button disabled={busy || taskResolved} onClick={edit}>
              Write My Own
            </button>
          </section>
        )}
        {unfinished && (
          <button
            disabled={busy || taskResolved || prohibited}
            onClick={() =>
              void action((current) => generateWritingDraft(applicationId, current.id))
            }
          >
            Resume Saved Draft Review
          </button>
        )}
        {!cleanDocument && stage !== "improvements" && (
          <>
            <h4>Employer is asking for</h4>
            <p>{data.employerInstruction}</p>
          </>
        )}
        {incoming && (
          <section aria-label="Newer writing available">
            <h4>Newer revision {incoming.revisionNumber} is available</h4>
            <p>
              Your unsaved text remains in the editor. Copy it somewhere safe before replacing it.
            </p>
            <details>
              <summary>Preview newer writing</summary>
              <pre style={{ whiteSpace: "pre-wrap" }}>{incoming.content}</pre>
            </details>
            <button
              disabled={busy}
              onClick={() => {
                setData(incoming);
                setText(incoming.content);
                setIncoming(null);
                setSaved(true);
              }}
            >
              Discard local edits and load newer revision
            </button>
          </section>
        )}
      </header>
      <div
        className={
          cleanDocument || stage === "improvements" ? "writing-document-review" : "writing-layout"
        }
      >
        {!cleanDocument && stage !== "improvements" && (
          <aside>
            <Support
              title="Relevant parts of your résumé"
              values={data.applicantFacts}
              expanded={prohibited}
            />
            <Support title="Company context" values={data.companyContext} expanded={prohibited} />
            <Support
              title="Possible stories/projects"
              values={data.possibleStories}
              expanded={prohibited}
            />
          </aside>
        )}
        <main>
          {stage === "draft" && (
            <>
              <p>Changes in the full-document editor are saved automatically.</p>
              <label htmlFor={"writing-" + data.id}>Your writing</label>
              <textarea
                id={"writing-" + data.id}
                value={text}
                disabled={busy}
                onChange={(event) => {
                  current.current.text = event.target.value;
                  setText(event.target.value);
                }}
                rows={24}
                spellCheck
              />
              <p>
                {countWords(text)} words · {saved ? "Saved" : "Saving…"}
              </p>
              <button
                disabled={busy || emptyBody || incoming !== null || taskResolved}
                onClick={() => void action(improve)}
              >
                Review improvements
              </button>
            </>
          )}
          {stage === "improvements" && (
            <section aria-label="Improvements">
              <h4>Improvements</h4>
              {currentEvidence?.revisionId === data.revisionId ? (
                <CurrentWritingEvidence
                  review={currentEvidence}
                  document={{ revisionId: data.revisionId, content: data.content }}
                  busy={busy || text !== data.content || incoming !== null || taskResolved}
                  passages={{
                    editing: (active) => {
                      passageEditing.current = active;
                      setFocusedEditing(active);
                    },
                    fullLetter: editFullLetter,
                    remove: deletePassage,
                    facts: async (passage) =>
                      await apiRequest<{ facts: string[]; guidance: string[] }>(
                        `/api/applications/${applicationId}/writing/${data.id}/review/passage/facts?passage=${encodeURIComponent(passage)}`,
                      ),
                    save: async (revision, passage, replacement) =>
                      passageAction(revision, passage, replacement),
                    generate: async (revision, passage) => passageAction(revision, passage),
                  }}
                  onEdit={edit}
                  onDecision={(id, disposition, edited) => void decide(id, disposition, edited)}
                  onRecover={() =>
                    void action(async (current) => {
                      setCurrentEvidence(
                        await apiRequest(
                          `/api/applications/${applicationId}/writing/${current.id}/review/revalidate-saved`,
                          { method: "POST" },
                        ),
                      );
                      return current;
                    })
                  }
                />
              ) : (
                <p>Checking current improvements…</p>
              )}
              {!focusedEditing && (
                <button
                  disabled={busy || taskResolved}
                  onClick={() => void editFullLetter().catch((reason) => setError(message(reason)))}
                >
                  Edit full letter
                </button>
              )}
              {pending.length > 0 && (
                <WritingSuggestions
                  suggestions={pending}
                  busy={busy || text !== data.content || incoming !== null || taskResolved}
                  onDecision={(id, disposition, edited) => void decide(id, disposition, edited)}
                />
              )}
              {!blocked && (
                <button
                  disabled={busy || incoming !== null || taskResolved}
                  onClick={() =>
                    void action(async (current) => {
                      const next = await runWritingCheck(applicationId, current.id);
                      setStage("final");
                      return next;
                    })
                  }
                >
                  Continue to Final Review
                </button>
              )}
            </section>
          )}
          {stage === "final" && (
            <section aria-label="Final Review">
              <h4>Final Review</h4>
              <div className="writing-final-letter" style={{ whiteSpace: "pre-wrap" }}>
                {text}
              </div>
              <h5>Writing checks</h5>
              {data.checks.length ? (
                <ul>
                  {data.checks.map((c) => (
                    <li key={c.key}>{humanCheck(c.message)}</li>
                  ))}
                </ul>
              ) : (
                <p>
                  No open writing findings are recorded. Review the letter and employer instructions
                  before approving.
                </p>
              )}
              {blocked && (
                <p>
                  Unresolved factual or employer-policy issues must be corrected before approval.
                </p>
              )}
              <p>
                Approve this wording before generating and selecting a document. This does not
                submit your application.
              </p>
              <button
                disabled={busy || blocked || !text.trim() || incoming !== null || taskResolved}
                onClick={() =>
                  void action(async (current) => {
                    const next = await approveWritingRevision(
                      applicationId,
                      current.id,
                      current.revisionId,
                    );
                    setStage("document");
                    return next;
                  })
                }
              >
                Approve wording
              </button>
              <button disabled={busy} onClick={() => void action(improve)}>
                Return to improvements
              </button>
              <button
                disabled={busy || taskResolved}
                onClick={() => void editFullLetter().catch((reason) => setError(message(reason)))}
              >
                Edit full letter
              </button>
            </section>
          )}
          {stage === "document" && (
            <section>
              <h4>Generate Document</h4>
              <p>
                {data.approvalSource === "SYSTEM_DELEGATED"
                  ? "CareerOS approved this supported writing under your application authorization. It was not personally reviewed by you."
                  : "Wording approved. Generating a file does not select or submit it."}
              </p>
              {["PDF", "DOCX"].map((format) => (
                <button
                  key={format}
                  disabled={
                    busy ||
                    blocked ||
                    incoming !== null ||
                    data.revisionStatus !== "APPROVED" ||
                    text !== data.content ||
                    taskResolved
                  }
                  onClick={() =>
                    void action((current) =>
                      generateWritingArtifact(applicationId, current.id, format as "PDF" | "DOCX"),
                    )
                  }
                >
                  Generate {format}
                </button>
              ))}
              {data.artifacts.map((a) => (
                <article key={a.id}>
                  <p>
                    {a.filename} · {a.selected ? "Selected for application" : "Not selected"}
                  </p>
                  <WritingArtifactDownload
                    url={writingArtifactDownloadUrl(applicationId, a.id, data.id)}
                    format={a.format}
                    filename={a.filename}
                    mime={a.mimeType}
                  />
                  {!a.selected && (
                    <button disabled={busy || blocked} onClick={() => chooseArtifact(a)}>
                      Use {a.format} for Application
                    </button>
                  )}
                </article>
              ))}
              {data.artifacts.some((a) => a.selected) && (
                <button onClick={onReady}>Writing complete — return to Needs You</button>
              )}
              {replacementArtifact && (
                <WritingConfirmation
                  title="Replace the selected cover letter?"
                  onCancel={() => setReplacementArtifact(null)}
                >
                  <p>
                    Replace {replacementArtifact.currentFilename} with{" "}
                    {replacementArtifact.filename}? This preserves the previous document and writing
                    history. Selection does not authorize provider upload or submission.
                  </p>
                  <button
                    data-writing-cancel
                    disabled={busy}
                    onClick={() => setReplacementArtifact(null)}
                  >
                    Keep current document
                  </button>
                  <button
                    disabled={busy}
                    onClick={() => {
                      const replacement = replacementArtifact;
                      setReplacementArtifact(null);
                      void action((current) =>
                        selectWritingArtifact(
                          applicationId,
                          current.id,
                          replacement.id,
                          replacement.replaceMaterialId,
                        ),
                      ).then((next) => {
                        if (
                          next?.artifacts.some(
                            (value) => value.id === replacement.id && value.selected,
                          )
                        ) {
                          onReady();
                        }
                      });
                    }}
                  >
                    Replace cover letter
                  </button>
                </WritingConfirmation>
              )}
            </section>
          )}
          {!cleanDocument && (
            <>
              <WritingHistory
                drafts={history}
                decisions={decisionHistory}
                revisionNumber={data.revisionNumber}
                busy={busy}
                alternate={
                  unfinished && progress?.firstDraft
                    ? {
                        text: progress.firstDraft.text,
                        supersededFacts:
                          history.find((d) => d.text === progress.firstDraft?.text)
                            ?.supersededFacts ?? false,
                      }
                    : undefined
                }
                onResume={
                  !prohibited && data.aiGenerationAvailable
                    ? () =>
                        void action((current) => generateWritingDraft(applicationId, current.id))
                    : undefined
                }
              />
              <section aria-label="Other options">
                <h4>Other options</h4>
                {stage === "improvements" && (
                  <>
                    <Support title="Relevant parts of your résumé" values={data.applicantFacts} />
                    <Support title="Company context" values={data.companyContext} />
                    <Support title="Possible stories/projects" values={data.possibleStories} />
                  </>
                )}
                {!prohibited && (
                  <>
                    <section aria-label="Start over with a new draft">
                      <h4>Start over with a new draft</h4>
                      <p>This creates a new draft and preserves your current version.</p>
                      <label>
                        <input
                          type="checkbox"
                          checked={confirmFresh}
                          onChange={(e) => setConfirmFresh(e.target.checked)}
                        />{" "}
                        Create a new draft
                      </label>
                      <button
                        disabled={busy || !confirmFresh || !data.aiGenerationAvailable}
                        onClick={() =>
                          void action(async (current) => {
                            setConfirmFresh(false);
                            setStage("draft");
                            return apiRequest(
                              `/api/applications/${applicationId}/writing/${current.id}/fresh-draft`,
                              {
                                method: "POST",
                                headers: { "Content-Type": "application/json" },
                                body: JSON.stringify({ confirmNewInference: true }),
                              },
                            );
                          })
                        }
                      >
                        Start over
                      </button>
                    </section>
                    <section aria-label="Use the basic CareerOS draft">
                      <h4>Use the basic CareerOS draft</h4>
                      <p>This creates a basic fallback draft and preserves your current version.</p>
                      <button
                        disabled={busy}
                        onClick={() =>
                          void action((current) =>
                            generateBasicWritingDraft(applicationId, current.id),
                          )
                        }
                      >
                        Choose basic draft explicitly
                      </button>
                    </section>
                  </>
                )}
                {!prohibited &&
                  improvementReady &&
                  needsSuggestions &&
                  semanticPreview?.canGenerate && (
                    <button
                      disabled={busy || text !== data.content || incoming !== null || taskResolved}
                      onClick={() =>
                        void action((current) => semantic(current, semanticPreview.retryRequired))
                      }
                    >
                      Generate suggestions
                    </button>
                  )}
                <details>
                  <summary>Writing checks</summary>
                  {data.checks.length ? (
                    <ul>
                      {data.checks.map((c) => (
                        <li key={c.key}>{humanCheck(c.message)}</li>
                      ))}
                    </ul>
                  ) : (
                    <p>No open writing findings are recorded.</p>
                  )}
                </details>
                <section aria-label="Editor tools">
                  <h4>Editor tools</h4>
                  {data.aiGenerationAvailable && !progress?.firstDraft && (
                    <button
                      disabled={busy}
                      onClick={() =>
                        void action((current) => generateWritingDraft(applicationId, current.id))
                      }
                    >
                      Generate editable draft
                    </button>
                  )}
                  <button disabled={focusedEditing || busy} onClick={edit}>
                    Edit writing
                  </button>
                  <button onClick={() => document.execCommand("undo")}>Undo</button>
                  <button onClick={() => document.execCommand("redo")}>Redo</button>
                  <button onClick={() => setPreview((value) => !value)}>Preview document</button>
                  <button disabled={busy} onClick={() => void refresh()}>
                    Check for writing updates
                  </button>
                </section>
                <section aria-label="Save this as reusable writing">
                  <h4>Save this as reusable writing</h4>
                  <p>
                    Only verified writing entirely written by you can guide your personal writing
                    style. Saving a sample does not approve this application's wording.
                  </p>
                  <label>
                    Sample title
                    <input
                      value={sampleTitle}
                      onChange={(e) => setSampleTitle(e.target.value)}
                      placeholder={data.title}
                    />
                  </label>
                  <fieldset>
                    <legend>Writing archetypes</legend>
                    {[
                      "PERSONAL_NARRATIVE",
                      "TECHNICAL",
                      "PROJECT_FOCUSED",
                      "COMPANY_VALUES",
                      "CONCISE",
                      "TRADITIONAL",
                    ].map((value) => (
                      <label key={value}>
                        <input
                          type="checkbox"
                          checked={archetypes.includes(value)}
                          onChange={(e) =>
                            setArchetypes((items) =>
                              e.target.checked
                                ? [...items, value]
                                : items.filter((i) => i !== value),
                            )
                          }
                        />
                        {value.replaceAll("_", " ")}
                      </label>
                    ))}
                  </fieldset>
                  <button
                    disabled={busy || !text.trim()}
                    onClick={() =>
                      void action((current) =>
                        approveWritingSample(applicationId, current.id, sampleTitle, archetypes),
                      )
                    }
                  >
                    Save as writing sample
                  </button>
                </section>
                {data.samples.length > 0 && (
                  <section aria-label="Your previous writing">
                    <h4>Your previous writing</h4>
                    {data.samples.map((s) => (
                      <article key={s.id}>
                        <p>{s.title}</p>
                        <button
                          disabled={busy || prohibited}
                          onClick={() =>
                            void action((current) =>
                              copyWritingSample(applicationId, current.id, s.id),
                            )
                          }
                        >
                          Use as starting point
                        </button>
                      </article>
                    ))}
                  </section>
                )}
              </section>
              {prohibited && stage === "draft" && (
                <section>
                  {data.authorship !== "USER_AUTHORED" && (
                    <button
                      disabled={busy || incoming !== null}
                      onClick={() =>
                        void action(async (current) => {
                          return apiRequest<Workspace>(
                            `/api/applications/${applicationId}/writing/${current.id}/applicant-draft`,
                            {
                              method: "POST",
                              headers: { "Content-Type": "application/json" },
                              body: JSON.stringify({ revisionId: current.revisionId }),
                            },
                          );
                        })
                      }
                    >
                      Start an independent applicant-written version
                    </button>
                  )}
                  <h4>Questions to help you start</h4>
                  <p>
                    Which verified experience answers the employer's request? What did you
                    personally do, and what changed? Write in your own words.
                  </p>
                </section>
              )}

              <p>
                Writing:{" "}
                {data.revisionStatus === "APPROVED" && text === data.content
                  ? "Wording approved"
                  : "Needs your review"}
              </p>
            </>
          )}
          {preview && !cleanDocument && <pre style={{ whiteSpace: "pre-wrap" }}>{text}</pre>}
          {error && <p role="alert">{error}</p>}
        </main>
      </div>
    </section>
  );
}

function Support({
  title,
  values,
}: {
  title: string;
  values: WritingReference[];
  expanded?: boolean;
}) {
  const visible = values.filter((value) => typeof value.text === "string" && value.text.trim());
  return (
    <section aria-label={title}>
      <h4>{title}</h4>
      {visible.length ? (
        <ul>
          {visible.map((value, index) => (
            <li key={value.kind + "-" + index}>
              <strong>{value.title || "Verified source excerpt"}</strong>
              <p>
                {value.text.slice(0, 360)}
                {value.text.length > 360 ? "…" : ""}
              </p>
              {value.text.length > 360 && (
                <details>
                  <summary>Full excerpt</summary>
                  <p style={{ whiteSpace: "pre-wrap" }}>{value.text}</p>
                </details>
              )}
              {value.sourceIdentity?.startsWith("http") && (
                <a href={value.sourceIdentity} target="_blank" rel="noreferrer">
                  View verified source ↗
                </a>
              )}
            </li>
          ))}
        </ul>
      ) : (
        <p>No verified information is available in this category.</p>
      )}
    </section>
  );
}

function countWords(value: string) {
  return value.trim() ? value.trim().split(/\s+/).length : 0;
}
function message(reason: unknown) {
  return reason instanceof Error ? reason.message : "Writing workspace action failed.";
}

function humanCheck(value: string) {
  if (value.includes("lexical check")) {
    return "Review broad claims for accuracy against your résumé and the job description.";
  }
  return value
    .replace(/^Style suggestion:\s*/i, "")
    .replace(/^review an unusually long sentence\.?$/i, "This sentence may be too long.");
}
