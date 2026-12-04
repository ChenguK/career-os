import {
  render as testingLibraryRender,
  screen,
  waitFor,
} from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { MemoryRouter } from "react-router-dom";
import type { ReactElement } from "react";

import ApplicationsPage from "./ApplicationsPage";
import {
  deleteApplication,
  getApplicationTracker,
  getApplicationTrackerRow,
  exportApplicationTrackerCsv,
  exportApplicationTrackerXlsx,
  getApplications,
  getHumanReviewTasks,
  persistCsvImport,
  previewCsvImport,
  updateApplication,
} from "../api/applicationsApi";
import { getJobs } from "../../jobs/api/jobsApi";
import { updateJob } from "../../jobs/api/jobsApi";
import { getCompanies } from "../../companies/api/companiesApi";
import type { Application } from "../types/application";
import type { ApplicationTrackerRow } from "../types/applicationTracker";
import type { JobOpportunity } from "../../jobs/types/job";
import {batchAction,createApplicationBatch,getApplicationBatch,getApplicationBatches,previewApplicationBatch} from "../api/applicationBatchesApi";

vi.mock("../api/applicationsApi", () => ({
  createApplication: vi.fn(),
  deleteApplication: vi.fn(),
  exportApplicationTrackerCsv: vi.fn(),
  exportApplicationTrackerXlsx: vi.fn(),
  getApplicationTracker: vi.fn(),
  getApplicationTrackerRow: vi.fn(),
  getApplications: vi.fn(),
  getHumanReviewTasks: vi.fn().mockResolvedValue([]),
  getCoverLetterSelection: vi.fn().mockResolvedValue({selected:false}),
  continueJobContext: vi.fn(),
  getNeedsYouPacket: vi.fn().mockResolvedValue({items:[],coverLetter:null}),
  getApplicationExecutionOperation: vi.fn().mockResolvedValue(null),
  getProviderUploadOperation: vi.fn().mockResolvedValue(null),
  getActiveSupervisedBrowserSession: vi.fn().mockResolvedValue(null),
  getApplicationStatusHistory: vi.fn().mockResolvedValue([]),
  getApplicationAutomation: vi.fn().mockResolvedValue({
    id: 1, applicationId: 1, state: "NOT_APPROVED",
    submissionMode: "PREPARE_ONLY", atsType: "UNKNOWN",
    unresolvedRequiredCount: 0, needsReviewCount: 0, blockerCount: 0,
    blockReason: null, approvedForPrepAt: null, readyForReviewAt: null,
    approvedToSubmitAt: null, updatedAt: "2026-08-18T12:00:00Z",
  }),
  automationAction: vi.fn(),
  setApplicationAtsType: vi.fn(),
  getApplicationPreparation: vi.fn().mockResolvedValue({ capability: "SESSION_ONLY", session: null }),
  getApplicationPreparationEvents: vi.fn().mockResolvedValue([]),
  preparationAction: vi.fn(),
  getApplicationLock: vi.fn().mockResolvedValue({id:1,applicationId:101,lockState:"NOT_SUBMITTED",changedAt:"2026-08-18T12:00:00Z",reason:null,createdAt:"2026-08-18T12:00:00Z",updatedAt:"2026-08-18T12:00:00Z"}),
  getApplicationLockHistory: vi.fn().mockResolvedValue([]),
  applicationLockAction: vi.fn(),
  persistCsvImport: vi.fn(),
  previewCsvImport: vi.fn(),
  updateApplication: vi.fn(),
  markApplicationApplied: vi.fn(),
}));

vi.mock("../../jobs/api/jobsApi", () => ({
  getJobs: vi.fn(),
  updateJob: vi.fn(),
}));

vi.mock("../../companies/api/companiesApi", () => ({
  getCompanies: vi.fn(),
}));
vi.mock("../api/applicationBatchesApi",()=>({previewApplicationBatch:vi.fn(),createApplicationBatch:vi.fn(),getApplicationBatches:vi.fn(),getApplicationBatch:vi.fn(),batchAction:vi.fn()}));

const job: JobOpportunity = {
  id: 1,
  companyId: 1,
  companyName: "GitHub",
  positionTitle: "Platform Engineer",
  department: "Engineering",
  location: "New York, NY",
  remoteType: "HYBRID",
  employmentType: "Full-time",
  salaryMin: 100000,
  salaryMax: 130000,
  salaryCurrency: "USD",
  salaryNotes: null,
  applicationUrl: "https://example.com/jobs/1",
  source: "Company site",
  datePosted: "2026-08-01",
  closingDate: null,
  priority: 1,
  matchScore: 9,
  jobDescription: null,
  notes: "Job notes",
  createdAt: "2026-08-01T10:00:00Z",
  updatedAt: "2026-08-01T10:00:00Z",
};

const jobWithoutApplication: JobOpportunity = {
  ...job,
  id: 2,
  companyId: null,
  companyName: null,
  positionTitle: "Operations Engineer",
};

