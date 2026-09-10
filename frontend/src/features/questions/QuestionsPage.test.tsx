import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import QuestionsPage from "./QuestionsPage";
import * as api from "./questionsApi";
import { getApplications, getApplicationAutomation, getApplicationPreparation,
  getPreparationCompletion, getResumeUploadStatus } from "../applications/api/applicationsApi";
import { getApprovedAnswers } from "../answers/api/approvedAnswersApi";

vi.mock("./questionsApi");
vi.mock("../applications/api/applicationsApi", () => ({ getApplications: vi.fn(), getApplicationAutomation: vi.fn(), getApplicationPreparation:vi.fn(), getPreparationCompletion:vi.fn(), getResumeUploadStatus:vi.fn() }));
vi.mock("../answers/api/approvedAnswersApi", () => ({ getApprovedAnswers: vi.fn() }));

const question: api.Question = { id: 1, applicationId: 7, jobOpportunityId: 12,
  companyName: "GitHub", positionTitle: "Engineer", lifecycleStatus: "SAVED",
  canonicalQuestionKey: "why_this_role", questionText: "Why this role?",
  answerType: "TEXT", required: true, classification: "CONTEXTUAL",
  status: "UNANSWERED", mappingState: null, authoritySource: "NO_TRUSTED_ANSWER",
  readiness: "UNRESOLVED", blocking: true, proposedAnswer: null, approvedAnswer: null,
  approvedAnswerId: null, source: "MANUAL", notes: null };

