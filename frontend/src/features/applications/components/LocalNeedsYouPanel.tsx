import { useCallback, useEffect, useRef, useState } from "react";
import {
  chooseOptionalCoverLetter,
  getNeedsYouPacket,
  reconcileNeedsYouPacket,
  saveHumanCoverLetter,
  saveHumanReviewTask,
  submitNeedsYouPacket,
  type NeedsYouAnswer,
  type NeedsYouItem,
  type NeedsYouPacket,
} from "../api/applicationsApi";
import { batchAction, getApplicationBatch } from "../api/applicationBatchesApi";
import ApplicationQuestionWizard from "../../questions/ApplicationQuestionWizard";
import { getQuestionReview, type ReviewPacket } from "../../questions/questionReviewApi";
import { deferApplicationContinuation } from "../api/applicationContinuationApi";
import ApplicationContinuationPanel from "./ApplicationContinuationPanel";
import WritingWorkspace from "./WritingWorkspace";
import ResumeSelection from "./ResumeSelection";
import CompletionCountdown from "./CompletionCountdown";
import ProviderUploadDisclosure from "./ProviderUploadDisclosure";
import ApplicationExecutionReview from "./ApplicationExecutionReview";
import WritingConfirmation from "./WritingConfirmation";
import WritingArtifactDownload from "./WritingArtifactDownload";
import { writingArtifactDownloadUrl } from "../api/applicationsApi";
import { careerMaterialDownloadUrl } from "../../profile/api/careerMaterialsApi";

type Draft = { text: string; selected: string[]; reuse: boolean };
const emptyDraft = (item?: NeedsYouItem): Draft => ({
  text:
    item?.answerType === "TEXT" && item?.assistance?.mode === "FULL_AI_ASSISTANCE"
      ? (item.assistance.suggestion ?? "")
      : "",
  selected: [],
  reuse: false,
});

