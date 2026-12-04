import SubmissionRecoveryPanel from "./SubmissionRecoveryPanel";
import { apiRequest } from "../../../shared/api/apiClient";
import CompletionCountdown from "./CompletionCountdown";
import {
  openSupervisedEmployerApplication,
  handBackOwnedBrowser,
} from "./supervisedBrowserActions";
import { savePreparedReviewFeedback } from "../api/applicationsApi";
import ApplicantLedReference from "./ApplicantLedReference";
import {
  getSupervisedControllerReadiness,
  decideSupervisedReadiness,
  authorizeManualFinalSubmission,
  presentSupervisedController,
} from "../api/applicationsApi";
import ReadOnlyInspectionControls from "./ReadOnlyInspectionControls";
import { useEffect, useRef, useState } from "react";
import {
  continueSupervisedPreparation,
  getActiveSupervisedBrowserSession,
  getLatestSupervisedBrowserSession,
  getSupervisedBrowserSession,
  getHumanReviewTasks,
  getQuestionAssistance,
  getLatestHumanFinalization,
  reportHumanFinalizationOutcome,
  handBackHumanReviewTask,
  reconcileCompletedHandBack,
  reconcileHumanReviewQueue,
  saveHumanReviewTask,
  startHumanReviewTask,
  type HumanFinalizationBoundary,
  type HumanReviewTask,
  type HumanReviewTransition,
  type QuestionAssistance,
  type SupervisedBrowserSession,
} from "../api/applicationsApi";
import {
  getLatestCapturedApplicationAnswers,
  getPreparationWorkflow,
  prepareFinalReview,
  type CapturedApplicationAnswers,
  type PreparationReviewArtifact,
  type PreparationWorkflow,
} from "../../questions/questionsApi";
import HumanHandoffPanel from "./HumanHandoffPanel";
import HumanInterventionControls from "./HumanInterventionControls";
import PreparationApprovalPanel from "./PreparationApprovalPanel";
const modeLabel: Record<QuestionAssistance["mode"], string> = {
  FULL_AI_ASSISTANCE: "Full AI assistance",
  LIMITED_HUMAN_AUTHORSHIP_ASSISTANCE: "Limited human-authorship assistance",
  HUMAN_ONLY_NO_AI_ASSISTANCE: "Human only — no AI assistance",
};
export default function HumanReviewPanel({
  applicationId,
  taskId,
  onClose,
  autoStartBatchId = null,
  autoStartFirst = false,
  onResolved,
  companion = false,
}: {
  applicationId: number;
  taskId?: number;
  onClose: () => void;
  autoStartBatchId?: number | null;
  autoStartFirst?: boolean;
  providerUrl?: string | null;
  onResolved?: (message?: string) => void;
  companion?: boolean;
}) {
  const [tasks, setTasks] = useState<HumanReviewTask[]>([]),
    [help, setHelp] = useState<Record<number, QuestionAssistance>>({}),
    [edits, setEdits] = useState<Record<number, string>>({}),
    [error, setError] = useState(""),
    [status, setStatus] = useState(""),
    [session, setSession] = useState<SupervisedBrowserSession | null>(null),
    [finalization, setFinalization] = useState<HumanFinalizationBoundary | null>(null),
    [launching, setLaunching] = useState(false),
    [review, setReview] = useState<PreparationReviewArtifact | null>(null),
    [reviewWorkflow, setReviewWorkflow] = useState<PreparationWorkflow | null>(null),
    [captured, setCaptured] = useState<CapturedApplicationAnswers | null>(null),
    [saveProject, setSaveProject] = useState(false),
    [projectName, setProjectName] = useState(""),
    [projectUrl, setProjectUrl] = useState(""),
    [projectDescription, setProjectDescription] = useState(""),
    [finalizationOutcome, setFinalizationOutcome] = useState<
      "YES_SUBMITTED" | "NO" | "UNSURE" | null
    >(null),
    [reportingOutcome, setReportingOutcome] = useState(false),
    [providerDisposition, setProviderDisposition] = useState<
      "COMPLETED_DIRECTLY" | "INTENTIONALLY_LEFT_UNUSED"
    >("COMPLETED_DIRECTLY");
  const [recordExistingOutcome, setRecordExistingOutcome] = useState(false);
  const [retryBoundary, setRetryBoundary] = useState<number | null>(null);
  async function prepareRetry() {
    if (!finalization || retryBoundary !== finalization.boundaryId || reportingOutcome) {
      return;
    }
    setReportingOutcome(true);
    setError("");
    try {
      const retry = await apiRequest<{
        sessionId: string;
      }>(`/api/applications/${applicationId}/human-finalization/${retryBoundary}/prepare-retry`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ acknowledged: true }),
      });
      const gate = await presentSupervisedController(applicationId, retry.sessionId);
      if (!gate) {
        throw new Error(
          "CareerOS could not connect the companion controller. Reopen this recovery step to continue.",
        );
      }
      await decideSupervisedReadiness(applicationId, retry.sessionId, true);
      const active = await getSupervisedBrowserSession(retry.sessionId);
      setSession(active);
      setReturnAt(null);
      setRetryBoundary(null);
      setStatus(
        "The supervised retry is ready for your review. Final submission still requires your approval.",
      );
    } catch (reason) {
      setError(
        reason instanceof Error ? reason.message : "CareerOS could not prepare another attempt.",
      );
    } finally {
      setReportingOutcome(false);
    }
  }
  const [returnAt, setReturnAt] = useState<string | null>(null);
  const [editingHold, setEditingHold] = useState(false);
  const holdPath =
    finalization?.state === "SUBMISSION_UNCERTAIN"
      ? `/api/applications/${applicationId}/human-finalization/${finalization.boundaryId}/hold`
      : null;
  useEffect(() => {
    if (!holdPath) {
      return;
    }
    let active = true;
    const read = () =>
      void apiRequest<{
        returnAt: string | null;
      }>(holdPath)
        .then((value) => {
          if (active) {
            setReturnAt(value.returnAt);
          }
        })
        .catch(() => undefined);
    read();
    const timer = window.setInterval(read, 5000);
    return () => {
      active = false;
      window.clearInterval(timer);
    };
  }, [holdPath]);
  async function saveHold(hours: number) {
    if (!holdPath || reportingOutcome) {
      return;
    }
    setReportingOutcome(true);
    setError("");
    try {
      const value = await apiRequest<{
        returnAt: string | null;
      }>(holdPath, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ hours }),
      });
      setReturnAt(value.returnAt);
      setEditingHold(false);
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "CareerOS could not save the hold.");
    } finally {
      setReportingOutcome(false);
    }
  }
  const [reviewComment, setReviewComment] = useState("");
  async function saveReviewComment() {
    if (!finalization || !reviewComment.trim()) {
      return;
    }
    await savePreparedReviewFeedback(applicationId, finalization.boundaryId, reviewComment);
    setReviewComment("");
    setStatus("Your comment was saved in CareerOS.");
  }
  useEffect(() => {
    if (!reviewComment.trim()) {
      return;
    }
    const warn = (event: BeforeUnloadEvent) => {
      event.preventDefault();
      event.returnValue = "";
    };
    window.addEventListener("beforeunload", warn);
    return () => window.removeEventListener("beforeunload", warn);
  }, [reviewComment]);
  const [completionMessage, setCompletionMessage] = useState<string | null>(null);
  function completed(
    message = "Your assistance was checked and saved. CareerOS can continue this application.",
  ) {
    if (onResolved) {
      onResolved(message);
    } else {
      setCompletionMessage(message);
    }
  }
  const completedRef = useRef(completed);
  useEffect(() => {
    completedRef.current = completed;
  });
  const autoStarted = useRef(false),
    onCloseRef = useRef(onClose);
  useEffect(() => {
    onCloseRef.current = onClose;
  }, [onClose]);
  useEffect(() => {
    let cancelled = false;
    const selectTasks = (loaded: HumanReviewTask[]) =>
      taskId ? loaded.filter((task) => task.id === taskId) : loaded;
    async function loadReview() {
      try {
        await reconcileHumanReviewQueue(applicationId);
        const [initial, activeSession, latest] = await Promise.all([
          getHumanReviewTasks(applicationId),
          getActiveSupervisedBrowserSession(applicationId),
          getLatestSupervisedBrowserSession(applicationId),
        ]);
        if (cancelled) {
          return;
        }
        setSession(activeSession ?? latest);
        let loaded = selectTasks(initial);
        const interrupted = loaded.find(
          (task) => task.state === "IN_PROGRESS" && task.compactStatus !== "REVIEW",
        );
        if (interrupted && latest?.state === "ENDED") {
          const transition = await reconcileCompletedHandBack(applicationId, interrupted.id);
          await reconcileHumanReviewQueue(applicationId);
          loaded = selectTasks(await getHumanReviewTasks(applicationId));
          if (cancelled) {
            return;
          }
          if (transition.outcome === "HUMAN_REVIEW_COMPLETE" && !loaded.length) {
            completedRef.current();
            return;
          }
        }
        setTasks(loaded);
        const packets = await Promise.all(
          loaded
            .filter(
              (task) =>
                task.compactStatus === "QUESTION" && task.taskKind !== "PROVIDER_INTERACTION",
            )
            .map((task) => getQuestionAssistance(applicationId, task.id).catch(() => null)),
        );
        if (cancelled) {
          return;
        }
        setHelp(
          Object.fromEntries(
            packets
              .filter((packet): packet is QuestionAssistance => packet !== null)
              .map((packet) => [packet.taskId, packet]),
          ),
        );
        const finalReview = loaded.some(
          (task) =>
            task.taskKind === "FINAL_REVIEW" &&
            task.externalControlId !== "CAREEROS_ATTACHMENT_CHECK" &&
            !task.externalControlId?.startsWith("CAREEROS_ATTACHMENT_CHECK:"),
        );
        if (finalReview) {
          const [artifact, workflow, answers] = await Promise.all([
            prepareFinalReview(applicationId),
            getPreparationWorkflow(applicationId),
            getLatestCapturedApplicationAnswers(applicationId),
          ]);
          if (cancelled) {
            return;
          }
          setReview(artifact);
          setReviewWorkflow(workflow);
          setCaptured(answers);
        }
        const current = taskId
          ? loaded.find((task) => task.id === taskId && task.taskKind === "PROVIDER_INTERACTION")
          : autoStartBatchId !== null
            ? loaded.find((task) => task.batchId === autoStartBatchId)
            : autoStartFirst
              ? loaded.find((task) => task.state !== "RESOLVED")
              : null;
        if (current && !autoStarted.current) {
          autoStarted.current = true;
          const next =
            current.state === "IN_PROGRESS"
              ? current
              : await startHumanReviewTask(applicationId, current.id);
          if (!cancelled) {
            setTasks((tasks) => tasks.map((task) => (task.id === next.id ? next : task)));
          }
        }
      } catch {
        if (!cancelled) {
          setError(
            "CareerOS could not load the review safely. Nothing was submitted; please retry.",
          );
        }
      }
    }
    void loadReview();
    return () => {
      cancelled = true;
    };
  }, [applicationId, taskId, autoStartBatchId, autoStartFirst]);
  useEffect(() => {
    let active = true;
    const load = () =>
      getLatestHumanFinalization(applicationId)
        .then((value) => {
          if (active) {
            setFinalization(value && taskId && value.taskId !== taskId ? null : value);
          }
        })
        .catch(() => undefined);
    void load();
    const timer = window.setInterval(() => void load(), 2000);
    return () => {
      active = false;
      window.clearInterval(timer);
    };
  }, [applicationId, taskId]);
  async function start(task: HumanReviewTask) {
    try {
      const next = await startHumanReviewTask(applicationId, task.id);
      setTasks((current) => current.map((value) => (value.id === next.id ? next : value)));
    } catch (e) {
      setError(e instanceof Error ? e.message : "Could not start task.");
    }
  }
  async function consentToManualSubmission() {
    if (!finalization || reportingOutcome) {
      return;
    }
    setReportingOutcome(true);
    try {
      setFinalization(await authorizeManualFinalSubmission(applicationId, finalization.boundaryId));
      setError("");
    } catch (error) {
      setError(
        error instanceof Error
          ? error.message
          : "CareerOS could not record your final-submission decision. Check the current application before continuing.",
      );
    } finally {
      setReportingOutcome(false);
    }
  }
  async function reportFinalization(outcome: "YES_SUBMITTED" | "NO" | "UNSURE") {
    if (!finalization || reportingOutcome) {
      return;
    }
    setReportingOutcome(true);
    try {
      setError("");
      setFinalization(
        await (finalization.humanOwnedActions.includes("PREPARED_REVIEW")
          ? reportHumanFinalizationOutcome(
              applicationId,
              finalization.boundaryId,
              outcome,
              reviewComment,
            )
          : reportHumanFinalizationOutcome(applicationId, finalization.boundaryId, outcome)),
      );
      if (finalization.humanOwnedActions.includes("PREPARED_REVIEW") && session) {
        setSession(await getSupervisedBrowserSession(session.sessionId));
      }
      if (outcome === "YES_SUBMITTED") {
        completed("Application submitted. CareerOS has updated its status to Applied.");
      }
      setStatus(
        outcome === "YES_SUBMITTED"
          ? "Recorded as submitted based on your confirmation."
          : outcome === "UNSURE"
            ? "Submission remains unconfirmed."
            : "Not marked as submitted.",
      );
    } catch (e) {
      setError(e instanceof Error ? e.message : "CareerOS could not record the outcome.");
    } finally {
      setReportingOutcome(false);
    }
  }
  const reportFinalizationRef = useRef(reportFinalization);
  useEffect(() => {
    reportFinalizationRef.current = reportFinalization;
  });
  const observedFinalized = useRef<number | null>(null);
  useEffect(() => {
    if (
      finalization?.state === "ACTIVE" &&
      finalization.finalSubmissionConsent &&
      finalization.observedConfirmation === "ACCEPTED" &&
      observedFinalized.current !== finalization.boundaryId
    ) {
      observedFinalized.current = finalization.boundaryId;
      void reportFinalizationRef.current("YES_SUBMITTED");
    }
  }, [
    finalization?.boundaryId,
    finalization?.state,
    finalization?.finalSubmissionConsent,
    finalization?.observedConfirmation,
  ]);
  async function save(task: HumanReviewTask) {
    try {
      if (
        session?.active &&
        (await getSupervisedControllerReadiness(applicationId, session.sessionId))
      ) {
        await decideSupervisedReadiness(applicationId, session.sessionId, false);
      }
      const next = await saveHumanReviewTask(applicationId, task.id);
      setTasks((current) => current.map((value) => (value.id === next.id ? next : value)));
      onClose();
    } catch (e) {
      setError(e instanceof Error ? e.message : "Could not save task.");
    }
  }
  async function focus(targetTaskId?: number) {
    if (launching) {
      return;
    }
    setLaunching(true);
    setError("");
    setStatus("Opening employer application…");
    try {
      const id = targetTaskId ?? tasks.find((value) => value.state !== "RESOLVED")?.id;
      if (!id) {
        throw new Error(
          "No current review step is available. Return to CareerOS to check this application.",
        );
      }
      if (!session && targetTaskId === undefined) {
        const started = await continueSupervisedPreparation(applicationId);
        if (started.state === "INPUT_REQUIRED") {
          throw new Error(started.message);
        }
        setSession(await getActiveSupervisedBrowserSession(applicationId));
        setStatus(
          "The application session is starting. Complete the readiness prompt before opening the employer browser.",
        );
        return;
      }
      setSession(await openSupervisedEmployerApplication(session, applicationId, id));
      setStatus(
        "Employer application is open in its supervised browser. Switch to that window to continue.",
      );
    } catch (e) {
      setStatus("");
      setError(
        e instanceof Error
          ? e.message
          : "CareerOS could not open the employer browser. Return to CareerOS to check this step.",
      );
    } finally {
      setLaunching(false);
    }
  }
  async function applyTransition(
    transition: HumanReviewTransition,
    savedTasks?: HumanReviewTask[],
  ) {
    setStatus(transition.message);
    const loaded = savedTasks ?? (await getHumanReviewTasks(applicationId));
    setTasks(loaded);
    if (transition.completedTask) {
      completed();
      return;
    }
    if (transition.outcome === "NEXT_HUMAN_TASK") {
      return;
    }
    if (transition.outcome === "HUMAN_REVIEW_COMPLETE") {
      window.opener?.postMessage({ type: "CAREEROS_HUMAN_REVIEW_UPDATED" }, window.location.origin);
      if (onResolved) {
        onResolved();
      } else {
        onClose();
      }
    }
  }
  const handbackRequest = useRef<AbortController | null>(null);
  const currentTaskId = taskId ?? tasks.find((task) => task.state !== "RESOLVED")?.id;
  useEffect(
    () => () => {
      handbackRequest.current?.abort();
      handbackRequest.current = null;
    },
    [applicationId, currentTaskId, session?.sessionId],
  );
  async function handBack(task: HumanReviewTask) {
    if (handbackRequest.current) {
      return;
    }
    const controller = new AbortController();
    handbackRequest.current = controller;
    setError("");
    setStatus("Hand Back received. CareerOS is checking the retained browser…");
    try {
      const result = await handBackOwnedBrowser({
        applicationId,
        task,
        session,
        preparedReview: !!finalization?.humanOwnedActions.includes("PREPARED_REVIEW"),
        providerDisposition,
        signal: controller.signal,
        project: saveProject
          ? {
              projectName,
              projectUrl: projectUrl || null,
              projectDescription: projectDescription || null,
            }
          : undefined,
      });
      if (
        handbackRequest.current !== controller ||
        controller.signal.aborted ||
        result.kind === "ABORTED"
      ) {
        return;
      }
      setSession(result.session);
      if (result.kind === "TRANSITION") {
        await applyTransition(result.transition, result.tasks);
      } else if (result.kind === "ATTACHMENT_REVIEW") {
        setStatus(result.message);
      } else {
        setStatus("");
        setError(result.message);
      }
    } catch (error) {
      if (handbackRequest.current === controller && !controller.signal.aborted) {
        setStatus("");
        setError(
          error instanceof Error ? error.message : "CareerOS could not revalidate this task.",
        );
      }
    } finally {
      if (handbackRequest.current === controller) {
        handbackRequest.current = null;
      }
    }
  }
  async function confirmReview(task: HumanReviewTask) {
    try {
      setError("");
      await applyTransition(await handBackHumanReviewTask(applicationId, task.id, true));
    } catch (e) {
      setError(e instanceof Error ? e.message : "CareerOS could not complete final review.");
    }
  }
  // These controls act on the current backend task and owned session; they grant no new execution scope.
  function renderTaskControls(task: HumanReviewTask) {
    if (task.compactStatus === "CAPTCHA" || task.taskKind === "BROWSER_ASSISTANCE") {
      return (
        <HumanInterventionControls
          applicationId={applicationId}
          task={task}
          onResolved={onResolved}
        />
      );
    }
    if (task.state !== "IN_PROGRESS") {
      return (
        <div className="human-review-actions">
          <button className="primary-action" onClick={() => void start(task)}>
            Start
          </button>
          {(!companion || !session?.active) && (
            <button onClick={() => void save(task)}>Save for Later</button>
          )}
        </div>
      );
    }
    if (task.compactStatus === "REVIEW" && !session?.active) {
      return (
        <button
          className="primary-action"
          type="button"
          disabled={!review?.confirmationEligible}
          onClick={() => void confirmReview(task)}
        >
          Confirm Review Complete
        </button>
      );
    }
    return (
      <>
        {session?.active && (
          <HumanHandoffPanel
            request={{
              explanation: task.explanation,
              checklist: [
                "Answer every required question",
                "Confirm the provider controls contain the intended answers",
              ],
              completionTimer: null,
              browserActive: true,
              finalReview: false,
            }}
            onContinue={() => void handBack(task)}
            onSaveForLater={companion ? undefined : () => void save(task)}
          />
        )}
        {session?.active ? (
          <div className="human-review-actions">
            <button type="button" disabled={launching} onClick={() => void focus()}>
              Open / Focus Application
            </button>
          </div>
        ) : (
          <button
            className="primary-action"
            type="button"
            disabled={launching}
            onClick={() => void focus()}
          >
            {launching ? "Starting application…" : "Start"}
          </button>
        )}
        {!session?.active && (
          <button type="button" onClick={() => void save(task)}>
            Save for Later
          </button>
        )}
      </>
    );
  }
  if (completionMessage) {
    return <CompletionCountdown message={completionMessage} onClose={onClose} />;
  }
  const active = tasks.filter((task) => task.state !== "RESOLVED").slice(0, 1);
  if (
    finalization?.state === "SUBMISSION_UNCERTAIN" &&
    finalization.observedConfirmation !== "ACCEPTED"
  ) {
    return (
      <SubmissionRecoveryPanel
        boundaryId={finalization.boundaryId}
        preparedAnswerCount={finalization.preparedAnswerCount}
        materialAttached={finalization.materialAttached}
        browserActive={!!session?.active}
        launching={launching}
        reportingOutcome={reportingOutcome}
        confirmingRetry={retryBoundary === finalization.boundaryId}
        returnAt={returnAt}
        editingHold={editingHold}
        status={status}
        error={error}
        onConfirm={() => void reportFinalization("YES_SUBMITTED")}
        onRetry={() => void prepareRetry()}
        onRetryDialog={(open) => setRetryBoundary(open ? finalization.boundaryId : null)}
        onHold={(hours) => void saveHold(hours)}
        onEditHold={() => setEditingHold(true)}
        onFocus={() => void focus(finalization.taskId)}
      />
    );
  }
  function renderPreparedReview(boundary: HumanFinalizationBoundary) {
    return (
      <section aria-label="Prepared application review">
        <h3>Review your pre-filled application</h3>
        <p>
          Review the answers and completed attachments in the employer browser. Complete any
          remaining questions; optional surveys may be skipped. Return control for CareerOS to
          recheck your changes, or report submission after you receive the employer's confirmation.
        </p>
        <ApplicantLedReference applicationId={applicationId} />
        {providerConfirmation(boundary.observedConfirmation)}
        {boundary.state === "USER_CONFIRMED_SUBMITTED" && (
          <p role="status">
            Recorded as Applied with today’s date based on your confirmation. The employer browser
            is closing.
          </p>
        )}
        {boundary.finalSubmissionConsent && boundary.state === "ACTIVE" && (
          <p>
            Click Submit yourself once in the employer browser. Do not repeat an uncertain
            submission. You do not need to hand back afterward.
          </p>
        )}
        {session?.active && boundary.state !== "USER_CONFIRMED_SUBMITTED" && (
          <button type="button" disabled={launching} onClick={() => void focus(boundary.taskId)}>
            Open Employer Application
          </button>
        )}
        {session?.active && boundary.state === "ACTIVE" ? (
          <>
            <button
              type="button"
              disabled={reportingOutcome || !tasks.some((t) => t.id === boundary.taskId)}
              onClick={() => {
                const task = tasks.find((t) => t.id === boundary.taskId);
                if (task) {
                  void saveReviewComment()
                    .then(() => handBack(task))
                    .catch(() => setError("Your comment could not be saved. Please retry."));
                }
              }}
            >
              Hand back to CareerOS
            </button>
            {!boundary.finalSubmissionConsent && (
              <button
                type="button"
                disabled={reportingOutcome}
                onClick={() => void consentToManualSubmission()}
              >
                I'm ready to submit myself
              </button>
            )}
          </>
        ) : (
          <p>
            {session?.active
              ? "Keep the employer page for checking its confirmation or status. Do not repeat an uncertain submission."
              : "The employer browser has closed. Your saved answers and documents remain in CareerOS."}
          </p>
        )}
        {boundary.state !== "USER_CONFIRMED_SUBMITTED" && (
          <>
            <label>
              Comments or problems (optional)
              <textarea
                maxLength={4000}
                value={reviewComment}
                onChange={(e) => setReviewComment(e.target.value)}
              />
            </label>
            <button
              type="button"
              disabled={!reviewComment.trim() || reportingOutcome}
              onClick={() =>
                void saveReviewComment().catch(() =>
                  setError("Your comment could not be saved. Please retry."),
                )
              }
            >
              Save comment
            </button>
            <button
              type="button"
              disabled={reportingOutcome}
              onClick={() => void reportFinalization("YES_SUBMITTED")}
            >
              I submitted and received confirmation
            </button>
            <button
              type="button"
              disabled={reportingOutcome}
              onClick={() => void reportFinalization("UNSURE")}
            >
              I submitted but cannot confirm receipt
            </button>
          </>
        )}
        {status && <p role="status">{status}</p>}
        {error && <p role="alert">{error}</p>}
      </section>
    );
  }
  if (finalization?.humanOwnedActions?.includes("PREPARED_REVIEW")) {
    return renderPreparedReview(finalization);
  }
  function renderApplicantLedCompletion(boundary: HumanFinalizationBoundary) {
    let heading = "Review Your Application";
    if (boundary.finalSubmissionConsent) {
      heading = "Submit in the employer browser";
    }
    if (
      boundary.finalSubmissionConsent &&
      ["SUBMISSION_UNCERTAIN", "BROWSER_LOST"].includes(boundary.state)
    ) {
      heading = "Check submission status";
    }
    if (recordExistingOutcome) {
      heading = "Report application outcome";
    }
    return (
      <section aria-label="Applicant-led completion">
        <h3>{heading}</h3>
        <p>
          Open the employer's application, review your answers, attach any missing documents, and
          submit when everything is correct.
        </p>
        <ol>
          <li>Open the employer application.</li>
          <li>Review your answers and verify the résumé and cover letter are attached.</li>
          <li>Submit when the application is complete, after approving final submission below.</li>
        </ol>
        {session?.active && (
          <button
            className="primary-action"
            type="button"
            disabled={launching}
            onClick={() => void focus(boundary.taskId)}
          >
            {launching ? "Opening…" : "Open Employer Application"}
          </button>
        )}
        {!session?.active && (
          <p role="status">
            This browser session has ended. Return to CareerOS to reopen the current step. Your
            saved work is preserved.
          </p>
        )}
        <ApplicantLedReference applicationId={applicationId} />
        {!recordExistingOutcome &&
          !boundary.finalSubmissionConsent &&
          ["ACTIVE", "NOT_SUBMITTED"].includes(boundary.state) && (
            <>
              <p role="note">
                Selected documents are saved in CareerOS. Check that each attachment has finished
                uploading on the employer application before submitting.
              </p>
              <button
                className="primary-action"
                disabled={reportingOutcome || !session?.active}
                onClick={() => void consentToManualSubmission()}
              >
                Authorize My Final Submission
              </button>
            </>
          )}
        {!boundary.finalSubmissionConsent &&
          !recordExistingOutcome &&
          boundary.state !== "USER_CONFIRMED_SUBMITTED" && (
            <button type="button" onClick={() => setRecordExistingOutcome(true)}>
              Record an Existing Outcome
            </button>
          )}
        {providerConfirmation(boundary.observedConfirmation)}
        {(boundary.finalSubmissionConsent || recordExistingOutcome) &&
          boundary.state !== "USER_CONFIRMED_SUBMITTED" && (
            <>
              <p>
                {recordExistingOutcome
                  ? "Report existing employer status. This records your account and grants no submission permission."
                  : ["SUBMISSION_UNCERTAIN", "BROWSER_LOST"].includes(boundary.state)
                    ? "The outcome is uncertain. Do not submit again. Check employer confirmation or application status."
                    : "Click Submit yourself once. Do not repeat an uncertain submission. You do not need to return control afterward."}
              </p>
              <button type="button" onClick={() => void reportFinalization("YES_SUBMITTED")}>
                I received confirmation
              </button>
              <button type="button" onClick={() => void reportFinalization("UNSURE")}>
                The outcome is uncertain
              </button>
            </>
          )}
        {boundary.state === "USER_CONFIRMED_SUBMITTED" && (
          <p role="status">Recorded as submitted based on your report.</p>
        )}
        {status && <p role="status">{status}</p>}
        {error && <p role="alert">{error}</p>}
      </section>
    );
  }
  if (finalization?.humanOwnedActions?.includes("APPLICANT_LED")) {
    return renderApplicantLedCompletion(finalization);
  }
  const recoveryAttachment = active.find((task) =>
    task.externalControlId?.startsWith("CAREEROS_ATTACHMENT_CHECK:"),
  );
  if (recoveryAttachment) {
    return (
      <section role="dialog" aria-label="Check attachment">
        <HumanInterventionControls
          applicationId={applicationId}
          task={recoveryAttachment}
          onResolved={completed}
        />
      </section>
    );
  }
  const attachmentCheck = active.find(
    (task) => task.externalControlId === "CAREEROS_ATTACHMENT_CHECK",
  );
  if (attachmentCheck) {
    return (
      <section role="dialog" aria-label="Verify attachments">
        <h3>Verify attachments</h3>
        <p>{attachmentCheck.explanation}</p>
        {attachmentCheck.state === "IN_PROGRESS" ? (
          <>
            <button type="button" disabled={!session?.active} onClick={() => void focus()}>
              Open Employer Application
            </button>
            <button
              type="button"
              disabled={!session?.active}
              onClick={() => void handBack(attachmentCheck)}
            >
              Return Control
            </button>
          </>
        ) : (
          <button type="button" onClick={() => void start(attachmentCheck)}>
            Start
          </button>
        )}
        {status && <p role="status">{status}</p>}
        {error && <p role="alert">{error}</p>}
      </section>
    );
  }
  if (
    finalization &&
    ["ACTIVE", "NOT_SUBMITTED"].includes(finalization.state) &&
    !finalization.finalSubmissionConsent &&
    !recordExistingOutcome
  ) {
    return (
      <section role="dialog" aria-labelledby="manual-final-review-heading">
        <h3 id="manual-final-review-heading">Review before final submission</h3>
        <p>
          Finish the remaining questions and attachments in the employer browser, then review the
          complete application. CareerOS will not click Submit.
        </p>
        {session?.active && (
          <button
            type="button"
            disabled={launching}
            onClick={() => void focus(finalization.taskId)}
          >
            Open Employer Application
          </button>
        )}
        <p>
          Choose the next action only when you have reviewed the application and decided to submit
          it yourself.
        </p>
        <button
          type="button"
          className="primary-action"
          disabled={reportingOutcome || !session?.active}
          onClick={() => void consentToManualSubmission()}
        >
          Authorize My Final Submission
        </button>
        <button type="button" onClick={() => setRecordExistingOutcome(true)}>
          Record an Existing Outcome
        </button>
        {error && <p role="alert">{error}</p>}
      </section>
    );
  }
  if (finalization && finalization.state !== "USER_CONFIRMED_SUBMITTED") {
    return (
      <section
        role="dialog"
        aria-labelledby="human-finalization-heading"
        className="human-finalization"
      >
        <h3 id="human-finalization-heading">
          {recordExistingOutcome
            ? "Report application outcome"
            : finalization.state === "SUBMISSION_UNCERTAIN"
              ? "Check submission status"
              : "Finish this application"}
        </h3>
        <p>
          {recordExistingOutcome
            ? "Record what happened in the employer browser. This saves your report; it does not authorize CareerOS to submit."
            : finalization.state === "SUBMISSION_UNCERTAIN"
              ? "The submission outcome is uncertain. Do not submit again. Check the employer confirmation or status and report what you find."
              : "CareerOS completed the parts of this application it can safely handle. Finish the remaining items directly in the open Corporate Tools application, review everything, and submit when you are ready."}
        </p>
        <details>
          <summary>Review completed application details</summary>
          <div className="human-finalization-summary">
            <section>
              <h3>CareerOS completed</h3>
              <ul>
                <li>{finalization.preparedAnswerCount} prepared answers</li>
                {finalization.materialAttached && <li>Cover letter attached</li>}
              </ul>
            </section>
            {!recordExistingOutcome && finalization.state !== "SUBMISSION_UNCERTAIN" && (
              <section>
                <h3>You finish</h3>
                <ul>
                  <li>Projects, if you want to include them</li>
                  <li>CAPTCHA, if Corporate Tools asks for one</li>
                  <li>Final review</li>
                  <li>Submit application</li>
                </ul>
              </section>
            )}
          </div>
        </details>
        {session?.active && (
          <div className="human-review-actions">
            <button
              type="button"
              disabled={launching}
              onClick={() => void focus(finalization.taskId)}
            >
              Open / Focus Application
            </button>
          </div>
        )}
        <fieldset>
          <legend>Did the application submit successfully?</legend>
          <label>
            <input
              type="radio"
              name="submission-outcome"
              checked={finalizationOutcome === "YES_SUBMITTED"}
              onChange={() => setFinalizationOutcome("YES_SUBMITTED")}
            />{" "}
            Yes, submitted
          </label>
          <label>
            <input
              type="radio"
              name="submission-outcome"
              checked={finalizationOutcome === "NO"}
              onChange={() => setFinalizationOutcome("NO")}
            />{" "}
            No
          </label>
          <label>
            <input
              type="radio"
              name="submission-outcome"
              checked={finalizationOutcome === "UNSURE"}
              onChange={() => setFinalizationOutcome("UNSURE")}
            />{" "}
            I'm not sure
          </label>
        </fieldset>
        <button
          className="primary-action"
          type="button"
          disabled={!finalizationOutcome || reportingOutcome}
          onClick={() => {
            if (finalizationOutcome) {
              void reportFinalization(finalizationOutcome);
            }
          }}
        >
          {reportingOutcome ? "Recording…" : "Record outcome"}
        </button>
        {status && <p role="status">{status}</p>}
        {error && <p role="alert">{error}</p>}
      </section>
    );
  }
  if (
    active.length === 1 &&
    (active[0].compactStatus === "CAPTCHA" || active[0].taskKind === "BROWSER_ASSISTANCE")
  ) {
    return (
      <section
        role="dialog"
        aria-label={active[0].taskKind === "BROWSER_ASSISTANCE" ? "Employer assistance" : "CAPTCHA"}
      >
        <HumanInterventionControls
          applicationId={applicationId}
          task={active[0]}
          onResolved={onResolved}
        />
      </section>
    );
  }
  const inspectionTask = active.find((task) =>
    task.externalControlId?.startsWith("CAREEROS_READ_ONLY_INSPECTION:"),
  );
  if (inspectionTask) {
    return (
      <ReadOnlyInspectionControls
        applicationId={applicationId}
        task={inspectionTask}
        onClose={onClose}
        onResolved={completed}
      />
    );
  }
  if (active.length === 1 && active[0].taskKind === "PREPARATION_APPROVAL") {
    return <PreparationApprovalPanel task={active[0]} onClose={onClose} onResolved={onResolved} />;
  }
  if (active.length === 1 && active[0].taskKind === "PROVIDER_INTERACTION") {
    return (
      <section role="dialog" aria-labelledby="provider-input-heading">
        <h3 id="provider-input-heading">Complete application questions</h3>
        <p>
          Complete Projects directly in the open Corporate Tools application, or intentionally leave
          this optional section blank.
        </p>
        <fieldset className="project-disposition">
          <legend>Projects in Corporate Tools</legend>
          <label>
            <input
              type="radio"
              checked={providerDisposition === "COMPLETED_DIRECTLY"}
              onChange={() => setProviderDisposition("COMPLETED_DIRECTLY")}
            />{" "}
            I completed Projects in the application
          </label>
          <label>
            <input
              type="radio"
              checked={providerDisposition === "INTENTIONALLY_LEFT_UNUSED"}
              onChange={() => setProviderDisposition("INTENTIONALLY_LEFT_UNUSED")}
            />{" "}
            I intentionally left Projects blank
          </label>
        </fieldset>
        <section aria-label="Save these project details to CareerOS for future applications">
          <h4>Save these project details to CareerOS for future applications</h4>
          <p>
            Optional. This saves a separate, reusable CareerOS copy; it does not describe or prove
            what is in the Corporate Tools form.
          </p>
          <label>
            <input
              type="checkbox"
              checked={saveProject}
              onChange={(event) => setSaveProject(event.target.checked)}
            />{" "}
            Save a reusable CareerOS copy
          </label>
          {saveProject && (
            <>
              <label>
                Project name
                <input
                  aria-label="Project name"
                  value={projectName}
                  onChange={(event) => setProjectName(event.target.value)}
                />
              </label>
              <label>
                Project URL
                <input
                  aria-label="Project URL"
                  value={projectUrl}
                  onChange={(event) => setProjectUrl(event.target.value)}
                />
              </label>
              <label>
                Project description
                <textarea
                  aria-label="Project description"
                  value={projectDescription}
                  onChange={(event) => setProjectDescription(event.target.value)}
                />
              </label>
            </>
          )}
        </section>
        {status && <p role="status">{status}</p>}
        {error && <p role="alert">{error}</p>}
        {session?.active && active[0].state === "IN_PROGRESS" ? (
          <>
            <button
              className="primary-action"
              type="button"
              onClick={() => void handBack(active[0])}
            >
              Hand Back
            </button>
            <div className="human-review-actions">
              <button type="button" disabled={launching} onClick={() => void focus()}>
                {launching ? "Opening application…" : "Open / Focus Application"}
              </button>
            </div>
          </>
        ) : (
          <p role="status">Preparing the provider application and return channel…</p>
        )}{" "}
      </section>
    );
  }
  return (
    <section role="dialog" aria-labelledby="human-review-heading">
      <h3 id="human-review-heading" className="visually-hidden">
        Application review
      </h3>
      {session?.state === "FAILED" && session.restorationFailureMessage && (
        <p role="alert">{session.restorationFailureMessage}</p>
      )}
      {status && <p role="status">{status}</p>}
      {error && <p role="alert">{error}</p>}
      <ul className="human-review-list">
        {active.map((task) => {
          const packet = help[task.id];
          return (
            <li key={task.id}>
              {packet ? (
                <Assistance
                  packet={packet}
                  edit={edits[task.id] ?? packet.suggestion ?? ""}
                  onEdit={(value) => setEdits((current) => ({ ...current, [task.id]: value }))}
                />
              ) : (
                <p>{task.explanation}</p>
              )}
              {task.compactStatus === "REVIEW" && (
                <details>
                  <summary>Review prepared application details</summary>
                  <FinalReview artifact={review} workflow={reviewWorkflow} captured={captured} />
                </details>
              )}{" "}
              {renderTaskControls(task)}
            </li>
          );
        })}
      </ul>
      {!active.length && !error && <p>No queued tasks.</p>}
    </section>
  );
}
function providerConfirmation(confirmation: HumanFinalizationBoundary["observedConfirmation"]) {
  if (confirmation === "REJECTED") {
    return (
      <p role="alert">
        The employer rejected this attempt. The application has not been marked Applied. Correct the
        employer’s message in the open browser, including any CAPTCHA yourself. CareerOS will not
        resubmit automatically.
      </p>
    );
  }
  if (confirmation === "ACCEPTED") {
    return (
      <p role="status">
        An employer confirmation was independently observed in this browser session.
      </p>
    );
  }
  return null;
}