describe("QuestionsPage", () => {
  beforeEach(() => {
    vi.mocked(api.getQuestions).mockReset();
    vi.mocked(api.getQuestionMappings).mockReset();
    vi.mocked(api.confirmQuestionMapping).mockReset();
    vi.mocked(api.revokeQuestionMapping).mockReset();
    vi.mocked(api.intentionallyUnmapQuestion).mockReset();
    vi.mocked(api.getPreparationPlan).mockReset();
    vi.mocked(api.getPreparationApproval).mockReset();
    vi.mocked(api.approvePreparation).mockReset();
    vi.mocked(api.revokePreparationApproval).mockReset();
    vi.mocked(api.getPreparationWorkflow).mockReset();
    vi.mocked(api.savePreparationResponse).mockReset();
    vi.mocked(api.continuePreparation).mockReset();
    vi.mocked(api.continuePreparation).mockResolvedValue({state:"STARTING",preparationApprovalId:1,executionAuthorizationId:2,approvedFieldPlanId:3,message:"Preparing application…"});
    vi.mocked(api.approvePreparationResponse).mockReset();
    vi.mocked(api.revokePreparationResponse).mockReset();
    vi.mocked(api.completePreparationReview).mockReset();
    vi.mocked(api.getResumeUploadEligibility).mockReset();
    vi.mocked(api.authorizeResumeUpload).mockReset();
    vi.mocked(api.getSubmissionReadiness).mockReset();
    vi.mocked(api.authorizeSubmission).mockReset();
    vi.mocked(getApplications).mockReset();
    vi.mocked(getApplicationAutomation).mockReset();
    vi.mocked(getApplicationPreparation).mockReset();
    vi.mocked(getPreparationCompletion).mockReset();
    vi.mocked(getResumeUploadStatus).mockReset();
    vi.mocked(getApprovedAnswers).mockReset();
    vi.mocked(api.getQuestions).mockResolvedValue([]);
    vi.mocked(getApplications).mockResolvedValue([{ id: 7, companyName: "GitHub",
      positionTitle: "Engineer" } as never]);
    vi.mocked(getApprovedAnswers).mockResolvedValue([]);
    vi.mocked(getApplicationAutomation).mockResolvedValue({ id: 1,
      applicationId: 7, state: "NEEDS_ANSWERS", submissionMode: "PREPARE_ONLY",
      atsType: "UNKNOWN", unresolvedRequiredCount: 2, needsReviewCount: 1,
      blockerCount: 0, blockReason: null, approvedForPrepAt: null,
      readyForReviewAt: null, approvedToSubmitAt: null,
      updatedAt: "2026-08-18T12:00:00Z" });
    vi.mocked(getApplicationPreparation).mockResolvedValue({capability:"SESSION_ONLY",session:null});
    vi.mocked(getResumeUploadStatus).mockResolvedValue({resultId:null,interactionStatus:null,interactionAttempted:false,
      verificationId:null,providerOutcome:null,materialSatisfaction:"NOT_SATISFIED",summary:"No resume upload interaction has been recorded.",observedAt:null});
    vi.mocked(api.getQuestionMappings).mockResolvedValue({ applicationId: 7,
      snapshotId: 3, canonicalKeys: [], questions: [] });
    vi.mocked(api.getPreparationPlan).mockResolvedValue({ applicationId:7,snapshotId:3,snapshotFingerprint:"fp",items:[],summary:{totalActiveObservedInputs:0,requiredCount:0,optionalCount:0,readyRequired:0,blockedRequired:0,optionalUnresolved:0,intentionallyUnmapped:0,automationReady:true,blockers:[]} });
    vi.mocked(api.getPreparationApproval).mockResolvedValue({applicationId:7,schemaVersion:"1",currentPlanHash:"a".repeat(64),status:"NONE",integrity:null,executable:false,approvalId:null,version:null,sessionId:null,snapshotId:3,snapshotFingerprint:"fp",approvedPlanHash:null,approvalSource:null,approvedAt:null,revokedAt:null,items:[]});
  });
  it("shows a concise human-input workflow and keeps technical lineage collapsed",async()=>{
    vi.mocked(api.getPreparationWorkflow).mockResolvedValue({applicationId:7,company:"FutureFit AI",role:"Software Engineer",state:"WAITING_FOR_USER_INPUT",totalRequirements:7,readyCount:3,completedCount:3,needsInputCount:1,waitingMaterialCount:1,waitingVerificationCount:0,blockers:[],manualReviewComplete:false,readyForSubmission:false,nextAction:"NONE",humanRequests:[{requirementId:"work-auth",category:"CONTEXTUAL_DECISION",question:"Are you authorized to work in this location?",expectedAnswerType:"BOOLEAN",required:true,reason:"Explicit decision required",reusableAllowed:false}],optionalRequests:[],responses:[],advanced:{sessionId:33,snapshotId:40,snapshotFingerprint:"a".repeat(64),preparationApprovalId:28}});
    const saved:api.PreparationWorkflow={...(await api.getPreparationWorkflow(7))!,humanRequests:[],needsInputCount:0,state:"WAITING_FOR_MATERIAL",nextAction:"MATERIAL_UPLOAD_AUTHORIZATION_REQUIRED",responses:[{id:9,requirementId:"work-auth",category:"CONTEXTUAL_DECISION",expectedAnswerType:"BOOLEAN",answerScope:"APPLICATION_ONLY",status:"APPROVED",userConfirmed:true,createdAt:"2026-08-26T00:00:00Z",approvedAt:"2026-08-26T00:00:00Z",revokedAt:null}]};
    vi.mocked(api.savePreparationResponse).mockResolvedValue(saved);const user=userEvent.setup();render(<MemoryRouter><QuestionsPage/></MemoryRouter>);await screen.findByRole("option",{name:/github — engineer/i});await user.selectOptions(screen.getByLabelText(/^application/i),"7");
    expect(await screen.findByRole("heading",{name:"CareerOS preparation"})).toBeVisible();expect(screen.getByText("FutureFit AI — Software Engineer")).toBeVisible();expect(screen.getByText(/1 questions/i)).toBeVisible();expect(screen.queryByText(/work-auth/i)).not.toBeInTheDocument();expect(screen.getByText(/session 33.*snapshot 40/i)).not.toBeVisible();
    await user.selectOptions(screen.getByLabelText(/authorized to work/i),"Yes");await user.click(screen.getByRole("button",{name:"Save and continue"}));
    expect(api.savePreparationResponse).toHaveBeenCalledWith(7,{requirementId:"work-auth",answer:"Yes",answerScope:"APPLICATION_ONLY",userConfirmed:true});expect(await screen.findByText(/upload permission is required/i)).toBeVisible();const advanced=screen.getByText("Advanced preparation details").closest("details")!;expect(advanced).not.toHaveAttribute("open");expect(screen.getByText(/nothing has been submitted/i)).toBeVisible();
  });
  it("offers reusable scope only for an authoritatively reusable request",async()=>{
    const workflow:api.PreparationWorkflow={applicationId:7,company:"FutureFit AI",role:"Software Engineer",state:"WAITING_FOR_USER_INPUT",totalRequirements:1,readyCount:0,completedCount:0,needsInputCount:1,waitingMaterialCount:0,waitingVerificationCount:0,blockers:[],manualReviewComplete:false,readyForSubmission:false,nextAction:"NONE",humanRequests:[{requirementId:"phone-control",category:"KNOWN_DETERMINISTIC_PREFERENCE",question:"Phone number",expectedAnswerType:"TEXT",required:true,reason:"Explicit confirmation required",reusableAllowed:true}],optionalRequests:[],responses:[],advanced:{sessionId:33,snapshotId:40,snapshotFingerprint:"a".repeat(64),preparationApprovalId:28}};
    vi.mocked(api.getPreparationWorkflow).mockResolvedValue(workflow);vi.mocked(api.savePreparationResponse).mockResolvedValue({...workflow,humanRequests:[],needsInputCount:0,state:"READY_FOR_REVIEW"});const user=userEvent.setup();render(<MemoryRouter><QuestionsPage/></MemoryRouter>);await screen.findByRole("option",{name:/github — engineer/i});await user.selectOptions(screen.getByLabelText(/^application/i),"7");await user.type(await screen.findByLabelText(/phone number/i),"555-0100");await user.click(screen.getByLabelText(/remember this explicitly approved answer/i));await user.click(screen.getByRole("button",{name:"Save and continue"}));expect(api.savePreparationResponse).toHaveBeenCalledWith(7,{requirementId:"phone-control",answer:"555-0100",answerScope:"REUSABLE_WITH_EXPLICIT_APPROVAL",userConfirmed:true});
  });
  it("keeps optional input visible and required unsupported controls safely blocked",async()=>{
    vi.mocked(api.getPreparationWorkflow).mockResolvedValue({applicationId:7,company:"Fixture Co",role:"Platform Engineer",state:"BLOCKED_UNSUPPORTED",totalRequirements:6,readyCount:3,completedCount:3,needsInputCount:0,waitingMaterialCount:0,waitingVerificationCount:0,blockers:["CareerOS cannot safely complete a required application control; handle it manually"],manualReviewComplete:false,readyForSubmission:false,nextAction:"NONE",humanRequests:[],optionalRequests:[{requirementId:"relocation-control",category:"CONTEXTUAL_DECISION",question:"Willing to relocate?",expectedAnswerType:"BOOLEAN",required:false,reason:"Optional preference",reusableAllowed:false}],responses:[],advanced:{sessionId:33,snapshotId:40,snapshotFingerprint:"a".repeat(64),preparationApprovalId:28}});const user=userEvent.setup();render(<MemoryRouter><QuestionsPage/></MemoryRouter>);await screen.findByRole("option",{name:/github — engineer/i});await user.selectOptions(screen.getByLabelText(/^application/i),"7");expect(await screen.findByRole("heading",{name:"Optional"})).toBeVisible();expect(screen.getByLabelText(/willing to relocate/i)).toHaveValue("");expect(screen.getByRole("alert")).toHaveTextContent(/cannot safely complete/i);expect(screen.queryByText(/relocation-control/i)).not.toBeInTheDocument();expect(screen.getByText(/nothing has been submitted/i)).toBeVisible();
  });
  it("requires explicit material authorization and distinguishes indeterminate verification",async()=>{
    const waiting:api.PreparationWorkflow={applicationId:7,company:"Fixture Co",role:"Platform Engineer",state:"WAITING_FOR_MATERIAL",totalRequirements:5,readyCount:4,completedCount:3,needsInputCount:0,waitingMaterialCount:1,waitingVerificationCount:0,blockers:[],manualReviewComplete:false,readyForSubmission:false,nextAction:"MATERIAL_UPLOAD_AUTHORIZATION_REQUIRED",humanRequests:[],optionalRequests:[],responses:[],advanced:{sessionId:33,snapshotId:40,snapshotFingerprint:"a".repeat(64),preparationApprovalId:28}};vi.mocked(api.getPreparationWorkflow).mockResolvedValue(waiting);vi.mocked(api.getPreparationApproval).mockResolvedValue({applicationId:7,schemaVersion:"1",currentPlanHash:"b".repeat(64),status:"CURRENT",integrity:"MATCHING",executable:true,approvalId:28,version:1,sessionId:33,snapshotId:40,snapshotFingerprint:"a".repeat(64),approvedPlanHash:"b".repeat(64),approvalSource:"USER",approvedAt:"2026-08-26T00:00:00Z",revokedAt:null,items:[]});vi.mocked(api.getResumeUploadEligibility).mockResolvedValue({eligible:true,reasonCode:null,reason:null,applicationId:7,sessionId:33,snapshotId:40,preparationApprovalId:28,executionAuthorizationId:27,approvedFieldPlanId:15,materialId:1,activeAuthorizationId:null});vi.mocked(api.authorizeResumeUpload).mockResolvedValue({});vi.mocked(api.getPreparationWorkflow).mockResolvedValueOnce(waiting).mockResolvedValueOnce({...waiting,state:"WAITING_FOR_PROVIDER_VERIFICATION",nextAction:"NONE",waitingMaterialCount:0,waitingVerificationCount:1});const user=userEvent.setup();render(<MemoryRouter><QuestionsPage/></MemoryRouter>);await screen.findByRole("option",{name:/github — engineer/i});await user.selectOptions(screen.getByLabelText(/^application/i),"7");await user.click(await screen.findByRole("button",{name:/authorize resume upload/i}));expect(api.authorizeResumeUpload).toHaveBeenCalledWith(7,expect.objectContaining({careerMaterialId:1,acknowledged:true}));expect(await screen.findByRole("heading",{name:/checking resume attachment/i})).toBeVisible();expect(screen.getByText(/waiting for upload evidence that is safe enough to continue/i)).toBeVisible();expect(api.authorizeSubmission).not.toHaveBeenCalled();
  });
  it("completes final review explicitly and stops at submission authorization",async()=>{
    const review:api.PreparationWorkflow={applicationId:7,company:"Fixture Co",role:"Platform Engineer",state:"READY_FOR_REVIEW",totalRequirements:8,readyCount:7,completedCount:3,needsInputCount:0,waitingMaterialCount:0,waitingVerificationCount:0,blockers:[],manualReviewComplete:false,readyForSubmission:false,nextAction:"MANUAL_REVIEW_REQUIRED",humanRequests:[],optionalRequests:[{requirementId:"relocation",category:"CONTEXTUAL_DECISION",question:"Willing to relocate?",expectedAnswerType:"BOOLEAN",required:false,reason:"Optional",reusableAllowed:false}],responses:[],advanced:{sessionId:33,snapshotId:40,snapshotFingerprint:"a".repeat(64),preparationApprovalId:28}};const ready={...review,state:"READY_FOR_SUBMISSION",manualReviewComplete:true,readyForSubmission:true,nextAction:"SUBMISSION_AUTHORIZATION_REQUIRED"};vi.mocked(api.getPreparationWorkflow).mockResolvedValue(review);vi.mocked(api.completePreparationReview).mockResolvedValue(ready);const user=userEvent.setup();render(<MemoryRouter><QuestionsPage/></MemoryRouter>);await screen.findByRole("option",{name:/github — engineer/i});await user.selectOptions(screen.getByLabelText(/^application/i),"7");expect(await screen.findByRole("heading",{name:"Preparation complete"})).toBeVisible();await user.click(screen.getByRole("button",{name:"Complete final review"}));expect(api.completePreparationReview).toHaveBeenCalledWith(7);expect(await screen.findByRole("heading",{name:"Ready to submit"})).toBeVisible();expect(screen.getByText(/approval is required for one final submission attempt/i)).toBeVisible();expect(screen.getByText(/nothing has been submitted/i)).toBeVisible();expect(api.authorizeSubmission).not.toHaveBeenCalled();
  });
  it("requires the second explicit Submit Application confirmation",async()=>{
    const ready:api.PreparationWorkflow={applicationId:7,company:"Fixture Co",role:"Platform Engineer",state:"READY_FOR_SUBMISSION",totalRequirements:3,readyCount:3,completedCount:2,needsInputCount:0,waitingMaterialCount:0,waitingVerificationCount:0,blockers:[],manualReviewComplete:true,readyForSubmission:true,nextAction:"SUBMISSION_AUTHORIZATION_REQUIRED",humanRequests:[],optionalRequests:[],responses:[],advanced:{sessionId:33,snapshotId:40,snapshotFingerprint:"a".repeat(64),preparationApprovalId:28}};
    vi.mocked(api.getPreparationWorkflow).mockResolvedValue(ready);vi.mocked(api.getSubmissionReadiness).mockResolvedValue({eligible:true,reasonCode:null,reason:null,applicationId:7,sessionId:33,snapshotId:40,preparationApprovalId:28,executionAuthorizationId:27,approvedFieldPlanId:15,planHash:"b".repeat(64)});
    const user=userEvent.setup();render(<MemoryRouter><QuestionsPage/></MemoryRouter>);await screen.findByRole("option",{name:/github — engineer/i});await user.selectOptions(screen.getByLabelText(/^application/i),"7");
    await user.click(await screen.findByRole("button",{name:"Submit Application"}));expect(api.authorizeSubmission).not.toHaveBeenCalled();expect(screen.getByRole("dialog")).toHaveTextContent(/send the application to the employer/i);
    await user.click(screen.getByRole("button",{name:"Cancel"}));expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    await user.click(screen.getByRole("button",{name:"Submit Application"}));await user.click(screen.getByRole("dialog").querySelector('button')!);expect(api.authorizeSubmission).toHaveBeenCalledTimes(1);
  });
  it("makes READY_FOR_REVIEW a concise manual-review workflow with technical details collapsed",async()=>{
    vi.mocked(getApplicationAutomation).mockResolvedValue({id:1,applicationId:7,state:"APPROVED_FOR_PREP",submissionMode:"PREPARE_ONLY",atsType:"ASHBY",unresolvedRequiredCount:0,needsReviewCount:0,blockerCount:0,blockReason:null,approvedForPrepAt:"2026-08-20T12:00:00Z",readyForReviewAt:null,approvedToSubmitAt:null,updatedAt:"2026-08-20T12:00:00Z"});
    vi.mocked(getApplicationPreparation).mockResolvedValue({capability:"READY_FOR_REVIEW",session:{id:33,applicationId:7,formTargetId:4,previousSessionId:null,state:"READY_FOR_REVIEW",normalizedFormUrl:"https://jobs.ashbyhq.com/acme/1",startedAt:"2026-08-20T12:00:00Z",lastProgressAt:"2026-08-20T12:05:00Z",completedAt:"2026-08-20T12:05:00Z",createdAt:"2026-08-20T12:00:00Z",updatedAt:"2026-08-20T12:05:00Z"}});
    vi.mocked(getPreparationCompletion).mockResolvedValue({applicationId:7,sessionId:33,preparationApprovalId:28,approvalVersion:3,executionAuthorizationId:27,approvedFieldPlanId:15,planHash:"a".repeat(64),snapshotId:40,snapshotFingerprint:"b".repeat(64),completedAt:"2026-08-20T12:05:00Z",plannedCount:3,preparedCount:3,failedCount:0,skippedCount:0,fields:[{externalId:"name-id",canonicalKey:"full_name",answerType:"TEXT",outcome:"PREPARED",safeMessage:null,preparedAt:"2026-08-20T12:04:00Z"},{externalId:"email-id",canonicalKey:"email",answerType:"TEXT",outcome:"PREPARED",safeMessage:null,preparedAt:"2026-08-20T12:04:00Z"},{externalId:"linkedin-id",canonicalKey:"linkedin_url",answerType:"TEXT",outcome:"PREPARED",safeMessage:null,preparedAt:"2026-08-20T12:04:00Z"}],intentionallyUnmappedCount:4,materials:[{externalId:"resume-id",required:true,materialId:1,materialType:"RESUME",readinessState:"READY"}],uploadAuthorized:false,submissionMode:"PREPARE_ONLY",state:"READY_FOR_REVIEW"});
    vi.mocked(getResumeUploadStatus).mockResolvedValue({resultId:7,interactionStatus:"INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION",
      interactionAttempted:true,verificationId:9,providerOutcome:"PROVIDER_ACCEPTED",materialSatisfaction:"VERIFIED_ATTACHED",
      summary:"Resume upload verified by the application provider.",observedAt:"2026-08-24T20:00:00Z"});
    const contextual=["Work authorization","Sponsorship","NYC / two-day onsite","Relocation without assistance"];
    vi.mocked(api.getPreparationPlan).mockResolvedValue({applicationId:7,snapshotId:40,snapshotFingerprint:"fp",items:[
      ...[["name-id","Name","full_name"],["email-id","Email","email"],["linkedin-id","LinkedIn Profile","linkedin_url"]].map(([externalId,label,canonicalKey],displayOrder)=>({kind:"QUESTION" as const,externalId,label,required:true,inputType:"TEXT",canonicalKey,mappingState:"CONFIRMED",authoritySource:"VERIFIED_APPLICANT_PROFILE",status:"READY" as const,blocker:false,safeValue:null,artifactId:null,artifactName:null,explanation:"Prepared",displayOrder})),
      ...contextual.map((label,index)=>({kind:"QUESTION" as const,externalId:`context-${index}`,label,required:false,inputType:"BOOLEAN",canonicalKey:null,mappingState:"INTENTIONALLY_UNMAPPED",authoritySource:"NO_TRUSTED_ANSWER",status:"INTENTIONALLY_UNMAPPED" as const,blocker:false,safeValue:null,artifactId:null,artifactName:null,explanation:"Manual review",displayOrder:index+3})),
      {kind:"UPLOAD",externalId:"resume-id",label:"Resume",required:true,inputType:"UPLOAD_RESUME",canonicalKey:null,mappingState:null,authoritySource:"APPLICATION_SELECTION",status:"READY",blocker:false,safeValue:null,artifactId:1,artifactName:"Selected resume",explanation:"Not uploaded",displayOrder:7}],summary:{totalActiveObservedInputs:8,requiredCount:4,optionalCount:4,readyRequired:4,blockedRequired:0,optionalUnresolved:4,intentionallyUnmapped:4,automationReady:true,blockers:[]}});
    vi.mocked(api.getQuestionMappings).mockResolvedValue({applicationId:7,snapshotId:40,canonicalKeys:[],questions:contextual.map((questionText,index)=>({mappingId:index+1,observedQuestionId:index+1,externalQuestionId:`context-${index}`,questionText,answerType:"BOOLEAN",required:false,options:[{id:index+1,externalOptionId:"yes",value:"yes",label:"Yes",displayOrder:0,active:true},{id:index+10,externalOptionId:"no",value:"no",label:"No",displayOrder:1,active:true}],formIdentity:{normalizedFormUrl:"https://jobs.ashbyhq.com/acme/1",externalRequisitionId:null,externalFormKey:"form-1"},mappingState:"INTENTIONALLY_UNMAPPED",canonicalQuestionKey:null,mappingSource:"USER",mappingConfidence:null,userConfirmed:true,confirmedAt:"2026-08-20T12:00:00Z",revokedAt:null,suggestions:[],unsafeMappings:[],authorityPreview:{source:"NO_TRUSTED_ANSWER",available:false}}))});
    const user=userEvent.setup();render(<MemoryRouter><QuestionsPage/></MemoryRouter>);await screen.findByRole("option",{name:/github — engineer/i});await user.selectOptions(screen.getByLabelText(/^application/i),"7");
    expect(await screen.findByRole("heading",{name:"Supervised preparation completed"})).toBeVisible();expect(screen.getByText(/3 of 3 approved text fields were filled successfully/i)).toBeVisible();const prepared=within(screen.getByRole("heading",{name:"Historical preparation result"}).closest("section")!).getAllByRole("listitem");expect(prepared[0]).toHaveTextContent(/name.*filled during supervised preparation/i);expect(prepared[1]).toHaveTextContent(/email.*filled during supervised preparation/i);expect(prepared[2]).toHaveTextContent(/linkedin profile.*filled during supervised preparation/i);expect(screen.getByText(/not retained when ashby was reopened/i)).toBeVisible();expect(screen.getByText(/separate explicit permission to restore.*upload/i)).toBeVisible();expect(screen.getByText(/resume selected/i)).toHaveTextContent(/Provider verified/i);expect(screen.getByText(/resume upload verified by the application provider/i)).toBeVisible();contextual.forEach((label)=>expect(screen.getByText(label,{selector:"strong"})).toBeVisible());expect(screen.getByText(/nothing has been submitted/i)).toBeVisible();expect(screen.getByText(/approved for preparation only/i)).toBeVisible();expect(screen.queryByRole("button",{name:/restore|upload|submit/i})).not.toBeInTheDocument();
    const advanced=screen.getByText("Advanced preparation details").closest("details")!;expect(advanced).not.toHaveAttribute("open");expect(screen.queryByText(/question mapping review/i)).not.toBeInTheDocument();expect(screen.queryByText(/form-1/)).not.toBeInTheDocument();expect(screen.queryByRole("button",{name:/submit/i})).not.toBeInTheDocument();
  });
  it("renders navigation-safe empty state without submission controls", async () => {
    render(<MemoryRouter><QuestionsPage /></MemoryRouter>);
    expect(await screen.findByText(/no saved Application Answers yet/i)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /submit application/i })).not.toBeInTheDocument();
  });
  it("previews templates and creates only selected questions", async () => {
    vi.mocked(api.getTemplates).mockResolvedValue([
      { id: 1, jobFamily: "SOFTWARE_ENGINEER", seniority: null,
        canonicalQuestionKey: "github_url", representativeQuestion: "GitHub URL?",
        answerType: "TEXT", classification: "VERIFIED_REUSABLE",
        requiredByDefault: false, common: true },
      { id: 2, jobFamily: "SOFTWARE_ENGINEER", seniority: null,
        canonicalQuestionKey: "why_this_role", representativeQuestion: "Why this role?",
        answerType: "TEXT", classification: "CONTEXTUAL",
        requiredByDefault: false, common: true },
    ]);
    vi.mocked(api.addTemplates).mockResolvedValue([]);
    const user = userEvent.setup(); render(<MemoryRouter><QuestionsPage /></MemoryRouter>);
    await screen.findByText(/no saved Application Answers/i);
    await screen.findByRole("option", { name: /github — engineer/i });
    await user.selectOptions(screen.getByLabelText(/^application/i), "7");
    await user.click(screen.getByRole("button", { name: /preview templates/i }));
    await user.click(await screen.findByLabelText("GitHub URL?"));
    await user.click(screen.getByRole("button", { name: /add selected questions/i }));
    expect(api.addTemplates).toHaveBeenCalledWith(7, [2]);
  });
  it("supports manual answers and blocker presentation", async () => {
    vi.mocked(api.getQuestions).mockResolvedValue([{ ...question, status: "BLOCKED", readiness: "BLOCKED" }]);
    vi.mocked(api.answerQuestion).mockResolvedValue({ ...question, status: "ANSWERED",
      proposedAnswer: "Because it fits" });
    const user = userEvent.setup(); render(<MemoryRouter><QuestionsPage /></MemoryRouter>);
    await screen.findByRole("option", { name: /github — engineer/i });
    expect(await screen.findByText(/1 blockers/i)).toBeInTheDocument();
    await user.type(screen.getByLabelText("Answer"), "Because it fits");
    await user.click(screen.getByRole("button", { name: /save answer/i }));
    expect(api.answerQuestion).toHaveBeenCalledWith(1, "Because it fits");
    expect(screen.getByRole("link", { name: /back to application tracker/i }))
      .toHaveAttribute("href", "/applications?editJob=12");
  });
  it("separates persisted unanswered state from trusted dynamic readiness accessibly", async () => {
    vi.mocked(api.getQuestions).mockResolvedValue([{ ...question,
      canonicalQuestionKey: "email", questionText: "Email", source: "ATS",
      mappingState: "CONFIRMED", authoritySource: "VERIFIED_APPLICANT_PROFILE",
      readiness: "READY", blocking: false }]);
    render(<MemoryRouter><QuestionsPage /></MemoryRouter>);
    const card=(await screen.findByText(/^Email/)).closest("article")!;
    expect(card).toHaveTextContent(/Readiness: Ready/i);
    expect(card).toHaveTextContent(/Mapping: Confirmed/i);
    expect(card).toHaveTextContent(/Answer authority: Verified Applicant Profile/i);
    expect(card).toHaveTextContent(/Persisted answer state: Unanswered/i);
    expect(screen.getByText(/1 ready · 0 unresolved · 0 blockers/i)).toBeInTheDocument();
  });
  it.skip("legacy mapping-management UI is removed", async () => {
    vi.mocked(api.getQuestionMappings).mockResolvedValue({ applicationId: 7, snapshotId: 3,
      canonicalKeys: [{ canonicalQuestionKey: "github_url", representativeQuestion: "GitHub URL?",
        answerType: "TEXT", classification: "VERIFIED_REUSABLE", sources: ["APPLICANT_PROFILE"] }],
      questions: [{ mappingId: null, observedQuestionId: 8, externalQuestionId: "candidate-github",
        questionText: "Provide your GitHub profile", answerType: "TEXT", required: true,
        options: [{ id: 1, externalOptionId: "yes", value: "yes", label: "Yes", displayOrder: 0, active: true }],
        formIdentity: { normalizedFormUrl: "https://jobs.ashbyhq.com/acme/1",
          externalRequisitionId: "REQ-1", externalFormKey: "form-1" }, mappingState: "UNCONFIRMED",
        canonicalQuestionKey: null, mappingSource: null, mappingConfidence: null,
        userConfirmed: false, confirmedAt: null, revokedAt: null,
        suggestions: [{ canonicalKey: "github_url", representativeQuestion: "GitHub URL?",
          source: "EXACT_TEXT", confidence: 0.95,
          rationale: "Exact normalized wording; review is required." }], unsafeMappings: [],
        authorityPreview: { source: "NO_TRUSTED_ANSWER", available: false } }] });
    vi.mocked(api.confirmQuestionMapping).mockResolvedValue({} as never);
    const user = userEvent.setup(); render(<MemoryRouter><QuestionsPage /></MemoryRouter>);
    await screen.findByRole("option", { name: /github — engineer/i });
    await user.selectOptions(await screen.findByLabelText(/^application/i), "7");
    expect(await screen.findByText(/provide your github profile/i)).toBeInTheDocument();
    expect(screen.getByText(/options: yes/i)).toBeInTheDocument();
    expect(screen.getByText(/form-1/i)).toBeInTheDocument();
    expect(screen.getByText(/deterministic candidate/i)).toBeInTheDocument();
    expect(screen.queryByText(/ai suggestion/i)).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: /^confirm mapping$/i }));
    expect(api.confirmQuestionMapping).toHaveBeenCalledWith(
      7, "candidate-github", "github_url", "SOFTWARE_ENGINEER", "");
  });
  it.skip("legacy mapping revocation UI is removed", async () => {
    vi.mocked(api.getQuestionMappings).mockResolvedValue({ applicationId: 7, snapshotId: 3,
      canonicalKeys: [{ canonicalQuestionKey: "email", representativeQuestion: "Email",
        answerType: "TEXT", classification: "VERIFIED_REUSABLE", sources: ["APPLICANT_PROFILE"] }],
      questions: [{ mappingId: 9, observedQuestionId: 8, externalQuestionId: "email-field",
        questionText: "Email", answerType: "TEXT", required: true, options: [],
        formIdentity: { normalizedFormUrl: "https://jobs.ashbyhq.com/acme/1",
          externalRequisitionId: null, externalFormKey: "form-1" }, mappingState: "CONFIRMED",
        canonicalQuestionKey: "email", mappingSource: "USER", mappingConfidence: 1,
        userConfirmed: true, confirmedAt: "2026-08-18T12:00:00Z", revokedAt: null,
        suggestions: [], unsafeMappings: [], authorityPreview: { source: "VERIFIED_APPLICANT_PROFILE", available: true } }] });
    vi.mocked(api.revokeQuestionMapping).mockResolvedValue({} as never);
    const user = userEvent.setup(); render(<MemoryRouter><QuestionsPage /></MemoryRouter>);
    await screen.findByRole("option", { name: /github — engineer/i });
    await user.selectOptions(await screen.findByLabelText(/^application/i), "7");
    expect(screen.queryByLabelText(/canonical careeros key/i)).not.toBeInTheDocument();
    await user.click(screen.getByText(/Question preparation tools|Advanced mapping/i));
    await user.click(await screen.findByRole("button",{name:/change mapping for email/i}));
    expect(screen.getByLabelText(/canonical careeros key/i)).toBeVisible();
    await user.click(await screen.findByRole("button", { name: /revoke mapping/i }));
    expect(api.revokeQuestionMapping).toHaveBeenCalledWith(7, 9);
  });

  it.skip("legacy raw mapping diagnostics are removed", async () => {
    vi.mocked(api.getQuestionMappings).mockResolvedValue({ applicationId: 7, snapshotId: 3,
      canonicalKeys: [{ canonicalQuestionKey: "full_name", representativeQuestion: "Full name",
        answerType: "TEXT", classification: "VERIFIED_REUSABLE", sources: ["APPLICANT_PROFILE"] }],
      questions: [
        { mappingId: null, observedQuestionId: 8, externalQuestionId: "name", questionText: "Name",
          answerType: "TEXT", required: true, options: [], formIdentity: { normalizedFormUrl: "https://jobs.ashbyhq.com/acme/1", externalRequisitionId: null, externalFormKey: "form-1" },
          mappingState: "UNCONFIRMED", canonicalQuestionKey: null, mappingSource: null, mappingConfidence: null,
          userConfirmed: false, confirmedAt: null, revokedAt: null,
          suggestions: [{ canonicalKey: "full_name", representativeQuestion: "Full name", source: "DETERMINISTIC_ALIAS", confidence: 1, rationale: "Exact deterministic alias; confirmation required." }],
          unsafeMappings: [{ canonicalKey: "first_name", reasonCode: "INCOMPLETE_NAME", explanation: "ATS requests a complete name; first_name is incomplete." }],
          authorityPreview: { source: "VERIFIED_APPLICANT_PROFILE", available: true } },
        { mappingId: 10, observedQuestionId: 9, externalQuestionId: "onsite", questionText: "NYC area and two days onsite?",
          answerType: "BOOLEAN", required: false, options: [], formIdentity: { normalizedFormUrl: "https://jobs.ashbyhq.com/acme/1", externalRequisitionId: null, externalFormKey: "form-1" },
          mappingState: "INTENTIONALLY_UNMAPPED", canonicalQuestionKey: null, mappingSource: "USER", mappingConfidence: null,
          userConfirmed: true, confirmedAt: null, revokedAt: "2026-08-18T12:00:00Z", suggestions: [],
          unsafeMappings: [{ canonicalKey: "required_onsite_schedule", reasonCode: "COMPOSITE_LOCATION_AND_SCHEDULE", explanation: "ATS question also requires a current-location condition." }],
          authorityPreview: { source: "NO_TRUSTED_ANSWER", available: false } },
      ] });
    vi.mocked(api.confirmQuestionMapping).mockResolvedValue({} as never);
    const user=userEvent.setup();render(<MemoryRouter><QuestionsPage /></MemoryRouter>);
    await screen.findByRole("option",{name:/github — engineer/i});await user.selectOptions(await screen.findByLabelText(/^application/i),"7");
    expect(await screen.findByText("Name")).toBeInTheDocument();
    expect(screen.queryByText(/no application questions yet/i)).not.toBeInTheDocument();
    const nameCard=screen.getByText("Name").closest("article")!;
    const onsiteCard=screen.getByText("NYC area and two days onsite?").closest("article")!;
    expect(nameCard).toHaveTextContent(/Required.*Needs Mapping.*Blocker/i);
    expect(onsiteCard).toHaveTextContent(/Optional.*Intentionally Unmapped/i);
    expect(within(nameCard).getByText(/Answer authority:/i)).toHaveTextContent(/Verified Applicant Profile/i);
    expect(screen.getByText(/first_name is incomplete/i)).toBeInTheDocument();
    expect(screen.getByText(/current-location condition/i)).toBeInTheDocument();
    await user.click(screen.getByRole("button",{name:/confirm exact mapping: full_name/i}));
    expect(api.confirmQuestionMapping).toHaveBeenCalledWith(7,"name","full_name","SOFTWARE_ENGINEER","");
  });

  it.skip("legacy intentionally-unmapped controls are removed", async () => {
    vi.mocked(api.getQuestionMappings).mockResolvedValue({ applicationId: 7, snapshotId: 3, canonicalKeys: [], questions: [{
      mappingId: null, observedQuestionId: 11, externalQuestionId: "work-auth", questionText: "Work authorization?", answerType: "BOOLEAN", required: false, options: [],
      formIdentity: { normalizedFormUrl: "https://jobs.ashbyhq.com/acme/1", externalRequisitionId: null, externalFormKey: "form-1" }, mappingState: "UNCONFIRMED", canonicalQuestionKey: null, mappingSource: null, mappingConfidence: null, userConfirmed: false, confirmedAt: null, revokedAt: null, suggestions: [], unsafeMappings: [], authorityPreview: { source: "NO_TRUSTED_ANSWER", available: false },
    }] });
    vi.mocked(api.intentionallyUnmapQuestion).mockResolvedValue({} as never);
    const user=userEvent.setup();render(<MemoryRouter><QuestionsPage /></MemoryRouter>);await screen.findByRole("option",{name:/github — engineer/i});await user.selectOptions(await screen.findByLabelText(/^application/i),"7");
    await user.click(await screen.findByRole("button",{name:/keep intentionally unmapped/i}));
    expect(api.intentionallyUnmapQuestion).toHaveBeenCalledWith(7,"work-auth");
  });

  it("shows loading then an all-ready preparation plan without execute controls", async()=>{
    let resolvePlan!:(value:api.PreparationPlan)=>void;vi.mocked(api.getPreparationPlan).mockReturnValue(new Promise((resolve)=>{resolvePlan=resolve;}));
    const user=userEvent.setup();render(<MemoryRouter><QuestionsPage /></MemoryRouter>);await screen.findByRole("option",{name:/github — engineer/i});await user.selectOptions(screen.getByLabelText(/^application/i),"7");expect(await screen.findByText(/loading preparation plan/i)).toBeInTheDocument();resolvePlan({applicationId:7,snapshotId:3,snapshotFingerprint:"fp",items:[{kind:"QUESTION",externalId:"name",label:"Name",required:true,inputType:"TEXT",canonicalKey:"full_name",mappingState:"CONFIRMED",authoritySource:"DERIVED_VERIFIED_VALUE",status:"READY",blocker:false,safeValue:"Ada Lovelace",artifactId:null,artifactName:null,explanation:"Trusted derived value.",displayOrder:0}],summary:{totalActiveObservedInputs:1,requiredCount:1,optionalCount:0,readyRequired:1,blockedRequired:0,optionalUnresolved:0,intentionallyUnmapped:0,automationReady:true,blockers:[]}});expect(await screen.findByText(/overall readiness:/i)).toHaveTextContent(/Ready/);expect(screen.getByText(/recognized this field safely/i)).toBeInTheDocument();expect(screen.getByText(/prepared value: ada lovelace/i)).toBeInTheDocument();expect(screen.queryByText(/derived verified value|canonical|mapping:/i)).not.toBeInTheDocument();expect(screen.queryByRole("button",{name:/execute|resume preparation/i})).not.toBeInTheDocument();
  });

  it("renders mapped-no-authority, contextual, intentional, optional, and upload states accessibly",async()=>{
    vi.mocked(api.getPreparationPlan).mockResolvedValue({applicationId:7,snapshotId:3,snapshotFingerprint:"fp",items:[
      {kind:"QUESTION",externalId:"email",label:"Email",required:true,inputType:"TEXT",canonicalKey:"email",mappingState:"CONFIRMED",authoritySource:"NO_TRUSTED_ANSWER",status:"BLOCKED_AUTHORITY",blocker:true,safeValue:null,artifactId:null,artifactName:null,explanation:"Mapping is confirmed, but no trusted answer authority is available.",displayOrder:0},
      {kind:"QUESTION",externalId:"auth",label:"Work authorization",required:false,inputType:"TEXT",canonicalKey:null,mappingState:"UNCONFIRMED",authoritySource:"NO_TRUSTED_ANSWER",status:"UNSUPPORTED",blocker:false,safeValue:null,artifactId:null,artifactName:null,explanation:"No safe general canonical contract exists.",displayOrder:1},
      {kind:"QUESTION",externalId:"onsite",label:"Onsite schedule",required:false,inputType:"BOOLEAN",canonicalKey:null,mappingState:"INTENTIONALLY_UNMAPPED",authoritySource:"NO_TRUSTED_ANSWER",status:"INTENTIONALLY_UNMAPPED",blocker:false,safeValue:null,artifactId:null,artifactName:null,explanation:"Optional ATS input was intentionally left unmapped.",displayOrder:2},
      {kind:"UPLOAD",externalId:"resume",label:"Resume",required:true,inputType:"UPLOAD_RESUME",canonicalKey:null,mappingState:null,authoritySource:"APPLICATION_SELECTION",status:"READY",blocker:false,safeValue:null,artifactId:1,artifactName:"Engineering Resume",explanation:"Approved internal artifact reference is available; no upload has occurred.",displayOrder:3}
    ],summary:{totalActiveObservedInputs:4,requiredCount:2,optionalCount:2,readyRequired:1,blockedRequired:1,optionalUnresolved:2,intentionallyUnmapped:1,automationReady:false,blockers:["Email: Mapping is confirmed, but no trusted answer authority is available."]}});
    const user=userEvent.setup();render(<MemoryRouter><QuestionsPage /></MemoryRouter>);await screen.findByRole("option",{name:/github — engineer/i});await user.selectOptions(screen.getByLabelText(/^application/i),"7");expect(await screen.findByRole("alert")).toHaveTextContent(/required items need your input/i);const emailCard=screen.getByText("Email").closest("article")!;expect(emailCard).toHaveTextContent(/Blocked Authority.*Blocker/i);expect(emailCard).toHaveTextContent(/required item needs your input/i);expect(screen.queryByText(/Mapping: Confirmed|canonical/i)).not.toBeInTheDocument();expect(screen.getByText("Work authorization").closest("article")).toHaveTextContent(/optional item may be left unanswered/i);expect(screen.getByText("Resume").closest("article")).toHaveTextContent(/Engineering Resume/);
  });

  it("surfaces preparation-plan loading errors",async()=>{vi.mocked(api.getPreparationPlan).mockRejectedValue(new Error("Plan unavailable"));const user=userEvent.setup();render(<MemoryRouter><QuestionsPage /></MemoryRouter>);await screen.findByRole("option",{name:/github — engineer/i});await user.selectOptions(screen.getByLabelText(/^application/i),"7");expect(await screen.findByRole("alert")).toHaveTextContent("Plan unavailable");});

  it("requires a ready reviewed plan and explicitly approves without execution controls",async()=>{
    vi.mocked(api.approvePreparation).mockResolvedValue({applicationId:7,schemaVersion:"1",currentPlanHash:"a".repeat(64),status:"CURRENT",integrity:"MATCHING",executable:true,approvalId:4,version:1,sessionId:8,snapshotId:3,snapshotFingerprint:"fp",approvedPlanHash:"a".repeat(64),approvalSource:"USER",approvedAt:"2026-08-20T12:00:00Z",revokedAt:null,items:[]});
    const user=userEvent.setup();render(<MemoryRouter><QuestionsPage /></MemoryRouter>);await screen.findByRole("option",{name:/github — engineer/i});await user.selectOptions(screen.getByLabelText(/^application/i),"7");
    expect(await screen.findByText(/approval freezes the exact prepared values/i)).toBeInTheDocument();await user.click(screen.getByRole("button",{name:"Approve Preparation"}));expect(api.approvePreparation).toHaveBeenCalledWith(7,"a".repeat(64));expect(await screen.findByRole("status")).toHaveTextContent(/Approved.*Current/i);expect(screen.queryByRole("button",{name:/execute|resume|submit/i})).not.toBeInTheDocument();
  });

  it("shows stale approval and disables approval for a blocked plan",async()=>{
    vi.mocked(api.getPreparationApproval).mockResolvedValue({applicationId:7,schemaVersion:"1",currentPlanHash:"b".repeat(64),status:"STALE",integrity:"DRIFTED",executable:false,approvalId:4,version:1,sessionId:8,snapshotId:3,snapshotFingerprint:"fp",approvedPlanHash:"a".repeat(64),approvalSource:"USER",approvedAt:"2026-08-20T12:00:00Z",revokedAt:null,items:[]});
    vi.mocked(api.getPreparationPlan).mockResolvedValue({applicationId:7,snapshotId:3,snapshotFingerprint:"fp",items:[{kind:"QUESTION",externalId:"email",label:"Email",required:true,inputType:"TEXT",canonicalKey:"email",mappingState:"CONFIRMED",authoritySource:"NO_TRUSTED_ANSWER",status:"BLOCKED_AUTHORITY",blocker:true,safeValue:null,artifactId:null,artifactName:null,explanation:"No trusted authority.",displayOrder:0}],summary:{totalActiveObservedInputs:1,requiredCount:1,optionalCount:0,readyRequired:0,blockedRequired:1,optionalUnresolved:0,intentionallyUnmapped:0,automationReady:false,blockers:["Email: No trusted authority."]}});
    const user=userEvent.setup();render(<MemoryRouter><QuestionsPage /></MemoryRouter>);await screen.findByRole("option",{name:/github — engineer/i});await user.selectOptions(screen.getByLabelText(/^application/i),"7");expect(await screen.findByText(/approved snapshot is stale/i)).toBeInTheDocument();expect(screen.queryByRole("button",{name:"Approve Preparation"})).not.toBeInTheDocument();expect(screen.getByText(/resolve all required blockers/i)).toBeInTheDocument();
  });

  it("shows an executed matching approval as retained history without replay controls",async()=>{
    vi.mocked(api.getPreparationApproval).mockResolvedValue({applicationId:7,schemaVersion:"1",currentPlanHash:"a".repeat(64),status:"EXECUTED",integrity:"MATCHING",executable:false,approvalId:4,version:1,sessionId:8,snapshotId:3,snapshotFingerprint:"fp",approvedPlanHash:"a".repeat(64),approvalSource:"USER",approvedAt:"2026-08-20T12:00:00Z",revokedAt:null,items:[]});
    const user=userEvent.setup();render(<MemoryRouter><QuestionsPage /></MemoryRouter>);await screen.findByRole("option",{name:/github — engineer/i});await user.selectOptions(screen.getByLabelText(/^application/i),"7");
    expect(await screen.findByRole("status")).toHaveTextContent(/Executed.*used for supervised preparation.*immutable approval retained/i);
    expect(screen.queryByRole("button",{name:"Approve Preparation"})).not.toBeInTheDocument();expect(screen.queryByRole("button",{name:/revoke preparation approval/i})).not.toBeInTheDocument();
  });
});
