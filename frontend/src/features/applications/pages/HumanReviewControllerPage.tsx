import JobIntakePanel from "../components/JobIntakePanel";
import PreparationApprovalPanel from "../components/PreparationApprovalPanel";
import ApplicationConstraint from "../components/ApplicationConstraint";
import CompletionCountdown from "../components/CompletionCountdown";
import SupervisedBrowserReadiness from "../components/SupervisedBrowserReadiness";
import ReadOnlyInspectionControls from "../components/ReadOnlyInspectionControls";
import { useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { useSearchParams } from "react-router-dom";
import {
  getApplicationBatch,
  setBatchHumanAvailability,
  type ApplicationBatch,
} from "../api/applicationBatchesApi";
import {
  getHumanReviewTasks,
  getNeedsYouActivityCompletion,
  saveNeedsYouTaskComment,
  reconcileHumanReviewQueue,
  getNeedsYouPacket,
  getApplicationExecutionOperation,
  getProviderUploadOperation,
  type ProviderUploadAssessment,
  type NeedsYouPacket,
  type HumanReviewTask,
  getActiveSupervisedBrowserSession,
  getLatestSupervisedBrowserSession,
  presentSupervisedController,
  decideSupervisedReadiness,
  commandSupervisedBrowserSession,
  saveHumanReviewTask,
  type SupervisedBrowserSession,
} from "../api/applicationsApi";
import HumanAvailabilityPrompt from "../components/HumanAvailabilityPrompt";
import LocalNeedsYouPanel from "../components/LocalNeedsYouPanel";
import HumanReviewPanel from "../components/HumanReviewPanel";
import { apiRequest } from "../../../shared/api/apiClient";
import type { ResumePacket } from "../components/ResumeSelection";
import { returnToCareerOS } from "../components/needsYouPresentation";

export default function HumanReviewControllerPage() {
  const [params, setParams] = useSearchParams();
  const [completion, setCompletion] = useState<string | null>(null);
  const [availabilityExpired, setAvailabilityExpired] = useState(false);
  const batchId = Number(params.get("batchId"));
  const manualApplicationId = Number(params.get("applicationId"));
  const requestedTaskId = Number(params.get("taskId"));
  const preparationReview = params.get("activity") === "preparation";
  const [manualSession, setManualSession] = useState<SupervisedBrowserSession | null>(null);
  const [batch, setBatch] = useState<ApplicationBatch | null>(null);
  const [accepted, setAccepted] = useState<number | null>(null),
    [manualTasks, setManualTasks] = useState<HumanReviewTask[] | null>(null),
    [error, setError] = useState("");

  useEffect(() => {
    if (!Number.isSafeInteger(manualApplicationId) || manualApplicationId <= 0) {
      return;
    }
    let cancelled = false;
    const load = () =>
      Promise.all([
        getHumanReviewTasks(manualApplicationId),
        getActiveSupervisedBrowserSession(manualApplicationId).catch(() => null),
      ])
        .then(async ([tasks, currentSession]) => {
          const latest =
            currentSession ??
            (await getLatestSupervisedBrowserSession(manualApplicationId).catch(() => null));
          if (!cancelled) {
            setManualSession(latest);
            setManualTasks(
              tasks.filter(
                (task) =>
                  task.state !== "RESOLVED" ||
                  (task.id === requestedTaskId &&
                    task.externalControlId?.startsWith("CAREEROS_READ_ONLY_INSPECTION:") &&
                    latest?.state === "FAILED" &&
                    task.preparationSessionId === latest.preparationSessionId),
              ),
            );
            setError("");
          }
        })
        .catch((e) => {
          console.error("Needs You tasks unavailable", e);
          if (!cancelled) {
            setError(
              "CareerOS could not load your saved tasks. Return to CareerOS and reopen Needs You to retry.",
            );
          }
        });
    void reconcileHumanReviewQueue(manualApplicationId)
      .then(load)
      .catch((e) => {
        console.error("Needs You reconciliation failed", e);
        void load();
      });
    const timer = window.setInterval(() => void load(), 1000);
    return () => {
      cancelled = true;
      clearInterval(timer);
    };
  }, [manualApplicationId, requestedTaskId]);
  useEffect(() => {
    if (!Number.isSafeInteger(batchId) || batchId <= 0) {
      return;
    }
    let cancelled = false;
    const load = () =>
      getApplicationBatch(batchId)
        .then((next) => {
          if (!cancelled) {
            setBatch(next);
          }
        })
        .catch((e) =>
          setError(e instanceof Error ? e.message : "Attention channel could not load."),
        );
    void load();
    const timer = window.setInterval(() => void load(), 1000);
    return () => {
      cancelled = true;
      clearInterval(timer);
    };
  }, [batchId]);
  const waiting = useMemo(
    () => batch?.items.find((item) => item.state === "WAITING_FOR_HUMAN") ?? null,
    [batch],
  );
  async function decideBatch(value: "YES" | "SAVE_FOR_LATER" | "TIMEOUT") {
    try {
      await setBatchHumanAvailability(batchId, value);
      if (value === "YES" && waiting) {
        setAccepted(waiting.applicationId);
      } else if (value === "SAVE_FOR_LATER") {
        window.close();
      } else {
        setAvailabilityExpired(true);
        setError(
          "Your application still needs help. This controller will stay open until you continue or save for later.",
        );
      }
    } catch (e) {
      setError(e instanceof Error ? e.message : "Availability decision failed.");
    }
  }
  const intakeId = params.get("intakeId");
  if (intakeId) {
    return (
      <main className="human-review-controller">
        <JobIntakePanel id={intakeId} companion />
        <ReturnToCareerOS />
      </main>
    );
  }
  if (completion) {
    return (
      <main className="human-review-controller">
        <CompletionCountdown
          message={completion}
          onClose={() => window.close()}
          onNext={(task) => {
            setManualTasks(null);
            setAccepted(null);
            setCompletion(null);
            setParams(
              { applicationId: String(task.applicationId), taskId: String(task.taskId) },
              { replace: true },
            );
          }}
        />
        <ReturnToCareerOS />
      </main>
    );
  }
  if (Number.isSafeInteger(manualApplicationId) && manualApplicationId > 0) {
    if (manualTasks === null) {
      return (
        <main className="human-review-controller">
          <p role={error ? "alert" : "status"}>
            {error || "Checking the current application step…"}
          </p>
          <ReturnToCareerOS />
        </main>
      );
    }
    const selected =
      Number.isSafeInteger(requestedTaskId) && requestedTaskId > 0
        ? manualTasks.filter((task) => task.id === requestedTaskId)
        : manualTasks;
    const uploadRunning = manualTasks.some(
      (task) =>
        task.externalControlId === "CAREEROS_PROVIDER_UPLOAD_AUTHORITY" &&
        task.state === "IN_PROGRESS",
    );
    const allProviderTasks = manualTasks.filter(
      (task) =>
        task.externalControlId !== "CAREEROS_SUPERVISED_READINESS" &&
        ["CAPTCHA", "BROWSER_ASSISTANCE", "PROVIDER_INTERACTION", "FINAL_REVIEW"].includes(
          task.taskKind ?? "",
        ),
    );
    const ownedProviderTasks = manualSession?.active
      ? allProviderTasks.filter(
          (task) =>
            task.supervisedBrowserSessionId === manualSession.sessionId &&
            task.preparationSessionId === manualSession.preparationSessionId,
        )
      : [];
    const providerTasks = ownedProviderTasks.length ? ownedProviderTasks : allProviderTasks;
    const inspectionTask = manualTasks.find((task) =>
      task.externalControlId?.startsWith("CAREEROS_READ_ONLY_INSPECTION:"),
    );
    const continuationTask = providerTasks.find(
      (task) => task.externalControlId === "CAREEROS_ATTACHMENT_CHECK",
    );
    const readiness = manualTasks.find(
      (task) => task.externalControlId === "CAREEROS_SUPERVISED_READINESS",
    );
    const currentTasks = inspectionTask
      ? [inspectionTask]
      : readiness &&
          manualSession?.active &&
          manualSession.state === "INITIALIZED" &&
          readiness.supervisedBrowserSessionId === manualSession.sessionId
        ? [readiness]
        : continuationTask
          ? [continuationTask]
          : ownedProviderTasks.length
            ? ownedProviderTasks
            : readiness && !providerTasks.length
              ? [readiness]
              : (uploadRunning ||
                    manualTasks.some(
                      (t) => t.externalControlId === "CAREEROS_SUPERVISED_READINESS",
                    )) &&
                  providerTasks.length
                ? providerTasks
                : selected.length
                  ? selected
                  : manualTasks;
    return (
      <main className="human-review-controller">
        <NeedsYouWork
          key={manualApplicationId}
          applicationId={manualApplicationId}
          tasks={currentTasks}
          taskId={currentTasks[0]?.id}
          forceLocal={preparationReview || currentTasks.length === 0}
          preparationReview={preparationReview}
          onClose={() => window.close()}
          onResolved={(message) =>
            setCompletion(
              message ?? "Your assistance was saved. CareerOS can continue this application.",
            )
          }
        />
        {error && <p role="alert">{error}</p>}
      </main>
    );
  }
  if (!Number.isSafeInteger(batchId) || batchId <= 0) {
    return (
      <main className="human-review-controller">
        <p>No application step is available.</p>
        <ReturnToCareerOS />
      </main>
    );
  }
  if (accepted !== null) {
    return (
      <main className="human-review-controller">
        <AcceptedNeedsYou
          applicationId={accepted}
          onClose={() => window.close()}
          onResolved={(message) =>
            setCompletion(
              message ?? "Your assistance was saved. CareerOS can continue this application.",
            )
          }
        />
      </main>
    );
  }
  return (
    <main className="human-review-controller">
      {error && <p role="alert">{error}</p>}
      {waiting && batch?.humanAvailabilityMode === "ASK_EACH_TIME" ? (
        <NeedsYouWork
          key={waiting.applicationId}
          applicationId={waiting.applicationId}
          tasks={[]}
          onClose={() => window.close()}
        >
          {availabilityExpired ? (
            <>
              <button className="primary-action" onClick={() => void decideBatch("YES")}>
                Continue with CareerOS
              </button>
              <button onClick={() => void decideBatch("SAVE_FOR_LATER")}>Save for Later</button>
            </>
          ) : (
            <HumanAvailabilityPrompt
              kind={waiting.compactReason ?? "MANUAL"}
              onDecision={(value) => void decideBatch(value)}
            />
          )}
        </NeedsYouWork>
      ) : (
        <>
          <h1>CareerOS</h1>
          <p role="status">
            {batch ? "Monitoring this batch for Needs You tasks…" : "Connecting to CareerOS…"}
          </p>
          <ReturnToCareerOS />
        </>
      )}
    </main>
  );
}

function isLocalTask(task: HumanReviewTask) {
  if (task.externalControlId === "CAREEROS_RESUME_SELECTION") {
    return true;
  }
  if (task.taskKind === "PROVIDER_INTERACTION") {
    return false;
  }
  return (
    task.taskKind === "APPLICANT_QUESTION" ||
    task.taskKind === "HUMAN_ONLY_NARRATIVE" ||
    task.taskKind === "LOCAL_MATERIAL" ||
    (task.externalControlId !== null &&
      (task.compactStatus === "QUESTION" || task.externalControlId === "HUMAN_COVER_LETTER_PDF"))
  );
}
function NeedsYouWork({
  applicationId,
  tasks,
  taskId,
  forceLocal = false,
  preparationReview = false,
  onClose,
  onResolved,
  children,
}: {
  applicationId: number;
  tasks: HumanReviewTask[];
  taskId?: number;
  forceLocal?: boolean;
  preparationReview?: boolean;
  onClose: () => void;
  onResolved?: (message?: string) => void;
  children?: ReactNode;
}) {
  const [packet, setPacket] = useState<NeedsYouPacket | null>(null),
    [resume, setResume] = useState<ResumePacket | null>(null),
    [metadataError, setMetadataError] = useState(false),
    [executionState, setExecutionState] = useState<string | null>(null),
    [authorizedDocuments, setAuthorizedDocuments] = useState<
      ProviderUploadAssessment["documents"] | null
    >(null);
  useEffect(() => {
    let active = true,
      inFlight = false;
    const load = async () => {
      if (inFlight) {
        return;
      }
      inFlight = true;
      try {
        const results = await Promise.allSettled([
          getNeedsYouPacket(applicationId),
          apiRequest<ResumePacket>(`/api/applications/${applicationId}/resume-selection`),
          getApplicationExecutionOperation(applicationId),
          getProviderUploadOperation(applicationId),
        ]);
        if (active) {
          const [next, materials, executionResult, uploadResult] = results;
          if (next.status === "fulfilled") {
            setPacket(next.value);
          }
          if (materials.status === "fulfilled") {
            setResume(materials.value);
          }
          const execution = executionResult.status === "fulfilled" ? executionResult.value : null,
            upload = uploadResult.status === "fulfilled" ? uploadResult.value : null;
          const currentUpload =
            upload?.state === "RECONCILED_NO_APPLICATION_CHANGE" ? null : upload;
          setExecutionState(execution?.state ?? currentUpload?.state ?? null);
          setAuthorizedDocuments(
            execution?.review.documents ?? currentUpload?.scope?.documents ?? null,
          );
          setMetadataError(results.some((result) => result.status === "rejected"));
        }
      } catch {
        if (active) {
          setMetadataError(true);
        }
      } finally {
        inFlight = false;
      }
    };
    void load();
    const timer = window.setInterval(() => void load(), 2000);
    return () => {
      active = false;
      window.clearInterval(timer);
    };
  }, [applicationId]);
  const [checkingQuestions, setCheckingQuestions] = useState(false);
  const [companionSession, setCompanionSession] = useState<SupervisedBrowserSession | null>(null),
    [companionPaused, setCompanionPaused] = useState(false),
    [companionError, setCompanionError] = useState("");
  useEffect(() => {
    const id = companionSession?.sessionId;
    if (!id) {
      return;
    }
    const depart = () => {
      navigator.sendBeacon?.(
        `/api/supervised-browser-sessions/${id}/controller/absence`,
        new Blob([JSON.stringify({ applicationId })], { type: "application/json" }),
      );
    };
    window.addEventListener("pagehide", depart);
    return () => window.removeEventListener("pagehide", depart);
  }, [applicationId, companionSession?.sessionId]);
  async function companionAction(action: "pause" | "resume" | "cancel") {
    if (!companionSession) {
      return;
    }
    try {
      if (action === "cancel") {
        const current = tasks.find((t) => t.state !== "RESOLVED");
        if (!current) {
          throw new Error("No current task");
        }
        await commandSupervisedBrowserSession(
          companionSession.sessionId,
          applicationId,
          current.id,
          "cancel",
        );
      } else {
        await decideSupervisedReadiness(
          applicationId,
          companionSession.sessionId,
          action === "resume",
        );
        setCompanionPaused(action === "pause");
        if (action === "pause") {
          const current = tasks.find((t) => t.state !== "RESOLVED");
          if (current) {
            await saveHumanReviewTask(applicationId, current.id);
          }
        }
      }
      setCompanionError("");
    } catch {
      setCompanionError(
        "CareerOS could not confirm that session action. Check the current browser before retrying.",
      );
    }
  }
  useEffect(() => {
    if (tasks.some((t) => t.externalControlId?.startsWith("CAREEROS_READ_ONLY_INSPECTION:"))) {
      return;
    }
    let stopped = false,
      inFlight = false;
    const pulse = async () => {
      if (inFlight || document.visibilityState === "hidden") {
        return;
      }
      inFlight = true;
      try {
        const session = await getActiveSupervisedBrowserSession(applicationId);
        if (!stopped && session?.active && session.applicationId === applicationId) {
          const gate = await presentSupervisedController(applicationId, session.sessionId);
          if (!stopped) {
            setCompanionSession(gate ? session : null);
            setCompanionPaused(Boolean(gate?.launchClaimed && !gate.accepted));
          }
        } else if (!stopped) {
          setCompanionSession(null);
          setCompanionPaused(false);
        }
      } catch {
        /* The readiness panel reports connection failures; do not turn UI presence into execution permission. */
      } finally {
        inFlight = false;
      }
    };
    void pulse();
    const timer = window.setInterval(() => void pulse(), 2000);
    return () => {
      stopped = true;
      window.clearInterval(timer);
    };
  }, [applicationId, tasks]);
  const [taskComment, setTaskComment] = useState(""),
    [commentTask, setCommentTask] = useState<number | null>(null),
    [pendingCompletion, setPendingCompletion] = useState<string | null>(null);
  const finishing = useRef(false);
  useEffect(() => {
    if (!taskComment.trim()) {
      return;
    }
    const warn = (event: BeforeUnloadEvent) => {
      event.preventDefault();
      event.returnValue = "";
    };
    window.addEventListener("beforeunload", warn);
    return () => window.removeEventListener("beforeunload", warn);
  }, [taskComment]);
  async function saveComment() {
    if (taskComment.trim() && commentTask) {
      await saveNeedsYouTaskComment(applicationId, commentTask, taskComment);
      setTaskComment("");
      setCommentTask(null);
    }
  }
  async function finishActivity(
    message = "Your assistance was saved. CareerOS can continue this application.",
  ) {
    if (finishing.current) {
      return;
    }
    finishing.current = true;
    try {
      await saveComment();
      onResolved?.(message);
    } catch {
      finishing.current = false;
      setPendingCompletion(message);
      setCompanionError(
        "Your assistance is recorded, but CareerOS couldn't save your comment. Save it before continuing.",
      );
    }
  }
  async function closeActivity() {
    try {
      await saveComment();
      onClose();
    } catch {
      setCompanionError(
        "CareerOS couldn't save your comment. Please retry before closing this controller.",
      );
    }
  }
  const [questionReview, setQuestionReview] = useState(false);
  const inspectionTask = tasks.find((task) =>
    task.externalControlId?.startsWith("CAREEROS_READ_ONLY_INSPECTION:"),
  );
  const currentPreparationRequested = packet?.continuation?.action === "CONTINUE_APPLICATION";
  const readinessTask =
    !currentPreparationRequested &&
    tasks.find((task) => task.externalControlId === "CAREEROS_SUPERVISED_READINESS");
  const ownedProviderTask =
    !currentPreparationRequested &&
    tasks.some(
      (task) =>
        task.supervisedBrowserSessionId === companionSession?.sessionId &&
        task.preparationSessionId === companionSession?.preparationSessionId &&
        companionSession?.active &&
        ["CAPTCHA", "PROVIDER_INTERACTION", "FINAL_REVIEW"].includes(task.taskKind ?? ""),
    );
  const selectedResume = resume?.choices.find((choice) => choice.id === resume.selectedMaterialId);
  const cover = packet?.coverLetter;
  const submitted = packet?.nextBoundary?.kind === "APPLIED";
  const eligibility = packet?.nextBoundary?.kind === "ELIGIBILITY";
  const verifyingForm =
    packet?.continuation?.action === null &&
    ["Checking employer form", "Employer form check pending"].includes(
      packet.continuation.currentStep,
    );
  const finalReview =
    packet?.continuation?.action === "REVIEW_APPLICATION" &&
    ["FINAL_REVIEW_NEEDED", "READY_FOR_AUTHORIZATION"].includes(packet.continuation.state);
  const optionalCoverReview =
    packet?.continuation?.state === "PREPARATION_INCOMPLETE" &&
    packet.coverLetterStep?.recommended &&
    !packet.coverLetterStep.skipped &&
    !packet.coverLetter?.ready;
  const submissionRecovery =
    packet?.nextBoundary?.kind === "SUBMISSION_HOLD" ||
    packet?.nextBoundary?.resultCode === "SUBMISSION_CONFIRMATION_REQUIRED";
  const startRequired =
    !inspectionTask &&
    !submissionRecovery &&
    !verifyingForm &&
    !finalReview &&
    !optionalCoverReview &&
    (packet?.nextBoundary?.action
      ? ["START", "CONTINUE"].includes(packet.nextBoundary.action.kind)
      : packet?.nextBoundary?.controllerType === "PREPARATION_APPROVAL" ||
        ((packet?.nextBoundary?.kind === "NONE" || packet?.state === "PREPARATION_NOT_STARTED") &&
          tasks.length === 0));
  const finishActivityRef = useRef(finishActivity);
  useEffect(() => {
    finishActivityRef.current = finishActivity;
  });
  const watchedTasks = useRef(new Set<number>()),
    receivedTasks = useRef(new Set<number>());
  useEffect(() => {
    if (taskId) {
      watchedTasks.current.add(taskId);
    }
  }, [taskId]);
  useEffect(() => {
    let stopped = false,
      inFlight = false;
    async function check() {
      if (inFlight) {
        return;
      }
      inFlight = true;
      try {
        for (const id of watchedTasks.current) {
          if (receivedTasks.current.has(id)) {
            continue;
          }
          const receipt = await getNeedsYouActivityCompletion(applicationId, id);
          if (!stopped && receipt.completed) {
            receivedTasks.current.add(id);
            void finishActivityRef.current(receipt.message ?? undefined);
            break;
          }
        }
      } catch {
        /* A missing receipt never establishes completion. */
      } finally {
        inFlight = false;
      }
    }
    void check();
    const timer = window.setInterval(() => void check(), 1000);
    return () => {
      stopped = true;
      window.clearInterval(timer);
    };
  }, [applicationId]);
  const completionSent = useRef(false);
  useEffect(() => {
    if (submitted && !completionSent.current) {
      completionSent.current = true;
      void finishActivityRef.current(
        "Application submitted. CareerOS has updated its status to Applied.",
      );
    }
  }, [submitted]);
  const processing =
    executionState !== null &&
    [
      "AUTHORIZED",
      "DISPATCHED",
      "RUNNING",
      "PREPARING",
      "FORM_INSPECTED",
      "RESTORING_ANSWERS",
      "UPLOADING_DOCUMENTS",
      "UPLOAD_ATTEMPTED",
      "UPLOADS_VERIFIED",
      "FINAL_FORM_VALIDATED",
      "SUBMISSION_INITIATED",
    ].includes(executionState);
  const status = checkingQuestions
    ? "Checking application requirements"
    : inspectionTask
      ? inspectionTask.externalControlId?.includes(":INITIAL_OBSERVATION_")
        ? "Needs You"
        : "Read-only review"
      : submitted
        ? "Submitted"
        : processing
          ? "In progress"
          : packet?.nextBoundary?.actionableUserWork || tasks.length
            ? "Needs attention"
            : "Checking";
  // Routing precedence is intentional: link and eligibility decisions precede all browser work.
  function renderCurrentStep() {
    if (tasks.some((task) => task.externalControlId === "CAREEROS_APPLICATION_LINK")) {
      return (
        <>
          <p>
            The employer application could not be verified. Review its link before another attempt.
          </p>
          <a href={`/applications?reviewApplication=${applicationId}`} target="careeros-main">
            Review Application Link
          </a>
        </>
      );
    }
    if (eligibility) {
      return (
        <ApplicationConstraint
          applicationId={applicationId}
          onSkip={() => void finishActivity("Application skipped. Your saved work is preserved.")}
          onDecision={() =>
            void getNeedsYouPacket(applicationId)
              .then((value) => {
                setPacket(value);
                if (value.nextBoundary?.kind !== "ELIGIBILITY") {
                  void finishActivity(
                    "Your decision was saved. CareerOS will recheck this application before continuing.",
                  );
                }
              })
              .catch(() =>
                setCompanionError(
                  "Your decision was saved, but current progress could not be loaded. Return to CareerOS to check it.",
                ),
              )
          }
        />
      );
    }
    if (startRequired) {
      return (
        <PreparationApprovalPanel
          action={packet?.nextBoundary?.action}
          task={
            tasks.find((task) => task.taskKind === "PREPARATION_APPROVAL") ??
            ({ applicationId, batchId: null } as HumanReviewTask)
          }
          onClose={() => void closeActivity()}
          onResolved={() =>
            void finishActivity(
              "CareerOS is processing this application. Any required assistance will appear in Needs You.",
            )
          }
        />
      );
    }
    if (children !== null && children !== undefined) {
      return children;
    }
    if (submissionRecovery) {
      return (
        <HumanReviewPanel
          companion
          applicationId={applicationId}
          onClose={() => void closeActivity()}
          onResolved={(message) => void finishActivity(message)}
        />
      );
    }
    if (readinessTask) {
      return <SupervisedBrowserReadiness applicationId={applicationId} task={readinessTask} />;
    }
    if (inspectionTask) {
      return (
        <ReadOnlyInspectionControls
          applicationId={applicationId}
          task={inspectionTask}
          onClose={() => void closeActivity()}
          onResolved={(message) => void finishActivity(message)}
        />
      );
    }
    const localPreparation =
      forceLocal ||
      (!ownedProviderTask &&
        packet?.continuation &&
        packet.continuation.state !== "PROVIDER_ACTIVITY") ||
      (!ownedProviderTask && tasks.some(isLocalTask));
    if (localPreparation) {
      return (
        <LocalNeedsYouPanel
          applicationId={applicationId}
          onClose={() => void closeActivity()}
          onResolved={(message) => void finishActivity(message)}
          onQuestionReviewChange={setQuestionReview}
          onInvestigationChange={setCheckingQuestions}
          preparationReview={preparationReview}
        />
      );
    }
    return (
      <HumanReviewPanel
        companion
        key={tasks.map((t) => t.id).join(",")}
        applicationId={applicationId}
        taskId={taskId}
        onClose={() => void closeActivity()}
        onResolved={(message) => void finishActivity(message)}
      />
    );
  }
  return (
    <div className="application-controller">
      <header className="controller-heading">
        <div>
          <h1>{packet?.company ?? "Checking employer…"}</h1>
          <p>{packet?.role ?? "Checking application details…"}</p>
        </div>
        <span className="controller-status">{status}</span>
      </header>
      {!questionReview && !inspectionTask && (
        <p className="controller-explanation" role="status">
          {startRequired
            ? "CareerOS is ready to start this application when you authorize it below."
            : eligibility
              ? "Review the job requirements and decide whether to skip this application or make an exception."
              : metadataError
                ? "Some saved application details could not be loaded. Return to CareerOS and reopen this task to retry."
                : processing
                  ? executionState === "UPLOADING_DOCUMENTS"
                    ? "Uploading the approved documents."
                    : "CareerOS is preparing your application."
                  : submitted
                    ? "CareerOS has recorded this application as submitted."
                    : packet?.items.length
                      ? "Your application needs your input before CareerOS can continue."
                      : "Review your application materials and the next step."}
        </p>
      )}
      {!questionReview && (
        <section className="controller-materials" aria-labelledby="controller-materials-heading">
          <h2 id="controller-materials-heading">Application Materials</h2>
          <p>
            {processing
              ? "Selected for the current authorized application. Attachment completion is checked separately."
              : "Selected in CareerOS. Verify attachments on the employer application."}
          </p>
          <dl>
            <div>
              <dt>Résumé</dt>
              <dd>
                {(processing
                  ? authorizedDocuments?.find((d) => d.materialType === "RESUME")?.filename
                  : null) ??
                  selectedResume?.filename ??
                  (resume ? "No résumé selected" : "Checking selected résumé…")}
              </dd>
            </div>
            <div>
              <dt>Cover letter</dt>
              <dd>
                {(processing
                  ? authorizedDocuments?.find((d) => d.materialType === "COVER_LETTER")?.filename
                  : null) ??
                  (cover?.selected
                    ? (cover.deliveryFilename ?? cover.originalFilename ?? "Selected document")
                    : packet
                      ? "No cover letter selected"
                      : "Checking selected cover letter…")}
              </dd>
            </div>
          </dl>
        </section>
      )}
      <section className="controller-next-step" aria-labelledby="controller-next-step-heading">
        <h2
          id="controller-next-step-heading"
          className={questionReview ? "visually-hidden" : undefined}
        >
          {questionReview ? "Current application activity" : "Next Step"}
        </h2>
        <fieldset
          className="controller-step"
          aria-label="Current application step"
          disabled={
            !eligibility &&
            !startRequired &&
            (!packet?.company?.trim() ||
              !packet?.role?.trim() ||
              (!ownedProviderTask &&
                !readinessTask &&
                !inspectionTask &&
                !children &&
                (!packet || (!questionReview && (metadataError || !resume)))))
          }
        >
          {renderCurrentStep()}
        </fieldset>
      </section>
      {companionSession?.active &&
        !readinessTask &&
        !inspectionTask &&
        !forceLocal &&
        !questionReview &&
        !currentPreparationRequested &&
        (ownedProviderTask || packet?.continuation?.state === "PROVIDER_ACTIVITY") && (
          <section aria-label="Companion session controls">
            {companionPaused ? (
              <>
                <p role="status">Saved for later. Your pending step is preserved.</p>
                <button type="button" onClick={() => void companionAction("resume")}>
                  Resume this supervised step
                </button>
              </>
            ) : (
              <button type="button" onClick={() => void companionAction("pause")}>
                Save for Later
              </button>
            )}
            <button type="button" onClick={() => void companionAction("cancel")}>
              Cancel Session
            </button>
            {companionError && <p role="alert">{companionError}</p>}
          </section>
        )}
      {((taskId &&
        tasks.find((t) => t.id === taskId)?.externalControlId !== "HUMAN_FINALIZATION") ||
        taskComment) && (
        <section aria-label="Task comments">
          <label>
            Comments or problems (optional)
            <textarea
              maxLength={4000}
              value={taskComment}
              onChange={(event) => {
                setTaskComment(event.target.value);
                if (commentTask === null && taskId) {
                  setCommentTask(taskId);
                }
              }}
            />
          </label>
          <button
            type="button"
            disabled={!taskComment.trim()}
            onClick={() =>
              void saveComment().catch(() =>
                setCompanionError("CareerOS couldn't save your comment. Please retry."),
              )
            }
          >
            Save comment
          </button>
          {companionError && <p role="alert">{companionError}</p>}
          {pendingCompletion && (
            <button type="button" onClick={() => void finishActivity(pendingCompletion)}>
              Save comment and continue
            </button>
          )}
        </section>
      )}
      <ReturnToCareerOS />
    </div>
  );
}
function ReturnToCareerOS() {
  const [blocked, setBlocked] = useState(false);
  return (
    <footer className="controller-return">
      <button type="button" onClick={() => setBlocked(!returnToCareerOS())}>
        Return to CareerOS
      </button>
      {blocked && (
        <p role="status">
          Your browser couldn't focus the main tab.{" "}
          <a href="/applications" target="_blank" rel="noopener noreferrer">
            Open CareerOS in a main tab
          </a>
          , or switch to the existing CareerOS tab.
        </p>
      )}
    </footer>
  );
}
function AcceptedNeedsYou({
  applicationId,
  onClose,
  onResolved,
}: {
  applicationId: number;
  onClose: () => void;
  onResolved: (message?: string) => void;
}) {
  const [tasks, setTasks] = useState<HumanReviewTask[] | null>(null),
    [error, setError] = useState("");
  useEffect(() => {
    let cancelled = false;
    void getHumanReviewTasks(applicationId)
      .then((value) => {
        if (!cancelled) {
          setTasks(value.filter((task) => task.state !== "RESOLVED"));
        }
      })
      .catch((reason) => {
        console.error("Accepted Needs You task unavailable", reason);
        setError(
          "CareerOS could not load your saved tasks. Return to CareerOS and reopen Needs You to retry.",
        );
      });
    return () => {
      cancelled = true;
    };
  }, [applicationId]);
  if (error) {
    return <p role="alert">{error}</p>;
  }
  if (tasks === null) {
    return <p role="status">Loading Needs You tasks…</p>;
  }
  return (
    <NeedsYouWork
      applicationId={applicationId}
      tasks={tasks}
      onClose={onClose}
      onResolved={onResolved}
    />
  );
}
