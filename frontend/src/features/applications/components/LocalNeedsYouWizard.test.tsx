import {render,screen,waitFor} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {expect,it,vi} from 'vitest';
import LocalNeedsYouPanel from './LocalNeedsYouPanel';
import {getQuestionReview,saveReviewAnswer,approveReviewAnswer,type ReviewPacket} from '../../questions/questionReviewApi';
vi.mock('../../questions/questionReviewApi',()=>({getQuestionReview:vi.fn(),saveReviewAnswer:vi.fn(),approveReviewAnswer:vi.fn(),skipReviewQuestion:vi.fn()}));
vi.mock('../api/applicationsApi',()=>({chooseOptionalCoverLetter:vi.fn(),getApplicantLedEntry:vi.fn().mockResolvedValue({available:false,explanation:'Fixture'}),startApplicantLedEntry:vi.fn(),reconcileNeedsYouPacket:vi.fn().mockResolvedValue({applicationId:9354,company:'Synthetic Turquoise',role:'Engineer',items:[],errors:[],remainingPreparationBlockers:['Duplicate question listing'],jobContext:{fullText:'Complete job description'},coverLetter:{selected:true,ready:true,materialId:923,deliveryFilename:'Selected.pdf'}}),getNeedsYouPacket:vi.fn(),submitNeedsYouPacket:vi.fn(),saveHumanCoverLetter:vi.fn(),saveHumanReviewTask:vi.fn(),writingArtifactDownloadUrl:vi.fn()}));
vi.mock('./ResumeSelection',()=>({default:()=> <p>Résumé manager</p>}));
vi.mock('./WritingArtifactDownload',()=>({default:()=> <p>Cover letter manager</p>}));
it('uses the current controller wizard and a keyboard-operable review action without opening a tab',async()=>{
 const packet:ReviewPacket={applicationId:9354,company:'Synthetic Turquoise',role:'Engineer',items:[{externalId:'one',fingerprint:'a'.repeat(64),questionId:1,questionText:'Synthetic Boolean question?',answerType:'BOOLEAN',required:true,context:null,options:[],state:'UNANSWERED',answer:null,reason:'Review required'}],approved:0,skipped:0,unresolved:1,historicalUncertain:true};
 vi.mocked(getQuestionReview).mockResolvedValue(packet);const open=vi.spyOn(window,'open'),onActive=vi.fn();const user=userEvent.setup();render(<LocalNeedsYouPanel applicationId={9354} onClose={vi.fn()} onQuestionReviewChange={onActive}/>);
 expect(await screen.findByRole('heading',{name:'Synthetic Boolean question?'})).toBeVisible();await waitFor(()=>expect(onActive).toHaveBeenCalledWith(true));expect(screen.queryByText('Résumé manager')).toBeNull();expect(screen.queryByText('Cover letter manager')).toBeNull();expect(screen.queryByText('Complete job description')).toBeNull();expect(screen.queryByText('Duplicate question listing')).toBeNull();
 expect(screen.queryByRole('button',{name:'Back to application'})).toBeNull();expect(screen.getByRole('button',{name:'I’m done — hand back'})).toBeDisabled();await user.click(screen.getByRole('button',{name:'Next'}));const review=screen.getByRole('button',{name:'Review saved answers'});review.focus();await user.keyboard('{Enter}');expect(screen.getByRole('heading',{name:'Current Step: Application Questions'})).toBeVisible();expect(open).not.toHaveBeenCalled();
});

