import { render, screen,fireEvent,within } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import {getQuestions,answerQuestion,questionAction,type Question} from "./questionsApi";
import QuestionsPage from "./QuestionsPage";
import { getApprovedAnswers } from "../answers/api/approvedAnswersApi";
vi.mock("../answers/api/approvedAnswersApi", () => ({ getApprovedAnswers: vi.fn(), updateApprovedAnswer: vi.fn(), deleteApprovedAnswer: vi.fn() }));
vi.mock("./questionsApi",()=>({getQuestions:vi.fn(),answerQuestion:vi.fn(),questionAction:vi.fn()}));
const reusable = { id: 1, canonicalKey: "portfolio", representativeQuestion: "Portfolio URL?", answerType: "TEXT", textValue: "https://example.test", booleanValue: null, numberValue: null, classification: "VERIFIED_REUSABLE", reusable: true, userApproved: true, approvedAt: "2026-09-01T00:00:00Z", lastUsedAt: null, answerSource: "MANUAL", profileField: null, authorityAvailable: true, effectiveReusable: true, resolvedTextValue: null, resolvedBooleanValue: null, resolvedNumberValue: null, resolvedCurrency: null, notes: null, firstFoundOn: "Corporate Tools", createdAt: "2026-09-01T00:00:00Z", updatedAt: "2026-09-01T00:00:00Z" } as const;
describe("QuestionsPage", () => {
  beforeEach(() => {vi.clearAllMocks();window.history.replaceState({},"","/");vi.mocked(getApprovedAnswers).mockReset();});
  it("is only the durable reusable answer library", async () => {
    vi.mocked(getApprovedAnswers).mockResolvedValue([reusable]); render(<QuestionsPage/>);
    expect(await screen.findByText("Portfolio URL?")).toBeVisible(); expect(screen.getByText("Corporate Tools")).toBeVisible();
    expect(screen.queryByLabelText(/^Application/)).not.toBeInTheDocument();
    expect(screen.queryByText(/Preparation Plan|Question Preparation Tools|Add manual question/i)).not.toBeInTheDocument();
  });
  it("keeps active durable knowledge visible even when automatic reuse is restricted", async () => {
    vi.mocked(getApprovedAnswers).mockResolvedValue([{...reusable,id:2,effectiveReusable:false,representativeQuestion:"Minimum salary expectation?"},reusable]); render(<QuestionsPage/>);
    expect(await screen.findByText("Minimum salary expectation?")).toBeVisible();
    expect(screen.getByText("Portfolio URL?")).toBeVisible();
  });
});

describe('application and survey review',()=>{
 beforeEach(()=>{vi.clearAllMocks();window.history.replaceState({},'', '/questions?applicationId=7');});
 const survey={id:9,applicationId:7,jobOpportunityId:1,companyName:'Fixture',positionTitle:'Engineer',lifecycleStatus:'SAVED',canonicalQuestionKey:null,questionText:'Synthetic voluntary question',answerType:'TEXT',required:false,classification:'SENSITIVE',status:'UNANSWERED',mappingState:null,authoritySource:'NO_TRUSTED_ANSWER',readiness:'UNRESOLVED',blocking:false,proposedAnswer:null,approvedAnswer:null,approvedAnswerId:null,source:'ATS',notes:null,observedFingerprint:'a'.repeat(64),context:{classification:'SURVEY',provider:'ASHBY',jobKey:'fixture/job',sourceFormId:'survey',sectionId:'section:0',sectionLabel:'Synthetic survey section',providerQuestionId:'q',fieldId:'q',observationVersion:'ASHBY_FORM_CLASSIFICATION_V1',confidence:'VERIFIED'}} as Question;
 it('separates surveys, preserves approved application answers and requires versioned save then approval',async()=>{
  vi.mocked(getQuestions).mockResolvedValue([survey,{...survey,id:10,context:null,questionText:'Existing ordinary question',approvedAnswer:'Keep approved answer',proposedAnswer:'Keep approved answer',status:'APPROVED'}]);
  vi.mocked(answerQuestion).mockResolvedValue({...survey,status:'ANSWERED',proposedAnswer:'Applicant response'});vi.mocked(questionAction).mockResolvedValue({...survey,status:'APPROVED',proposedAnswer:'Applicant response',approvedAnswer:'Applicant response'});
  render(<QuestionsPage/>);const region=await screen.findByRole('region',{name:'Employer surveys'});expect(await within(region).findByText('Synthetic voluntary question')).toBeVisible();expect(within(region).getByText(/Optional — you may leave/)).toBeVisible();expect(screen.getAllByText('Keep approved answer').length).toBeGreaterThan(0);expect(within(region).getByText(/Supply your own answer/)).toBeVisible();expect(within(region).getByRole('button',{name:'Approve final answer'})).toBeDisabled();
  fireEvent.change(within(region).getByRole('textbox'),{target:{value:'Applicant response'}});fireEvent.click(within(region).getByRole('button',{name:'Save answer for review'}));expect(await within(region).findByText('Saved; review and approve your final answer.')).toBeVisible();expect(answerQuestion).toHaveBeenCalledWith(9,'Applicant response','a'.repeat(64));expect(questionAction).not.toHaveBeenCalled();fireEvent.click(within(region).getByRole('button',{name:'Approve final answer'}));expect(await within(region).findByText('Approved for this exact question version.')).toBeVisible();expect(questionAction).toHaveBeenCalledWith(9,'approve','a'.repeat(64));
 });
 it('leaves unanswered sensitive questions unresolved and prevents unknown-classification approval',async()=>{vi.mocked(getQuestions).mockResolvedValue([{...survey,questionText:'Synthetic work authorization?',answerType:'BOOLEAN',required:true},{...survey,id:11,context:{...survey.context!,classification:'UNKNOWN'}}]);render(<QuestionsPage/>);const region=await screen.findByRole('region',{name:'Employer surveys'});expect(await within(region).findByText('Synthetic work authorization?')).toBeVisible();expect(within(region).getByRole('combobox')).toHaveValue('');expect(answerQuestion).not.toHaveBeenCalled();const unknown=screen.getByRole('region',{name:'Unclassified questions'});expect(within(unknown).getByRole('button',{name:'Approve final answer'})).toBeDisabled();});
});