export default function LocalNeedsYouPanel({
  applicationId,
  onClose,
  onResolved,
  onQuestionReviewChange,
  preparationReview = false,
  onInvestigationChange,
}: {
  applicationId: number;
  onClose: () => void;
  onResolved?: (message?: string) => void;
  onQuestionReviewChange?: (active: boolean) => void;
  preparationReview?: boolean;
  onInvestigationChange?: (checking: boolean) => void;
}) {
  const [review, setReview] = useState<ReviewPacket | null>(null),
    [reviewActive, setReviewActive] = useState<boolean | null>(null);
  const [editPreparation, setEditPreparation] = useState(false);
  const [acceptedReviewComplete, setAcceptedReviewComplete] = useState(false);
  const [packet, setPacket] = useState<NeedsYouPacket | null>(null);
  const [drafts, setDrafts] = useState<Record<string, Draft>>({});
  const [file, setFile] = useState<File | null>(null);
  const [error, setError] = useState("");
  const [loadError, setLoadError] = useState("");
  const [refreshError, setRefreshError] = useState("");
  const [busy, setBusy] = useState(false);
  const [writingTask, setWritingTask] = useState<number | null>(null);
  const [replaceConfirmed, setReplaceConfirmed] = useState<{
    materialId: number;
    filename: string;
  } | null>(null);
  const returning = useRef(false);
  const [closingIn, setClosingIn] = useState<number | null>(null);
  const closingAllowed = closingIn !== null && !packet?.nextBoundary?.actionableUserWork && !error;
  const load = useCallback(
    async (initial = false) => {
      onInvestigationChange?.(true);
      try {
        // Existing bounded discovery must finish before projecting factual questions.
        const value = await (initial
          ? reconcileNeedsYouPacket(applicationId, true)
          : getNeedsYouPacket(applicationId));
        const questionReview = await getQuestionReview(applicationId);
        setReview(questionReview);
        setReviewActive(
          (current) =>
            current ??
            (questionReview.unresolved > 0 || (questionReview.interactionRequired ?? 0) > 0),
        );
        setPacket(value);
        setDrafts((current) =>
          Object.fromEntries(
            value.items.map((item) => [
              item.requirementId,
              current[item.requirementId] ?? emptyDraft(item),
            ]),
          ),
        );
        setRefreshError("");
        setLoadError("");
      } finally {
        onInvestigationChange?.(false);
      }
    },
    [applicationId, onInvestigationChange],
  );
  useEffect(() => {
    let active = true;
    const timer = window.setTimeout(
      () =>
        void load(true).catch((reason) => {
          console.error("Needs You packet unavailable", reason);
          if (active) {
            setLoadError("CareerOS couldn't load this step. Nothing was submitted.");
          }
        }),
      0,
    );
    return () => {
      active = false;
      window.clearTimeout(timer);
    };
  }, [load]);
  useEffect(() => {
    if (busy || writingTask !== null || closingAllowed) {
      return;
    }
    const refresh = () =>
      void load().catch((reason) => {
        console.error("Needs You snapshot refresh failed", reason);
        setRefreshError(
          "CareerOS couldn't refresh this step. Your saved work is unchanged; your edits are retained.",
        );
      });
    const timer = window.setInterval(refresh, 5000);
    window.addEventListener("focus", refresh);
    return () => {
      window.clearInterval(timer);
      window.removeEventListener("focus", refresh);
    };
  }, [busy, writingTask, closingAllowed, load]);
  const checkingForm =
    packet?.continuation?.action === null &&
    ["Checking employer form", "Employer form check pending"].includes(
      packet.continuation.currentStep,
    );
  const reviewing =
    !checkingForm && !!review?.items.length && (reviewActive ?? review.unresolved > 0);
  const focusedActivity = reviewing || !!packet?.continuation;
  useEffect(() => {
    onQuestionReviewChange?.(focusedActivity);
    return () => onQuestionReviewChange?.(false);
  }, [focusedActivity, onQuestionReviewChange]);
  const completionNotified = useRef(false);
  useEffect(() => {
    if (closingAllowed && !completionNotified.current) {
      completionNotified.current = true;
      onResolved?.("Answer saved. CareerOS can continue this application.");
    }
  }, [closingAllowed, onResolved]);
  function reviewChanged(value: ReviewPacket) {
    setReview(value);
  }
  async function reviewHandback(value: ReviewPacket) {
    setReview(value);
    const next = await reconcileNeedsYouPacket(applicationId);
    const confirmed = await getQuestionReview(applicationId);
    if (confirmed.unresolved !== 0) {
      throw new Error("Some questions still need review. Your answers are saved.");
    }
    setReview(confirmed);
    setPacket(next);
    setReviewActive(false);
    if (!next.nextBoundary?.actionableUserWork && next.nextBoundary?.action?.kind !== "CONTINUE") {
      setAcceptedReviewComplete(true);
      onResolved?.("Answers saved. CareerOS can continue under current permissions.");
    }
  }
  async function continueOwnedPreparation() {
    const action = packet?.nextBoundary?.action;
    if (busy || action?.kind !== "CONTINUE" || action.batchId == null) {
      return;
    }
    setBusy(true);
    setError("");
    try {
      const owner = await getApplicationBatch(action.batchId);
      const started = await batchAction(
        owner.id,
        owner.state === "CREATED" ? "start" : "resume",
        action.freshAuthorization,
      );
      await load();
      if (started.state === "RUNNING") {
        setAcceptedReviewComplete(true);
        onResolved?.(
          "CareerOS resumed preparation under current authorization. Remaining requirements will be checked before employer actions.",
        );
      }
    } catch (reason) {
      setError(
        reason instanceof Error
          ? reason.message
          : "CareerOS could not continue. Your saved work is unchanged.",
      );
    } finally {
      setBusy(false);
    }
  }
  function update(id: string, change: Partial<Draft>) {
    setDrafts((current) => ({ ...current, [id]: { ...(current[id] ?? emptyDraft()), ...change } }));
  }
  function answer(item: NeedsYouItem): NeedsYouAnswer {
    const draft = drafts[item.requirementId] ?? emptyDraft();
    return {
      taskId: item.taskId,
      requirementId: item.requirementId,
      text: draft.text,
      externalOptionIds: draft.selected,
      reuse: draft.reuse,
    };
  }
  async function submit(confirmed = false, expectedReplacement?: number) {
    if (!packet) {
      return;
    }
    const current = packet.items.find((item) => item.kind !== "LOCAL_MATERIAL") ?? packet.items[0];
    if (!current) {
      return;
    }
    if (
      current.kind === "LOCAL_MATERIAL" &&
      file &&
      packet.coverLetter?.selected &&
      packet.coverLetter.materialId !== null &&
      !confirmed
    ) {
      setReplaceConfirmed({
        materialId: packet.coverLetter.materialId,
        filename:
          packet.coverLetter.deliveryFilename ??
          packet.coverLetter.originalFilename ??
          "Current cover letter",
      });
      return;
    }
    setBusy(true);
    setReplaceConfirmed(null);
    setError("");
    try {
      if (current.kind === "LOCAL_MATERIAL" && file) {
        await saveHumanCoverLetter(
          applicationId,
          file,
          expectedReplacement ?? packet.coverLetter?.materialId ?? undefined,
        );
        setFile(null);
        if (packet.continuation) {
          await load();
          setEditPreparation(false);
          return;
        }
      }
      const next = await submitNeedsYouPacket(
        applicationId,
        current.kind === "LOCAL_MATERIAL" ? [] : [answer(current)],
      );
      setPacket(next);
      setDrafts((drafts) =>
        Object.fromEntries(
          next.items.map((item) => [
            item.requirementId,
            drafts[item.requirementId] ?? emptyDraft(item),
          ]),
        ),
      );
      if (next.errors.length) {
        setError(next.errors.join(" "));
        return;
      }
      if (onResolved && !next.items.some((item) => item.taskId === current.taskId)) {
        onResolved("Answer saved. CareerOS can continue this application.");
        return;
      }
      window.opener?.postMessage({ type: "CAREEROS_HUMAN_REVIEW_UPDATED" }, window.location.origin);
      if (next.questionsComplete && next.continuationAccepted) {
        setClosingIn(10);
      }
    } catch (reason) {
      setError(
        reason instanceof Error ? reason.message : "The Needs You answer could not be saved.",
      );
    } finally {
      setBusy(false);
    }
  }
  async function returnFromWriting() {
    if (returning.current) {
      return;
    }
    returning.current = true;
    try {
      const current = await getNeedsYouPacket(applicationId);
      let continued = false;
      if (
        current.coverLetterStep?.availability !== "OPTIONAL" &&
        current.coverLetter?.ready &&
        current.questionsComplete &&
        current.remainingPreparationBlockers?.length === 0
      ) {
        const result = await submitNeedsYouPacket(applicationId, []);
        if (result.errors.length) {
          throw new Error(result.errors.join(" "));
        }
        continued = !!result.continuationAccepted;
      }
      await load();
      setWritingTask(null);
      setError("");
      if (continued) {
        onResolved?.("Writing saved. CareerOS is continuing this application.");
      }
    } catch {
      setRefreshError(
        "CareerOS couldn't refresh the selected document. Your selection is preserved. Retry returning to Needs You; no continuation was performed.",
      );
    } finally {
      returning.current = false;
    }
  }
  async function finishMaterials() {
    setBusy(true);
    setError("");
    try {
      const next = await submitNeedsYouPacket(applicationId, []);
      setPacket(next);
      if (next.errors.length) {
        setError(next.errors.join(" "));
      }
      if (next.continuationAccepted) {
        setClosingIn(10);
      }
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "Couldn't continue preparation.");
    } finally {
      setBusy(false);
    }
  }
  async function saveForLater() {
    if (!packet) {
      return;
    }
    setBusy(true);
    try {
      if (packet.continuation) {
        const saved = await deferApplicationContinuation(applicationId);
        if (!saved.saved) {
          throw new Error("CareerOS could not confirm saving for later.");
        }
      } else {
        await Promise.all(
          packet.items.map((item) => saveHumanReviewTask(applicationId, item.taskId)),
        );
      }
      onClose();
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "The packet could not be deferred.");
      setBusy(false);
    }
  }
  async function chooseLetter(skip: boolean) {
    setBusy(true);
    setError("");
    try {
      const result = await chooseOptionalCoverLetter(applicationId, skip);
      if (skip) {
        await load();
      } else if (result.taskId !== null) {
        setWritingTask(result.taskId);
      }
    } catch (reason) {
      setError(
        reason instanceof Error
          ? reason.message
          : "CareerOS could not save your cover-letter choice.",
      );
    } finally {
      setBusy(false);
    }
  }
  if (!packet) {
    return (
      <section>
        {error || loadError || refreshError ? (
          <p role="alert">{error || loadError || refreshError}</p>
        ) : (
          <p>Loading this application’s input packet…</p>
        )}
      </section>
    );
  }
  if (packet.nextBoundary?.kind === "APPLIED") {
    return (
      <section>
        <h2>Application submitted</h2>
        <p role="status">CareerOS has recorded this application as submitted.</p>
        <p>Return to CareerOS to view your submitted application.</p>
      </section>
    );
  }
  if (writingTask !== null) {
    return (
      <>
        {refreshError && <p role="alert">{refreshError}</p>}
        <button type="button" onClick={() => setWritingTask(null)}>
          Return to Application Preparation
        </button>
        <WritingWorkspace
          applicationId={applicationId}
          taskId={writingTask}
          onReady={() => void returnFromWriting()}
        />
      </>
    );
  }
  if (acceptedReviewComplete && !onResolved) {
    return (
      <CompletionCountdown
        message="Answers saved. Your application is ready for its next step."
        onClose={onClose}
      />
    );
  }
  if (closingAllowed) {
    return (
      <CompletionCountdown
        message="Answer saved. CareerOS can continue this application."
        onClose={onClose}
      />
    );
  }
  if (reviewing && review) {
    return (
      <ApplicationQuestionWizard
        applicationId={applicationId}
        initial={review}
        deferHandback
        onHandback={reviewHandback}
        showEmployer={false}
        onChanged={(value) => void reviewChanged(value)}
        onExit={() => setReviewActive(false)}
        evidence={(id) => {
          const item = packet.items.find((i) => i.requirementId === id);
          return item ? (
            <>
              {item.answerType === "TEXT" &&
                item.assistance?.suggestion &&
                item.kind !== "HUMAN_ONLY_NARRATIVE" && <p>{item.assistance.suggestion}</p>}
              {item.assistance?.relevantFacts.map((fact) => (
                <p key={fact}>{fact}</p>
              ))}
              {item.sources && <QuestionSupport item={item} />}
            </>
          ) : (
            <p>No additional verified evidence is available. Supply your own answer.</p>
          );
        }}
      />
    );
  }
  const coverLetterTask = packet.items.find((item) => item.kind === "LOCAL_MATERIAL");
  const letterStep = packet.coverLetterStep;
  const optionalLetter =
    letterStep?.availability === "OPTIONAL" &&
    (letterStep.recommended || letterStep.skipped || packet.coverLetter?.ready);
  const coverLetterControls = letterStep && (
    <section aria-label="Cover letter preparation">
      {optionalLetter && packet.questionsComplete && (
        <>
          <h3>
            {packet.coverLetter?.ready
              ? "Cover letter ready"
              : letterStep.skipped
                ? "Cover letter skipped"
                : "Cover letter recommended"}
          </h3>
          {!letterStep.skipped && !packet.coverLetter?.ready && (
            <p>
              A tailored cover letter can provide context for your experience. You can prepare one
              now or skip this step.
            </p>
          )}
          <button type="button" disabled={busy} onClick={() => void chooseLetter(false)}>
            {packet.coverLetter?.ready
              ? "Edit Cover Letter"
              : packet.coverLetter?.workspaceId
                ? "Review Cover Letter"
                : "Create Cover Letter"}
          </button>
          {!letterStep.skipped && !packet.coverLetter?.selected && (
            <button type="button" disabled={busy} onClick={() => void chooseLetter(true)}>
              Skip Cover Letter
            </button>
          )}
        </>
      )}
      {letterStep.availability === "REQUIRED" && editPreparation && (
        <h3>{packet.coverLetter?.ready ? "Cover letter ready" : "Cover letter required"}</h3>
      )}
      {letterStep.availability === "ABSENT" && (
        <p>No cover-letter field was found in the saved employer form.</p>
      )}
      {letterStep.availability === "UNKNOWN" && (
        <p>Cover-letter availability has not been confirmed.</p>
      )}
      {error && !editPreparation && <p role="alert">{error}</p>}
    </section>
  );
  const continuationAction = packet.nextBoundary?.action;
  if (
    !editPreparation &&
    packet.nextBoundary?.kind === "WRITING_GENERATION" &&
    continuationAction?.kind === "CONTINUE" &&
    continuationAction.batchId != null
  ) {
    return (
      <section aria-label="Continue application preparation">
        <h3>
          {continuationAction.freshAuthorization
            ? "Renew authorization to continue"
            : "Continue application preparation"}
        </h3>
        <p>
          Your answers are saved. CareerOS will prepare the required cover letter where permitted,
          then check the employer’s remaining fields before continuing.
        </p>
        {continuationAction.freshAuthorization && (
          <p>
            Authorize CareerOS for 24 hours to prepare and submit eligible applications in this
            existing batch using your approved information and documents, including permitted
            evidence-supported writing. Anything requiring your attention goes to Needs You.
          </p>
        )}
        <button type="button" disabled={busy} onClick={() => void continueOwnedPreparation()}>
          {busy
            ? "Continuing…"
            : continuationAction.freshAuthorization
              ? "Renew authorization and continue"
              : "Continue Application"}
        </button>
        {error && <p role="alert">{error}</p>}
        <button type="button" disabled={busy} onClick={() => void saveForLater()}>
          Save for Later
        </button>
      </section>
    );
  }
  if (packet.continuation && !editPreparation) {
    return (
      <ApplicationContinuationPanel
        applicationId={applicationId}
        initial={packet.continuation}
        coverLetterStep={coverLetterControls}
        onQuestions={() => setReviewActive(true)}
        onMaterials={() => setEditPreparation(true)}
        verifyApprovedAnswers={
          !!review?.items.length &&
          review.unresolved === 0 &&
          packet.nextBoundary?.kind === "APPLICATION_QUESTIONS"
        }
        onCoverLetter={
          coverLetterTask && letterStep?.availability !== "OPTIONAL"
            ? () => setWritingTask(coverLetterTask.taskId)
            : undefined
        }
        onClose={onClose}
      />
    );
  }
  const hasHumanOnly = packet.items.some((item) => item.kind === "HUMAN_ONLY_NARRATIVE");
  const questions = review?.items.length
    ? []
    : packet.items.filter((item) => item.kind !== "LOCAL_MATERIAL");
  const current = questions[0] ?? packet.items.find((item) => item.kind === "LOCAL_MATERIAL");
  const completed = packet.completedQuestions ?? 0,
    total = packet.totalQuestions ?? questions.length;
  const selected = packet.coverLetter;
  if (
    !preparationReview &&
    [
      "APPLICATION_EXECUTION",
      "MATERIAL_UPLOAD_AUTHORITY",
      "PROVIDER_UPLOAD_PROCESSING",
      "PROVIDER_UPLOAD_RECOVERY",
    ].includes(packet.nextBoundary?.kind ?? "")
  ) {
    return <ApplicationExecutionReview applicationId={applicationId} onChanged={() => load()} />;
  }
  return (
    <section role="dialog" aria-labelledby="needs-you-title" className="needs-you-packet">
      {editPreparation && <h2>Current Step: Application Materials</h2>}
      {editPreparation && !!file && (
        <button type="button" onClick={() => setEditPreparation(false)}>
          Return to Application
        </button>
      )}
      <header className="needs-you-summary">
        <h3 id="needs-you-title" className="visually-hidden">
          Application preparation
        </h3>
        {!packet.continuation && packet.nextBoundary?.kind === "MATERIAL_UPLOAD_AUTHORITY" && (
          <ProviderUploadDisclosure applicationId={applicationId} />
        )}
        {review?.items.length ? (
          <p role="status">
            {review.approved} of {review.items.length} questions approved · {review.unresolved}{" "}
            questions need review{review.skipped ? ` · ${review.skipped} optional skipped` : ""}
          </p>
        ) : questions.length > 0 ? (
          <p role="status">
            Question {completed + 1} of {total} · {completed} saved
          </p>
        ) : (
          <p role="status">
            Required questions complete.{" "}
            {selected?.ready
              ? "Your cover-letter document is selected and ready. Nothing was submitted."
              : packet.items.some((i) => i.kind === "LOCAL_MATERIAL")
                ? "Your cover letter still needs your review. Nothing was submitted."
                : (packet.continuationMessage ??
                  "CareerOS has saved your answers and is checking the next preparation boundary. Nothing was submitted.")}
          </p>
        )}
        {!review?.items.length &&
          selected?.ready &&
          (packet.remainingPreparationBlockers ?? []).length > 0 && (
            <section aria-label="Other preparation requirements">
              <p>Your cover letter is ready; other preparation work remains:</p>
              <ul>
                {packet.remainingPreparationBlockers?.map((blocker) => (
                  <li key={blocker}>{blocker}</li>
                ))}
              </ul>
            </section>
          )}
        <button
          type="button"
          onClick={() => setReviewActive(true)}
          disabled={!review?.items.length}
        >
          Review questions
        </button>
        {hasHumanOnly && (
          <p role="note">
            <strong>Some answers need to be written by you.</strong> CareerOS won’t write answers
            where the employer requires your own response.
          </p>
        )}
        {packet.continuationMessage && <p role="status">{packet.continuationMessage}</p>}
      </header>
      {coverLetterControls}
      {current && (
        <article key={current.requirementId} className="needs-you-item">
          <h3>
            {current.kind === "LOCAL_MATERIAL"
              ? selected?.ready
                ? "Cover letter — ready"
                : "Cover letter"
              : cleanQuestion(current.question)}
            {current.required ? " *" : ""}
          </h3>
          {current.kind === "HUMAN_ONLY_NARRATIVE" && (
            <p>Write this response yourself, using the employer’s original instructions.</p>
          )}
          {current.answerType === "TEXT" && current.assistance?.suggestion && (
            <details>
              <summary>Suggested starting point</summary>
              <section aria-label="CareerOS first suggestion">
                <h4>CareerOS suggestion</h4>
                <p>{current.assistance.suggestion}</p>
                <p>
                  Edit or replace this starting point below. Saving is your approval of the answer,
                  not permission to submit.
                </p>
              </section>
            </details>
          )}
          {(current.assistance?.missingFacts ?? []).map((fact) => (
            <p role="note" key={fact}>
              {fact}
            </p>
          ))}
          {current.answerType === "NUMBER" && current.assistance?.savedAnswer && (
            <details>
              <summary>Previously saved answer — preserved unchanged</summary>
              <p>{current.assistance.savedAnswer}</p>
              <p>This narrative does not supply the numeric value requested by the employer.</p>
            </details>
          )}
          {current.assistance?.insufficientContext && !current.assistance.missingFacts?.length && (
            <p>
              CareerOS has no verified answer for this question. Please supply the information
              yourself.
            </p>
          )}
          {current.assistance && (
            <details>
              <summary>Writing and evidence provenance</summary>
              <p>
                {current.assistance.writingSource ??
                  "CareerOS assistance; no style sample selected"}
              </p>
              <h4>Applicant evidence</h4>
              <ul>
                {current.assistance.relevantFacts.map((fact) => (
                  <li key={fact}>{fact}</li>
                ))}
              </ul>
              <h4>Job context used</h4>
              <ul>
                {current.assistance.jobContext.map((fact) => (
                  <li key={fact}>{fact}</li>
                ))}
              </ul>
            </details>
          )}
          {current.sources && (
            <details>
              <summary>Evidence and help</summary>
              <QuestionSupport item={current} />
            </details>
          )}
          {current.kind === "LOCAL_MATERIAL" ? (
            <>
              {selected?.selected ? (
                <section aria-label="Selected cover-letter document">
                  <p>{selected.deliveryFilename ?? selected.originalFilename}</p>
                  <p>
                    Source:{" "}
                    {selected.source === "WRITING_WORKSPACE"
                      ? "CareerOS Writing Workspace"
                      : selected.source === "APPLICANT_UPLOADED"
                        ? "Applicant-provided PDF"
                        : "CareerOS-generated document"}
                  </p>
                  <p role="status">
                    {selected.ready
                      ? "Selected for application. No provider upload is authorized."
                      : "Selected document is not eligible for this field."}
                  </p>
                  {selected.issue && <p role="alert">{selected.issue}</p>}
                  {selected.ready && selected.materialId && (
                    <WritingArtifactDownload
                      format="PDF"
                      filename={
                        selected.deliveryFilename ?? selected.originalFilename ?? "cover-letter.pdf"
                      }
                      mime={selected.mimeType ?? "application/pdf"}
                      url={
                        selected.artifactId
                          ? writingArtifactDownloadUrl(
                              applicationId,
                              selected.artifactId,
                              selected.workspaceId ?? undefined,
                            )
                          : careerMaterialDownloadUrl(selected.materialId)
                      }
                    />
                  )}
                </section>
              ) : (
                <p>Build, review, and export your letter within CareerOS.</p>
              )}
              <button type="button" onClick={() => setWritingTask(current.taskId)}>
                Open writing workspace
              </button>
              <section aria-label="Cover letter PDF selection">
                <h4>
                  {selected?.selected ? "Use a different PDF" : "Already have a finished PDF?"}
                </h4>
                <p>
                  PDF · Maximum 5 MB · No provider upload is authorized.{" "}
                  {selected?.selected &&
                    "Choosing a file does not replace the current document. Replacement requires your confirmation."}
                </p>
                <PdfPicker
                  file={file}
                  onFile={(value) => {
                    setFile(value);
                    setError("");
                  }}
                  onError={setError}
                  emptyMessage={
                    selected?.selected
                      ? "No replacement PDF chosen. Current cover letter remains selected."
                      : undefined
                  }
                />
              </section>
            </>
          ) : (
            <Control
              item={current}
              draft={drafts[current.requirementId] ?? emptyDraft(current)}
              update={(change) => update(current.requirementId, change)}
            />
          )}
        </article>
      )}
      {questions.length === 0 && (
        <section aria-label="Manage résumé selection">
          <h4>Manage résumé selection</h4>
          <ResumeSelection applicationId={applicationId} onChanged={() => load()} />
        </section>
      )}
      {questions.length === 0 && packet.jobContext && (
        <details>
          <summary>Job posting details</summary>
          {packet.jobContext.postingUrl && (
            <a href={packet.jobContext.postingUrl} target="_blank" rel="noreferrer">
              Official job posting
            </a>
          )}
          <p>
            {packet.jobContext.state} {packet.jobContext.message}
          </p>
          {packet.jobContext.fullText && (
            <pre style={{ whiteSpace: "pre-wrap" }}>{packet.jobContext.fullText}</pre>
          )}
        </details>
      )}
      {!current && selected?.selected && (
        <section aria-label="Selected cover-letter document">
          <h3>Cover letter — {selected.ready ? "Ready" : "Needs review"}</h3>
          <p>{selected.deliveryFilename ?? selected.originalFilename}</p>
          <p>
            Source:{" "}
            {selected.source === "WRITING_WORKSPACE"
              ? "CareerOS Writing Workspace"
              : selected.source === "APPLICANT_UPLOADED"
                ? "Applicant-provided PDF"
                : "CareerOS-generated document"}{" "}
            · Selected for application.
          </p>
          {selected.ready && selected.materialId && (
            <WritingArtifactDownload
              format="PDF"
              filename={
                selected.deliveryFilename ?? selected.originalFilename ?? "cover-letter.pdf"
              }
              mime={selected.mimeType ?? "application/pdf"}
              url={
                selected.artifactId
                  ? writingArtifactDownloadUrl(
                      applicationId,
                      selected.artifactId,
                      selected.workspaceId ?? undefined,
                    )
                  : careerMaterialDownloadUrl(selected.materialId)
              }
            />
          )}
        </section>
      )}
      {!current && (
        <p>
          Next step:{" "}
          {packet.nextBoundary?.compactStatus ?? "CareerOS is checking preparation readiness"}.
          Review the approved application before CareerOS continues.
        </p>
      )}
      {refreshError && <p role="alert">{refreshError}</p>}
      {error && <p role="alert">{error}</p>}
      <div className="needs-you-actions">
        <button
          className="primary-action"
          type="button"
          disabled={
            busy ||
            (!packet.continuation && packet.nextBoundary?.kind === "MATERIAL_UPLOAD_AUTHORITY")
          }
          onClick={() => {
            if (packet.continuation) {
              if (file) {
                void submit();
              } else {
                setEditPreparation(false);
              }
            } else {
              void (current ? submit() : finishMaterials());
            }
          }}
        >
          {busy
            ? "Saving…"
            : packet.continuation
              ? file
                ? "Save selected material"
                : "Return to Application"
              : packet.nextBoundary?.kind === "MATERIAL_UPLOAD_AUTHORITY"
                ? "Upload Documents & Continue"
                : "Save & Continue"}
        </button>
        <p>
          {packet.continuation
            ? "Changes stay in CareerOS. Employer actions require final authorization."
            : packet.nextBoundary?.kind === "MATERIAL_UPLOAD_AUTHORITY"
              ? "Employer upload is unavailable until CareerOS resolves the readiness blocker above. Nothing was uploaded or submitted."
              : "Continue checks the remaining preparation requirements. It does not submit your application."}
        </p>
      </div>
      <button type="button" disabled={busy} onClick={() => void saveForLater()}>
        Save for Later
      </button>
      {replaceConfirmed && (
        <WritingConfirmation
          title="Replace the selected cover letter?"
          onCancel={() => setReplaceConfirmed(null)}
        >
          <p>
            Replace {replaceConfirmed.filename} with {file?.name}? The existing file and writing
            history are preserved. This does not authorize provider upload.
          </p>
          <button data-writing-cancel onClick={() => setReplaceConfirmed(null)}>
            Keep current document
          </button>
          <button onClick={() => void submit(true, replaceConfirmed.materialId)}>
            Replace cover letter
          </button>
        </WritingConfirmation>
      )}
    </section>
  );
}

