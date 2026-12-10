import {fireEvent,render,screen,waitFor} from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import {beforeEach,describe,expect,it,vi} from "vitest";
import {MemoryRouter} from "react-router-dom";
import TrackerRecordEditor from "./TrackerRecordEditor";
import type {ApplicationTrackerRow} from "../types/applicationTracker";
import {getApplicationTrackerRow,getApplicationExecutionOperation,getProviderUploadOperation,getActiveSupervisedBrowserSession,getApplicationPreparation,preparationAction,getCoverLetterSelection,continueJobContext,getNeedsYouPacket,applicationLockAction} from "../api/applicationsApi";
import {createApplicationBatch,batchAction,getApplicationBatches} from "../api/applicationBatchesApi";
import {getQuestions} from "../../questions/questionsApi";
vi.mock("../api/applicationsApi",async original=>({...await original<typeof import("../api/applicationsApi")>(),getApplicationTrackerRow:vi.fn(),getApplicationExecutionOperation:vi.fn(),getProviderUploadOperation:vi.fn(),getActiveSupervisedBrowserSession:vi.fn(),getApplicationPreparation:vi.fn(),preparationAction:vi.fn(),getCoverLetterSelection:vi.fn(),continueJobContext:vi.fn(),getNeedsYouPacket:vi.fn(),applicationLockAction:vi.fn()}));
vi.mock("../api/applicationBatchesApi",()=>({createApplicationBatch:vi.fn(),batchAction:vi.fn(),getApplicationBatches:vi.fn()}));
vi.mock("../../questions/questionsApi",()=>({getQuestions:vi.fn()}));
const row: ApplicationTrackerRow = {
  jobOpportunityId: 11,
  companyId: 1,
  companyName: "GitHub",
  positionTitle: "Platform Engineer",
  department: "Engineering",
  location: "New York, NY",
  remoteType: "HYBRID",
  employmentType: "Full-time",
  salaryMin: 90000,
  salaryMax: 120000,
  salaryCurrency: "USD",
  salaryNotes: "Plus bonus",
  applicationUrl: "https://example.com/job",
  source: "Company site",
  datePosted: "2026-08-01",
  closingDate: "2026-08-31",
  priority: 1,
  matchScore: 8.5,
  jobDescription: "Build the platform",
  jobNotes: "Job notes",
  jobCreatedAt: "2026-08-01T10:00:00Z",
  jobUpdatedAt: "2026-08-02T10:00:00Z",
  applicationId: 101,
  status: "PHONE_SCREEN",
  resumeVersion: "Software Engineering",
  coverLetterNeeded: true,
  portfolioLink: "https://portfolio.test",
  githubLink: "https://github.test",
  projectsToHighlight: "CareerOS",
  skillsToEmphasize: "Java and React",
  interviewTopics: "System design",
  recruiterName: "Ada Recruiter",
  recruiterEmail: "ada@example.com",
  applicationDate: "2026-08-07",
  followUpDate: "2026-08-14",
  phoneScreenAt: "2026-08-12T14:00:00Z",
  interviewOneAt: "2026-08-15T14:00:00Z",
  interviewTwoAt: "2026-08-18T14:00:00Z",
  offerAt: "2026-08-20T14:00:00Z",
  rejectedAt: "2026-08-21T14:00:00Z",
  applicationNotes: "Application notes",
  applicationCreatedAt: "2026-08-07T10:00:00Z",
  applicationUpdatedAt: "2026-08-08T10:00:00Z",
};

const company = {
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
};

const job = {
  id: 11,
  companyId: 1,
  companyName: "GitHub",
  positionTitle: row.positionTitle,
  department: row.department,
  location: row.location,
  remoteType: row.remoteType,
  employmentType: row.employmentType,
  salaryMin: row.salaryMin,
  salaryMax: row.salaryMax,
  salaryCurrency: row.salaryCurrency,
  salaryNotes: row.salaryNotes,
  applicationUrl: row.applicationUrl,
  source: row.source,
  datePosted: row.datePosted,
  closingDate: row.closingDate,
  priority: row.priority,
  matchScore: row.matchScore,
  jobDescription: row.jobDescription,
  notes: row.jobNotes,
  createdAt: row.jobCreatedAt,
  updatedAt: row.jobUpdatedAt,
};


