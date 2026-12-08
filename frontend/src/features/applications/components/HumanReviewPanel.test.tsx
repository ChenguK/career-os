import{act,fireEvent,render,screen,waitFor}from"@testing-library/react";import{beforeEach,describe,expect,it,vi}from"vitest";import HumanReviewPanel from"./HumanReviewPanel";import{getHumanInterventionDecision,savePreparedReviewFeedback,getActiveSupervisedBrowserSession,getLatestSupervisedBrowserSession,getHumanReviewTasks,getQuestionAssistance,getLatestHumanFinalization,startHumanReviewTask,reportHumanFinalizationOutcome,authorizeManualFinalSubmission,getSupervisedBrowserSession,commandSupervisedBrowserSession,handBackHumanReviewTask}from"../api/applicationsApi";
import{getLatestCapturedApplicationAnswers,getPreparationWorkflow,prepareFinalReview}from"../../questions/questionsApi";
vi.mock("../api/applicationsApi",()=>({getNeedsYouCompletionQueue:vi.fn().mockResolvedValue([]),getHumanInterventionDecision:vi.fn(),savePreparedReviewFeedback:vi.fn(),getHumanReviewTasks:vi.fn(),getQuestionAssistance:vi.fn(),getLatestHumanFinalization:vi.fn(),reportHumanFinalizationOutcome:vi.fn(),startHumanReviewTask:vi.fn(),saveHumanReviewTask:vi.fn(),handBackHumanReviewTask:vi.fn(),reconcileCompletedHandBack:vi.fn(),reconcileHumanReviewQueue:vi.fn().mockResolvedValue(null),getActiveSupervisedBrowserSession:vi.fn(),getLatestSupervisedBrowserSession:vi.fn(),getSupervisedBrowserSession:vi.fn(),commandSupervisedBrowserSession:vi.fn(),continueSupervisedPreparation:vi.fn(),getSupervisedControllerReadiness:vi.fn().mockResolvedValue(null),decideSupervisedReadiness:vi.fn(),authorizeManualFinalSubmission:vi.fn()}));
vi.mock("../../questions/questionsApi",()=>({getPreparationWorkflow:vi.fn(),prepareFinalReview:vi.fn(),getLatestCapturedApplicationAnswers:vi.fn(),completePreparationReview:vi.fn()}));
const task={id:1,applicationId:7,batchId:2,category:"REVIEW_GENERATED_WRITTEN_RESPONSE",compactStatus:"QUESTION" as const,explanation:"QUESTION: Why this role?",state:"PENDING" as const,externalControlId:"q",preparationSessionId:null};
beforeEach(()=>{vi.clearAllMocks();vi.mocked(getActiveSupervisedBrowserSession).mockResolvedValue(null);vi.mocked(getLatestSupervisedBrowserSession).mockResolvedValue(null);vi.mocked(getLatestHumanFinalization).mockResolvedValue(null);vi.mocked(getLatestCapturedApplicationAnswers).mockResolvedValue(null);});
describe("HumanReviewPanel",()=>{beforeEach(()=>{vi.mocked(getHumanReviewTasks).mockResolvedValue([task]);vi.mocked(startHumanReviewTask).mockResolvedValue({...task,state:"IN_PROGRESS"});});it("shows a full suggestion without treating it as final",async()=>{vi.mocked(getQuestionAssistance).mockResolvedValue({taskId:1,employerQuestion:"Why this role?",mode:"FULL_AI_ASSISTANCE",employerInstruction:null,suggestion:"Grounded draft",relevantFacts:[],jobContext:[],ideaPrompts:[],disclosureReminder:null,insufficientContext:false});render(<HumanReviewPanel applicationId={7} onClose={vi.fn()}/>);expect(await screen.findByDisplayValue("Grounded draft")).toBeVisible();expect(screen.getByRole("button",{name:"Copy Suggestion"})).toBeVisible();expect(screen.queryByText(/Provider session:/)).toBeNull();});it("keeps explicit no-AI questions free of generated help",async()=>{vi.mocked(getQuestionAssistance).mockResolvedValue({taskId:1,employerQuestion:"Write this yourself",mode:"HUMAN_ONLY_NO_AI_ASSISTANCE",employerInstruction:"No AI assistance",suggestion:null,relevantFacts:[],jobContext:[],ideaPrompts:[],disclosureReminder:null,insufficientContext:false});render(<HumanReviewPanel applicationId={7} onClose={vi.fn()}/>);expect(await screen.findByText(/will not generate suggestions/i)).toBeVisible();expect(screen.queryByText(/careerOS suggestion/i)).not.toBeInTheDocument();});it("starts only the accepted batch task and hides hand-back until the exact provider session is active",async()=>{vi.mocked(getQuestionAssistance).mockResolvedValue({taskId:1,employerQuestion:"Why this role?",mode:"HUMAN_ONLY_NO_AI_ASSISTANCE",employerInstruction:null,suggestion:null,relevantFacts:[],jobContext:[],ideaPrompts:[],disclosureReminder:null,insufficientContext:false});render(<HumanReviewPanel applicationId={7} autoStartBatchId={2} onClose={vi.fn()}/>);await waitFor(()=>expect(startHumanReviewTask).toHaveBeenCalledWith(7,1));expect(await screen.findByRole("button",{name:"Start"})).toBeVisible();expect(screen.queryByRole("button",{name:/Hand Back/})).not.toBeInTheDocument();});});