function FinalReview({
  artifact,
  workflow,
  captured,
}: {
  artifact: PreparationReviewArtifact | null;
  workflow: PreparationWorkflow | null;
  captured: CapturedApplicationAnswers | null;
}) {
  if (!artifact || !workflow) {
    return <p role="status">Preparing your review…</p>;
  }
  return (
    <section aria-label="Prepared application review">
      <h3>Prepared application</h3>
      <p>
        <strong>Employer:</strong> {workflow.company ?? "Unknown"}
      </p>
      <p>
        <strong>Role:</strong> {workflow.role}
      </p>
      <p>
        <strong>Submission status:</strong> Not submitted
      </p>
      {(artifact.completenessBlockers ?? []).map((blocker) => (
        <p role="alert" key={blocker}>
          {blocker}
        </p>
      ))}
      {artifact.humanProviderSections?.length > 0 && (
        <>
          <h4>Completed directly in provider</h4>
          <ul>
            {artifact.humanProviderSections.map((section) => (
              <li key={section.boundaryId}>
                {section.sectionLabel} —{" "}
                {section.completionDisposition === "COMPLETED_DIRECTLY"
                  ? "completed directly in provider application"
                  : "intentionally left blank"}
                {section.savedToCareerOs ? "; user-authored copy saved separately to CareerOS" : ""}
              </li>
            ))}
          </ul>
        </>
      )}
      <h4>Prepared answers</h4>
      <ul>
        {artifact.preparedFields.map((field) => (
          <li key={field.reviewIdentity}>
            <strong>{fieldLabel(field)}:</strong> {fieldValue(field)}{" "}
            <small>
              ({field.outcome.toLowerCase().replaceAll("_", " ")};{" "}
              {field.source.toLowerCase().replaceAll("_", " ")})
            </small>
          </li>
        ))}
      </ul>
      <h4>Materials</h4>
      {artifact.materials.length ? (
        <ul>
          {artifact.materials.map((item) => (
            <li key={item.preparationApprovalItemId}>
              {item.filename} — {item.uploadStatus.toLowerCase().replaceAll("_", " ")}
            </li>
          ))}
        </ul>
      ) : (
        <p>No application materials are included.</p>
      )}
      {artifact.unansweredQuestions.length > 0 && (
        <p role="alert">
          Unanswered fields: {artifact.unansweredQuestions.map((q) => q.questionText).join(", ")}
        </p>
      )}
      {artifact.blockedQuestions.length > 0 && (
        <p role="alert">
          Blocked fields: {artifact.blockedQuestions.map((q) => q.questionText).join(", ")}
        </p>
      )}
      {captured ? (
        <p>
          {captured.valueCount} human-entered provider answer
          {captured.valueCount === 1 ? " was" : "s were"} captured durably.
        </p>
      ) : (
        <p role="note">
          No human-entered provider answers were captured from the ended browser. Provider-only
          answers, including any Add Project entries, are not represented in this durable review.
        </p>
      )}
      <p>
        This review is reconstructed from CareerOS durable evidence, not a live visual inspection of
        the provider page.
      </p>
    </section>
  );
}
function fieldLabel(field: PreparationReviewArtifact["preparedFields"][number]) {
  return (field.canonicalKey ?? field.providerFieldId ?? field.reviewIdentity)
    .replace(/^id:jobs-app-field-/, "")
    .replaceAll("_", " ");
}
function fieldValue(field: PreparationReviewArtifact["preparedFields"][number]) {
  if (field.booleanValue !== null) {
    return field.booleanValue ? "Yes" : "No";
  }
  if (field.numberValue !== null) {
    return String(field.numberValue);
  }
  if (!field.textValue) {
    return "Intentionally omitted";
  }
  if (field.answerType === "SINGLE_SELECT") {
    try {
      const value = JSON.parse(field.textValue) as {
        value?: string;
      };
      return value.value ?? "Selected";
    } catch {
      return "Selected";
    }
  }
  return field.textValue;
}
function Assistance({
  packet,
  edit,
  onEdit,
}: {
  packet: QuestionAssistance;
  edit: string;
  onEdit: (value: string) => void;
}) {
  return (
    <section aria-label="Question assistance">
      <p>
        <strong>Assistance mode:</strong> {modeLabel[packet.mode]}
      </p>
      <h3>Employer question</h3>
      <p>{packet.employerQuestion}</p>
      {packet.employerInstruction && (
        <>
          <h3>Employer instruction</h3>
          <p>{packet.employerInstruction}</p>
        </>
      )}
      {packet.disclosureReminder && <p role="note">{packet.disclosureReminder}</p>}
      {packet.savedAnswer && (
        <>
          <h3>Saved answer</h3>
          <p>{packet.savedAnswer}</p>
        </>
      )}
      {packet.mode === "FULL_AI_ASSISTANCE" && (
        <>
          <h3>CareerOS suggestion</h3>
          {packet.suggestion ? (
            <>
              <textarea
                aria-label="Edit suggestion"
                value={edit}
                onChange={(e) => onEdit(e.target.value)}
              />
              <button type="button" onClick={() => void navigator.clipboard?.writeText(edit)}>
                Copy Suggestion
              </button>
            </>
          ) : (
            <p>
              CareerOS doesn't have enough verified information to help prepare this answer. Please
              answer it yourself.
            </p>
          )}
        </>
      )}
      {packet.mode === "LIMITED_HUMAN_AUTHORSHIP_ASSISTANCE" && (
        <>
          {packet.insufficientContext && (
            <p>
              CareerOS doesn't have enough verified information to help prepare this answer. Please
              answer it yourself.
            </p>
          )}
          {packet.relevantFacts.length > 0 && (
            <>
              <h3>Relevant facts from your CareerOS profile</h3>
              <ul>
                {packet.relevantFacts.map((x) => (
                  <li key={x}>{x}</li>
                ))}
              </ul>
            </>
          )}
          {packet.jobContext.length > 0 && (
            <>
              <h3>Relevant job and company context</h3>
              <ul>
                {packet.jobContext.map((x) => (
                  <li key={x}>{x}</li>
                ))}
              </ul>
            </>
          )}
          <h3>Ideas you could consider</h3>
          <ul>
            {packet.ideaPrompts.map((x) => (
              <li key={x}>{x}</li>
            ))}
          </ul>
        </>
      )}
      {packet.mode === "HUMAN_ONLY_NO_AI_ASSISTANCE" && (
        <p>
          CareerOS will not generate suggestions, facts, or brainstorming content for this question.
        </p>
      )}
    </section>
  );
}