function cleanQuestion(value: string) {
  return value.replace(/\s*\*+\s*$/, "").trim();
}

export function PdfPicker({
  file,
  onFile,
  onError,
  emptyMessage,
}: {
  file: File | null;
  onFile: (file: File | null) => void;
  onError: (message: string) => void;
  emptyMessage?: string;
}) {
  const input = useRef<HTMLInputElement>(null);
  function accept(value: File | null) {
    if (!value) {
      onFile(null);
      return;
    }
    if (value.type !== "application/pdf" || !value.name.toLowerCase().endsWith(".pdf")) {
      onError("Choose a PDF file.");
      return;
    }
    if (value.size > 5_242_880) {
      onError("That PDF is larger than the 5 MB maximum. Choose a smaller PDF.");
      return;
    }
    onFile(value);
  }
  async function choose() {
    const picker = (
      window as Window & {
        showOpenFilePicker?: () => Promise<Array<{ getFile: () => Promise<File> }>>;
      }
    ).showOpenFilePicker;
    if (picker) {
      try {
        const handles = await picker.call(window);
        accept(handles[0] ? await handles[0].getFile() : null);
        return;
      } catch (reason) {
        if (reason instanceof DOMException && reason.name === "AbortError") {
          return;
        }
      }
    }
    input.current?.click();
  }
  return (
    <div
      className="needs-you-file-picker"
      onDragOver={(event) => event.preventDefault()}
      onDrop={(event) => {
        event.preventDefault();
        accept(event.dataTransfer.files[0] ?? null);
      }}
    >
      <input
        ref={input}
        className="visually-hidden"
        type="file"
        accept="application/pdf,.pdf"
        aria-label="Cover letter PDF"
        onChange={(event) => accept(event.target.files?.[0] ?? null)}
      />
      <button type="button" onClick={() => void choose()}>
        Choose PDF
      </button>
      <span role="status">
        {file
          ? `Selected: ${file.name}`
          : (emptyMessage ?? "No PDF selected. You can also drag and drop it here.")}
      </span>
    </div>
  );
}