it("shows durable final-review evidence before enabling confirmation",async()=>{const reviewTask={...task,category:"FINAL_APPLICATION_REVIEW",compactStatus:"REVIEW" as const,taskKind:"FINAL_REVIEW" as const,state:"IN_PROGRESS" as const};vi.mocked(getHumanReviewTasks).mockResolvedValue([reviewTask]);vi.mocked(prepareFinalReview).mockResolvedValue({id:9,sessionId:33,snapshotHash:"a".repeat(64),generatedAt:"2026-09-29T00:00:00Z",confirmationEligible:true,completenessBlockers:[],preparedFields:[{reviewIdentity:"id:provider-select",identityKind:"PROVIDER_EXTERNAL_ID",providerFieldId:"id:provider-select",canonicalKey:null,answerType:"SINGLE_SELECT",textValue:'{"value":"Yes"}',booleanValue:null,numberValue:null,source:"PREPARATION_APPROVAL",outcome:"PREPARED",safeMessage:null,preparedAt:"2026-09-29T00:00:00Z"}],unansweredQuestions:[],blockedQuestions:[],screenshots:[],materials:[{preparationApprovalId:4,preparationApprovalItemId:5,materialId:6,materialType:"COVER_LETTER",filename:"cover-letter.pdf",sha256:"b".repeat(64),generationVersion:1,uploadResultId:7,uploadStatus:"PROVIDER_ACCEPTED"}],humanProviderSections:[]});vi.mocked(getPreparationWorkflow).mockResolvedValue({applicationId:7,company:"Acme",role:"Engineer",state:"READY_FOR_REVIEW",totalRequirements:1,readyCount:1,completedCount:1,needsInputCount:0,waitingMaterialCount:0,waitingVerificationCount:0,blockers:[],manualReviewComplete:false,readyForSubmission:false,nextAction:"MANUAL_REVIEW_REQUIRED",humanRequests:[],optionalRequests:[],responses:[],advanced:{sessionId:33,snapshotId:44,snapshotFingerprint:"a".repeat(64),preparationApprovalId:4}});render(<HumanReviewPanel applicationId={7} onClose={vi.fn()}/>);await screen.findByText("Review prepared application details");fireEvent.click(screen.getByText("Review prepared application details"));expect(await screen.findByRole("region",{name:"Prepared application review"})).toBeVisible();expect(screen.getByText("Acme")).toBeVisible();expect(screen.getByText(/Not submitted/)).toBeVisible();expect(screen.getByText(/provider-only answers.*not represented/i)).toBeVisible();expect(screen.getByRole("button",{name:"Confirm Review Complete"})).toBeEnabled();});