const application: Application = {
  id: 101,
  jobOpportunityId: 1,
  positionTitle: "Platform Engineer",
  companyId: 1,
  companyName: "GitHub",
  status: "APPLIED",
  resumeVersion: "Software Engineering",
  coverLetterNeeded: true,
  portfolioLink: null,
  githubLink: null,
  projectsToHighlight: null,
  skillsToEmphasize: null,
  interviewTopics: null,
  recruiterName: null,
  recruiterEmail: null,
  applicationDate: "2026-08-07",
  followUpDate: null,
  phoneScreenAt: null,
  interviewOneAt: null,
  interviewTwoAt: null,
  offerAt: null,
  rejectedAt: null,
  notes: "Application notes",
  createdAt: "2026-08-07T10:00:00Z",
  updatedAt: "2026-08-07T10:00:00Z",
};

function render(ui: ReactElement) {
  return testingLibraryRender(
    <MemoryRouter initialEntries={["/applications"]}>
      {ui}
    </MemoryRouter>,
  );
}

function renderHandoff(state: unknown) {
  return testingLibraryRender(
    <MemoryRouter initialEntries={[{
      pathname: "/applications",
      state,
    }]}>
      <ApplicationsPage />
    </MemoryRouter>,
  );
}

function trackerRow(
  sourceJob: JobOpportunity,
  sourceApplication: Application | null,
): ApplicationTrackerRow {
  return {
    jobOpportunityId: sourceJob.id,
    companyId: sourceJob.companyId,
    companyName: sourceJob.companyName,
    positionTitle: sourceJob.positionTitle,
    department: sourceJob.department,
    location: sourceJob.location,
    remoteType: sourceJob.remoteType,
    employmentType: sourceJob.employmentType,
    salaryMin: sourceJob.salaryMin,
    salaryMax: sourceJob.salaryMax,
    salaryCurrency: sourceJob.salaryCurrency,
    salaryNotes: sourceJob.salaryNotes,
    applicationUrl: sourceJob.applicationUrl,
    source: sourceJob.source,
    datePosted: sourceJob.datePosted,
    closingDate: sourceJob.closingDate,
    priority: sourceJob.priority,
    matchScore: sourceJob.matchScore,
    jobDescription: sourceJob.jobDescription,
    jobNotes: sourceJob.notes,
    jobCreatedAt: sourceJob.createdAt,
    jobUpdatedAt: sourceJob.updatedAt,
    applicationId: sourceApplication?.id ?? null,
    status: sourceApplication?.status ?? null,
    resumeVersion: sourceApplication?.resumeVersion ?? null,
    coverLetterNeeded:
      sourceApplication?.coverLetterNeeded ?? null,
    portfolioLink: sourceApplication?.portfolioLink ?? null,
    githubLink: sourceApplication?.githubLink ?? null,
    projectsToHighlight:
      sourceApplication?.projectsToHighlight ?? null,
    skillsToEmphasize:
      sourceApplication?.skillsToEmphasize ?? null,
    interviewTopics: sourceApplication?.interviewTopics ?? null,
    recruiterName: sourceApplication?.recruiterName ?? null,
    recruiterEmail: sourceApplication?.recruiterEmail ?? null,
    applicationDate: sourceApplication?.applicationDate ?? null,
    followUpDate: sourceApplication?.followUpDate ?? null,
    phoneScreenAt: sourceApplication?.phoneScreenAt ?? null,
    interviewOneAt: sourceApplication?.interviewOneAt ?? null,
    interviewTwoAt: sourceApplication?.interviewTwoAt ?? null,
    offerAt: sourceApplication?.offerAt ?? null,
    rejectedAt: sourceApplication?.rejectedAt ?? null,
    applicationNotes: sourceApplication?.notes ?? null,
    applicationCreatedAt: sourceApplication?.createdAt ?? null,
    applicationUpdatedAt: sourceApplication?.updatedAt ?? null,
  };
}

