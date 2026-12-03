import {render,screen,waitFor} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {beforeEach,it,expect,vi} from 'vitest';
import ApplicationContinuationPanel from './ApplicationContinuationPanel';
import {getApplicantLedEntry,startApplicantLedEntry,getActiveSupervisedBrowserSession,presentSupervisedController,decideSupervisedReadiness} from '../api/applicationsApi';
import {getApplicationContinuation,deferApplicationContinuation,getCurrentPreparationScope,continuePreparedApplication,type ContinuationDecision} from '../api/applicationContinuationApi';
vi.mock('../api/applicationsApi',()=>({getApplicantLedEntry:vi.fn().mockResolvedValue({available:false,explanation:'Fixture'}),startApplicantLedEntry:vi.fn(),getActiveSupervisedBrowserSession:vi.fn(),presentSupervisedController:vi.fn(),decideSupervisedReadiness:vi.fn()}));
vi.mock('../api/applicationContinuationApi',()=>({getApplicationContinuation:vi.fn(),deferApplicationContinuation:vi.fn(),getCurrentPreparationScope:vi.fn(),continuePreparedApplication:vi.fn()}));
vi.mock('./ApplicationExecutionReview',()=>({default:()=> <section aria-label="Exact final application review"><button>Authorize &amp; Submit</button></section>}));
vi.mock('./HistoricalRecoveryEvidence',()=>({default:()=> <p>Historical evidence workflow</p>}));
vi.mock('./HumanReviewPanel',()=>({default:()=> <p>Existing supervised employer activity</p>}));
const blocked:ContinuationDecision={state:'HISTORICAL_RECOVERY_REQUIRED',currentStep:'Previous attempt requires reconciliation',message:'Preparation is complete. No safe recovery action is currently available.',preparationComplete:true,approvedQuestions:7,totalQuestions:7,skippedQuestions:0,unresolvedRequiredQuestions:0,materials:[{id:1139,type:'RESUME',filename:'Selected.docx',ready:true},{id:923,type:'COVER_LETTER',filename:'Selected.pdf',ready:true}],action:null,actionLabel:null,recoveryOperationId:'old',recoveryAvailable:false,details:['The prior outcome remains uncertain.']};
beforeEach(()=>{vi.resetAllMocks();vi.mocked(presentSupervisedController).mockResolvedValue({} as never);vi.mocked(getApplicantLedEntry).mockResolvedValue({available:false,explanation:'Fixture'});vi.mocked(getApplicationContinuation).mockResolvedValue(blocked);vi.mocked(deferApplicationContinuation).mockResolvedValue({saved:true});});
const props=()=>({applicationId:9354,initial:blocked,onQuestions:vi.fn(),onMaterials:vi.fn(),onClose:vi.fn()});
it('collapses completed preparation and presents the real blocker without a false continuation',()=>{render(<ApplicationContinuationPanel {...props()}/>);expect(screen.getByText('7 of 7 questions approved')).toBeVisible();expect(screen.getByText('Résumé selected: Selected.docx')).toBeVisible();expect(screen.getByText('Cover letter selected: Selected.pdf')).toBeVisible();expect(screen.getByRole('button',{name:'Save for Later'})).toBeVisible();expect(screen.queryByText('The prior outcome remains uncertain.')).toBeNull();expect(screen.queryByRole('button',{name:/Save & Continue|Check Saved Status|Authorize & Submit|Resolve Previous Attempt/})).toBeNull();expect(screen.queryByText('Selected.pdf')).toBeNull();});
it('save for later persists locally before exiting, without altering approvals',async()=>{const p=props();render(<ApplicationContinuationPanel {...p}/>);await userEvent.click(screen.getByRole('button',{name:'Save for Later'}));await waitFor(()=>expect(p.onClose).toHaveBeenCalledOnce());expect(deferApplicationContinuation).toHaveBeenCalledWith(9354);expect(p.initial.approvedQuestions).toBe(7);expect(p.initial.materials.map(m=>m.id)).toEqual([1139,923]);});
it('failed save for later stays open with a recoverable error',async()=>{vi.mocked(deferApplicationContinuation).mockRejectedValue(new Error('Local persistence unavailable'));const p=props();render(<ApplicationContinuationPanel {...p}/>);await userEvent.click(screen.getByRole('button',{name:'Save for Later'}));expect(await screen.findByRole('alert')).toHaveTextContent('Local persistence unavailable');expect(p.onClose).not.toHaveBeenCalled();});
it('Review Questions selects the actual current activity',async()=>{const decision={...blocked,state:'PREPARATION_INCOMPLETE' as const,preparationComplete:false,approvedQuestions:4,unresolvedRequiredQuestions:3,action:'REVIEW_QUESTIONS' as const,actionLabel:'Review Questions'};vi.mocked(getApplicationContinuation).mockResolvedValue(decision);const p=props();render(<ApplicationContinuationPanel {...p} initial={decision}/>);await userEvent.click(screen.getByRole('button',{name:'Review Questions'}));expect(p.onQuestions).toHaveBeenCalledOnce();expect(p.onMaterials).not.toHaveBeenCalled();});
it('Review Application opens final scope review without authorizing execution',async()=>{const decision={...blocked,state:'READY_FOR_AUTHORIZATION' as const,currentStep:'Final application review',action:'REVIEW_APPLICATION' as const,actionLabel:'Review Application'};vi.mocked(getApplicationContinuation).mockResolvedValue(decision);render(<ApplicationContinuationPanel {...props()} initial={decision}/>);await userEvent.click(screen.getByRole('button',{name:'Review Application'}));expect(await screen.findByRole('region',{name:'Exact final application review'})).toBeVisible();expect(deferApplicationContinuation).not.toHaveBeenCalled();});
it('refreshes authority before opening an activity and stops when recovery is newly required',async()=>{const stale={...blocked,state:'READY_FOR_AUTHORIZATION' as const,action:'REVIEW_APPLICATION' as const,actionLabel:'Review Application'};render(<ApplicationContinuationPanel {...props()} initial={stale}/>);const button=screen.queryByRole('button',{name:'Review Application'});if(button)await userEvent.click(button);expect(await screen.findByText(/Review attachments in the employer application/)).toBeVisible();expect(screen.queryByRole('button',{name:'Authorize & Submit'})).toBeNull();});
it('does not expose a legacy recovery evidence destination',()=>{const decision={...blocked,recoveryAvailable:true,action:'RESOLVE_PREVIOUS_ATTEMPT' as const,actionLabel:'Review Recovery Evidence'};vi.mocked(getApplicationContinuation).mockResolvedValue(decision);render(<ApplicationContinuationPanel {...props()} initial={decision}/>);expect(screen.queryByRole('button',{name:'Review Recovery Evidence'})).toBeNull();expect(screen.queryByText('Historical evidence workflow')).toBeNull();});