it("shows Human Finalization without a Hand Back control",async()=>{vi.mocked(getHumanReviewTasks).mockResolvedValue([]);vi.mocked(getLatestHumanFinalization).mockResolvedValue({boundaryId:9,applicationId:7,taskId:11,provider:"CORPORATE_TOOLS",formExternalKey:"form",executionMode:"HUMAN_FINALIZATION",finalSubmissionConsent:true,state:"ACTIVE",preparedAnswerCount:13,materialAttached:true,humanOwnedActions:["PROJECTS","CAPTCHA_IF_PRESENT","FINAL_REVIEW","SUBMIT"],browserLiveAtTransfer:true,transferredAt:"2026-09-30T18:00:00Z",submissionOutcome:null,outcomeProvenance:null,outcomeAt:null});render(<HumanReviewPanel applicationId={7} onClose={vi.fn()}/>);expect(await screen.findByRole("heading",{name:"Finish this application"})).toBeVisible();fireEvent.click(screen.getByText("Review completed application details"));expect(screen.getByText("13 prepared answers")).toBeVisible();expect(screen.getByText("Cover letter attached")).toBeVisible();expect(screen.getByRole("radio",{name:"Yes, submitted"})).toBeVisible();expect(screen.getByRole("button",{name:"Record outcome"})).toBeDisabled();fireEvent.click(screen.getByRole("radio",{name:"I'm not sure"}));expect(reportHumanFinalizationOutcome).not.toHaveBeenCalled();vi.mocked(reportHumanFinalizationOutcome).mockResolvedValue({boundaryId:9,state:"ACTIVE"} as never);fireEvent.click(screen.getByRole("button",{name:"Record outcome"}));await waitFor(()=>expect(reportHumanFinalizationOutcome).toHaveBeenCalledWith(7,9,"UNSURE"));expect(screen.queryByRole("button",{name:/Hand Back/})).not.toBeInTheDocument();});

it("separates provider disposition from the optional reusable project copy",async()=>{vi.mocked(getHumanReviewTasks).mockResolvedValue([{...task,taskKind:"PROVIDER_INTERACTION",category:"HUMAN_PROVIDER_INPUT_REQUIRED",state:"IN_PROGRESS"}]);render(<HumanReviewPanel applicationId={7} onClose={vi.fn()}/>);expect(await screen.findByRole("group",{name:"Projects in Corporate Tools"})).toBeVisible();fireEvent.click(screen.getByText("Save these project details to CareerOS for future applications"));expect(screen.getByText(/Optional\. This saves a separate, reusable CareerOS copy/)).toBeVisible();fireEvent.click(screen.getByRole("checkbox",{name:"Save a reusable CareerOS copy"}));expect(screen.getAllByRole("textbox",{name:"Project description"})).toHaveLength(1);});

it("shows preparation permission as a local Needs You boundary without loading final review",async()=>{vi.mocked(getHumanReviewTasks).mockResolvedValue([{...task,batchId:105,taskKind:"PREPARATION_APPROVAL",category:"REVIEW_REQUIRED_FIELDS",compactStatus:"REVIEW",explanation:"Review this application and approve CareerOS to prepare it.",externalControlId:"CAREEROS_PREPARATION_APPROVAL"}]);render(<HumanReviewPanel applicationId={9354} onClose={vi.fn()}/>);expect(await screen.findByRole("heading",{name:"Start This Application"})).toBeVisible();expect(screen.getByRole("button",{name:"Start This Application"})).toBeVisible();expect(screen.getByText(/complete and submit this application/i)).toBeVisible();expect(prepareFinalReview).not.toHaveBeenCalled();});