const readyRow={...row,status:"SAVED" as const,applicationDate:null,lockState:"NOT_SUBMITTED" as const,applicationUpdatedAt:"2026-10-24T00:00:00Z"};
function renderEditor(source:ApplicationTrackerRow=readyRow){const props={row:source,companies:[company],jobs:[job],resumeMaterials:[{id:42,active:true,displayName:"Selected Resume.docx"}] as never,onSaveJob:vi.fn().mockResolvedValue(job),onSaveApplication:vi.fn().mockResolvedValue({id:101}),onAddApplication:vi.fn(),onMarkApplied:vi.fn(),onClose:vi.fn(),onReview:vi.fn(),onRemove:vi.fn()};const view=render(<MemoryRouter><TrackerRecordEditor {...props}/></MemoryRouter>);if(source.applicationId !== null)fireEvent.click(screen.getByRole("button",{name:"Open Application Workspace"}));return {...props,rerender:view.rerender};}
beforeEach(()=>{vi.clearAllMocks();vi.mocked(getApplicationTrackerRow).mockResolvedValue(readyRow);vi.mocked(getApplicationBatches).mockResolvedValue([]);vi.mocked(getApplicationExecutionOperation).mockResolvedValue(null);vi.mocked(getProviderUploadOperation).mockResolvedValue(null);vi.mocked(getActiveSupervisedBrowserSession).mockResolvedValue(null);vi.mocked(getApplicationPreparation).mockResolvedValue({session:null,capability:"INSPECTION"});vi.mocked(getQuestions).mockResolvedValue([]);vi.mocked(getCoverLetterSelection).mockResolvedValue({selected:true,deliveryFilename:"Selected Letter.pdf",materialId:50} as never);vi.mocked(getNeedsYouPacket).mockResolvedValue({applicationId:101,items:[],coverLetter:{selected:true,deliveryFilename:"Selected Letter.pdf",materialId:50}} as never);});
describe("unified applicant editor",()=>{
 it("checks saved progress automatically without exposing a refresh control",async()=>{renderEditor();await screen.findByRole("button",{name:"Start This Application"},{timeout:5000});expect(screen.queryByRole("button",{name:"Refresh Progress"})).toBeNull();expect(createApplicationBatch).not.toHaveBeenCalled();expect(preparationAction).not.toHaveBeenCalled();});
 it("shows an inline Needs You navigation failure",async()=>{vi.mocked(getApplicationTrackerRow).mockResolvedValue({...readyRow,nextBoundary:{kind:"QUESTION",actionableUserWork:true} as never});const props=renderEditor();props.onReview.mockResolvedValue("There is no current applicant task for this application.");await userEvent.click(await screen.findByRole("button",{name:"Review Needs You"}));expect(await screen.findByText("There is no current applicant task for this application.")).toBeVisible();expect(createApplicationBatch).not.toHaveBeenCalled();});
 it("offers an explicit retry only with backend non-mutation proof and grants fresh single-app scope",async()=>{const old={id:201,state:"COMPLETED",items:[{applicationId:101,state:"FAILED",resultCode:"APPLICATION_WORKFLOW_FAILED",safeReason:"FORM_DISCOVERY"}]} as never;vi.mocked(getApplicationBatches).mockResolvedValue([old]);vi.mocked(getApplicationPreparation).mockResolvedValue({session:{id:42,state:"FAILED"},observationRetryAvailable:true} as never);const batch={id:202,state:"RUNNING",items:[{applicationId:101,state:"RUNNING"}]} as never;vi.mocked(preparationAction).mockResolvedValue({session:{id:43,state:"INITIALIZED",previousSessionId:42}} as never);vi.mocked(createApplicationBatch).mockImplementation(async()=>{vi.mocked(getApplicationBatches).mockResolvedValue([batch,old]);vi.mocked(getApplicationPreparation).mockResolvedValue({session:{id:43,state:"INITIALIZED",previousSessionId:42}} as never);return batch;});vi.mocked(batchAction).mockResolvedValue(batch);renderEditor();expect(await screen.findByRole("button",{name:"Start a New Attempt"})).toBeVisible();expect(screen.queryByRole("button",{name:"Review Needs You"})).toBeNull();await userEvent.click(screen.getByRole("button",{name:"Start a New Attempt"}));await waitFor(()=>expect(batchAction).toHaveBeenCalledWith(202,"start",false));expect(preparationAction).not.toHaveBeenCalled();expect(createApplicationBatch).toHaveBeenCalledExactlyOnceWith([101],true);await waitFor(()=>expect(screen.getByRole("status")).toHaveFocus());});

 it("reuses canonical Job and Application forms in three applicant sections",async()=>{renderEditor();expect(screen.getByRole("heading",{name:"Job Details"})).toBeVisible();expect(screen.getByRole("heading",{name:"Application Details"})).toBeVisible();expect(screen.getByRole("heading",{name:"Application Progress"})).toBeVisible();expect(screen.getAllByLabelText("Application URL")).toHaveLength(1);expect(screen.getByLabelText("Position title")).toHaveValue(row.positionTitle);expect(screen.getByLabelText("Job description")).toHaveValue(row.jobDescription);expect(await screen.findByText("Selected Letter.pdf")).toBeVisible();expect(screen.getByRole("link",{name:"Edit Answers"})).toHaveAttribute("href","/questions?applicationId=101");expect(screen.queryByLabelText("Job opportunity")).toBeNull();});
 it("keeps technical controls, raw histories and the global queue out of the editor",async()=>{renderEditor();await screen.findByRole("button",{name:"Start This Application"});for(const label of ["Application Lock","Status History","Session Events","Preparation Session","ATS type","Approve for Preparation","Approve to Submit","Mark as Testing","Needs You queue"])expect(screen.queryByText(label,{exact:true})).toBeNull();});
 it("saves the employer link to the Job service while retaining unsaved Application notes",async()=>{const props=renderEditor(),user=userEvent.setup();const notes=screen.getAllByLabelText("Notes");await user.clear(notes[1]);await user.type(notes[1],"Keep these application notes");await user.clear(screen.getByLabelText("Application URL"));await user.type(screen.getByLabelText("Application URL"),"https://fixture.example/corrected");expect(await screen.findByRole("button",{name:"Start This Application"})).toBeDisabled();await user.click(screen.getByRole("button",{name:"Save Job Details"}));expect(props.onSaveJob).toHaveBeenCalledWith(expect.objectContaining({applicationUrl:"https://fixture.example/corrected"}));expect(props.onSaveApplication).not.toHaveBeenCalled();expect(notes[1]).toHaveValue("Keep these application notes");await user.click(screen.getByRole("button",{name:"Save Application Details"}));expect(props.onSaveApplication).toHaveBeenCalledWith(expect.objectContaining({jobOpportunityId:11,notes:"Keep these application notes"}));});
 it("retains dirty application notes when shared Job metadata refreshes",async()=>{const {rerender,...props}=renderEditor();const notes=screen.getAllByLabelText("Notes")[1];await userEvent.clear(notes);await userEvent.type(notes,"Keep my unsaved application note");rerender(<MemoryRouter><TrackerRecordEditor {...props} row={{...readyRow,positionTitle:"Updated canonical title",applicationUpdatedAt:"2026-10-24T10:00:00Z"}}/></MemoryRouter>);expect(screen.getAllByLabelText("Notes")[1]).toHaveValue("Keep my unsaved application note");});
 it("starts one selected application through the unchanged full-scope batch engine with one click",async()=>{const batch={id:303,state:"RUNNING",items:[{applicationId:101,state:"RUNNING"}]} as never;vi.mocked(createApplicationBatch).mockImplementation(async()=>{vi.mocked(getApplicationBatches).mockResolvedValue([batch]);return batch;});vi.mocked(batchAction).mockResolvedValue(batch);renderEditor();expect(await screen.findByText(/CareerOS will complete and submit this application using your approved information/)).toBeVisible();await userEvent.click(screen.getByRole("button",{name:"Start This Application"}));await waitFor(()=>expect(createApplicationBatch).toHaveBeenCalledExactlyOnceWith([101]));expect(batchAction).toHaveBeenCalledWith(303,"start",false);expect(screen.getByRole("dialog",{name:"Application Workspace"})).toBeVisible();expect(screen.queryByRole("button",{name:"Start This Application"})).toBeNull();});
 it("observes an active batch without offering duplicate execution",async()=>{vi.mocked(getApplicationBatches).mockResolvedValue([{id:200,state:"RUNNING",items:[{applicationId:101,state:"RUNNING"}]}] as never);renderEditor();expect(await screen.findByText("CareerOS is working on this application.")).toBeVisible();expect(screen.queryByRole("button",{name:"Start This Application"})).toBeNull();expect(createApplicationBatch).not.toHaveBeenCalled();});
 it("reflects persisted upload and submission stages without claiming selected files were uploaded",async()=>{vi.mocked(getApplicationExecutionOperation).mockResolvedValue({state:"UPLOADING_DOCUMENTS"} as never);renderEditor();expect(await screen.findByText("Uploading documents")).toBeVisible();expect(screen.queryByText(/Employer attachment completion was verified/)).toBeNull();vi.mocked(getApplicationExecutionOperation).mockResolvedValue({state:"UPLOADS_VERIFIED"} as never);window.dispatchEvent(new Event("focus"));expect(await screen.findByText(/Employer attachment completion was verified/)).toBeVisible();});
 it("focuses the missing employer link and offers the current application's Needs You action",async()=>{vi.mocked(getApplicationTrackerRow).mockResolvedValue({...readyRow,applicationUrl:null});const props=renderEditor();await userEvent.click(await screen.findByRole("button",{name:"Edit Application Link"}));expect(screen.getByLabelText("Application URL")).toHaveFocus();await userEvent.click(screen.getByRole("button",{name:"Open Application Workspace"}));vi.mocked(getApplicationTrackerRow).mockResolvedValue({...readyRow,nextBoundary:{kind:"QUESTION",actionableUserWork:true} as never});window.dispatchEvent(new Event("focus"));await userEvent.click(await screen.findByRole("button",{name:"Review Needs You"}));expect(props.onReview).toHaveBeenCalledWith("QUESTION");});
 it("never retries an uncertain submission and opens its existing status review",async()=>{vi.mocked(getApplicationExecutionOperation).mockResolvedValue({state:"INDETERMINATE"} as never);const props=renderEditor();await userEvent.click(await screen.findByRole("button",{name:"Check Submission Status"}));expect(props.onReview).toHaveBeenCalledWith("APPLICATION_EXECUTION");expect(createApplicationBatch).not.toHaveBeenCalled();});
 it("shows confirmed submission and its saved date without another submission action",async()=>{const applied={...readyRow,status:"APPLIED" as const,applicationDate:"2026-10-22"};vi.mocked(getApplicationTrackerRow).mockResolvedValue(applied);vi.mocked(getApplicationExecutionOperation).mockResolvedValue({state:"CONFIRMED"} as never);renderEditor(applied);expect(await screen.findByText("Application submitted successfully.")).toBeVisible();expect(screen.getByText("Application date: 2026-10-22")).toBeVisible();expect(screen.queryByRole("button",{name:"Start This Application"})).toBeNull();});
 it("offers soft removal for a verified closed role",async()=>{vi.mocked(getApplicationTrackerRow).mockResolvedValue({...readyRow,status:"CLOSED"});const props=renderEditor();await userEvent.click(await screen.findByRole("button",{name:"Remove from Active Applications"}));expect(props.onRemove).toHaveBeenCalledOnce();expect(createApplicationBatch).not.toHaveBeenCalled();});
 it("shows a persisted failure reason and a relevant review action",async()=>{vi.mocked(getApplicationExecutionOperation).mockResolvedValue({state:"FAILED",message:"The employer form could not be loaded. Review the application link."} as never);renderEditor();expect(await screen.findByText("Failed",{exact:true})).toBeVisible();expect(screen.getByText("The employer form could not be loaded. Review the application link.")).toBeVisible();expect(screen.getByRole("button",{name:"Review Needs You"})).toBeVisible();expect(createApplicationBatch).not.toHaveBeenCalled();});
 it("uses a verified closed-listing batch outcome even when applicant status is still Saved",async()=>{vi.mocked(getApplicationBatches).mockResolvedValue([{id:303,state:"COMPLETED",items:[{applicationId:101,state:"BLOCKED",resultCode:"JOB_CLOSED",safeReason:"This position is no longer accepting applications."}]}] as never);const props=renderEditor();await userEvent.click(await screen.findByRole("button",{name:"Remove from Active Applications"}));expect(props.onRemove).toHaveBeenCalledOnce();expect(screen.queryByRole("button",{name:"Start This Application"})).toBeNull();});
 it("shows a terminal batch failure reason without offering a blind retry",async()=>{vi.mocked(getApplicationBatches).mockResolvedValue([{id:303,state:"COMPLETED",items:[{applicationId:101,state:"FAILED",resultCode:"UNSUPPORTED_CONTROL",safeReason:"The employer requires a control that needs your help."}]}] as never);renderEditor();expect(await screen.findByText("The employer requires a control that needs your help.")).toBeVisible();expect(screen.queryByRole("button",{name:"Review Needs You"})).toBeNull();expect(screen.getByText(/There is no applicant task to open/)).toBeVisible();expect(screen.queryByRole("button",{name:"Start This Application"})).toBeNull();});
 it("fails closed when current progress cannot be read",async()=>{vi.mocked(getApplicationBatches).mockRejectedValue(new Error("offline"));renderEditor();expect(await screen.findByText(/Current progress is unavailable/)).toBeVisible();expect(screen.queryByRole("button",{name:"Start This Application"})).toBeNull();});
 it("shows the selected résumé and preserves archive as an applicant action",async()=>{vi.mocked(getApplicationTrackerRow).mockResolvedValue({...readyRow,resumeMaterialId:42});vi.mocked(applicationLockAction).mockResolvedValue({lockState:"ARCHIVED"} as never);renderEditor({...readyRow,resumeMaterialId:42});expect(screen.getByLabelText("Résumé version")).toHaveValue("42");vi.mocked(getApplicationTrackerRow).mockResolvedValue({...readyRow,lockState:"ARCHIVED"});await userEvent.click(screen.getByRole("button",{name:"Archive Application"}));expect(applicationLockAction).toHaveBeenCalledWith(101,"archive");expect(screen.getByRole("button",{name:"Restore Application"})).toBeVisible();});
 it("retains a standalone opportunity editor without creating an application",async()=>{const props=renderEditor({...readyRow,applicationId:null} as never);expect(screen.getByRole("button",{name:"Add Application"})).toBeVisible();expect(screen.queryByRole("button",{name:"Start This Application"})).toBeNull();expect(props.onSaveApplication).not.toHaveBeenCalled();});
});