function Control({
  item,
  draft,
  update,
}: {
  item: NeedsYouItem;
  draft: Draft;
  update: (change: Partial<Draft>) => void;
}) {
  if (item.answerType === "SINGLE_SELECT" || item.answerType === "BOOLEAN") {
    return (
      <fieldset>
        <legend>Your answer</legend>
        {item.options.map((option) => (
          <label key={option.externalOptionId}>
            <input
              type="radio"
              name={item.requirementId}
              checked={draft.selected[0] === option.externalOptionId}
              onChange={() => update({ selected: [option.externalOptionId] })}
            />
            {option.label}
          </label>
        ))}
      </fieldset>
    );
  }
  if (item.answerType === "MULTI_SELECT") {
    return (
      <fieldset>
        <legend>Your answer</legend>
        {item.options.map((option) => (
          <label key={option.externalOptionId}>
            <input
              type="checkbox"
              checked={draft.selected.includes(option.externalOptionId)}
              onChange={(event) =>
                update({
                  selected: event.target.checked
                    ? [...draft.selected, option.externalOptionId]
                    : draft.selected.filter((value) => value !== option.externalOptionId),
                })
              }
            />
            {option.label}
          </label>
        ))}
      </fieldset>
    );
  }
  return (
    <>
      <label>
        Your answer
        {item.answerType === "NUMBER" ? (
          <input
            type="number"
            step="any"
            value={draft.text}
            onChange={(event) => update({ text: event.target.value })}
          />
        ) : (
          <textarea value={draft.text} onChange={(event) => update({ text: event.target.value })} />
        )}
      </label>
      {item.answerType === "NUMBER" && (
        <p>
          Enter the truthful number requested by the employer. Intermittent use does not establish a
          verified number of professional experience years.
        </p>
      )}
      {item.reusableAllowed && (
        <label>
          <input
            type="checkbox"
            checked={draft.reuse}
            onChange={(event) => update({ reuse: event.target.checked })}
          />{" "}
          Save this answer for eligible future applications
        </label>
      )}
    </>
  );
}

