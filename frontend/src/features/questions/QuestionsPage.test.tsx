import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";
import QuestionsPage from "./QuestionsPage";
import * as api from "./questionsApi";
import { getApplications, getApplicationAutomation } from "../applications/api/applicationsApi";
import { getApprovedAnswers } from "../answers/api/approvedAnswersApi";

vi.mock("./questionsApi");
vi.mock("../applications/api/applicationsApi", () => ({ getApplications: vi.fn(), getApplicationAutomation: vi.fn() }));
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
    vi.mocked(getApplications).mockReset();
    vi.mocked(getApplicationAutomation).mockReset();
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
    vi.mocked(api.getQuestionMappings).mockResolvedValue({ applicationId: 7,
      snapshotId: 3, canonicalKeys: [], questions: [] });
    vi.mocked(api.getPreparationPlan).mockResolvedValue({ applicationId:7,snapshotId:3,snapshotFingerprint:"fp",items:[],summary:{totalActiveObservedInputs:0,requiredCount:0,optionalCount:0,readyRequired:0,blockedRequired:0,optionalUnresolved:0,intentionallyUnmapped:0,automationReady:true,blockers:[]} });
    vi.mocked(api.getPreparationApproval).mockResolvedValue({applicationId:7,schemaVersion:"1",currentPlanHash:"a".repeat(64),status:"NONE",approvalId:null,version:null,sessionId:null,snapshotId:3,snapshotFingerprint:"fp",approvedPlanHash:null,approvalSource:null,approvedAt:null,revokedAt:null,items:[]});
  });
  it("renders navigation-safe empty state without submission controls", async () => {
    render(<MemoryRouter><QuestionsPage /></MemoryRouter>);
    expect(await screen.findByText(/no application questions yet/i)).toBeInTheDocument();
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
    await screen.findByText(/no application questions/i);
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
  it("reviews and confirms an unmatched observed question without AI guessing language", async () => {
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
  it("allows a confirmed mapping to be revoked", async () => {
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
    await user.click(await screen.findByRole("button", { name: /revoke mapping/i }));
    expect(api.revokeQuestionMapping).toHaveBeenCalledWith(7, 9);
  });

  it("shows required observed blockers, optional contextual questions, authority, and exact full-name confirmation", async () => {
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

  it("lets the user explicitly keep an unconfirmed optional question unmapped", async () => {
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
    const user=userEvent.setup();render(<MemoryRouter><QuestionsPage /></MemoryRouter>);await screen.findByRole("option",{name:/github — engineer/i});await user.selectOptions(screen.getByLabelText(/^application/i),"7");expect(await screen.findByText(/loading preparation plan/i)).toBeInTheDocument();resolvePlan({applicationId:7,snapshotId:3,snapshotFingerprint:"fp",items:[{kind:"QUESTION",externalId:"name",label:"Name",required:true,inputType:"TEXT",canonicalKey:"full_name",mappingState:"CONFIRMED",authoritySource:"DERIVED_VERIFIED_VALUE",status:"READY",blocker:false,safeValue:"Ada Lovelace",artifactId:null,artifactName:null,explanation:"Trusted derived value.",displayOrder:0}],summary:{totalActiveObservedInputs:1,requiredCount:1,optionalCount:0,readyRequired:1,blockedRequired:0,optionalUnresolved:0,intentionallyUnmapped:0,automationReady:true,blockers:[]}});expect(await screen.findByText(/overall readiness:/i)).toHaveTextContent(/Ready/);expect(screen.getByText(/derived verified value/i)).toBeInTheDocument();expect(screen.getByText(/prepared value: ada lovelace/i)).toBeInTheDocument();expect(screen.queryByRole("button",{name:/execute|resume preparation/i})).not.toBeInTheDocument();
  });

  it("renders mapped-no-authority, contextual, intentional, optional, and upload states accessibly",async()=>{
    vi.mocked(api.getPreparationPlan).mockResolvedValue({applicationId:7,snapshotId:3,snapshotFingerprint:"fp",items:[
      {kind:"QUESTION",externalId:"email",label:"Email",required:true,inputType:"TEXT",canonicalKey:"email",mappingState:"CONFIRMED",authoritySource:"NO_TRUSTED_ANSWER",status:"BLOCKED_AUTHORITY",blocker:true,safeValue:null,artifactId:null,artifactName:null,explanation:"Mapping is confirmed, but no trusted answer authority is available.",displayOrder:0},
      {kind:"QUESTION",externalId:"auth",label:"Work authorization",required:false,inputType:"TEXT",canonicalKey:null,mappingState:"UNCONFIRMED",authoritySource:"NO_TRUSTED_ANSWER",status:"UNSUPPORTED",blocker:false,safeValue:null,artifactId:null,artifactName:null,explanation:"No safe general canonical contract exists.",displayOrder:1},
      {kind:"QUESTION",externalId:"onsite",label:"Onsite schedule",required:false,inputType:"BOOLEAN",canonicalKey:null,mappingState:"INTENTIONALLY_UNMAPPED",authoritySource:"NO_TRUSTED_ANSWER",status:"INTENTIONALLY_UNMAPPED",blocker:false,safeValue:null,artifactId:null,artifactName:null,explanation:"Optional ATS input was intentionally left unmapped.",displayOrder:2},
      {kind:"UPLOAD",externalId:"resume",label:"Resume",required:true,inputType:"UPLOAD_RESUME",canonicalKey:null,mappingState:null,authoritySource:"APPLICATION_SELECTION",status:"READY",blocker:false,safeValue:null,artifactId:1,artifactName:"Engineering Resume",explanation:"Approved internal artifact reference is available; no upload has occurred.",displayOrder:3}
    ],summary:{totalActiveObservedInputs:4,requiredCount:2,optionalCount:2,readyRequired:1,blockedRequired:1,optionalUnresolved:2,intentionallyUnmapped:1,automationReady:false,blockers:["Email: Mapping is confirmed, but no trusted answer authority is available."]}});
    const user=userEvent.setup();render(<MemoryRouter><QuestionsPage /></MemoryRouter>);await screen.findByRole("option",{name:/github — engineer/i});await user.selectOptions(screen.getByLabelText(/^application/i),"7");expect(await screen.findByRole("alert")).toHaveTextContent(/Email.*no trusted answer authority/i);const emailCard=screen.getByText("Email").closest("article")!;expect(emailCard).toHaveTextContent(/Blocked Authority.*Blocker/i);expect(emailCard).toHaveTextContent(/Mapping: Confirmed/i);expect(screen.getByText("Work authorization").closest("article")).toHaveTextContent(/Unsupported/i);expect(screen.getByText("Onsite schedule").closest("article")).toHaveTextContent(/Intentionally Unmapped/i);expect(screen.getByText("Resume").closest("article")).toHaveTextContent(/Engineering Resume/);
  });

  it("surfaces preparation-plan loading errors",async()=>{vi.mocked(api.getPreparationPlan).mockRejectedValue(new Error("Plan unavailable"));const user=userEvent.setup();render(<MemoryRouter><QuestionsPage /></MemoryRouter>);await screen.findByRole("option",{name:/github — engineer/i});await user.selectOptions(screen.getByLabelText(/^application/i),"7");expect(await screen.findByRole("alert")).toHaveTextContent("Plan unavailable");});

  it("requires a ready reviewed plan and explicitly approves without execution controls",async()=>{
    vi.mocked(api.approvePreparation).mockResolvedValue({applicationId:7,schemaVersion:"1",currentPlanHash:"a".repeat(64),status:"CURRENT",approvalId:4,version:1,sessionId:8,snapshotId:3,snapshotFingerprint:"fp",approvedPlanHash:"a".repeat(64),approvalSource:"USER",approvedAt:"2026-08-20T12:00:00Z",revokedAt:null,items:[]});
    const user=userEvent.setup();render(<MemoryRouter><QuestionsPage /></MemoryRouter>);await screen.findByRole("option",{name:/github — engineer/i});await user.selectOptions(screen.getByLabelText(/^application/i),"7");
    expect(await screen.findByText(/approval freezes the exact prepared values/i)).toBeInTheDocument();await user.click(screen.getByRole("button",{name:"Approve Preparation"}));expect(api.approvePreparation).toHaveBeenCalledWith(7,"a".repeat(64));expect(await screen.findByRole("status")).toHaveTextContent(/Approved.*Current/i);expect(screen.queryByRole("button",{name:/execute|resume|submit/i})).not.toBeInTheDocument();
  });

  it("shows stale approval and disables approval for a blocked plan",async()=>{
    vi.mocked(api.getPreparationApproval).mockResolvedValue({applicationId:7,schemaVersion:"1",currentPlanHash:"b".repeat(64),status:"STALE",approvalId:4,version:1,sessionId:8,snapshotId:3,snapshotFingerprint:"fp",approvedPlanHash:"a".repeat(64),approvalSource:"USER",approvedAt:"2026-08-20T12:00:00Z",revokedAt:null,items:[]});
    vi.mocked(api.getPreparationPlan).mockResolvedValue({applicationId:7,snapshotId:3,snapshotFingerprint:"fp",items:[{kind:"QUESTION",externalId:"email",label:"Email",required:true,inputType:"TEXT",canonicalKey:"email",mappingState:"CONFIRMED",authoritySource:"NO_TRUSTED_ANSWER",status:"BLOCKED_AUTHORITY",blocker:true,safeValue:null,artifactId:null,artifactName:null,explanation:"No trusted authority.",displayOrder:0}],summary:{totalActiveObservedInputs:1,requiredCount:1,optionalCount:0,readyRequired:0,blockedRequired:1,optionalUnresolved:0,intentionallyUnmapped:0,automationReady:false,blockers:["Email: No trusted authority."]}});
    const user=userEvent.setup();render(<MemoryRouter><QuestionsPage /></MemoryRouter>);await screen.findByRole("option",{name:/github — engineer/i});await user.selectOptions(screen.getByLabelText(/^application/i),"7");expect(await screen.findByText(/approved snapshot is stale/i)).toBeInTheDocument();expect(screen.queryByRole("button",{name:"Approve Preparation"})).not.toBeInTheDocument();expect(screen.getByText(/resolve all required blockers/i)).toBeInTheDocument();
  });
});
