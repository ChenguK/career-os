import { useTrackerResults } from "../hooks/useTrackerResults";
import ApplicationBatchIssues from "../components/ApplicationBatchIssues";
import type { ApplicationActionOutcome } from "../components/needsYouPresentation";
import { registerCareerOSMainWindow } from "../components/needsYouPresentation";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { useLocation, useNavigate } from "react-router-dom";

import { getJobs } from "../../jobs/api/jobsApi";
import { updateJob } from "../../jobs/api/jobsApi";
import type { JobOpportunity, JobOpportunityInput } from "../../jobs/types/job";
import { getCompanies } from "../../companies/api/companiesApi";
import type { Company } from "../../companies/types/company";
import {
  createApplication,
  deleteApplication,
  removeTrackedJob,
  exportApplicationTrackerCsv,
  exportApplicationTrackerXlsx,
  getApplicationTrackerRow,
  getApplications,
  getHumanReviewTasks,
  reconcileHumanReviewQueue,
  updateApplication,
  markApplicationApplied,
} from "../api/applicationsApi";
import ApplicationForm from "../components/ApplicationForm";
import ApplicationList from "../components/ApplicationList";
import ManualSubmissionDialog from "../components/ManualSubmissionDialog";
import ImportJobsPanel from "../components/ImportJobsPanel";
import AddApplicationDrawer, {
  type AddApplicationDrawerHandle,
} from "../components/AddApplicationDrawer";
import TrackerRecordEditor from "../components/TrackerRecordEditor";
import type { Application, ApplicationInput, ApplicationStatus } from "../types/application";
import type { ApplicationTrackerRow } from "../types/applicationTracker";
import { emptyApplicationInput } from "../types/applicationFormDefaults";
import { useDebouncedValue } from "../../../shared/hooks/useDebouncedValue";
import type { ApplicationTrackerQuery, ApplicationTrackerSort } from "../types/applicationTracker";
import type { RemoteType } from "../../jobs/types/job";
import { readDashboardHandoff } from "../types/dashboardHandoff";
import type { TrackerEditorFocus } from "../components/TrackerRecordEditor";
import { getCareerMaterials } from "../../profile/api/careerMaterialsApi";
import type { CareerMaterial } from "../../profile/types/careerMaterial";

import CompactBatchControl from "../components/CompactBatchControl";
import NeedsYouQueue from "../components/NeedsYouQueue";
import { presentNeedsYouTask, presentExecutionActivity } from "../components/needsYouPresentation";
import { batchAction } from "../api/applicationBatchesApi";
import { useApplicationBatchQueue } from "../hooks/useApplicationBatchQueue";