it("continues missing job context without creating a duplicate batch",async()=>{
 const missing={...readyRow,nextBoundary:{kind:"JOB_CONTEXT_CAPTURE",actionableUserWork:false}} as typeof readyRow;
 vi.mocked(getApplicationTrackerRow).mockResolvedValue(missing);
 vi.mocked(continueJobContext).mockResolvedValue({kind:"APPLICATION_QUESTIONS",actionableUserWork:true,safeReason:"Application Questions"});
 renderEditor(missing);
 await userEvent.click(await screen.findByRole('button',{name:'Continue Application'}));
 expect(continueJobContext).toHaveBeenCalledWith(101);
 expect(createApplicationBatch).not.toHaveBeenCalled();
 expect(screen.queryByRole('button',{name:'Refresh Progress'})).toBeNull();
});

it("renews expired scope only on an explicit click and resumes the same batch",async()=>{
 const paused={id:202,state:"PAUSED",items:[{applicationId:101,state:"WAITING_FOR_HUMAN",resultCode:"BATCH_AUTHORIZATION_EXPIRED"}]} as never;
 vi.mocked(getApplicationBatches).mockResolvedValue([paused]);vi.mocked(batchAction).mockResolvedValue({id:202,state:"RUNNING",items:[]} as never);
 renderEditor();await userEvent.click(await screen.findByRole('button',{name:'Start This Application'}));
 expect(batchAction).toHaveBeenCalledWith(202,'resume',true);expect(createApplicationBatch).not.toHaveBeenCalled();
});

it("uses the authoritative fresh-attempt action instead of the old stopped projection",async()=>{
  vi.mocked(getApplicationTrackerRow).mockResolvedValue({...row,status:"SAVED",applicationDate:null,nextBoundary:{kind:"PREPARATION",action:{kind:"RETRY",label:"Start a New Attempt",batchId:null,reason:"Saved evidence permits a fresh preparation.",freshAuthorization:true}}} as never);
  vi.mocked(getApplicationPreparation).mockResolvedValue({session:{id:42,state:"FAILED"},observationRetryAvailable:true} as never);
  renderEditor();
  expect(await screen.findByRole("button",{name:"Start a New Attempt"})).toBeVisible();
  expect(screen.getByText("Saved evidence permits a fresh preparation.")).toBeVisible();
  expect(screen.queryByRole("button",{name:"Start This Application"})).toBeNull();
  expect(screen.queryByRole("button",{name:"Review Needs You"})).toBeNull();
 });