it("presents one current workflow action when multiple unresolved tasks are queued",async()=>{vi.mocked(getHumanReviewTasks).mockResolvedValue([{...task,id:1,compactStatus:"MANUAL",externalControlId:null},{...task,id:2,compactStatus:"MANUAL",externalControlId:null}] as never);render(<HumanReviewPanel applicationId={7} onClose={vi.fn()}/>);await waitFor(()=>expect(screen.getAllByRole("button",{name:"Start"})).toHaveLength(1));expect(screen.getAllByText("QUESTION: Why this role?")).toHaveLength(1);});

it("requires a separate final-stage decision and never asks for handback after manual submission",async()=>{const boundary={boundaryId:9,applicationId:7,taskId:11,provider:"CORPORATE_TOOLS",formExternalKey:"form",executionMode:"HUMAN_FINALIZATION",finalSubmissionConsent:false,state:"ACTIVE",preparedAnswerCount:13,materialAttached:true,humanOwnedActions:["FINAL_REVIEW","SUBMIT"],browserLiveAtTransfer:true,transferredAt:"2026-09-30T18:00:00Z",submissionOutcome:null,outcomeProvenance:null,outcomeAt:null};vi.mocked(getHumanReviewTasks).mockResolvedValue([]);vi.mocked(getLatestHumanFinalization).mockResolvedValue(boundary as never);vi.mocked(getActiveSupervisedBrowserSession).mockResolvedValue({sessionId:"owned",applicationId:7,preparationSessionId:33,state:"WAITING_FOR_HUMAN",command:"NONE",commandVersion:0,active:true} as never);vi.mocked(authorizeManualFinalSubmission).mockResolvedValue({...boundary,finalSubmissionConsent:true} as never);render(<HumanReviewPanel applicationId={7} onClose={vi.fn()}/>);const consent=await screen.findByRole("button",{name:"Authorize My Final Submission"});await waitFor(()=>expect(consent).toBeEnabled());expect(screen.queryByText("Did the application submit successfully?")).toBeNull();fireEvent.click(consent);await waitFor(()=>expect(authorizeManualFinalSubmission).toHaveBeenCalledWith(7,9));expect(await screen.findByText("Did the application submit successfully?")).toBeVisible();expect(reportHumanFinalizationOutcome).not.toHaveBeenCalled();expect(screen.queryByRole("button",{name:/Hand Back/})).toBeNull();});

it("records an existing manual outcome after browser loss without manufacturing submission consent",async()=>{vi.mocked(getHumanReviewTasks).mockResolvedValue([]);vi.mocked(getLatestHumanFinalization).mockResolvedValue({boundaryId:9,applicationId:7,taskId:11,state:'BROWSER_LOST',humanOwnedActions:['APPLICANT_LED'],finalSubmissionConsent:false} as never);vi.mocked(reportHumanFinalizationOutcome).mockResolvedValue({boundaryId:9,state:'USER_CONFIRMED_SUBMITTED',humanOwnedActions:['APPLICANT_LED']} as never);render(<HumanReviewPanel applicationId={7} onClose={vi.fn()}/>);fireEvent.click(await screen.findByRole('button',{name:'Record an Existing Outcome'}));fireEvent.click(screen.getByRole('button',{name:'I received confirmation'}));await waitFor(()=>expect(reportHumanFinalizationOutcome).toHaveBeenCalledWith(7,9,'YES_SUBMITTED'));expect(authorizeManualFinalSubmission).not.toHaveBeenCalled();});