it("keeps secondary actions directly visible",()=>{render(<ApplicationContinuationPanel {...props()}/>);expect(screen.getByRole("button",{name:"Edit Answers"})).toBeVisible();expect(screen.getByRole("button",{name:"Edit Materials"})).toBeVisible();expect(document.querySelector("details button")).toBeNull();});

it('opens the existing named companion before explicit manual entry and never grants automated execution',async()=>{vi.mocked(getApplicantLedEntry).mockResolvedValue({available:true,explanation:'Applicant-controlled fallback'});const companion={focus:vi.fn(),location:{replace:vi.fn()}};const open=vi.spyOn(window,'open').mockReturnValue(companion as unknown as Window);vi.mocked(startApplicantLedEntry).mockResolvedValue({sessionId:'owned'});render(<ApplicationContinuationPanel {...props()}/>);await userEvent.click(await screen.findByRole('button',{name:'Apply Entirely Myself'}));await waitFor(()=>expect(startApplicantLedEntry).toHaveBeenCalledWith(9354));expect(open).toHaveBeenCalledWith('/human-review-controller?applicationId=9354','careeros-human-review','popup,width=420,height=680');expect(open.mock.invocationCallOrder[0]).toBeLessThan(vi.mocked(startApplicantLedEntry).mock.invocationCallOrder[0]);expect(companion.focus).toHaveBeenCalled();expect(screen.getByText(/entire employer form yourself/)).toBeVisible();expect(screen.getByText('Applicant-controlled fallback')).toBeVisible();open.mockRestore();});
it('a blocked companion prevents manual entry',async()=>{vi.mocked(getApplicantLedEntry).mockResolvedValue({available:true,explanation:'Applicant-controlled fallback'});const open=vi.spyOn(window,'open').mockReturnValue(null);render(<ApplicationContinuationPanel {...props()}/>);await userEvent.click(await screen.findByRole('button',{name:'Apply Entirely Myself'}));expect(startApplicantLedEntry).not.toHaveBeenCalled();expect(await screen.findByRole('alert')).toHaveTextContent('Allow the companion window');open.mockRestore();});

