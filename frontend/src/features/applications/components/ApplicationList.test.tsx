import { render,screen } from "@testing-library/react";import userEvent from "@testing-library/user-event";import {beforeEach,describe,expect,it,vi} from "vitest";import type {ComponentProps} from "react";
import ApplicationList from "./ApplicationList";import type {ApplicationTrackerRow} from "../types/applicationTracker";import {automationAction,getApplicationTimeline} from "../api/applicationsApi";
import { MemoryRouter } from "react-router-dom";
vi.mock("../api/applicationsApi",()=>({automationAction:vi.fn(),getApplicationTimeline:vi.fn()}));
const row:ApplicationTrackerRow={jobOpportunityId:11,companyId:1,companyName:"A Very Long GitHub Company Name",positionTitle:"Junior Software Engineer",department:"Engineering",location:"New York",remoteType:"HYBRID",employmentType:"Full-time",salaryMin:90000,salaryMax:120000,salaryCurrency:"USD",salaryNotes:null,applicationUrl:"https://example.com/jobs/11",source:"Site",datePosted:"2026-08-01",closingDate:null,priority:1,matchScore:8,jobDescription:null,jobNotes:null,jobCreatedAt:"2026-08-01T10:00:00Z",jobUpdatedAt:"2026-08-02T10:00:00Z",applicationId:101,status:"PHONE_SCREEN",resumeVersion:"SE",coverLetterNeeded:false,portfolioLink:null,githubLink:null,projectsToHighlight:null,skillsToEmphasize:null,interviewTopics:null,recruiterName:null,recruiterEmail:null,applicationDate:"2026-08-07",followUpDate:null,phoneScreenAt:"2026-08-12T14:00:00Z",interviewOneAt:null,interviewTwoAt:null,offerAt:null,rejectedAt:null,applicationNotes:null,applicationCreatedAt:"2026-08-07T10:00:00Z",applicationUpdatedAt:"2026-08-08T10:00:00Z",automationState:"NOT_APPROVED",statusDate:"2026-08-12T14:00:00Z"};
const jobOnly={...row,jobOpportunityId:12,positionTitle:"Operations Engineer",applicationUrl:null,applicationId:null,status:null,automationState:null,statusDate:"2026-08-01T10:00:00Z"} satisfies ApplicationTrackerRow;
function renderList(rows:ApplicationTrackerRow[],overrides:Partial<ComponentProps<typeof ApplicationList>>={}){const props={rows,deletingId:null,onEdit:vi.fn(),onDelete:vi.fn().mockResolvedValue(undefined),onAddApplication:vi.fn(),onMarkApplied:vi.fn(),...overrides};render(<MemoryRouter><ApplicationList {...props}/></MemoryRouter>);return props;}
describe("ApplicationList",()=>{beforeEach(()=>{vi.clearAllMocks();vi.mocked(getApplicationTimeline).mockResolvedValue([]);});
 it("does not infer no action needed from zero questions while CareerOS owns missing writing",()=>{renderList([{...row,status:"SAVED",pendingHumanReviewCount:0,nextBoundary:{kind:"WRITING_GENERATION",owner:"CAREEROS",actionableUserWork:false,compactStatus:"Preparing cover letter",controllerType:null,batchPolicy:"CONTINUE",resultCode:"COVER_LETTER_GENERATION_PENDING"}}]);expect(screen.getAllByText("Preparing")).toHaveLength(1);expect(screen.queryByText("No action needed")).not.toBeInTheDocument();expect(screen.queryByRole("button",{name:/Needs You/})).not.toBeInTheDocument();});
 it("offers cover-letter review from the same projection even when no question task exists",()=>{renderList([{...row,status:"SAVED",pendingHumanReviewCount:0,nextBoundary:{kind:"WRITING",owner:"USER",actionableUserWork:true,compactStatus:"Needs You: Review cover letter",controllerType:"LOCAL_WRITING",batchPolicy:"PAUSE",resultCode:"COVER_LETTER_WRITING_REVIEW_REQUIRED"}}],{onHumanReview:vi.fn()});expect(screen.getByRole("button",{name:"Needs You"})).toBeVisible();expect(screen.queryByText("No action needed")).not.toBeInTheDocument();});
 it("renders shared compact columns and one status",()=>{renderList([row]);expect(screen.getAllByRole("columnheader").map(h=>h.textContent)).toEqual(["History","Position","Company","Location","Status","Actions"]);expect(screen.getByText("Phone Screen")).toBeVisible();expect(screen.queryByText("Prepare")).not.toBeInTheDocument();expect(screen.queryByText("Status Date")).not.toBeInTheDocument();expect(screen.getByRole("link",{name:row.positionTitle})).toHaveAttribute("href",row.applicationUrl);});
 it("keeps clamping inside semantic table cells",()=>{const{container}=render(<ApplicationList rows={[row]} deletingId={null} onEdit={vi.fn()} onDelete={vi.fn()} onAddApplication={vi.fn()} onMarkApplied={vi.fn()}/>);expect(container.querySelectorAll("col")).toHaveLength(6);expect(container.querySelector("th[scope=row]")).not.toHaveClass("application-table__truncate");expect(container.querySelector("th[scope=row] > span")).toHaveClass("application-table__truncate");});
 it("does not fabricate a missing status date",()=>{renderList([{...row,status:"APPLIED",statusDate:null}]);expect(screen.getByText("Applied")).toBeVisible();expect(screen.queryByText(/Aug 12/)).not.toBeInTheDocument();});
 it("opens the current Needs You task for the exact application",async()=>{
   const props=renderList([{...row,status:"SAVED",nextBoundary:{kind:"CAPTCHA",owner:"USER",actionableUserWork:true,compactStatus:"Needs You: CAPTCHA",controllerType:"CAPTCHA",batchPolicy:"PAUSE",resultCode:"CAPTCHA_REQUIRED"}}],{onHumanReview:vi.fn()});
   await userEvent.click(screen.getByRole("button",{name:"Needs You"}));
   expect(props.onHumanReview).toHaveBeenCalledWith(expect.objectContaining({applicationId:101}));
   expect(automationAction).not.toHaveBeenCalled();
 });
 it.each([
   ["FORM_VERIFICATION","FORM_VERIFICATION_PENDING","Checking Employer Form"],
   ["SUBMISSION_HOLD","SUBMISSION_RECOVERY_HOLD","On Hold"],
   ["HUMAN_FINALIZATION","SUBMISSION_CONFIRMATION_REQUIRED","Submission Unconfirmed"],
   ["SUBMISSION","SUBMISSION_AUTHORITY_REQUIRED","Final Review"],
 ])("opens an existing activity for %s",async(kind,resultCode,label)=>{
   const open=vi.spyOn(window,"open").mockReturnValue({} as Window);
   try {
     renderList([{...row,status:"SAVED",nextBoundary:{kind,resultCode,owner:"USER",actionableUserWork:false,compactStatus:label,controllerType:"HUMAN_FINALIZATION",batchPolicy:"PAUSE"}}],{onHumanReview:vi.fn()});
     const user=userEvent.setup();
     const status=screen.getByRole("button",{name:label});
     status.focus();
     await user.keyboard("{Enter}");
     expect(open).toHaveBeenCalledWith("/human-review-controller?applicationId=101&activity=preparation","careeros-human-review","popup,width=420,height=680");
   } finally { open.mockRestore(); }
 });
 it("preserves Applied when a stale task remains",()=>{
   renderList([{...row,status:"APPLIED",pendingHumanReviewCount:1}],{onHumanReview:vi.fn()});
   expect(screen.getByText("Applied")).toBeVisible();
   expect(screen.queryByRole("button",{name:"Needs You"})).not.toBeInTheDocument();
 });
 it("shows imported, applied and status dates in details",async()=>{
   renderList([{...row,importedAt:"2026-08-01T10:00:00Z",recruiterEmail:"recruiter@example.test"}]);
   await userEvent.click(screen.getByRole("button",{name:/Expand history/}));
   expect(screen.getByText("Date Imported")).toBeVisible();
   expect(screen.getByText("Date Applied")).toBeVisible();
   expect(screen.getByText("Status Changed")).toBeVisible();
   expect(screen.getByRole("link",{name:"Email recruiter"})).toHaveAttribute("href","mailto:recruiter%40example.test");
 });
 it("renders imported jobs and existing row actions",async()=>{const user=userEvent.setup();const props=renderList([jobOnly]);expect(screen.getByText("Imported")).toBeVisible();await user.click(screen.getByRole("button",{name:"Add application for Operations Engineer"}));expect(props.onAddApplication).toHaveBeenCalledWith(12);});
 it("preserves manual Mark Applied eligibility",async()=>{const user=userEvent.setup();const saved={...row,status:"SAVED" as const,lockState:"NOT_SUBMITTED" as const};const props=renderList([saved]);await user.click(screen.getByRole("button",{name:"Mark Junior Software Engineer as applied"}));expect(props.onMarkApplied).toHaveBeenCalledWith(saved);});
 it("does not select submitted applications for batch work",()=>{renderList([{...row,lockState:"SUBMITTED"}],{onSelectionChange:vi.fn()});expect(screen.getByRole("checkbox",{name:/Select Junior/})).toBeDisabled();});
 it("excludes closed roles and applications owned by another unfinished batch",async()=>{const change=vi.fn();renderList([{...row,status:"CLOSED"},{...row,jobOpportunityId:12,applicationId:102,positionTitle:"Active batch role",status:"SAVED"}],{onSelectionChange:change,busyApplicationIds:new Set([102])});expect(screen.getByRole("checkbox",{name:/Select Junior/})).toBeDisabled();expect(screen.getByRole("checkbox",{name:"Select Active batch role for batch"})).toBeDisabled();await userEvent.click(screen.getByRole("checkbox",{name:"Select all visible applications"}));expect(change).toHaveBeenCalledWith(new Set());});
 it("loads history only when expanded and preserves the drawer",async()=>{const user=userEvent.setup();vi.mocked(getApplicationTimeline).mockResolvedValue([{id:"status-1",timestamp:"2026-08-29T22:03:00Z",category:"DISCOVERY",message:"Imported",actor:"SYSTEM",importance:"IMPORTANT",detailType:"STATUS"}]);renderList([row]);expect(getApplicationTimeline).not.toHaveBeenCalled();await user.click(screen.getByRole("button",{name:/Expand history/}));expect(await screen.findByText("Imported")).toBeVisible();expect(getApplicationTimeline).toHaveBeenCalledWith(101);});
});