it('keeps current attachment assistance separate from an older manual submission boundary',async()=>{
 const current={sessionId:'current',applicationId:7,preparationSessionId:33,state:'WAITING_FOR_HUMAN' as const,command:'NONE',commandVersion:0,active:true};
 const attachment={...task,category:'FINAL_APPLICATION_REVIEW',taskKind:'FINAL_REVIEW' as const,compactStatus:'REVIEW' as const,state:'IN_PROGRESS' as const,externalControlId:'CAREEROS_ATTACHMENT_CHECK',preparationSessionId:33,supervisedBrowserSessionId:'current',explanation:'Check existing attachments; approved required answers are filled.'};
 vi.mocked(getHumanReviewTasks).mockResolvedValue([attachment]);vi.mocked(getActiveSupervisedBrowserSession).mockResolvedValue(current);vi.mocked(getLatestSupervisedBrowserSession).mockResolvedValue(current);
 vi.mocked(getLatestHumanFinalization).mockResolvedValue({boundaryId:99,taskId:99,state:'ACTIVE',finalSubmissionConsent:false} as never);
 vi.mocked(commandSupervisedBrowserSession).mockResolvedValue({...current,commandVersion:1});vi.mocked(getSupervisedBrowserSession).mockResolvedValue({...current,commandVersion:1});
 render(<HumanReviewPanel applicationId={7} taskId={1} onClose={vi.fn()}/>);
 const handback=await screen.findByRole('button',{name:'Return Control'});expect(screen.getByRole('dialog',{name:'Verify attachments'})).toBeVisible();expect(screen.queryByRole('button',{name:'Authorize My Final Submission'})).toBeNull();expect(prepareFinalReview).not.toHaveBeenCalled();
 fireEvent.click(handback);expect(await screen.findByText('Required answers checked. Verify the attachments before any new upload or submission.')).toBeVisible();expect(commandSupervisedBrowserSession).toHaveBeenCalledWith('current',7,1,'hand-back');expect(handBackHumanReviewTask).not.toHaveBeenCalled();
});

it('uses plain applicant-led review instructions and a single primary open action',async()=>{
 vi.mocked(getHumanReviewTasks).mockResolvedValue([]);
 vi.mocked(getLatestHumanFinalization).mockResolvedValue({boundaryId:9,taskId:11,state:'ACTIVE',humanOwnedActions:['APPLICANT_LED'],finalSubmissionConsent:false} as never);
 vi.mocked(getActiveSupervisedBrowserSession).mockResolvedValue({sessionId:'owned',applicationId:7,preparationSessionId:33,state:'WAITING_FOR_HUMAN',command:'NONE',commandVersion:0,active:true} as never);
 render(<HumanReviewPanel applicationId={7} onClose={vi.fn()}/>);
 expect(await screen.findByRole('heading',{name:'Review Your Application'})).toBeVisible();
 expect(screen.getAllByRole('button',{name:'Open Employer Application'})).toHaveLength(1);
 expect(screen.getByText(/Open the employer.s application, review your answers/)).toBeVisible();
 expect(screen.queryByText(/previous employer interaction|recovery evidence|earlier uncertainty/i)).toBeNull();
 expect(authorizeManualFinalSubmission).not.toHaveBeenCalled();
});
it('reports a rejected employer focus command without granting consent or relaunching',async()=>{
 const current={sessionId:'owned',applicationId:7,preparationSessionId:33,state:'WAITING_FOR_HUMAN',command:'NONE',commandVersion:0,active:true} as const;
 vi.mocked(getHumanReviewTasks).mockResolvedValue([]);vi.mocked(getActiveSupervisedBrowserSession).mockResolvedValue(current);vi.mocked(getSupervisedBrowserSession).mockResolvedValue(current);
 vi.mocked(getLatestHumanFinalization).mockResolvedValue({boundaryId:9,taskId:11,state:'ACTIVE',humanOwnedActions:['APPLICANT_LED'],finalSubmissionConsent:false} as never);
 vi.mocked(commandSupervisedBrowserSession).mockRejectedValue(new Error('Internal lineage mismatch'));
 render(<HumanReviewPanel applicationId={7} onClose={vi.fn()}/>);
 fireEvent.click(await screen.findByRole('button',{name:'Open Employer Application'}));
 expect(await screen.findByRole('alert')).toHaveTextContent('Return to CareerOS');expect(screen.queryByText('Internal lineage mismatch')).toBeNull();
 expect(authorizeManualFinalSubmission).not.toHaveBeenCalled();
});