it('authorizes disclosed preparation and readiness with one continuation click',async()=>{
 const decision:ContinuationDecision={...blocked,state:'READY_FOR_AUTHORIZATION',currentStep:'Continue Application',action:'CONTINUE_APPLICATION',actionLabel:'Continue Application'};
 const companion={focus:vi.fn(),location:{replace:vi.fn()}};const open=vi.spyOn(window,'open').mockReturnValue(companion as unknown as Window);
 vi.mocked(getApplicationContinuation).mockResolvedValue(decision);vi.mocked(getCurrentPreparationScope).mockResolvedValue({currentPlanHash:'current-scope',approvalId:99,sessionId:33});vi.mocked(continuePreparedApplication).mockResolvedValue({preparationApprovalId:99});
 vi.mocked(getActiveSupervisedBrowserSession).mockResolvedValue({sessionId:'owned',applicationId:9354,preparationSessionId:33,state:'INITIALIZED',active:true} as never);
 render(<ApplicationContinuationPanel {...props()} initial={decision}/>);await userEvent.click(screen.getByRole('button',{name:'Continue to pre-filled application'}));
 await waitFor(()=>expect(continuePreparedApplication).toHaveBeenCalledWith(9354,'current-scope',[{id:1139,filename:'Selected.docx'},{id:923,filename:'Selected.pdf'}]));
 await waitFor(()=>expect(decideSupervisedReadiness).toHaveBeenCalledWith(9354,'owned',true));expect(presentSupervisedController).toHaveBeenCalledWith(9354,'owned');
 expect(screen.queryByRole('button',{name:'Authorize Preparation'})).toBeNull();expect(startApplicantLedEntry).not.toHaveBeenCalled();open.mockRestore();
});
it('shows one continuation action alongside the explicit manual fallback',async()=>{
 const decision:ContinuationDecision={...blocked,state:'READY_FOR_AUTHORIZATION',currentStep:'Continue Application',action:'CONTINUE_APPLICATION',actionLabel:'Continue Application'};
 vi.mocked(getApplicantLedEntry).mockResolvedValue({available:true,explanation:'Fallback'});
 vi.mocked(getApplicationContinuation).mockResolvedValue(decision);
 render(<ApplicationContinuationPanel {...props()} initial={decision}/>);
 expect(await screen.findByRole('button',{name:'Apply Entirely Myself'})).toBeVisible();
 expect(screen.getAllByRole('button',{name:'Continue to pre-filled application'})).toHaveLength(1);
 expect(screen.queryByRole('button',{name:'Prepare in Supervised Browser'})).toBeNull();
 expect(startApplicantLedEntry).not.toHaveBeenCalled();expect(continuePreparedApplication).not.toHaveBeenCalled();
});

it('does not authorize preparation when the companion is blocked',async()=>{
 const decision:ContinuationDecision={...blocked,state:'READY_FOR_AUTHORIZATION',action:'CONTINUE_APPLICATION',actionLabel:'Continue Application'};
 vi.mocked(getApplicationContinuation).mockResolvedValue(decision);const open=vi.spyOn(window,'open').mockReturnValue(null);
 render(<ApplicationContinuationPanel {...props()} initial={decision}/>);await userEvent.click(screen.getByRole('button',{name:'Continue to pre-filled application'}));
 expect(await screen.findByRole('alert')).toHaveTextContent('Allow the companion window');expect(continuePreparedApplication).not.toHaveBeenCalled();open.mockRestore();
});

it('offers a current pre-interaction retry without showing historical recovery',()=>{
 const decision:ContinuationDecision={...blocked,state:'READY_FOR_AUTHORIZATION',currentStep:'Retry preparation',action:'CONTINUE_APPLICATION',actionLabel:'Continue to pre-filled application',recoveryOperationId:null,details:[]};
 vi.mocked(getApplicationContinuation).mockResolvedValue(decision);render(<ApplicationContinuationPanel {...props()} initial={decision}/>);
 expect(screen.getByText(/The last preparation stopped before answers or uploads began/)).toBeVisible();expect(screen.getByRole('button',{name:'Continue to pre-filled application'})).toBeVisible();expect(screen.queryByText(/Earlier attachment completion/)).toBeNull();
});