it('explicit preparation navigation opens question review despite a stale recovery boundary',async()=>{
 const {reconcileNeedsYouPacket}=await import('../api/applicationsApi');vi.mocked(reconcileNeedsYouPacket).mockResolvedValueOnce({applicationId:9354,items:[],errors:[],nextBoundary:{kind:'PROVIDER_UPLOAD_RECOVERY'}} as never);
 vi.mocked(getQuestionReview).mockResolvedValue({applicationId:9354,company:'Synthetic',role:'Engineer',items:[{externalId:'next',fingerprint:'b'.repeat(64),questionId:2,questionText:'Next Needs You activity?',answerType:'BOOLEAN',required:true,context:null,options:[],state:'UNANSWERED',answer:null,reason:'Review'}],approved:0,skipped:0,unresolved:1,historicalUncertain:true});
 render(<LocalNeedsYouPanel applicationId={9354} preparationReview onClose={vi.fn()}/>);expect(await screen.findByRole('heading',{name:'Next Needs You activity?'})).toBeVisible();expect(screen.getByRole('heading',{name:'Current Step: Application Questions'})).toBeVisible();
});
it('completed questions show the authoritative continuation instead of material managers',async()=>{
 const {reconcileNeedsYouPacket}=await import('../api/applicationsApi');
 const {getApplicationContinuation}=await import('../api/applicationContinuationApi');
 const decision={state:'HISTORICAL_RECOVERY_REQUIRED',currentStep:'Previous attempt requires reconciliation',message:'No safe recovery action is currently available.',preparationComplete:true,approvedQuestions:7,totalQuestions:7,skippedQuestions:0,unresolvedRequiredQuestions:0,materials:[{id:1139,type:'RESUME',filename:'Selected.docx',ready:true},{id:923,type:'COVER_LETTER',filename:'Selected.pdf',ready:true}],action:null,actionLabel:null,recoveryOperationId:'old',recoveryAvailable:false,details:[]} as const;
 vi.mocked(getApplicationContinuation).mockResolvedValue(decision as never);
 vi.mocked(reconcileNeedsYouPacket).mockResolvedValueOnce({applicationId:9354,items:[],errors:[],continuation:decision,nextBoundary:{kind:'PROVIDER_UPLOAD_RECOVERY'}} as never);
 vi.mocked(getQuestionReview).mockResolvedValue({applicationId:9354,company:'Synthetic',role:'Engineer',items:Array.from({length:7},(_,i)=>({externalId:'q'+i,fingerprint:'a'.repeat(64),questionId:i,questionText:'Synthetic',answerType:'BOOLEAN',required:true,context:null,options:[],state:'APPROVED' as const,answer:'true',reason:''})),approved:7,skipped:0,unresolved:0,historicalUncertain:true});
 render(<LocalNeedsYouPanel applicationId={9354} preparationReview onClose={vi.fn()}/>);
 expect(await screen.findByText('7 of 7 questions approved')).toBeVisible();expect(screen.getByText(/Review attachments in the employer application/)).toBeVisible();expect(screen.queryByText('Résumé manager')).toBeNull();expect(screen.queryByRole('button',{name:'Save & Continue'})).toBeNull();
});
vi.mock('../api/applicationContinuationApi',()=>({getApplicationContinuation:vi.fn(),deferApplicationContinuation:vi.fn()}));

it('completes modern missing-question assistance only after saved approval and a fresh canonical review',async()=>{const item={externalId:'fixture-complete',fingerprint:'f'.repeat(64),questionId:91,questionText:'Complete this question?',answerType:'BOOLEAN',required:true,context:null,options:[],state:'UNANSWERED',answer:null,reason:'Review'};let current={applicationId:9354,company:'Synthetic',role:'Engineer',items:[item],approved:0,skipped:0,unresolved:1,historicalUncertain:false} as ReviewPacket;vi.mocked(getQuestionReview).mockImplementation(async()=>current);vi.mocked(saveReviewAnswer).mockImplementation(async()=>{current={...current,items:[{...item,state:'DRAFT',answer:'true'}]} as ReviewPacket;return {id:91,status:'ANSWERED',observedFingerprint:item.fingerprint} as never;});vi.mocked(approveReviewAnswer).mockImplementation(async()=>{current={...current,approved:1,unresolved:0,items:[{...item,state:'APPROVED',answer:'true'}]} as ReviewPacket;return {id:91,status:'APPROVED',observedFingerprint:item.fingerprint} as never;});const done=vi.fn(),closed=vi.fn();render(<LocalNeedsYouPanel applicationId={9354} onClose={closed} onResolved={done}/>);await userEvent.click(await screen.findByRole('radio',{name:'Yes'}));expect(done).not.toHaveBeenCalled();await userEvent.click(screen.getByRole('button',{name:'Save & Continue'}));expect(done).not.toHaveBeenCalled();await userEvent.click(screen.getByRole('button',{name:'I’m done — hand back'}));await waitFor(()=>expect(done).toHaveBeenCalledWith('Answers saved. CareerOS can continue under current permissions.'));expect(closed).not.toHaveBeenCalled();});

it('shows optional cover-letter choices and reloads the saved skip without reopening questions',async()=>{
 const {reconcileNeedsYouPacket,getNeedsYouPacket,chooseOptionalCoverLetter}=await import('../api/applicationsApi');
 const letter={availability:'OPTIONAL',recommended:true,skipped:false} as const;
 const packet={applicationId:9354,items:[],errors:[],questionsComplete:true,coverLetterStep:letter};
 vi.mocked(reconcileNeedsYouPacket).mockResolvedValueOnce(packet as never);
 vi.mocked(getNeedsYouPacket).mockResolvedValue({...packet,coverLetterStep:{...letter,skipped:true}} as never);
 vi.mocked(chooseOptionalCoverLetter).mockResolvedValue({taskId:null});
 vi.mocked(getQuestionReview).mockResolvedValue({applicationId:9354,items:[],unresolved:0,approved:0,skipped:0} as never);
 render(<LocalNeedsYouPanel applicationId={9354} onClose={vi.fn()}/>);
 expect(await screen.findByRole('heading',{name:'Cover letter recommended'})).toBeVisible();
 await userEvent.click(screen.getByRole('button',{name:'Skip Cover Letter'}));
 expect(chooseOptionalCoverLetter).toHaveBeenCalledWith(9354,true);
 expect(await screen.findByRole('heading',{name:'Cover letter skipped'})).toBeVisible();
 expect(screen.getByRole('button',{name:'Create Cover Letter'})).toBeEnabled();
 expect(screen.queryByRole('button',{name:'Skip Cover Letter'})).toBeNull();
});