function QuestionSupport({ item }: { item: NeedsYouItem }) {
  const refs = item.sources?.references ?? [];
  if (!refs.length) {
    return (
      <p>
        Only you can provide this information. CareerOS does not have a verified answer for this
        yet.
      </p>
    );
  }
  const principles = refs.filter((ref) => ref.kind === "COMPANY_PRINCIPLE"),
    functions = refs.filter(
      (ref) => ref.kind === "JOB_FUNCTION" || ref.kind === "JOB_RESPONSIBILITY",
    ),
    qualifications = refs.filter((ref) => ref.kind === "JOB_QUALIFICATION"),
    applicant = refs.filter(
      (ref) => ref.kind.startsWith("RESUME") || ref.kind.startsWith("APPLICANT"),
    );
  return (
    <section aria-label={`Answer support for ${item.question}`} className="needs-you-support">
      {principles.length > 0 && (
        <>
          <p>
            CareerOS found {principles.length} verified company principles. Open any principle you
            want to read while deciding which genuinely resonate with you.
          </p>
          <SourceLinks values={principles} />
          <div className="needs-you-principles">
            {principles.map((source, index) => (
              <details key={`${source.kind}-${index}`}>
                <summary>{source.title}</summary>
                <p>{source.text}</p>
              </details>
            ))}
          </div>
        </>
      )}
      {functions.length > 0 && (
        <>
          <h4>Core job functions CareerOS verified</h4>
          <ul>
            {functions.slice(0, 4).map((source, index) => (
              <li key={`${source.kind}-${index}`}>{source.text}</li>
            ))}
          </ul>
          <SourceLinks values={functions} />
          {functions.length > 4 && (
            <details>
              <summary>View full job responsibilities</summary>
              <ul>
                {functions.slice(4).map((source, index) => (
                  <li key={`${source.kind}-${index}`}>{source.text}</li>
                ))}
              </ul>
            </details>
          )}
          {qualifications.length > 0 && (
            <details>
              <summary>View other verified job context</summary>
              <ul>
                {qualifications.map((source, index) => (
                  <li key={`${source.kind}-${index}`}>{source.text}</li>
                ))}
              </ul>
            </details>
          )}
        </>
      )}
      {applicant.length > 0 && (
        <details>
          <summary>View verified applicant facts</summary>
          <ul>
            {applicant.map((source, index) => (
              <li key={`${source.kind}-${index}`}>
                <strong>{source.title}</strong>
                <p>{source.text}</p>
              </li>
            ))}
          </ul>
        </details>
      )}
    </section>
  );
}
function SourceLinks({ values }: { values: NonNullable<NeedsYouItem["sources"]>["references"] }) {
  const sources = [
    ...new Map(
      values
        .filter((value) => value.sourceIdentity?.startsWith("https://"))
        .map((value) => [value.sourceIdentity, value]),
    ).values(),
  ];
  if (!sources.length) {
    return null;
  }
  return (
    <p className="needs-you-sources">
      Source{sources.length === 1 ? "" : "s"}:{" "}
      {sources.map((source, index) => (
        <span key={source.sourceIdentity}>
          {index > 0 && " · "}
          <a href={source.sourceIdentity!} target="_blank" rel="noreferrer">
            {source.kind === "COMPANY_PRINCIPLE"
              ? "Official company principles"
              : "Official job posting"}{" "}
            ↗
          </a>
        </span>
      ))}
    </p>
  );
}
