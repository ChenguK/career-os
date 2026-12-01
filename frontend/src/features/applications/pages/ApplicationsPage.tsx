import type {ApplicationActionOutcome} from "../components/needsYouPresentation";
import {registerCareerOSMainWindow} from "../components/needsYouPresentation";
import {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
} from "react";
import { useLocation, useNavigate } from "react-router-dom";

import { getJobs } from "../../jobs/api/jobsApi";
import { updateJob } from "../../jobs/api/jobsApi";
import type {
  JobOpportunity,
  JobOpportunityInput,
} from "../../jobs/types/job";
import { getCompanies } from "../../companies/api/companiesApi";
import type { Company } from "../../companies/types/company";
import {
  createApplication,
  deleteApplication,
  removeTrackedJob,
  exportApplicationTrackerCsv,
  exportApplicationTrackerXlsx,
  getApplicationTracker,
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
import AddJobByUrl from "../components/AddJobByUrl";
import TrackerRecordEditor from "../components/TrackerRecordEditor";
import type {
  Application,
  ApplicationInput,
  ApplicationStatus,
} from "../types/application";
import type { ApplicationTrackerRow } from "../types/applicationTracker";
import { emptyApplicationInput } from "../types/applicationFormDefaults";
import { useDebouncedValue } from "../../../shared/hooks/useDebouncedValue";
import type {
  ApplicationTrackerQuery,
  ApplicationTrackerSort,
} from "../types/applicationTracker";
import type { RemoteType } from "../../jobs/types/job";
import { readDashboardHandoff } from "../types/dashboardHandoff";
import type { TrackerEditorFocus } from "../components/TrackerRecordEditor";
import { getCareerMaterials } from "../../profile/api/careerMaterialsApi";
import type { CareerMaterial } from "../../profile/types/careerMaterial";

import CompactBatchControl from "../components/CompactBatchControl";
import NeedsYouQueue from "../components/NeedsYouQueue";
import {presentNeedsYouTask,presentExecutionActivity} from "../components/needsYouPresentation";
import {batchAction,createApplicationBatch,getApplicationBatch,getApplicationBatches,previewApplicationBatch,type BatchPreview,type ApplicationBatch} from "../api/applicationBatchesApi";

export default function ApplicationsPage() {
  useEffect(()=>registerCareerOSMainWindow(),[]);
  const location = useLocation();
  const navigate = useNavigate();
  const handledHandoffState = useRef<unknown>(null);
  const [applications, setApplications] = useState<
    Application[]
  >([]);

  const [jobs, setJobs] = useState<JobOpportunity[]>([]);
  const [companies, setCompanies] = useState<Company[]>([]);
  const [resumeMaterials,setResumeMaterials]=useState<CareerMaterial[]>([]);
  const [trackerRows, setTrackerRows] = useState<
    ApplicationTrackerRow[]
  >([]);
  const [trackerPage, setTrackerPage] = useState(0);
  const [trackerTotalRows, setTrackerTotalRows] = useState(0);
  const [trackerTotalPages, setTrackerTotalPages] = useState(0);

  const [search, setSearch] = useState("");
  const debouncedSearch = useDebouncedValue(search, 300);
  const [statusFilter, setStatusFilter] = useState("");
  const [priorityFilter, setPriorityFilter] = useState("");
  const [remoteTypeFilter, setRemoteTypeFilter] = useState("");
  const [companyFilter, setCompanyFilter] = useState("");
  const needsMe = new URLSearchParams(location.search).get("needsYou") === "true";
  function setNeedsMe(value:boolean){const params=new URLSearchParams(location.search);if(value)params.set("needsYou","true");else params.delete("needsYou");navigate({pathname:location.pathname,search:params.toString()},{replace:true,state:location.state});}
  const [humanReviewRevision,setHumanReviewRevision]=useState(0);
  const [sortField, setSortField] =
    useState<ApplicationTrackerSort>("priority");
  const [sortDirection, setSortDirection] =
    useState<"asc" | "desc">("asc");

  const [editingRecord, setEditingRecord] =
    useState<ApplicationTrackerRow | null>(null);
  const [manualSubmissionRow, setManualSubmissionRow] =
    useState<ApplicationTrackerRow | null>(null);
  const [creatingForJobId, setCreatingForJobId] =
    useState<number | null>(null);
  const [editorFocus, setEditorFocus] =
    useState<TrackerEditorFocus | undefined>();
  const [handoffMessage, setHandoffMessage] = useState("");

  const [deletingId, setDeletingId] =
    useState<number | null>(null);

  const [isLoading, setIsLoading] = useState(true);
  const [isTrackerLoading, setIsTrackerLoading] = useState(true);
  const [error, setError] = useState("");
  const [message, setMessage] = useState("");
  const [isImportOpen, setIsImportOpen] = useState(false);
  const [exporting, setExporting] = useState<string | null>(null);
  const [exportError, setExportError] = useState("");
  const [selectedBatchIds,setSelectedBatchIds]=useState<Set<number>>(new Set());
  const [activeBatch,setActiveBatch]=useState<ApplicationBatch|null>(null);
  const [batches,setBatches]=useState<ApplicationBatch[]>([]);
  const [queueOpen,setQueueOpen]=useState(false);
  const [batchBusy,setBatchBusy]=useState(false);
  const busyApplicationIds=new Set(batches.flatMap(batch=>batch.items.filter(item=>!["COMPLETED","SUBMITTED","SKIPPED","BLOCKED","FAILED"].includes(item.state)).map(item=>item.applicationId)));
  const selectedForBatch=[...selectedBatchIds].filter(id=>!busyApplicationIds.has(id));
  const activeBatchId=activeBatch?.id;
  const activeBatchState=activeBatch?.state;
  function handoffFailure(message:string,fallbackUrl?:string):ApplicationActionOutcome{setHandoffMessage(message);return {kind:"FAILED",message,fallbackUrl};}
  async function openNeedsYou(applicationId:number,boundaryKind?:string,jobId?:number):Promise<ApplicationActionOutcome>{try{const application=applications.find(value=>value.id===applicationId);if((application||jobId)&&(["APPLICATION_LINK","JOB_CONTEXT","ELIGIBILITY","MATERIAL","RESUME_SELECTION"].includes(boundaryKind??"")||trackerRows.some(row=>row.applicationId===applicationId&&["APPLICATION_LINK","JOB_CONTEXT","ELIGIBILITY"].includes(row.nextBoundary?.kind??"")))){const row=await getApplicationTrackerRow(jobId??application!.jobOpportunityId);if(["APPLICATION_LINK","JOB_CONTEXT","ELIGIBILITY"].includes(row?.nextBoundary?.kind??"")||row.nextBoundary?.resultCode==="RESUME_SELECTION_REQUIRED"||row.nextBoundary?.action?.kind==="EDIT_MATERIALS"){handleEdit(row);if(row.nextBoundary?.resultCode==="RESUME_SELECTION_REQUIRED"||row.nextBoundary?.action?.kind==="EDIT_MATERIALS")setEditorFocus("RESUME_SELECTION");window.requestAnimationFrame(()=>(()=>{const heading=document.getElementById("tracker-record-editor-heading");heading?.focus();heading?.scrollIntoView({block:"start"});if(row.nextBoundary?.kind==="JOB_CONTEXT")document.querySelector<HTMLTextAreaElement>('textarea[name="jobDescription"]')?.focus();if(row.nextBoundary?.kind==="APPLICATION_LINK")document.querySelector<HTMLInputElement>('input[name="applicationUrl"]')?.focus();})());return {kind:"INLINE_EDITOR",message:row.nextBoundary?.kind==="APPLICATION_LINK"?"Application link editor opened.":row.nextBoundary?.resultCode==="RESUME_SELECTION_REQUIRED"?"Résumé selector opened.":"Application details editor opened."};}}if(["APPLICATION_EXECUTION","PREPARATION_AUTHORITY","PROVIDER_AUTHORITY"].includes(boundaryKind??"")||trackerRows.some(row=>row.applicationId===applicationId&&["APPLICATION_EXECUTION","PREPARATION_AUTHORITY","PROVIDER_AUTHORITY"].includes(row.nextBoundary?.kind??""))){if(!presentExecutionActivity(applicationId,"USER_CLICK"))return handoffFailure("Needs You could not open. Allow popups for CareerOS or open the current task in a tab.",`/human-review-controller?applicationId=${applicationId}&activity=preparation`);return {kind:"COMPANION"};}const tasks=await getHumanReviewTasks(applicationId);const current=tasks.filter(value=>value.state!=="RESOLVED");const controllerType=trackerRows.find(row=>row.applicationId===applicationId)?.nextBoundary?.controllerType;const matching=current.findLast(value=>value.taskKind&&(value.taskKind===boundaryKind||value.taskKind===controllerType));const task=matching??await reconcileHumanReviewQueue(applicationId)??current.at(-1);if(!task){return handoffFailure("There is no current applicant task for this application. CareerOS checks saved progress automatically and shows available retry or recovery actions.");}const controller=presentNeedsYouTask(task,"USER_CLICK");if(!controller||controller.closed)return handoffFailure("Needs You could not open. Allow popups for CareerOS or open the current task in a tab.",`/human-review-controller?applicationId=${applicationId}&taskId=${task.id}`);return {kind:"COMPANION"};}catch(error){console.error("Needs You task could not be opened",error);return handoffFailure("CareerOS couldn't open this task. Nothing was submitted.");}}

  useEffect(()=>{
    let cancelled=false;
    void getApplicationBatches().then(batches=>{
      if(cancelled)return;
      setBatches(batches);
      const current=batches.find(batch=>batch.items.length>0);
      if(current)setActiveBatch(current);
    }).catch(()=>{/* Batch discovery must not prevent the tracker from loading. */});
    return()=>{cancelled=true;};
  },[]);

  useEffect(()=>{
    if(!activeBatchId||!activeBatchState||!["CREATED","RUNNING","PAUSED"].includes(activeBatchState))return;
    const id=activeBatchId;
    const timer=window.setInterval(()=>{void getApplicationBatch(id).then(setActiveBatch).catch(()=>{/* Keep the last durable view and retry on the next bounded poll. */});void getApplicationBatches().then(setBatches).catch(()=>{});},2000);
    return()=>clearInterval(timer);
  },[activeBatchId,activeBatchState]);

  const batchSelectionKey=selectedForBatch.join(",");
  const [batchPreview,setBatchPreview]=useState<{key:string;preview:BatchPreview}|null>(null);
  useEffect(()=>{
    if(!batchSelectionKey)return;
    let current=true;
    async function loadPreview(){
      try{
        const preview=await previewApplicationBatch(batchSelectionKey.split(",").map(Number));
        if(current&&preview)setBatchPreview({key:batchSelectionKey,preview});
      }catch{/* Starting still revalidates against persisted state. */}
    }
    void loadPreview();
    return()=>{current=false;};
  },[batchSelectionKey]);

  async function startBatch(){setBatchBusy(true);setError("");try{const created=await createApplicationBatch(selectedForBatch);const started=await batchAction(created.id,"start");setActiveBatch(started);setBatches(current=>[started,...current.filter(batch=>batch.id!==started.id)]);setSelectedBatchIds(new Set());setMessage("Application batch started. Needs You work will appear in the tracker.");}catch(e){setError(e instanceof Error?e.message:"Application batch could not start.");}finally{setBatchBusy(false);}}
  async function controlBatch(action:"start"|"pause"|"resume"|"cancel"){if(!activeBatch)return;setBatchBusy(true);try{setActiveBatch(await batchAction(activeBatch.id,action));}catch(e){setError(e instanceof Error?e.message:"Batch action failed.");}finally{setBatchBusy(false);}}

  const loadApplications = useCallback(async () => {
    setIsLoading(true);
    setError("");

    try {
      const results = await getApplications();
      setApplications(results);
    } catch (caughtError) {
      setError(
        caughtError instanceof Error
          ? caughtError.message
          : "Applications could not be loaded.",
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
      setError(
        caughtError instanceof Error
          ? caughtError.message
          : "Jobs could not be loaded.",
      );
    }
  }, []);

  const loadCompanies = useCallback(async () => {
    try {
      setCompanies(await getCompanies());
    } catch (caughtError) {
      setError(
        caughtError instanceof Error
          ? caughtError.message
          : "Companies could not be loaded.",
      );
    }
  }, []);

  const loadTracker = useCallback(async (
    query: ApplicationTrackerQuery,
  ) => {
    setIsTrackerLoading(true);
    try {
      let result = await getApplicationTracker(query);
      if(result.totalRows>0&&result.page>=result.totalPages)result=await getApplicationTracker({...query,page:Math.max(0,result.totalPages-1)});
      setTrackerRows(result.content);
      setTrackerPage(result.page);
      setTrackerTotalRows(result.totalRows);
      setTrackerTotalPages(result.totalPages);
    } catch (caughtError) {
      setError(
        caughtError instanceof Error
          ? caughtError.message
          : "Tracker data could not be loaded.",
      );
    } finally {
      setIsTrackerLoading(false);
    }
  }, []);

  useEffect(()=>{const receive=(event:MessageEvent)=>{if(event.origin===window.location.origin&&event.data?.type==="CAREEROS_HUMAN_REVIEW_UPDATED")setHumanReviewRevision(value=>value+1);};window.addEventListener("message",receive);return()=>window.removeEventListener("message",receive);},[]);

  useEffect(() => {
    let isCancelled = false;

    async function loadPage() {
      setIsLoading(true);
      setError("");

      try {
        const [applicationResults, jobResults, companyResults, materialResults] =
          await Promise.all([
            getApplications(),
            getJobs(),
            getCompanies(),
            getCareerMaterials().catch(()=>[]),
          ]);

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
        (job) =>
          !applications.some(
            (application) =>
              application.jobOpportunityId === job.id,
          ),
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

    return [...companies.entries()].sort((first, second) =>
      first[1].localeCompare(second[1]),
    );
  }, [jobs]);

  const trackerQuery = useMemo<ApplicationTrackerQuery>(
    () => ({
      search: debouncedSearch,
      statuses: statusFilter
        ? [statusFilter as ApplicationStatus]
        : undefined,
      priorities: priorityFilter
        ? [Number(priorityFilter)]
        : undefined,
      remoteTypes: remoteTypeFilter
        ? [remoteTypeFilter as RemoteType]
        : undefined,
      companyId: companyFilter
        ? Number(companyFilter)
        : undefined,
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
    if (
      !handoff ||
      handledHandoffState.current === location.state
    ) {
      return;
    }
    const request = handoff;
    handledHandoffState.current = location.state;
    let isCancelled = false;

    async function resolveHandoff() {
      setHandoffMessage("");

      try {
        const row = await getApplicationTrackerRow(
          request.jobOpportunityId,
        );
        if (isCancelled) {
          return;
        }

        if (
          request.applicationId !== undefined &&
          row.applicationId !== request.applicationId
        ) {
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

        const focus: TrackerEditorFocus = request.action === "FOLLOW_UP"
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

  useEffect(() => {
    let isCancelled = false;

    async function loadTrackerPage() {
      setIsTrackerLoading(true);

      try {
        const result = await getApplicationTracker(trackerQuery);

        if (!isCancelled) {
          setTrackerRows(result.content);
          setTrackerPage(result.page);
          setTrackerTotalRows(result.totalRows);
          setTrackerTotalPages(result.totalPages);
        }
      } catch (caughtError) {
        if (!isCancelled) {
          setError(
            caughtError instanceof Error
              ? caughtError.message
              : "Tracker data could not be loaded.",
          );
        }
      } finally {
        if (!isCancelled) {
          setIsTrackerLoading(false);
        }
      }
    }

    void loadTrackerPage();

    return () => {
      isCancelled = true;
    };
  }, [trackerQuery,humanReviewRevision]);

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

  async function handleCreate(
    input: ApplicationInput,
  ): Promise<Application> {
    const application =
      await createApplication(input);

    setMessage(
      `${application.positionTitle} application was added.`,
    );
    setCreatingForJobId(null);

    await Promise.all([
      loadApplications(),
      loadJobs(),
      loadTracker(trackerQuery),
    ]);

    return application;
  }

  async function handleApplicationUpdate(
    input: ApplicationInput,
  ): Promise<Application> {
    if (editingRecord?.applicationId == null) {
      throw new Error(
        "No application has been selected for editing.",
      );
    }

    const application = await updateApplication(
      editingRecord.applicationId,
      input,
    );

    await Promise.all([
      loadApplications(),
      loadTracker(trackerQuery),
    ]);

    setEditingRecord(await getApplicationTrackerRow(editingRecord.jobOpportunityId));
    return application;
  }

  async function handleMarkApplied(applicationDate: string,notes?:string) {
    if (manualSubmissionRow?.applicationId == null) {
      throw new Error("No application has been selected.");
    }
    if(notes)await markApplicationApplied(manualSubmissionRow.applicationId, applicationDate,notes);else await markApplicationApplied(manualSubmissionRow.applicationId, applicationDate);
    const refreshedRow = await getApplicationTrackerRow(manualSubmissionRow.jobOpportunityId);
    setTrackerRows((current) => current.map((row) =>
      row.jobOpportunityId === refreshedRow.jobOpportunityId ? refreshedRow : row));
    if (editingRecord?.jobOpportunityId === refreshedRow.jobOpportunityId) {
      setEditingRecord(refreshedRow);
    }
    setManualSubmissionRow(null);
    setMessage(`${refreshedRow.positionTitle} was marked Applied.`);
    await Promise.all([loadApplications(), loadTracker(trackerQuery)]);
  }

  async function handleJobUpdate(
    input: JobOpportunityInput,
  ): Promise<JobOpportunity> {
    if (!editingRecord) {
      throw new Error("No tracker record has been selected for editing.");
    }

    const job = await updateJob(editingRecord.jobOpportunityId, input);
    if(input.applicationUrl&&activeBatch?.state==="PAUSED"&&!activeBatch.pauseRequested&&activeBatch.items.some(item=>item.applicationId===editingRecord.applicationId&&item.resultCode==="APPLICATION_URL_REQUIRED")){setActiveBatch(await batchAction(activeBatch.id,"resume",false));setMessage("Application link saved. CareerOS resumed the existing batch preparation checkpoint.");}
    await Promise.all([
      loadJobs(),
      loadCompanies(),
      loadTracker(trackerQuery),
    ]);
    setEditingRecord(await getApplicationTrackerRow(editingRecord.jobOpportunityId));
    return job;
  }

  async function handleDelete(row: ApplicationTrackerRow, alreadyConfirmed=false) {

    const confirmed = alreadyConfirmed || window.confirm(
      `Remove ${row.positionTitle} from active tracking? Its job, company, documents and application history will be retained.`,
    );

    if (!confirmed) {
      return;
    }

    setDeletingId(row.applicationId??-row.jobOpportunityId);
    setError("");
    setMessage("");

    try {
      if(row.applicationId!==null)await deleteApplication(row.applicationId);else await removeTrackedJob(row.jobOpportunityId);
      setTrackerRows(current=>current.filter(entry=>entry.jobOpportunityId!==row.jobOpportunityId));
      setSelectedBatchIds(current=>new Set([...current].filter(id=>id!==row.applicationId)));

      if (
        editingRecord?.jobOpportunityId === row.jobOpportunityId
      ) {
        setEditingRecord(null);
      }

      setMessage(
        `${row.positionTitle} was removed from active tracking. Its history is retained.`,
      );

      await Promise.all([
        loadApplications(),
        loadJobs(),
        loadTracker(trackerQuery),
      ]);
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

  const recoveredApplication=useRef<number|null>(null);
  useEffect(()=>{
    const id=Number(new URLSearchParams(location.search).get("reviewApplication"));
    const visible=trackerRows.find(value=>value.applicationId===id);
    const application=applications.find(value=>value.id===id);
    if(!Number.isSafeInteger(id)||id<=0||!visible&&!application||recoveredApplication.current===id)return;
    recoveredApplication.current=id;
    void (visible?Promise.resolve(visible):getApplicationTrackerRow(application!.jobOpportunityId)).then(row=>{
      if(recoveredApplication.current!==id)return;
      setEditingRecord(row);setCreatingForJobId(null);setIsImportOpen(false);setMessage("");setError("");setEditorFocus(undefined);
      window.requestAnimationFrame(()=>document.getElementById("tracker-record-editor-heading")?.scrollIntoView?.({block:"start"}));
    }).catch(()=>setError("CareerOS could not open this application's recovery step. Reopen its recovery link to try again."));
  },[location.search,trackerRows,applications]);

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
    setMessage("");
    setError("");
    setEditorFocus(undefined);

    window.scrollTo({
      top: 0,
      behavior: "smooth",
    });
  }

  async function handleExport(
    mode: "CURRENT_VIEW" | "ALL",
    format: "csv" | "xlsx",
  ) {
    if (exporting) {
      return;
    }

    const operation = `${mode}-${format}`;
    setExporting(operation);
    setExportError("");
    try {
      const download = await (format === "xlsx"
        ? exportApplicationTrackerXlsx
        : exportApplicationTrackerCsv)(
        mode,
        mode === "CURRENT_VIEW" ? trackerQuery : {},
      );
      const url = URL.createObjectURL(download.blob);
      const link = document.createElement("a");
      link.href = url;
      link.download = download.filename ?? `careeros-applications.${format}`;
      link.click();
      URL.revokeObjectURL(url);
    } catch (caughtError) {
      setExportError(
        caughtError instanceof Error
          ? caughtError.message
          : "Applications could not be exported.",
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
          Track application status, follow-ups, recruiter
          information, résumé strategy, and interview progress.
        </p>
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
            {exporting === "CURRENT_VIEW-csv"
              ? "Exporting…"
              : "Current View (.csv)"}
          </button>{" "}
          <button
            type="button"
            disabled={exporting !== null}
            onClick={() => handleExport("ALL", "csv")}
          >
            {exporting === "ALL-csv"
              ? "Exporting…"
              : "All Applications (.csv)"}
          </button>
          {" "}
          <button
            type="button"
            disabled={exporting !== null}
            onClick={() => handleExport("CURRENT_VIEW", "xlsx")}
          >
            {exporting === "CURRENT_VIEW-xlsx"
              ? "Exporting…"
              : "Current View (.xlsx)"}
          </button>{" "}
          <button
            type="button"
            disabled={exporting !== null}
            onClick={() => handleExport("ALL", "xlsx")}
          >
            {exporting === "ALL-xlsx"
              ? "Exporting…"
              : "All Applications (.xlsx)"}
          </button>
        </div>
        {exportError && <p role="alert">{exportError}</p>}
      </header>

      <AddJobByUrl onSaved={()=>Promise.all([loadTracker(trackerQuery),loadApplications(),loadJobs(),loadCompanies()]).then(()=>undefined)} onOpen={async jobId=>{setEditingRecord(await getApplicationTrackerRow(jobId));setCreatingForJobId(null);}}/>
      {isImportOpen && (
        <ImportJobsPanel
          onClose={() => setIsImportOpen(false)}
          onImportComplete={() => Promise.all([
            loadTracker(trackerQuery),
            loadApplications(),
            loadJobs(),
            loadCompanies(),
          ]).then(() => undefined)}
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
          onRefresh={async()=>{const next=await getApplicationTrackerRow(editingRecord.jobOpportunityId);setEditingRecord(next);setTrackerRows(current=>current.map(row=>row.jobOpportunityId===next.jobOpportunityId?next:row));}}
          onReview={kind=>openNeedsYou(editingRecord.applicationId!,kind,editingRecord.jobOpportunityId)}
          onRemove={confirmed=>void handleDelete(editingRecord,confirmed)}
          onClose={() => {
            setEditingRecord(null);
            setEditorFocus(undefined);
          }}
          initialFocus={editorFocus}
          resumeMaterials={resumeMaterials}
        />
      ) : (
        <ApplicationForm
          key={`create-application-${creatingForJobId ?? "new"}`}
          heading="Add application"
          submitLabel="Add application"
          jobs={availableJobs}
          resumeMaterials={resumeMaterials}
          initialValues={{
            ...emptyApplicationInput,
            jobOpportunityId: creatingForJobId,
            resumeMaterialId: resumeMaterials.find(material=>material.profileDefault&&material.active)?.id??null,
          }}
          onSubmit={handleCreate}
          initialFocusField={
            creatingForJobId === null ? undefined : "jobOpportunityId"
          }
        />
      )}

      {handoffMessage && <p role="alert">{handoffMessage}</p>}

      {message && (
        <p
          className="status-message"
          role="status"
        >
          {message}
        </p>
      )}

      {queueOpen&&!editingRecord&&<NeedsYouQueue onReview={(id,kind,jobId)=>void openNeedsYou(id,kind,jobId)} onClose={()=>{setQueueOpen(false);setHumanReviewRevision(v=>v+1);}}/>}

      {jobs.length === 0 && !isLoading && (
        <p>
          Add a job before creating an application.
        </p>
      )}

      <section
        className="tracker-controls"
        aria-labelledby="tracker-controls-heading"
      >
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

          <label className="checkbox-field"><input type="checkbox" checked={needsMe} onChange={event=>{setNeedsMe(event.target.checked);resetPage();}}/>Needs You</label>

          <label>
            Sort by
            <select
              value={sortField}
              onChange={(event) => {
                setSortField(
                  event.target.value as ApplicationTrackerSort,
                );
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
                setSortDirection(
                  event.target.value as "asc" | "desc",
                );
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
        {!editingRecord&&batchSelectionKey&&batchPreview?.key===batchSelectionKey&&Boolean(batchPreview.preview.resumes?.length)&&
          <ul aria-label="Batch résumé choices">{batchPreview.preview.resumes?.map(resume=>
            <li key={resume.applicationId}>{resume.position && <strong>{resume.position} · </strong>}
              {resume.proposed ? "Proposed résumé: " : "Selected résumé: "}{resume.filename}
            </li>)}</ul>}
        {!editingRecord&&batchSelectionKey&&batchPreview?.key===batchSelectionKey&&Boolean(batchPreview.preview.issues?.length)&&
          <ul aria-label="Selected applications needing attention">{batchPreview.preview.issues?.map(issue=>
            <li key={issue.applicationId}><strong>{issue.position??"Application"}</strong><ul>{issue.reasons.map(reason=><li key={reason}>{reason}</li>)}</ul></li>
          )}</ul>}
        {!editingRecord&&<CompactBatchControl batch={activeBatch} batches={batches} onSelect={setActiveBatch} onAction={action=>void controlBatch(action)} onQueue={()=>{setQueueOpen(true);window.requestAnimationFrame(()=>{const heading=document.getElementById("needs-you-queue-heading");heading?.focus();heading?.scrollIntoView({block:"start"});});}} onStart={()=>void startBatch()} startDisabled={!selectedForBatch.length||batchBusy} selected={selectedForBatch.length}/>}
        {!editingRecord&&activeBatch?.items.filter(item=>item.state==="FAILED"||item.state==="BLOCKED"||item.resultCode==="APPLICATION_URL_REQUIRED"||item.resultCode==="JOB_CLOSED").map(item=>{
          const application=applications.find(value=>value.id===item.applicationId);
          const job=jobs.find(value=>value.id===application?.jobOpportunityId);
          const closed=item.resultCode==="JOB_CLOSED";
          const missingContext=item.nextBoundary?.kind==="JOB_CONTEXT_CAPTURE";
          const missingLink=item.resultCode==="APPLICATION_URL_REQUIRED"||item.safeReason==="A valid application URL is required to initialize preparation";
          const reason=item.safeReason??"Preparation stopped. Review this attempt before repeating any employer action.";
          const discoveryIssue=/APPLICATION_FORM_NOT_FOUND|APPLICATION_SEARCH_RESULTS|DESTINATION_RESTRICTED/.test(reason);
          const inspectionIssue=/OBSERVATION_INTERNAL_ERROR|NAVIGATION_FAILED|NAVIGATION_TIMEOUT|BROWSER_DISCONNECTED/.test(reason);
          const currentAction=trackerRows.find(row=>row.applicationId===item.applicationId)?.nextBoundary?.action;
          const materialIssue=currentAction?.kind==='EDIT_MATERIALS';
          const applicantReason=materialIssue?currentAction.reason:discoveryIssue?"CareerOS could not locate a verified application form from this link.":inspectionIssue?"CareerOS could not inspect the application page.":reason;
          return <article key={item.id} aria-label="Application issue"><h3>{application?.companyName??"Employer"} — {application?.positionTitle??"Application"}</h3><p>{missingContext?"CareerOS needs the job description to continue. Open this application to retrieve it from the employer posting.":missingLink?"Preparation could not begin because no valid application link was saved. No employer interaction occurred.":closed?"This role is closed and will not be processed. Its application history is preserved.":applicantReason}</p>{(discoveryIssue||inspectionIssue||materialIssue)&&<details><summary>Technical details</summary><p>{reason}</p></details>}{!missingLink&&!closed&&!missingContext&&!["PROVIDER_SUBMISSION_UNSUPPORTED","PROVIDER_IDENTITY_UNKNOWN","MATERIAL_SCOPE_EMPTY","PREPARATION_RECONCILIATION_REQUIRED"].includes(item.resultCode??"")&&<p>Review the saved outcome before another employer interaction.</p>}<button onClick={()=>void (async()=>{try{if(!job)throw new Error("The saved job is unavailable. Refresh the tracker.");const row=await getApplicationTrackerRow(job.id);if(closed){await handleDelete(row);return;}handleEdit(row);if(row.nextBoundary?.action?.kind==="EDIT_MATERIALS")setEditorFocus("RESUME_SELECTION");window.requestAnimationFrame(()=>{
            const target=discoveryIssue||missingLink
              ? document.querySelector<HTMLInputElement>('input[name="applicationUrl"]')
              : document.getElementById("tracker-record-editor-heading");
            target?.focus();target?.scrollIntoView({block:"start"});
          });}catch(error){setError(error instanceof Error?error.message:"Could not open saved application");}})()}>{materialIssue?"Resolve Résumé Selection":closed?"Remove from Active Applications":missingLink?"Fix Application Link":missingContext?"Review Job Details":discoveryIssue?"Review Application Link":"Review Application Issue"}</button>{job?.applicationUrl&&/^https?:\/\//.test(job.applicationUrl)&&<a href={job.applicationUrl} target="_blank" rel="noopener noreferrer">Open Job Listing</a>}</article>;
        })}

      </section>



      {(isLoading || isTrackerLoading) && (
        <p>Loading applications...</p>
      )}

      {error && <p role="alert">{error}</p>}

      {!isLoading && !isTrackerLoading && !error &&
        trackerRows.length === 0 && hasActiveCriteria && (
          <section aria-label="Filtered tracker results">
            <p>No records match the current filters.</p>
            <button type="button" onClick={clearFilters}>
              Clear filters
            </button>
          </section>
        )}

      {!isLoading && !isTrackerLoading && !error &&
        !(trackerRows.length === 0 && hasActiveCriteria) && (
        <ApplicationList
          rows={trackerRows}
          busyApplicationIds={busyApplicationIds}
          deletingId={deletingId}
          onEdit={handleEdit}
          onDelete={handleDelete}
          onAddApplication={handleAddApplication}
          onMarkApplied={setManualSubmissionRow}
          onHumanReview={row=>void openNeedsYou(row.applicationId!,row.nextBoundary?.kind,row.jobOpportunityId)}
          selectedIds={selectedBatchIds}
          onSelectionChange={setSelectedBatchIds}
        />
      )}

      {manualSubmissionRow && <ManualSubmissionDialog
        row={manualSubmissionRow}
        onCancel={() => setManualSubmissionRow(null)}
        onConfirm={handleMarkApplied}
      />}

      {!isLoading && !isTrackerLoading && !error &&
        trackerTotalRows > 0 && (
          <nav
            className="tracker-pagination"
            aria-label="Tracker pagination"
          >
            <button
              type="button"
              disabled={trackerPage === 0}
              onClick={() =>
                setTrackerPage((current) => Math.max(0, current - 1))
              }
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
              onClick={() =>
                setTrackerPage((current) => current + 1)
              }
            >
              Next
            </button>
          </nav>
        )}
    </main>
  );
}