it('waits for the existing readiness task without granting preparation twice',async()=>{
 const decision:ContinuationDecision={...blocked,state:'READY_FOR_AUTHORIZATION',action:'CONTINUE_APPLICATION',actionLabel:'Continue Application'};
 vi.mocked(getApplicationContinuation).mockResolvedValue(decision);vi.mocked(getCurrentPreparationScope).mockResolvedValue({currentPlanHash:'scope',approvalId:99,sessionId:33});vi.mocked(continuePreparedApplication).mockResolvedValue({preparationApprovalId:99});vi.mocked(getActiveSupervisedBrowserSession).mockResolvedValue({sessionId:'owned',active:true,preparationSessionId:33,state:'INITIALIZED'} as never);vi.mocked(presentSupervisedController).mockResolvedValueOnce(null).mockResolvedValue({} as never);
 const open=vi.spyOn(window,'open').mockReturnValue({focus:vi.fn(),location:{replace:vi.fn()}} as unknown as Window);
 render(<ApplicationContinuationPanel {...props()} initial={decision}/>);await userEvent.click(screen.getByRole('button',{name:'Continue to pre-filled application'}));await waitFor(()=>expect(decideSupervisedReadiness).toHaveBeenCalledWith(9354,'owned',true));expect(continuePreparedApplication).toHaveBeenCalledTimes(1);expect(presentSupervisedController).toHaveBeenCalledTimes(2);open.mockRestore();
});

const incompleteMaterials: ContinuationDecision = {
 ...blocked, state: 'PREPARATION_INCOMPLETE', currentStep: 'Application preparation',
 preparationComplete: false, action: 'REVIEW_APPLICATION', actionLabel: 'Review Application',
 materials: blocked.materials.slice(0, 1),
};

it('opens the existing cover-letter workspace when cover-letter review is available', async () => {
 vi.mocked(getApplicationContinuation).mockResolvedValue(incompleteMaterials);
 const p = props(), onCoverLetter = vi.fn();
 render(<ApplicationContinuationPanel {...p} initial={incompleteMaterials} onCoverLetter={onCoverLetter}/>);
 await userEvent.click(screen.getByRole('button', {name: 'Review Cover Letter'}));
 expect(onCoverLetter).toHaveBeenCalledOnce();
 expect(p.onMaterials).not.toHaveBeenCalled();
 expect(continuePreparedApplication).not.toHaveBeenCalled();
});

it('routes approved answers that still need form verification to the questions activity', async () => {
 vi.mocked(getApplicationContinuation).mockResolvedValue(incompleteMaterials);
 const p = props();
 render(<ApplicationContinuationPanel {...p} initial={incompleteMaterials} verifyApprovedAnswers/>);
 expect(screen.queryByText('Cover letter needs review')).not.toBeInTheDocument();
 await userEvent.click(screen.getByRole('button', {name: 'Review Employer Form'}));
 expect(p.onQuestions).toHaveBeenCalledOnce();
 expect(p.onMaterials).not.toHaveBeenCalled();
 expect(continuePreparedApplication).not.toHaveBeenCalled();
});

it('updates a checking controller to its existing final review without reopening questions', async () => {
 const checking: ContinuationDecision = {
  ...incompleteMaterials, currentStep: 'Checking employer form',
  message: 'CareerOS is checking the current employer form.', action: null, actionLabel: null,
 };
 const final: ContinuationDecision = {
  ...checking, state: 'FINAL_REVIEW_NEEDED', preparationComplete: true,
  currentStep: 'Final application review', action: 'REVIEW_APPLICATION', actionLabel: 'Review Application',
 };
 vi.mocked(getApplicationContinuation).mockResolvedValue(final);
 const p = props();
 render(<ApplicationContinuationPanel {...p} initial={checking} verifyApprovedAnswers/>);
 expect(screen.getByRole('heading', {name: /Checking employer form/})).toBeVisible();
 await userEvent.click(await screen.findByRole('button', {name: 'Review Application'}));
 expect(await screen.findByRole('region', {name: 'Exact final application review'})).toBeVisible();
 expect(p.onQuestions).not.toHaveBeenCalled();
 expect(continuePreparedApplication).not.toHaveBeenCalled();
});