export default function ApplicationsPage() {
  useEffect(() => registerCareerOSMainWindow(), []);
  const location = useLocation();
  const navigate = useNavigate();
  const handledHandoffState = useRef<unknown>(null);
  const [applications, setApplications] = useState<Application[]>([]);

  const [jobs, setJobs] = useState<JobOpportunity[]>([]);
  const [companies, setCompanies] = useState<Company[]>([]);
  const [resumeMaterials, setResumeMaterials] = useState<CareerMaterial[]>([]);
  const [trackerPage, setTrackerPage] = useState(0);

  const [search, setSearch] = useState("");
  const debouncedSearch = useDebouncedValue(search, 300);
  const [statusFilter, setStatusFilter] = useState("");
  const [priorityFilter, setPriorityFilter] = useState("");
  const [remoteTypeFilter, setRemoteTypeFilter] = useState("");
  const [companyFilter, setCompanyFilter] = useState("");
  const needsMe = new URLSearchParams(location.search).get("needsYou") === "true";
  function setNeedsMe(value: boolean) {
    const params = new URLSearchParams(location.search);
    if (value) {
      params.set("needsYou", "true");
    } else {
      params.delete("needsYou");
    }
    navigate(
      { pathname: location.pathname, search: params.toString() },
      { replace: true, state: location.state },
    );
  }
  const [humanReviewRevision, setHumanReviewRevision] = useState(0);
  const [sortField, setSortField] = useState<ApplicationTrackerSort>("priority");
  const [sortDirection, setSortDirection] = useState<"asc" | "desc">("asc");

  const [editingRecord, setEditingRecord] = useState<ApplicationTrackerRow | null>(null);
  const [manualSubmissionRow, setManualSubmissionRow] = useState<ApplicationTrackerRow | null>(
    null,
  );
  const addApplicationDrawer = useRef<AddApplicationDrawerHandle>(null);
  const [creatingForJobId, setCreatingForJobId] = useState<number | null>(null);
  const [editorFocus, setEditorFocus] = useState<TrackerEditorFocus | undefined>();
  const [handoffMessage, setHandoffMessage] = useState("");

  const [deletingId, setDeletingId] = useState<number | null>(null);

  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState("");
  const [message, setMessage] = useState("");
  const [isImportOpen, setIsImportOpen] = useState(false);
  const [exporting, setExporting] = useState<string | null>(null);
  const [exportError, setExportError] = useState("");
  const [queueOpen, setQueueOpen] = useState(false);
  const {
    selectedBatchIds,
    setSelectedBatchIds,
    activeBatch,
    setActiveBatch,
    batches,
    batchBusy,
    busyApplicationIds,
    selectedForBatch,
    batchSelectionKey,
    batchPreview,
    startBatch,
    controlBatch,
  } = useApplicationBatchQueue(setError, setMessage);
  function handoffFailure(message: string, fallbackUrl?: string): ApplicationActionOutcome {
    setHandoffMessage(message);
    return { kind: "FAILED", message, fallbackUrl };
  }
  function focusReviewEditor(row: ApplicationTrackerRow) {
    window.requestAnimationFrame(() => {
      const heading = document.getElementById("tracker-record-editor-heading");
      heading?.focus();
      heading?.scrollIntoView({ block: "start" });
      if (row.nextBoundary?.kind === "JOB_CONTEXT") {
        document.querySelector<HTMLTextAreaElement>('textarea[name="jobDescription"]')?.focus();
      }
      if (row.nextBoundary?.kind === "APPLICATION_LINK") {
        document.querySelector<HTMLInputElement>('input[name="applicationUrl"]')?.focus();
      }
    });
  }
  async function openNeedsYou(
    applicationId: number,
    boundaryKind?: string,
    jobId?: number,
  ): Promise<ApplicationActionOutcome> {
    try {
      const application = applications.find((value) => value.id === applicationId);
      const visible = trackerRows.find((row) => row.applicationId === applicationId);
      const editorKinds = ["APPLICATION_LINK", "JOB_CONTEXT", "ELIGIBILITY"];
      const editorRequested =
        [...editorKinds, "MATERIAL", "RESUME_SELECTION"].includes(boundaryKind ?? "") ||
        editorKinds.includes(visible?.nextBoundary?.kind ?? "");
      if ((application || jobId) && editorRequested) {
        const row = await getApplicationTrackerRow(jobId ?? application!.jobOpportunityId);
        const materialSelection =
          row.nextBoundary?.resultCode === "RESUME_SELECTION_REQUIRED" ||
          row.nextBoundary?.action?.kind === "EDIT_MATERIALS";
        if (editorKinds.includes(row.nextBoundary?.kind ?? "") || materialSelection) {
          handleEdit(row);
          if (materialSelection) {
            setEditorFocus("RESUME_SELECTION");
          }
          focusReviewEditor(row);
          return {
            kind: "INLINE_EDITOR",
            message:
              row.nextBoundary?.kind === "APPLICATION_LINK"
                ? "Application link editor opened."
                : row.nextBoundary?.resultCode === "RESUME_SELECTION_REQUIRED"
                  ? "Résumé selector opened."
                  : "Application details editor opened.",
          };
        }
      }
      const executionKinds = [
        "APPLICATION_EXECUTION",
        "PREPARATION_AUTHORITY",
        "PROVIDER_AUTHORITY",
      ];
      if (
        executionKinds.includes(boundaryKind ?? "") ||
        executionKinds.includes(visible?.nextBoundary?.kind ?? "")
      ) {
        if (!presentExecutionActivity(applicationId, "USER_CLICK")) {
          return handoffFailure(
            "Needs You could not open. Allow popups for CareerOS or open the current task in a tab.",
            `/human-review-controller?applicationId=${applicationId}&activity=preparation`,
          );
        }
        return { kind: "COMPANION" };
      }
      const current = (await getHumanReviewTasks(applicationId)).filter(
        (task) => task.state !== "RESOLVED",
      );
      const matching = current.findLast(
        (task) =>
          task.taskKind &&
          (task.taskKind === boundaryKind ||
            task.taskKind === visible?.nextBoundary?.controllerType),
      );
      const task = matching ?? (await reconcileHumanReviewQueue(applicationId)) ?? current.at(-1);
      if (!task) {
        return handoffFailure(
          "There is no current applicant task for this application. CareerOS checks saved progress automatically and shows available retry or recovery actions.",
        );
      }
      const controller = presentNeedsYouTask(task, "USER_CLICK");
      if (!controller || controller.closed) {
        return handoffFailure(
          "Needs You could not open. Allow popups for CareerOS or open the current task in a tab.",
          `/human-review-controller?applicationId=${applicationId}&taskId=${task.id}`,
        );
      }
      return { kind: "COMPANION" };
    } catch (error) {
      console.error("Needs You task could not be opened", error);
      return handoffFailure("CareerOS couldn't open this task. Nothing was submitted.");
    }
  }

  const loadApplications = useCallback(async () => {
    setIsLoading(true);
    setError("");

    try {
      const results = await getApplications();
      setApplications(results);
    } catch (caughtError) {
      setError(
        caughtError instanceof Error ? caughtError.message : "Applications could not be loaded.",
      );
    } finally {
      setIsLoading(false);
    }
  }, []);

  const loadJobs = useCallback(async () => {
    try {
      const results = await getJobs();
      setJobs(results);
    } catch (caughtError) {
      setError(caughtError instanceof Error ? caughtError.message : "Jobs could not be loaded.");
    }
  }, []);

  const loadCompanies = useCallback(async () => {
    try {
      setCompanies(await getCompanies());
    } catch (caughtError) {
      setError(
        caughtError instanceof Error ? caughtError.message : "Companies could not be loaded.",
      );
    }
  }, []);

  useEffect(() => {
    const receive = (event: MessageEvent) => {
      if (
        event.origin === window.location.origin &&
        event.data?.type === "CAREEROS_HUMAN_REVIEW_UPDATED"
      ) {
        setHumanReviewRevision((value) => value + 1);
      }
    };
    window.addEventListener("message", receive);
    return () => window.removeEventListener("message", receive);
  }, []);

  useEffect(() => {
    let isCancelled = false;

    async function loadPage() {
      setIsLoading(true);
      setError("");

      try {
        const [applicationResults, jobResults, companyResults, materialResults] = await Promise.all(
          [getApplications(), getJobs(), getCompanies(), getCareerMaterials().catch(() => [])],
        );

        if (!isCancelled) {
          setApplications(applicationResults);
          setJobs(jobResults);
          setCompanies(companyResults);
          setResumeMaterials(materialResults);
        }
      } catch (caughtError) {
        if (!isCancelled) {
          setError(
            caughtError instanceof Error
              ? caughtError.message
              : "Application data could not be loaded.",
          );
        }
      } finally {
        if (!isCancelled) {
          setIsLoading(false);
        }
      }
    }

    void loadPage();

    return () => {
      isCancelled = true;
    };
  }, []);

  const availableJobs = useMemo(
    () =>
      jobs.filter(
        (job) => !applications.some((application) => application.jobOpportunityId === job.id),
      ),
    [applications, jobs],
  );

  const companyOptions = useMemo(() => {
    const companies = new Map<number, string>();

    jobs.forEach((job) => {
      if (job.companyId !== null && job.companyName) {
        companies.set(job.companyId, job.companyName);
      }
    });

    return [...companies.entries()].sort((first, second) => first[1].localeCompare(second[1]));
  }, [jobs]);

  const trackerQuery = useMemo<ApplicationTrackerQuery>(
    () => ({
      search: debouncedSearch,
      statuses: statusFilter ? [statusFilter as ApplicationStatus] : undefined,
      priorities: priorityFilter ? [Number(priorityFilter)] : undefined,
      remoteTypes: remoteTypeFilter ? [remoteTypeFilter as RemoteType] : undefined,
      companyId: companyFilter ? Number(companyFilter) : undefined,
      sort: sortField,
      direction: sortDirection,
      page: trackerPage,
      size: 25,
      needsMe,
    }),
    [
      companyFilter,
      debouncedSearch,
      priorityFilter,
      remoteTypeFilter,
      sortDirection,
      sortField,
      statusFilter,
      trackerPage,
      needsMe,
    ],
  );

  const {
    trackerRows,
    trackerTotalRows,
    trackerTotalPages,
    isTrackerLoading,
    loadTracker,
    setTrackerRows,
  } = useTrackerResults(trackerQuery, humanReviewRevision, setTrackerPage, setError);

  const hasActiveCriteria = Boolean(
    search.trim() ||
    statusFilter ||
    priorityFilter ||
    remoteTypeFilter ||
    companyFilter ||
    needsMe ||
    sortField !== "priority" ||
    sortDirection !== "asc",
  );

  useEffect(() => {
    const handoff = readDashboardHandoff(location.state);
    if (!handoff || handledHandoffState.current === location.state) {
      return;
    }
    const request = handoff;
    handledHandoffState.current = location.state;
    let isCancelled = false;

    async function resolveHandoff() {
      setHandoffMessage("");

      try {
        const row = await getApplicationTrackerRow(request.jobOpportunityId);
        if (isCancelled) {
          return;
        }

        if (request.applicationId !== undefined && row.applicationId !== request.applicationId) {
          setHandoffMessage(
            "This Dashboard action references an application that no longer exists. The normal tracker is still available below.",
          );
          return;
        }

        setIsImportOpen(false);
        if (request.action === "APPLY" && row.applicationId === null) {
          setEditingRecord(null);
          setEditorFocus(undefined);
          setCreatingForJobId(row.jobOpportunityId);
          return;
        }

        if (row.applicationId === null) {
          setHandoffMessage(
            "This Dashboard action requires an application record, but that application no longer exists. The normal tracker is still available below.",
          );
          return;
        }

        const focus: TrackerEditorFocus =
          request.action === "FOLLOW_UP"
            ? "FOLLOW_UP"
            : request.action === "PREPARE_INTERVIEW"
              ? "INTERVIEW_PREPARATION"
              : "APPLICATION_DETAILS";
        setCreatingForJobId(null);
        setEditingRecord(row);
        setEditorFocus(focus);
      } catch {
        if (!isCancelled) {
          setHandoffMessage(
            "This Dashboard action could not be opened because the job no longer exists. The normal tracker is still available below.",
          );
        }
      } finally {
        if (!isCancelled) {
          navigate(location.pathname, {
            replace: true,
            state: null,
          });
        }
      }
    }

    void resolveHandoff();
    return () => {
      isCancelled = true;
    };
  }, [location.pathname, location.state, navigate]);

  function resetPage() {
    setTrackerPage(0);
  }

  function clearFilters() {
    setSearch("");
    setStatusFilter("");
    setPriorityFilter("");
    setRemoteTypeFilter("");
    setCompanyFilter("");
    setNeedsMe(false);
    setSortField("priority");
    setSortDirection("asc");
    setTrackerPage(0);
  }

  async function handleCreate(input: ApplicationInput): Promise<Application> {
    const application = await createApplication(input);

    setMessage(`${application.positionTitle} application was added.`);
    addApplicationDrawer.current?.close();
    setCreatingForJobId(null);

    await Promise.all([loadApplications(), loadJobs(), loadTracker(trackerQuery)]);

    return application;
  }

  async function handleApplicationUpdate(input: ApplicationInput): Promise<Application> {
    if (editingRecord?.applicationId == null) {
      throw new Error("No application has been selected for editing.");
    }

    const application = await updateApplication(editingRecord.applicationId, input);

    await Promise.all([loadApplications(), loadTracker(trackerQuery)]);

    setEditingRecord(await getApplicationTrackerRow(editingRecord.jobOpportunityId));
    return application;
  }

  async function handleMarkApplied(applicationDate: string, notes?: string) {
    if (manualSubmissionRow?.applicationId == null) {
      throw new Error("No application has been selected.");
    }
    if (notes) {
      await markApplicationApplied(manualSubmissionRow.applicationId, applicationDate, notes);
    } else {
      await markApplicationApplied(manualSubmissionRow.applicationId, applicationDate);
    }
    const refreshedRow = await getApplicationTrackerRow(manualSubmissionRow.jobOpportunityId);
    setTrackerRows((current) =>
      current.map((row) =>
        row.jobOpportunityId === refreshedRow.jobOpportunityId ? refreshedRow : row,
      ),
    );
    if (editingRecord?.jobOpportunityId === refreshedRow.jobOpportunityId) {
      setEditingRecord(refreshedRow);
    }
    setManualSubmissionRow(null);
    setMessage(`${refreshedRow.positionTitle} was marked Applied.`);
    await Promise.all([loadApplications(), loadTracker(trackerQuery)]);
  }

  async function handleJobUpdate(input: JobOpportunityInput): Promise<JobOpportunity> {
    if (!editingRecord) {
      throw new Error("No tracker record has been selected for editing.");
    }

    const job = await updateJob(editingRecord.jobOpportunityId, input);
    if (
      input.applicationUrl &&
      activeBatch?.state === "PAUSED" &&
      !activeBatch.pauseRequested &&
      activeBatch.items.some(
        (item) =>
          item.applicationId === editingRecord.applicationId &&
          item.resultCode === "APPLICATION_URL_REQUIRED",
      )
    ) {
      setActiveBatch(await batchAction(activeBatch.id, "resume", false));
      setMessage(
        "Application link saved. CareerOS resumed the existing batch preparation checkpoint.",
      );
    }
    await Promise.all([loadJobs(), loadCompanies(), loadTracker(trackerQuery)]);
    setEditingRecord(await getApplicationTrackerRow(editingRecord.jobOpportunityId));
    return job;
  }

  async function handleDelete(row: ApplicationTrackerRow, alreadyConfirmed = false) {
    const confirmed =
      alreadyConfirmed ||
      window.confirm(
        `Remove ${row.positionTitle} from active tracking? Its job, company, documents and application history will be retained.`,
      );

    if (!confirmed) {
      return;
    }

    setDeletingId(row.applicationId ?? -row.jobOpportunityId);
    setError("");
    setMessage("");

    try {
      if (row.applicationId !== null) {
        await deleteApplication(row.applicationId);
      } else {
        await removeTrackedJob(row.jobOpportunityId);
      }
      setTrackerRows((current) =>
        current.filter((entry) => entry.jobOpportunityId !== row.jobOpportunityId),
      );
      setSelectedBatchIds(
        (current) => new Set([...current].filter((id) => id !== row.applicationId)),
      );

      if (editingRecord?.jobOpportunityId === row.jobOpportunityId) {
        setEditingRecord(null);
      }

      setMessage(`${row.positionTitle} was removed from active tracking. Its history is retained.`);

      await Promise.all([loadApplications(), loadJobs(), loadTracker(trackerQuery)]);
    } catch (caughtError) {
      setError(
        caughtError instanceof Error
          ? caughtError.message
          : "The application could not be deleted.",
      );
    } finally {
      setDeletingId(null);
    }
  }

  const recoveredApplication = useRef<number | null>(null);
  useEffect(() => {
    const id = Number(new URLSearchParams(location.search).get("reviewApplication"));
    const visible = trackerRows.find((value) => value.applicationId === id);
    const application = applications.find((value) => value.id === id);
    if (
      !Number.isSafeInteger(id) ||
      id <= 0 ||
      (!visible && !application) ||
      recoveredApplication.current === id
    ) {
      return;
    }
    recoveredApplication.current = id;
    void (
      visible ? Promise.resolve(visible) : getApplicationTrackerRow(application!.jobOpportunityId)
    )
      .then((row) => {
        if (recoveredApplication.current !== id) {
          return;
        }
        setEditingRecord(row);
        setCreatingForJobId(null);
        setIsImportOpen(false);
        setMessage("");
        setError("");
        setEditorFocus(undefined);
        window.requestAnimationFrame(() =>
          document
            .getElementById("tracker-record-editor-heading")
            ?.scrollIntoView?.({ block: "start" }),
        );
      })
      .catch(() =>
        setError(
          "CareerOS could not open this application's recovery step. Reopen its recovery link to try again.",
        ),
      );
  }, [location.search, trackerRows, applications]);

  function handleEdit(row: ApplicationTrackerRow) {
    setEditingRecord(row);
    setCreatingForJobId(null);
    setIsImportOpen(false);
    setMessage("");
    setError("");
    setEditorFocus(undefined);

    window.scrollTo({
      top: 0,
      behavior: "smooth",
    });
  }

  function handleAddApplication(jobOpportunityId: number) {
    setEditingRecord(null);
    setCreatingForJobId(jobOpportunityId);
    addApplicationDrawer.current?.openManual();
    setMessage("");
    setError("");
    setEditorFocus(undefined);

    window.scrollTo({
      top: 0,
      behavior: "smooth",
    });
  }

  async function handleExport(mode: "CURRENT_VIEW" | "ALL", format: "csv" | "xlsx") {
    if (exporting) {
      return;
    }

    const operation = `${mode}-${format}`;
    setExporting(operation);
    setExportError("");
    try {
      const download = await (
        format === "xlsx" ? exportApplicationTrackerXlsx : exportApplicationTrackerCsv
      )(mode, mode === "CURRENT_VIEW" ? trackerQuery : {});
      const url = URL.createObjectURL(download.blob);
      const link = document.createElement("a");
      link.href = url;
      link.download = download.filename ?? `careeros-applications.${format}`;
      link.click();
      URL.revokeObjectURL(url);
    } catch (caughtError) {
      setExportError(
        caughtError instanceof Error ? caughtError.message : "Applications could not be exported.",
      );
    } finally {
      setExporting(null);
    }
  }

  return (
    <main className="applications-page">
      <header>
        <p>Career OS</p>
        <h1>Application Tracker</h1>
        <p>
          Track application status, follow-ups, recruiter information, résumé strategy, and
          interview progress.
        </p>
        <AddApplicationDrawer
          ref={addApplicationDrawer}
          manualContent={
            creatingForJobId !== null ? (
              <ApplicationForm
                key={`create-application-${creatingForJobId ?? "new"}`}
                heading="Application details"
                submitLabel="Save to Tracker"
                jobs={availableJobs}
                resumeMaterials={resumeMaterials}
                initialValues={{
                  ...emptyApplicationInput,
                  jobOpportunityId: creatingForJobId,
                  resumeMaterialId:
                    resumeMaterials.find((material) => material.profileDefault && material.active)
                      ?.id ?? null,
                }}
                onSubmit={handleCreate}
                onCancel={() => addApplicationDrawer.current?.close()}
                initialFocusField="jobOpportunityId"
              />
            ) : undefined
          }
          onSaved={async (result) => {
            setCreatingForJobId(null);
            const title = result.job?.positionTitle ?? "";
            setSearch(title);
            setStatusFilter("");
            setPriorityFilter("");
            setRemoteTypeFilter("");
            setCompanyFilter("");
            setNeedsMe(false);
            setTrackerPage(0);
            setMessage(
              result.state === "EXISTING_JOB_FOUND"
                ? "Already in Tracker."
                : "Application saved to Tracker.",
            );
            await Promise.all([
              loadTracker({ search: title, page: 0 }),
              loadApplications(),
              loadJobs(),
              loadCompanies(),
            ]);
          }}
        />
        <button
          type="button"
          onClick={() => {
            setEditingRecord(null);
            setCreatingForJobId(null);
            setIsImportOpen(true);
          }}
        >
          Import Jobs
        </button>
        <div aria-label="Export applications">
          <span>Export</span>{" "}
          <button
            type="button"
            disabled={exporting !== null}
            onClick={() => handleExport("CURRENT_VIEW", "csv")}
          >
            {exporting === "CURRENT_VIEW-csv" ? "Exporting…" : "Current View (.csv)"}
          </button>{" "}
          <button
            type="button"
            disabled={exporting !== null}
            onClick={() => handleExport("ALL", "csv")}
          >
            {exporting === "ALL-csv" ? "Exporting…" : "All Applications (.csv)"}
          </button>{" "}
          <button
            type="button"
            disabled={exporting !== null}
            onClick={() => handleExport("CURRENT_VIEW", "xlsx")}
          >
            {exporting === "CURRENT_VIEW-xlsx" ? "Exporting…" : "Current View (.xlsx)"}
          </button>{" "}
          <button
            type="button"
            disabled={exporting !== null}
            onClick={() => handleExport("ALL", "xlsx")}
          >
            {exporting === "ALL-xlsx" ? "Exporting…" : "All Applications (.xlsx)"}
          </button>
        </div>
        {exportError && <p role="alert">{exportError}</p>}
      </header>

      {isImportOpen && (
        <ImportJobsPanel
          onClose={() => setIsImportOpen(false)}
          onImportComplete={() =>
            Promise.all([
              loadTracker(trackerQuery),
              loadApplications(),
              loadJobs(),
              loadCompanies(),
            ]).then(() => undefined)
          }
        />
      )}

      {editingRecord ? (
        <TrackerRecordEditor
          key={`tracker-record-${editingRecord.jobOpportunityId}-${editingRecord.applicationId ?? "job-only"}`}
          row={editingRecord}
          companies={companies}
          jobs={jobs}
          onSaveJob={handleJobUpdate}
          onSaveApplication={handleApplicationUpdate}
          onAddApplication={handleAddApplication}
          onMarkApplied={setManualSubmissionRow}
          onRefresh={async () => {
            const next = await getApplicationTrackerRow(editingRecord.jobOpportunityId);
            setEditingRecord(next);
            setTrackerRows((current) =>
              current.map((row) => (row.jobOpportunityId === next.jobOpportunityId ? next : row)),
            );
          }}
          onReview={(kind) =>
            openNeedsYou(editingRecord.applicationId!, kind, editingRecord.jobOpportunityId)
          }
          onRemove={(confirmed) => void handleDelete(editingRecord, confirmed)}
          onClose={() => {
            setEditingRecord(null);
            setEditorFocus(undefined);
          }}
          initialFocus={editorFocus}
          resumeMaterials={resumeMaterials}
        />
      ) : null}

      {handoffMessage && <p role="alert">{handoffMessage}</p>}

      {message && (
        <p className="status-message" role="status">
          {message}
        </p>
      )}

      {queueOpen && !editingRecord && (
        <NeedsYouQueue
          onReview={(id, kind, jobId) => void openNeedsYou(id, kind, jobId)}
          onClose={() => {
            setQueueOpen(false);
            setHumanReviewRevision((v) => v + 1);
          }}
        />
      )}

      {jobs.length === 0 && !isLoading && <p>Add a job before creating an application.</p>}

      <section className="tracker-controls" aria-labelledby="tracker-controls-heading">
        <h2 id="tracker-controls-heading">Tracker view</h2>

        <div className="tracker-controls__grid">
          <label>
            Search
            <input
              type="search"
              value={search}
              placeholder="Company, title, location, or source"
              onChange={(event) => {
                setSearch(event.target.value);
                resetPage();
              }}
            />
          </label>

          <label>
            Status filter
            <select
              value={statusFilter}
              onChange={(event) => {
                setStatusFilter(event.target.value);
                resetPage();
              }}
            >
              <option value="">All statuses</option>
              <option value="SAVED">Saved</option>
              <option value="PREPARING">Preparing</option>
              <option value="APPLIED">Applied</option>
              <option value="PHONE_SCREEN">Phone Screen</option>
              <option value="INTERVIEW_ONE">Interview 1</option>
              <option value="INTERVIEW_TWO">Interview 2</option>
              <option value="OFFER">Offer</option>
              <option value="REJECTED">Rejected</option>
              <option value="WITHDRAWN">Withdrawn</option>
              <option value="CLOSED">Closed</option>
            </select>
          </label>

          <label>
            Priority filter
            <select
              value={priorityFilter}
              onChange={(event) => {
                setPriorityFilter(event.target.value);
                resetPage();
              }}
            >
              <option value="">All priorities</option>
              {[1, 2, 3, 4, 5].map((priority) => (
                <option key={priority} value={priority}>
                  {priority}
                </option>
              ))}
            </select>
          </label>

          <label>
            Work Arrangement filter
            <select
              value={remoteTypeFilter}
              onChange={(event) => {
                setRemoteTypeFilter(event.target.value);
                resetPage();
              }}
            >
              <option value="">All arrangements</option>
              <option value="REMOTE">Remote</option>
              <option value="HYBRID">Hybrid</option>
              <option value="ONSITE">Onsite</option>
              <option value="UNKNOWN">Unknown</option>
            </select>
          </label>

          <label>
            Company filter
            <select
              value={companyFilter}
              onChange={(event) => {
                setCompanyFilter(event.target.value);
                resetPage();
              }}
            >
              <option value="">All companies</option>
              {companyOptions.map(([id, name]) => (
                <option key={id} value={id}>
                  {name}
                </option>
              ))}
            </select>
          </label>

          <label className="checkbox-field">
            <input
              type="checkbox"
              checked={needsMe}
              onChange={(event) => {
                setNeedsMe(event.target.checked);
                resetPage();
              }}
            />
            Needs You
          </label>

          <label>
            Sort by
            <select
              value={sortField}
              onChange={(event) => {
                setSortField(event.target.value as ApplicationTrackerSort);
                resetPage();
              }}
            >
              <option value="priority">Priority</option>
              <option value="company">Company</option>
              <option value="positionTitle">Position Title</option>
              <option value="status">Status</option>
              <option value="matchScore">Match Score</option>
              <option value="location">Location</option>
              <option value="remoteType">Work Arrangement</option>
              <option value="salaryMin">Minimum Salary</option>
              <option value="datePosted">Date Posted</option>
              <option value="applicationDate">Application Date</option>
              <option value="followUpDate">Follow-Up Date</option>
              <option value="source">Source</option>
              <option value="createdAt">Date Added</option>
            </select>
          </label>

          <label>
            Direction
            <select
              value={sortDirection}
              onChange={(event) => {
                setSortDirection(event.target.value as "asc" | "desc");
                resetPage();
              }}
            >
              <option value="asc">Ascending</option>
              <option value="desc">Descending</option>
            </select>
          </label>
        </div>

        <button type="button" onClick={clearFilters}>
          Clear filters
        </button>
        {!editingRecord &&
          batchSelectionKey &&
          batchPreview?.key === batchSelectionKey &&
          Boolean(batchPreview.preview.resumes?.length) && (
            <ul aria-label="Batch résumé choices">
              {batchPreview.preview.resumes?.map((resume) => (
                <li key={resume.applicationId}>
                  {resume.position && <strong>{resume.position} · </strong>}
                  {resume.proposed ? "Proposed résumé: " : "Selected résumé: "}
                  {resume.filename}
                </li>
              ))}
            </ul>
          )}
        {!editingRecord &&
          batchSelectionKey &&
          batchPreview?.key === batchSelectionKey &&
          Boolean(batchPreview.preview.issues?.length) && (
            <ul aria-label="Selected applications needing attention">
              {batchPreview.preview.issues?.map((issue) => (
                <li key={issue.applicationId}>
                  <strong>{issue.position ?? "Application"}</strong>
                  <ul>
                    {issue.reasons.map((reason) => (
                      <li key={reason}>{reason}</li>
                    ))}
                  </ul>
                </li>
              ))}
            </ul>
          )}
        {!editingRecord && (
          <CompactBatchControl
            batch={activeBatch}
            batches={batches}
            onSelect={setActiveBatch}
            onAction={(action) => void controlBatch(action)}
            onQueue={() => {
              setQueueOpen(true);
              window.requestAnimationFrame(() => {
                const heading = document.getElementById("needs-you-queue-heading");
                heading?.focus();
                heading?.scrollIntoView({ block: "start" });
              });
            }}
            onStart={() => void startBatch()}
            startDisabled={!selectedForBatch.length || batchBusy}
            selected={selectedForBatch.length}
          />
        )}
        {!editingRecord && (
          <ApplicationBatchIssues
            batch={activeBatch}
            applications={applications}
            jobs={jobs}
            rows={trackerRows}
            onError={setError}
            onRemove={handleDelete}
            onReview={(row) => {
              handleEdit(row);
              setEditorFocus("APPLICATION_WORKSPACE");
              if (row.nextBoundary?.action?.kind === "EDIT_MATERIALS") {
                setEditorFocus("RESUME_SELECTION");
              }
            }}
          />
        )}
      </section>

      {(isLoading || isTrackerLoading) && <p>Loading applications...</p>}

      {error && <p role="alert">{error}</p>}

      {!isLoading &&
        !isTrackerLoading &&
        !error &&
        trackerRows.length === 0 &&
        hasActiveCriteria && (
          <section aria-label="Filtered tracker results">
            <p>No records match the current filters.</p>
            <button type="button" onClick={clearFilters}>
              Clear filters
            </button>
          </section>
        )}

      {!isLoading &&
        !isTrackerLoading &&
        !error &&
        !(trackerRows.length === 0 && hasActiveCriteria) && (
          <ApplicationList
            rows={trackerRows}
            busyApplicationIds={busyApplicationIds}
            deletingId={deletingId}
            onEdit={handleEdit}
            onProgress={(row) => {
              handleEdit(row);
              setEditorFocus("APPLICATION_WORKSPACE");
            }}
            onDelete={handleDelete}
            onAddApplication={handleAddApplication}
            onMarkApplied={setManualSubmissionRow}
            onHumanReview={(row) =>
              void openNeedsYou(row.applicationId!, row.nextBoundary?.kind, row.jobOpportunityId)
            }
            selectedIds={selectedBatchIds}
            onSelectionChange={setSelectedBatchIds}
          />
        )}

      {manualSubmissionRow && (
        <ManualSubmissionDialog
          row={manualSubmissionRow}
          onCancel={() => setManualSubmissionRow(null)}
          onConfirm={handleMarkApplied}
        />
      )}

      {!isLoading && !isTrackerLoading && !error && trackerTotalRows > 0 && (
        <nav className="tracker-pagination" aria-label="Tracker pagination">
          <button
            type="button"
            disabled={trackerPage === 0}
            onClick={() => setTrackerPage((current) => Math.max(0, current - 1))}
          >
            Previous
          </button>
          <span>
            Page {trackerPage + 1} of {trackerTotalPages}
          </span>
          <span>
            {trackerTotalRows} result
            {trackerTotalRows === 1 ? "" : "s"}
          </span>
          <button
            type="button"
            disabled={trackerPage + 1 >= trackerTotalPages}
            onClick={() => setTrackerPage((current) => current + 1)}
          >
            Next
          </button>
        </nav>
      )}
    </main>
  );
}