it('connects prepared review comments and applicant confirmation without automatic submission',async()=>{
 const boundary={boundaryId:9,taskId:11,state:'ACTIVE',humanOwnedActions:['PREPARED_REVIEW','FINAL_REVIEW','SUBMIT'],finalSubmissionConsent:false};
 vi.mocked(getHumanReviewTasks).mockResolvedValue([]);vi.mocked(getLatestHumanFinalization).mockResolvedValue(boundary as never);
 vi.mocked(getActiveSupervisedBrowserSession).mockResolvedValue({sessionId:'owned',active:true} as never);
 vi.mocked(getSupervisedBrowserSession).mockResolvedValue({sessionId:'owned',active:false} as never);
 vi.mocked(reportHumanFinalizationOutcome).mockResolvedValue({...boundary,state:'USER_CONFIRMED_SUBMITTED'} as never);
 render(<HumanReviewPanel applicationId={7} onClose={vi.fn()}/>);
 expect(await screen.findByRole('heading',{name:'Review your pre-filled application'})).toBeVisible();
 fireEvent.change(screen.getByRole('textbox',{name:'Comments or problems (optional)'}),{target:{value:'The attachment looked correct.'}});
 fireEvent.click(screen.getByRole('button',{name:'Save comment'}));await waitFor(()=>expect(savePreparedReviewFeedback).toHaveBeenCalledWith(7,9,'The attachment looked correct.'));
 expect(authorizeManualFinalSubmission).not.toHaveBeenCalled();expect(reportHumanFinalizationOutcome).not.toHaveBeenCalled();
 fireEvent.click(screen.getByRole('button',{name:'I submitted and received confirmation'}));
 await waitFor(()=>expect(reportHumanFinalizationOutcome).toHaveBeenCalledWith(7,9,'YES_SUBMITTED',''));
 expect(await screen.findByRole("heading",{name:"Activity complete"})).toBeVisible();expect(screen.getByRole("status")).toHaveTextContent("Applied");expect(screen.queryByRole('button',{name:'Hand back to CareerOS'})).toBeNull();
});

it('keeps an uncertain prepared outcome unconfirmed and permits observation without another submission',async()=>{
 vi.mocked(getHumanReviewTasks).mockResolvedValue([]);vi.mocked(getActiveSupervisedBrowserSession).mockResolvedValue({sessionId:'owned',active:true} as never);
 vi.mocked(getLatestHumanFinalization).mockResolvedValue({boundaryId:9,taskId:11,state:'SUBMISSION_UNCERTAIN',humanOwnedActions:['PREPARED_REVIEW'],finalSubmissionConsent:true} as never);
 render(<HumanReviewPanel applicationId={7} onClose={vi.fn()}/>);
 expect(await screen.findByRole('heading',{name:'Submission confirmation needed'})).toBeVisible();
 expect(screen.getByRole('button',{name:'Open Employer Application'})).toBeVisible();fireEvent.click(screen.getByRole('radio',{name:"No, I haven't received one."}));
 expect(screen.queryByRole('button',{name:'Mark Applied'})).toBeNull();
 expect(reportHumanFinalizationOutcome).not.toHaveBeenCalled();
 fireEvent.click(screen.getByRole('button',{name:'Try Submitting Again'}));
 expect(screen.getByText(/could create a duplicate application/)).toBeVisible();
 fireEvent.click(screen.getByRole('button',{name:/^Cancel$/}));
 expect(screen.queryByRole('button',{name:'Prepare Another Attempt'})).toBeNull();
 expect(authorizeManualFinalSubmission).not.toHaveBeenCalled();
 fireEvent.click(screen.getByRole('button',{name:'Hold Application'}));
 const durations=screen.getByRole('combobox',{name:'Return to Needs You after'});
 expect(durations).toHaveValue('24');
 expect(screen.getAllByRole('option').map(option=>option.textContent))
   .toEqual(['1 hour','3 hours','6 hours','12 hours','1 day','2 days','3 days','7 days']);
 fireEvent.click(screen.getByRole('radio',{name:'Yes, I received a confirmation email.'}));
 expect(screen.getByRole('button',{name:'Mark Applied'})).toBeEnabled();
 expect(reportHumanFinalizationOutcome).not.toHaveBeenCalled();
 expect(screen.queryByRole('button',{name:"I'm ready to submit myself"})).toBeNull();expect(screen.queryByRole('button',{name:'Hand back to CareerOS'})).toBeNull();expect(authorizeManualFinalSubmission).not.toHaveBeenCalled();
});