describe("ApplicationsPage", () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(getApplications).mockResolvedValue([application]);
    vi.mocked(getHumanReviewTasks).mockResolvedValue([]);
    vi.mocked(getJobs).mockResolvedValue([
      job,
      jobWithoutApplication,
    ]);
    vi.mocked(getCompanies).mockResolvedValue([{
      id: 1,
      name: "GitHub",
      websiteUrl: null,
      careersUrl: null,
      industry: null,
      companyType: null,
      mission: null,
      products: null,
      techStack: null,
      remotePolicy: null,
      salaryNotes: null,
      generalNotes: null,
      dreamCompany: false,
      createdAt: "2026-08-01T10:00:00Z",
      updatedAt: "2026-08-01T10:00:00Z",
    }]);
    vi.mocked(updateJob).mockResolvedValue(job);
    vi.mocked(updateApplication).mockResolvedValue(application);
    vi.mocked(previewApplicationBatch).mockResolvedValue({selected:1,eligible:1,alreadyApplied:0,blockedBeforeProvider:0,likelyHumanReview:0});
    const batch={id:4,state:"CREATED" as const,humanAvailabilityMode:"ASK_EACH_TIME" as const,pauseRequested:false,preview:{selected:1,eligible:1,alreadyApplied:0,blockedBeforeProvider:0,likelyHumanReview:0},progress:{total:1,queued:1,running:0,waitingForHuman:0,readyForSubmission:0,completed:0,submitted:0,skipped:0,blocked:0,failed:0,processed:0},items:[{id:5,applicationId:101,queueOrder:1,state:"QUEUED",compactReason:null,resultCode:null,safeReason:null}]};
    vi.mocked(createApplicationBatch).mockResolvedValue(batch);
    vi.mocked(batchAction).mockResolvedValue({...batch,state:"RUNNING"});
    vi.mocked(getApplicationBatches).mockResolvedValue([]);
    vi.mocked(getApplicationBatch).mockResolvedValue(batch);
    vi.mocked(getApplicationTracker).mockResolvedValue({
      content: [
        trackerRow(job, application),
        trackerRow(jobWithoutApplication, null),
      ],
      page: 0,
      size: 25,
      totalRows: 2,
      totalPages: 1,
    });
    vi.mocked(getApplicationTrackerRow).mockResolvedValue(
      trackerRow(job, application),
    );
    vi.stubGlobal("scrollTo", vi.fn());
    vi.mocked(exportApplicationTrackerCsv).mockResolvedValue({
      blob: new Blob(["csv"]),
      filename: "applications.csv",
    });
    vi.mocked(exportApplicationTrackerXlsx).mockResolvedValue({
      blob: new Blob(["xlsx"]),
      filename: "applications.xlsx",
    });
    vi.stubGlobal("URL", {
      ...URL,
      createObjectURL: vi.fn(() => "blob:test"),
      revokeObjectURL: vi.fn(),
    });
    vi.spyOn(HTMLAnchorElement.prototype, "click")
      .mockImplementation(() => undefined);
  });

  it("dashboard URL enables Needs You and the filter clears without losing search",async()=>{
    testingLibraryRender(<MemoryRouter initialEntries={["/applications?needsYou=true"]}><ApplicationsPage/></MemoryRouter>);
    const filter=await screen.findByRole("checkbox",{name:"Needs You"});expect(filter).toBeChecked();
    await waitFor(()=>expect(getApplicationTracker).toHaveBeenCalledWith(expect.objectContaining({needsMe:true})));
    await userEvent.click(filter);expect(filter).not.toBeChecked();await waitFor(()=>expect(getApplicationTracker).toHaveBeenLastCalledWith(expect.objectContaining({needsMe:false})));
  });
  it("confirmed removal refreshes the whole tracker entry while explaining retained history",async()=>{
    const confirm=vi.spyOn(window,"confirm").mockReturnValue(false);try{render(<ApplicationsPage/>);const button=await screen.findByRole("button",{name:"Delete application for Platform Engineer"});await userEvent.click(button);expect(deleteApplication).not.toHaveBeenCalled();confirm.mockReturnValue(true);vi.mocked(deleteApplication).mockResolvedValue(undefined);vi.mocked(getApplicationTracker).mockResolvedValue({content:[],page:0,size:25,totalRows:0,totalPages:0});await userEvent.click(button);await waitFor(()=>expect(deleteApplication).toHaveBeenCalledWith(101));expect(confirm).toHaveBeenLastCalledWith(expect.stringContaining("history will be retained"));expect(await screen.findByText("No tracked jobs found.")).toBeVisible();}finally{confirm.mockRestore();}
  });
  it("distinguishes selected and proposed résumés in preview without starting a batch",async()=>{
    vi.mocked(previewApplicationBatch).mockResolvedValue({
      selected:1,eligible:1,alreadyApplied:0,blockedBeforeProvider:0,likelyHumanReview:0,
      resumes:[
        {applicationId:101,position:"Platform Engineer",filename:"selected.pdf",proposed:false},
        {applicationId:102,position:"Web Engineer",filename:"match.pdf",proposed:true},
      ],
    });
    const user=userEvent.setup();
    render(<ApplicationsPage/>);
    await user.click(await screen.findByLabelText("Select Platform Engineer for batch"));
    const choices=await screen.findByRole("list",{name:"Batch résumé choices"});
    expect(choices).toHaveTextContent("Selected résumé: selected.pdf");
    expect(choices).toHaveTextContent("Proposed résumé: match.pdf");
    expect(createApplicationBatch).not.toHaveBeenCalled();
  });
  it("opens recovery for an application outside the current tracker page",async()=>{
    vi.mocked(getApplicationTracker).mockResolvedValue({content:[],page:0,size:25,totalRows:0,totalPages:0});
    testingLibraryRender(<MemoryRouter initialEntries={["/applications?reviewApplication=101"]}><ApplicationsPage/></MemoryRouter>);
    expect(await screen.findByRole("button",{name:"Close editor"})).toBeVisible();
    expect(getApplicationTrackerRow).toHaveBeenCalledWith(application.jobOpportunityId);
    expect(createApplicationBatch).not.toHaveBeenCalled();
  });
  it("opens the existing editor once from the lost-browser recovery link",async()=>{
    testingLibraryRender(<MemoryRouter initialEntries={["/applications?reviewApplication=101"]}><ApplicationsPage/></MemoryRouter>);
    expect(await screen.findByRole("button",{name:"Close editor"})).toBeVisible();
    expect(screen.getByRole("heading",{name:"Job Details"})).toBeVisible();
    expect(createApplicationBatch).not.toHaveBeenCalled();
  });
  it("starts selected applications with one scoped action and shows compact progress",async()=>{const user=userEvent.setup();const open=vi.spyOn(window,"open").mockReturnValue({} as Window);render(<ApplicationsPage/>);await screen.findByRole("table");await user.click(screen.getByLabelText("Select Platform Engineer for batch"));await user.click(screen.getByRole("button",{name:"Start Application Batch (1)"}));expect(screen.queryByRole("dialog")).toBeNull();await waitFor(()=>expect(screen.getByLabelText("Batch control")).toHaveTextContent("Batch 4"));expect(screen.queryByRole("heading",{name:"Application Batch"})).toBeNull();expect(createApplicationBatch).toHaveBeenCalledWith([101]);expect(batchAction).toHaveBeenCalledWith(4,"start");expect(open).not.toHaveBeenCalled();});
  it("opens current execution consent when a cancelled legacy task has been superseded",async()=>{
    vi.mocked(getHumanReviewTasks).mockResolvedValue([]);
    vi.mocked(getApplicationTracker).mockResolvedValue({content:[{...trackerRow(job,{...application,status:"SAVED",applicationDate:null}),nextBoundary:{kind:"PREPARATION_AUTHORITY",owner:"USER",actionableUserWork:true,compactStatus:"Needs You: Start application",controllerType:"PREPARATION_APPROVAL",batchPolicy:"PAUSE",resultCode:"PREPARATION_APPROVAL_REQUIRED"}}],page:0,size:25,totalRows:1,totalPages:1});
    const open=vi.spyOn(window,"open").mockReturnValue({} as Window);render(<ApplicationsPage/>);await userEvent.click(await screen.findByRole("button",{name:"Needs You"}));expect(open).toHaveBeenCalledWith("/human-review-controller?applicationId=101&activity=preparation","careeros-human-review","popup,width=420,height=680");expect(createApplicationBatch).not.toHaveBeenCalled();
  });
  it("opens eligibility decisions in the existing editor without a companion browser",async()=>{
    const row={...trackerRow(job,{...application,status:"SAVED",applicationDate:null}),nextBoundary:{kind:"ELIGIBILITY",owner:"USER",actionableUserWork:true,compactStatus:"Not a match — Review required",controllerType:"JOB_EDITOR",batchPolicy:"PAUSE",resultCode:"JOB_ELIGIBILITY_CONFLICT"}};
    vi.mocked(getApplicationTracker).mockResolvedValue({content:[row],page:0,size:25,totalRows:1,totalPages:1});vi.mocked(getApplicationTrackerRow).mockResolvedValue(row);
    const previous=HTMLElement.prototype.scrollIntoView,scroll=vi.fn();HTMLElement.prototype.scrollIntoView=scroll;
    try{const open=vi.spyOn(window,"open").mockReturnValue({} as Window);render(<ApplicationsPage/>);await userEvent.click(await screen.findByRole("button",{name:"Not a match"}));expect(await screen.findByRole("button",{name:"Close editor"})).toBeVisible();await waitFor(()=>expect(scroll).toHaveBeenCalled());expect(open).not.toHaveBeenCalled();}finally{HTMLElement.prototype.scrollIntoView=previous;}
  });
  it("shows a discovered CAPTCHA without opening until the user clicks",async()=>{const task={id:410,applicationId:101,batchId:null,category:"COMPLETE_HUMAN_CHALLENGE",taskKind:"CAPTCHA" as const,compactStatus:"CAPTCHA" as const,explanation:"Complete CAPTCHA",state:"IN_PROGRESS" as const,externalControlId:null,preparationSessionId:4813};vi.mocked(getHumanReviewTasks).mockResolvedValue([task]);vi.mocked(getApplicationTracker).mockResolvedValue({content:[{...trackerRow(job,{...application,status:"SAVED",applicationDate:null}),pendingHumanReviewCount:1,humanReviewStatus:"CAPTCHA",humanReviewDetail:"Complete CAPTCHA",nextBoundary:{kind:"CAPTCHA",owner:"USER",actionableUserWork:true,compactStatus:"Needs You: CAPTCHA",controllerType:"CAPTCHA",batchPolicy:"PAUSE",resultCode:"CAPTCHA_REQUIRED"}}],page:0,size:25,totalRows:1,totalPages:1});const open=vi.spyOn(window,"open").mockReturnValue({} as Window);render(<ApplicationsPage/>);expect(await screen.findByRole("button",{name:"Needs You"})).toBeVisible();expect(open).not.toHaveBeenCalled();await userEvent.click(screen.getByRole("button",{name:"Needs You"}));expect(open).toHaveBeenCalledTimes(1);expect(open).toHaveBeenCalledWith("/human-review-controller?applicationId=101&taskId=410","careeros-human-review","popup,width=420,height=680");});
  it("opens the newest live CAPTCHA when historical recovery work is still unresolved",async()=>{const historical={id:410,applicationId:101,batchId:null,category:"COMPLETE_HUMAN_CHALLENGE",taskKind:"CAPTCHA" as const,compactStatus:"CAPTCHA" as const,explanation:"Historical CAPTCHA",state:"IN_PROGRESS" as const,externalControlId:null,preparationSessionId:4813};const current={...historical,id:531,state:"PENDING" as const,explanation:"Current CAPTCHA"};vi.mocked(getHumanReviewTasks).mockResolvedValue([historical,current]);vi.mocked(getApplicationTracker).mockResolvedValue({content:[{...trackerRow(job,{...application,status:"SAVED",applicationDate:null}),pendingHumanReviewCount:2,humanReviewStatus:"CAPTCHA",humanReviewDetail:"Current CAPTCHA",nextBoundary:{kind:"CAPTCHA",owner:"USER",actionableUserWork:true,compactStatus:"Needs You: CAPTCHA",controllerType:"CAPTCHA",batchPolicy:"PAUSE",resultCode:"CAPTCHA_REQUIRED"}}],page:0,size:25,totalRows:1,totalPages:1});const open=vi.spyOn(window,"open").mockReturnValue({} as Window);render(<ApplicationsPage/>);await userEvent.click(await screen.findByRole("button",{name:"Needs You"}));expect(open).toHaveBeenCalledWith("/human-review-controller?applicationId=101&taskId=531","careeros-human-review","popup,width=420,height=680");});

  it("discovers an existing production batch and visibly asks for the current task",async()=>{
    const waiting={id:1,state:"PAUSED" as const,humanAvailabilityMode:"ASK_EACH_TIME" as const,pauseRequested:false,preview:{selected:1,eligible:1,alreadyApplied:0,blockedBeforeProvider:0,likelyHumanReview:1},progress:{total:1,queued:0,running:0,waitingForHuman:1,readyForSubmission:0,completed:0,submitted:0,skipped:0,blocked:0,failed:0,processed:1},items:[{id:9,applicationId:101,queueOrder:1,state:"WAITING_FOR_HUMAN",compactReason:"REVIEW" as const,resultCode:"FINAL_REVIEW_REQUIRED",safeReason:"Prepared application requires human review"}]};
    const older={...waiting,id:0,items:[{...waiting.items[0],id:8,state:"QUEUED" as const,compactReason:null,resultCode:null,safeReason:null}],progress:{...waiting.progress,queued:1,waitingForHuman:0,processed:0}};
    vi.mocked(getApplicationBatches).mockResolvedValue([waiting,older]);
    vi.mocked(getApplicationBatch).mockResolvedValue(waiting);
    render(<ApplicationsPage/>);
    expect(await screen.findByRole("button",{name:"Review Needs You queue"})).toBeVisible();
    expect(screen.queryByRole("heading",{name:"Are you there and available to review this application?"})).not.toBeInTheDocument();
  });

  it("exports current criteria without changing tracker controls", async () => {
    const user = userEvent.setup();
    render(<ApplicationsPage />);
    await screen.findByRole("table");
    await user.type(screen.getByRole("searchbox"), "platform");
    await user.selectOptions(screen.getByLabelText("Status filter"), "APPLIED");
    await user.selectOptions(screen.getByLabelText("Sort by"), "company");
    await user.selectOptions(screen.getByLabelText("Direction"), "desc");
    await waitFor(() => expect(getApplicationTracker).toHaveBeenLastCalledWith(
      expect.objectContaining({ search: "platform" }),
    ));

    await user.click(screen.getByRole("button", { name: "Current View (.csv)" }));

    expect(exportApplicationTrackerCsv).toHaveBeenCalledWith(
      "CURRENT_VIEW",
      expect.objectContaining({
        search: "platform", statuses: ["APPLIED"], sort: "company",
        direction: "desc",
      }),
    );
    expect(screen.getByRole("searchbox")).toHaveValue("platform");
    expect(screen.getByLabelText("Status filter")).toHaveValue("APPLIED");
    expect(HTMLAnchorElement.prototype.click).toHaveBeenCalled();
  });

  it("exports all without criteria and reports failures for retry", async () => {
    vi.mocked(exportApplicationTrackerCsv)
      .mockRejectedValueOnce(new Error("Export limit exceeded"))
      .mockResolvedValueOnce({ blob: new Blob(["csv"]), filename: "all.csv" });
    const user = userEvent.setup();
    render(<ApplicationsPage />);
    await screen.findByRole("table");

    const all = screen.getByRole("button", { name: "All Applications (.csv)" });
    await user.click(all);
    expect(await screen.findByRole("alert")).toHaveTextContent("Export limit exceeded");
    expect(exportApplicationTrackerCsv).toHaveBeenLastCalledWith("ALL", {});

    await user.click(all);
    await waitFor(() => expect(exportApplicationTrackerCsv).toHaveBeenCalledTimes(2));
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("offers XLSX current-view and all exports through the backend", async () => {
    const user = userEvent.setup();
    render(<ApplicationsPage />);
    await screen.findByRole("table");
    await user.type(screen.getByRole("searchbox"), "platform");
    await waitFor(() => expect(getApplicationTracker).toHaveBeenLastCalledWith(
      expect.objectContaining({ search: "platform" }),
    ));

    await user.click(screen.getByRole("button", { name: "Current View (.xlsx)" }));
    expect(exportApplicationTrackerXlsx).toHaveBeenCalledWith(
      "CURRENT_VIEW",
      expect.objectContaining({ search: "platform" }),
    );
    await user.click(screen.getByRole("button", { name: "All Applications (.xlsx)" }));
    expect(exportApplicationTrackerXlsx).toHaveBeenLastCalledWith("ALL", {});
    expect(screen.getByRole("searchbox")).toHaveValue("platform");
  });

  it("renders canonical rows fetched from the tracker endpoint", async () => {
    render(<ApplicationsPage />);

    expect(await screen.findByRole("table")).toBeInTheDocument();
    expect(
      screen.getByRole("rowheader", { name: "Platform Engineer" }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("rowheader", { name: "Operations Engineer" }),
    ).toBeInTheDocument();
    expect(getApplicationTracker).toHaveBeenCalledWith(
      expect.objectContaining({
        sort: "priority",
        direction: "asc",
        page: 0,
        size: 25,
      }),
    );
  });

  it("opens and closes Import Jobs without resetting tracker criteria", async () => {
    const user = userEvent.setup();
    render(<ApplicationsPage />);
    await screen.findByRole("table");

    const search = screen.getByRole("searchbox");
    await user.type(search, "platform");
    await user.click(screen.getByRole("button", { name: "Import Jobs" }));
    expect(screen.getByRole("dialog", { name: "Import Jobs" }))
      .toBeInTheDocument();
    await user.click(screen.getByRole("button", {
      name: "Close import preview",
    }));

    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(search).toHaveValue("platform");
  });

  it("refreshes the active tracker query after a completed import", async () => {
    vi.mocked(previewCsvImport).mockResolvedValue({
      filename: "jobs.csv",
      totalRows: 1,
      createCount: 1,
      reviewCount: 0,
      duplicateCount: 0,
      invalidCount: 0,
      hasFileErrors: false,
      hasFileWarnings: false,
      fileErrors: [],
      fileWarnings: [],
      rows: [{
        rowNumber: 2,
        values: {
          positionTitle: "Imported Engineer",
          companyName: "Acme",
          location: null,
          workArrangement: "UNKNOWN",
          salaryMin: null,
          salaryMax: null,
          salaryCurrency: "USD",
          applicationUrl: null,
          priority: 3,
          matchScore: null,
          status: null,
        },
        errors: [],
        warnings: [],
        normalizedApplicationUrl: null,
        exactUrlDuplicate: null,
        companyTitleDuplicateCandidates: [],
        proposedAction: "CREATE",
        selectable: true,
      }],
    });
    vi.mocked(persistCsvImport).mockResolvedValue({
      batchId: 8,
      filename: "jobs.csv",
      totalRows: 1,
      selectedRows: 1,
      created: 1,
      createdWithWarnings: 0,
      skippedDuplicates: 0,
      failed: 0,
      rows: [],
    });
    const user = userEvent.setup();
    render(<ApplicationsPage />);
    await screen.findByRole("table");
    const search = screen.getByRole("searchbox");
    await user.type(search, "platform");
    await waitFor(() => expect(getApplicationTracker).toHaveBeenLastCalledWith(
      expect.objectContaining({ search: "platform" }),
    ));

    await user.click(screen.getByRole("button", { name: "Import Jobs" }));
    await user.upload(
      screen.getByLabelText("CSV or XLSX file"),
      new File(["Job Title\nImported Engineer"], "jobs.csv", {
        type: "text/csv",
      }),
    );
    await user.click(screen.getByRole("button", { name: "Preview file" }));
    await screen.findByText("1 rows found");
    await user.click(screen.getByRole("button", { name: "Import Selected (1)" }));
    await screen.findByText("Import complete");

    expect(getApplications).toHaveBeenCalledTimes(2);
    expect(getJobs).toHaveBeenCalledTimes(2);
    expect(getCompanies).toHaveBeenCalledTimes(2);
    expect(search).toHaveValue("platform");
    expect(getApplicationTracker).toHaveBeenLastCalledWith(
      expect.objectContaining({
        search: "platform",
        sort: "priority",
        direction: "asc",
      }),
    );
  });

  it("combines debounced search, filters, and server sorting", async () => {
    const user = userEvent.setup();
    render(<ApplicationsPage />);

    expect(await screen.findByLabelText("Search"))
      .toBeInTheDocument();
    expect(screen.getByLabelText("Status filter")).toBeInTheDocument();
    expect(screen.getByLabelText("Priority filter")).toBeInTheDocument();
    expect(screen.getByLabelText("Work Arrangement filter"))
      .toBeInTheDocument();
    expect(screen.getByLabelText("Company filter")).toBeInTheDocument();

    await user.type(screen.getByLabelText("Search"), "platform");
    await user.selectOptions(
      screen.getByLabelText("Status filter"),
      "APPLIED",
    );
    await user.selectOptions(
      screen.getByLabelText("Priority filter"),
      "1",
    );
    await user.selectOptions(
      screen.getByLabelText("Work Arrangement filter"),
      "HYBRID",
    );
    await user.selectOptions(
      screen.getByLabelText("Company filter"),
      "1",
    );
    await user.selectOptions(
      screen.getByLabelText("Sort by"),
      "positionTitle",
    );
    await user.selectOptions(
      screen.getByLabelText("Direction"),
      "desc",
    );

    await waitFor(() => {
      expect(getApplicationTracker).toHaveBeenLastCalledWith(
        expect.objectContaining({
          search: "platform",
          statuses: ["APPLIED"],
          priorities: [1],
          remoteTypes: ["HYBRID"],
          companyId: 1,
          sort: "positionTitle",
          direction: "desc",
          page: 0,
        }),
      );
    });
  });

  it("uses server pagination and resets the page for new criteria", async () => {
    vi.mocked(getApplicationTracker).mockImplementation(
      async (query = {}) => ({
        content: [trackerRow(job, application)],
        page: query.page ?? 0,
        size: 25,
        totalRows: 60,
        totalPages: 3,
      }),
    );

    const user = userEvent.setup();
    render(<ApplicationsPage />);

    expect(await screen.findByText("Page 1 of 3"))
      .toBeInTheDocument();
    expect(screen.getByText("60 results")).toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: "Next" }));

    await waitFor(() => {
      expect(getApplicationTracker).toHaveBeenLastCalledWith(
        expect.objectContaining({ page: 1 }),
      );
      expect(screen.getByText("Page 2 of 3")).toBeInTheDocument();
    });

    await user.selectOptions(
      screen.getByLabelText("Priority filter"),
      "2",
    );

    await waitFor(() => {
      expect(getApplicationTracker).toHaveBeenLastCalledWith(
        expect.objectContaining({ priorities: [2], page: 0 }),
      );
    });
  });

  it("preserves the server-returned row order", async () => {
    vi.mocked(getApplicationTracker).mockResolvedValue({
      content: [
        trackerRow(jobWithoutApplication, null),
        trackerRow(job, application),
      ],
      page: 0,
      size: 25,
      totalRows: 2,
      totalPages: 1,
    });

    render(<ApplicationsPage />);

    await screen.findByRole("table");
    expect(
      screen.getAllByRole("rowheader").map((cell) => cell.textContent),
    ).toEqual(["Operations Engineer", "Platform Engineer"]);
  });

  it("distinguishes global and filtered empty states and clears filters", async () => {
    vi.mocked(getApplicationTracker).mockResolvedValue({
      content: [],
      page: 0,
      size: 25,
      totalRows: 0,
      totalPages: 0,
    });

    const user = userEvent.setup();
    render(<ApplicationsPage />);

    expect(await screen.findByText("No tracked jobs found."))
      .toBeInTheDocument();

    await user.selectOptions(
      screen.getByLabelText("Status filter"),
      "OFFER",
    );

    expect(
      await screen.findByText("No records match the current filters."),
    ).toBeInTheDocument();

    const clearButtons = screen.getAllByRole("button", {
      name: "Clear filters",
    });
    await user.click(clearButtons.at(-1)!);

    await waitFor(() => {
      expect(screen.getByLabelText("Status filter")).toHaveValue("");
      expect(getApplicationTracker).toHaveBeenLastCalledWith(
        expect.objectContaining({
          statuses: undefined,
          page: 0,
          sort: "priority",
          direction: "asc",
        }),
      );
    });
  });

  it("opens the same Add Application drawer with the correct job for a job-only row", async () => {
    const user = userEvent.setup();
    render(<ApplicationsPage />);

    await user.click(
      await screen.findByRole("button", {
        name: "Add application for Operations Engineer",
      }),
    );

    expect(screen.getByRole("dialog", { name: "Add Application" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Save to Tracker" })).toBeVisible();
    await waitFor(() => {
      expect(screen.getByLabelText("Job opportunity"))
        .toHaveValue("2");
    });
  });

  it("opens the full canonical record editor and populates both sections", async () => {
    const user = userEvent.setup();
    render(<ApplicationsPage />);

    await user.click(
      await screen.findByRole("button", {
        name: "Edit application for Platform Engineer",
      }),
    );

    expect(
      screen.getByRole("heading", {
        name: "Edit Platform Engineer",
      }),
    ).toBeInTheDocument();
    expect(screen.getByLabelText("Position title"))
      .toHaveValue("Platform Engineer");
    expect(screen.getByLabelText("Location"))
      .toHaveValue("New York, NY");
    expect(screen.getByLabelText("Status")).toHaveValue("APPLIED");
    expect(screen.getByLabelText("Résumé version"))
      .toHaveValue("");
    expect(screen.getByText(/Legacy résumé label: Software Engineering/)).toBeInTheDocument();
  });

  it("keeps import and tracker editing mutually exclusive", async () => {
    const user = userEvent.setup();
    render(<ApplicationsPage />);
    await screen.findByRole("table");

    await user.click(screen.getByRole("button", { name: "Import Jobs" }));
    expect(screen.getByRole("dialog", { name: "Import Jobs" }))
      .toBeInTheDocument();
    await user.click(screen.getByRole("button", {
      name: "Edit application for Platform Engineer",
    }));
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Edit Platform Engineer" }))
      .toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: "Import Jobs" }));
    expect(screen.queryByRole("heading", { name: "Edit Platform Engineer" }))
      .not.toBeInTheDocument();
    expect(screen.getByRole("dialog", { name: "Import Jobs" }))
      .toBeInTheDocument();
  });

  it("saves job and application details through their independent IDs", async () => {
    const user = userEvent.setup();
    render(<ApplicationsPage />);
    await user.click(await screen.findByRole("button", {
      name: "Edit application for Platform Engineer",
    }));

    await user.click(screen.getByRole("button", { name: "Save Job Details" }));
    expect(updateJob).toHaveBeenCalledWith(
      1,
      expect.objectContaining({ positionTitle: "Platform Engineer" }),
    );
    expect(updateApplication).not.toHaveBeenCalled();

    await user.click(screen.getByRole("button", {
      name: "Save Application Details",
    }));
    expect(updateApplication).toHaveBeenCalledWith(
      101,
      expect.objectContaining({ jobOpportunityId: 1, status: "APPLIED" }),
    );
    expect(updateJob).toHaveBeenCalledTimes(1);
  });

  it("cancels editing without saving or resetting tracker criteria", async () => {
    vi.mocked(getApplicationTracker).mockImplementation(async (query = {}) => ({
      content: [trackerRow(job, application)],
      page: query.page ?? 0,
      size: 25,
      totalRows: 60,
      totalPages: 3,
    }));
    const user = userEvent.setup();
    render(<ApplicationsPage />);
    await screen.findByRole("table");
    await user.type(screen.getByRole("searchbox"), "platform");
    await user.selectOptions(screen.getByLabelText("Status filter"), "APPLIED");
    await user.selectOptions(screen.getByLabelText("Sort by"), "company");
    await user.selectOptions(screen.getByLabelText("Direction"), "desc");
    await waitFor(() => expect(getApplicationTracker).toHaveBeenLastCalledWith(
      expect.objectContaining({
        search: "platform",
        statuses: ["APPLIED"],
        sort: "company",
        direction: "desc",
      }),
    ));
    await user.click(screen.getByRole("button", {
      name: "Edit application for Platform Engineer",
    }));
    await user.click(screen.getAllByRole("button", { name: "Cancel" })[1]);

    expect(screen.queryByRole("heading", { name: "Edit Platform Engineer" }))
      .not.toBeInTheDocument();
    expect(screen.getByRole("searchbox")).toHaveValue("platform");
    expect(screen.getByLabelText("Status filter")).toHaveValue("APPLIED");
    expect(screen.getByLabelText("Sort by")).toHaveValue("company");
    expect(screen.getByLabelText("Direction")).toHaveValue("desc");
    expect(updateJob).not.toHaveBeenCalled();
    expect(updateApplication).not.toHaveBeenCalled();
  });

  it("opens Add Application for an APPLY handoff to a job-only row off page 1", async () => {
    vi.mocked(getApplicationTracker).mockResolvedValue({
      content: [trackerRow(job, application)],
      page: 0,
      size: 25,
      totalRows: 26,
      totalPages: 2,
    });
    vi.mocked(getApplicationTrackerRow).mockResolvedValue(
      trackerRow(jobWithoutApplication, null),
    );

    renderHandoff({
      dashboardHandoff: {
        action: "APPLY",
        jobOpportunityId: 2,
      },
    });

    await waitFor(() => {
      expect(getApplicationTrackerRow).toHaveBeenCalledWith(2);
      expect(screen.getByLabelText("Job opportunity")).toHaveValue("2");
    });
    expect(screen.queryByRole("heading", {
      name: "Edit Operations Engineer",
    })).not.toBeInTheDocument();
  });

  it("opens the existing editor for an APPLY handoff when an Application exists", async () => {
    renderHandoff({
      dashboardHandoff: {
        action: "APPLY",
        jobOpportunityId: 1,
      },
    });

    expect(await screen.findByRole("heading", {
      name: "Edit Platform Engineer",
    })).toBeInTheDocument();
    await waitFor(()=>expect(screen.getByLabelText("Application Details editor")).toHaveFocus());
  });

  it.each([
    ["FINISH_APPLICATION", "Application Details editor", null],
    ["FOLLOW_UP", "Follow-up date", "followUpDate"],
    ["PREPARE_INTERVIEW", "Interview topics", "interviewTopics"],
  ])("focuses the intended editor field for %s", async (
    action,
    label,
    fieldName,
  ) => {
    renderHandoff({
      dashboardHandoff: {
        action,
        jobOpportunityId: 1,
        applicationId: 101,
      },
    });

    const target = await screen.findByLabelText(label);
    await waitFor(() => {
      if (fieldName === null) {
        expect(target).toHaveFocus();
      } else {
        expect(document.activeElement).toHaveAttribute("name", fieldName);
      }
    });
  });

  it("falls back safely when the Dashboard job was deleted", async () => {
    vi.mocked(getApplicationTrackerRow).mockRejectedValue(
      new Error("Job opportunity 404 was not found"),
    );
    renderHandoff({
      dashboardHandoff: {
        action: "APPLY",
        jobOpportunityId: 404,
      },
    });

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "job no longer exists",
    );
    expect(screen.getByRole("table")).toBeInTheDocument();
  });

  it("does not open a different Application when a handoff is stale", async () => {
    renderHandoff({
      dashboardHandoff: {
        action: "FOLLOW_UP",
        jobOpportunityId: 1,
        applicationId: 999,
      },
    });

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "application that no longer exists",
    );
    expect(screen.queryByRole("heading", {
      name: "Edit Platform Engineer",
    })).not.toBeInTheDocument();
    expect(await screen.findByRole("table")).toBeInTheDocument();
  });

  it("ignores non-allow-listed handoff actions and keeps normal tracker behavior", async () => {
    renderHandoff({
      dashboardHandoff: {
        action: "DELETE_EVERYTHING",
        jobOpportunityId: 1,
      },
    });

    expect(await screen.findByRole("table")).toBeInTheDocument();
    expect(getApplicationTrackerRow).not.toHaveBeenCalled();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });
});