it("routes a recovery attachment task to live controls without preparing another final review",async()=>{
 const attachment={...task,compactStatus:'REVIEW' as const,taskKind:'FINAL_REVIEW' as const,externalControlId:'CAREEROS_ATTACHMENT_CHECK:resume',explanation:'Check attachment: Resume.pdf. Inspect its completed upload.'};vi.mocked(getHumanReviewTasks).mockResolvedValue([attachment]);
 vi.mocked(getHumanInterventionDecision).mockResolvedValue({interventionState:'USER_IN_CONTROL',continueAllowed:true} as never);render(<HumanReviewPanel applicationId={7} taskId={attachment.id} onClose={vi.fn()}/>);
 expect(await screen.findByRole('heading',{name:'Check attachment'})).toBeVisible();expect(screen.getByRole('button',{name:'Hand Back'})).toBeVisible();expect(prepareFinalReview).not.toHaveBeenCalled();expect(screen.queryByRole('button',{name:'Confirm Review Complete'})).toBeNull();
});

it('does not start a task after its final-review load completes for an unmounted panel', async () => {
 const reviewTask = {...task, compactStatus: 'REVIEW' as const, taskKind: 'FINAL_REVIEW' as const};
 vi.mocked(getHumanReviewTasks).mockResolvedValue([reviewTask]);
 let complete!: (value: Awaited<ReturnType<typeof prepareFinalReview>>) => void;
 vi.mocked(prepareFinalReview).mockReturnValue(new Promise(resolve => { complete = resolve; }));
 vi.mocked(getPreparationWorkflow).mockResolvedValue({} as never);
 const view = render(<HumanReviewPanel applicationId={7} autoStartFirst onClose={vi.fn()}/>);
 await waitFor(() => expect(prepareFinalReview).toHaveBeenCalledWith(7));
 view.unmount();
 await act(async () => { complete({confirmationEligible: true} as never); });
 expect(startHumanReviewTask).not.toHaveBeenCalled();
});

it('sends only one handback command for overlapping clicks and stops polling on unmount', async () => {
 const current = {sessionId:'owned',applicationId:7,preparationSessionId:3,state:'WAITING_FOR_HUMAN',
  command:'NONE',commandVersion:0,active:true} as const;
 vi.mocked(getHumanReviewTasks).mockResolvedValue([{...task,preparationSessionId:3,
  state:'IN_PROGRESS',taskKind:'FINAL_REVIEW',externalControlId:'CAREEROS_ATTACHMENT_CHECK'}] as never);
 vi.mocked(getActiveSupervisedBrowserSession).mockResolvedValue(current);
 vi.mocked(getLatestSupervisedBrowserSession).mockResolvedValue(current);
 vi.mocked(commandSupervisedBrowserSession).mockResolvedValue({...current,commandVersion:1});
 vi.mocked(getSupervisedBrowserSession).mockResolvedValue(current);
 const view=render(<HumanReviewPanel applicationId={7} taskId={1} onClose={vi.fn()}/>);
 const control=await screen.findByRole('button',{name:'Return Control'});
 fireEvent.click(control);fireEvent.click(control);
 await waitFor(()=>expect(commandSupervisedBrowserSession).toHaveBeenCalledExactlyOnceWith('owned',7,1,'hand-back'));
 view.unmount();
 await act(async()=>{});
 expect(handBackHumanReviewTask).not.toHaveBeenCalled();
});
