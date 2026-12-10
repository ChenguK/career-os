import userEvent from '@testing-library/user-event';
import {fireEvent,render,screen} from '@testing-library/react';
import {expect,test,it,vi} from 'vitest';
import ApplicationProgress from './ApplicationProgress';
import {getApplicationBatches} from '../api/applicationBatchesApi';
import {getApplicationPreparation,getApplicationTrackerRow} from '../api/applicationsApi';
import type {ApplicationTrackerRow} from '../types/applicationTracker';
vi.mock('../api/applicationBatchesApi',()=>({getApplicationBatches:vi.fn().mockResolvedValue([]),batchAction:vi.fn(),createApplicationBatch:vi.fn()}));
vi.mock('../api/applicationsApi',()=>({getApplicationTrackerRow:vi.fn(),getApplicationExecutionOperation:vi.fn().mockResolvedValue(null),getProviderUploadOperation:vi.fn().mockResolvedValue(null),getActiveSupervisedBrowserSession:vi.fn().mockResolvedValue(null),getApplicationPreparation:vi.fn().mockResolvedValue(null),continueJobContext:vi.fn(),preparationAction:vi.fn()}));
vi.mock('../../../shared/api/apiClient',()=>({apiRequest:vi.fn().mockResolvedValue({blocked:true,state:'CONFLICT',message:'This position requires five office days. Your job search requires remote work.',version:'current',requirements:['Five days per week in the office.']})}));
test('eligibility is a direct editor decision rather than technical failure or controller-only recovery',async()=>{
 const row={applicationId:7,jobOpportunityId:8,status:'SAVED',applicationUrl:'https://fixture.example/application',nextBoundary:{kind:'ELIGIBILITY',owner:'USER',actionableUserWork:true,compactStatus:'Not a match',controllerType:'LOCAL_WRITING',batchPolicy:'PAUSE',resultCode:'JOB_ELIGIBILITY_CONFLICT',safeReason:'This role requires office attendance.'}} as ApplicationTrackerRow;
 vi.mocked(getApplicationTrackerRow).mockResolvedValue(row);const review=vi.fn(),remove=vi.fn();
 render(<ApplicationProgress row={row} dirty={false} revision={0} onReview={review} onEditLink={vi.fn()} onRemove={remove}/>);
 const user=userEvent.setup();
 expect(await screen.findByText('Not a match')).toBeVisible();
 await user.click(await screen.findByRole('button',{name:'Keep Job'}));
 expect(screen.getByText(/stays out of automatic preparation/)).toBeVisible();
 expect(remove).not.toHaveBeenCalled();
 await user.click(screen.getByRole('button',{name:'Review job decision'}));
 await user.click(screen.getByRole('button',{name:'Delete Job'}));
 expect(remove).toHaveBeenCalledExactlyOnceWith(true);
 expect(screen.queryByRole('button',{name:'Start This Application'})).not.toBeInTheDocument();
 expect(review).not.toHaveBeenCalled();
});

test('server start decision ignores a cancelled batch stale item and discloses writing delegation',async()=>{
 const row={applicationId:9702,jobOpportunityId:8,status:'SAVED',applicationUrl:'https://fixture.example/application',nextBoundary:{kind:'PREPARATION_AUTHORITY',owner:'USER',actionableUserWork:false,compactStatus:'Start application',controllerType:'PREPARATION_APPROVAL',batchPolicy:'PAUSE',resultCode:'PREPARATION_APPROVAL_REQUIRED',action:{kind:'START',label:'Start This Application',batchId:null,reason:'Fresh scope required',freshAuthorization:true}}} as ApplicationTrackerRow;
 vi.mocked(getApplicationTrackerRow).mockResolvedValue(row);
 render(<ApplicationProgress row={row} dirty={false} revision={0} onReview={vi.fn()} onEditLink={vi.fn()} onRemove={vi.fn()}/>);
 expect(await screen.findByRole('button',{name:'Start This Application'})).toBeEnabled();expect(screen.getByText(/automatically preparing and selecting evidence-supported writing/)).toBeVisible();expect(screen.queryByRole('button',{name:'Review Needs You'})).toBeNull();
});

test('shows the failed worker launch and offers fresh authorization when the backend allows Start',async()=>{
 const row={applicationId:9702,jobOpportunityId:8,status:'SAVED',applicationUrl:'https://fixture.example/application',nextBoundary:{action:{kind:'START'}}} as ApplicationTrackerRow;
 vi.mocked(getApplicationTrackerRow).mockResolvedValue(row);
 vi.mocked(getApplicationBatches).mockResolvedValueOnce([{id:201,state:'COMPLETED',items:[{applicationId:9702,state:'FAILED',resultCode:'PROCESSOR_LAUNCH_FAILED'}]}] as never);
 render(<ApplicationProgress row={row} dirty={false} revision={0} onReview={vi.fn()} onEditLink={vi.fn()} onRemove={vi.fn()}/>);
 expect(await screen.findByText('Preparation failed')).toBeVisible();
 expect(screen.getByRole('button',{name:'Start a New Attempt'})).toBeEnabled();
 expect(screen.queryByText('Preparing application')).not.toBeInTheDocument();
});

test('opens the existing application URL editor when navigation identity needs review',async()=>{
 const row={applicationId:202,jobOpportunityId:203,status:'SAVED',applicationUrl:'https://fixture.example/listing',nextBoundary:{action:{kind:'EDIT_LINK',reason:'Review the direct link for this employer and position.'}}} as ApplicationTrackerRow;
 vi.mocked(getApplicationTrackerRow).mockResolvedValue(row);
 const edit=vi.fn();
 render(<ApplicationProgress row={row} dirty={false} revision={0} onReview={vi.fn()} onEditLink={edit} onRemove={vi.fn()}/>);
 await userEvent.click(await screen.findByRole('button',{name:'Review Application Link'}));
 expect(edit).toHaveBeenCalledOnce();
 expect(screen.queryByRole('button',{name:'Start This Application'})).not.toBeInTheDocument();
});

it.each([
 ['INSPECTION_SIGN_IN','Needs You'],
 ['INSPECTION_VERIFICATION','Needs You'],
 ['INSPECTION_ASSISTANCE','Needs You'],
])('opens the existing retained inspection task for %s',async(kind,label)=>{
 const row={applicationId:202,jobOpportunityId:203,status:'PREPARING',applicationUrl:'https://fixture.example/job',nextBoundary:{kind,actionableUserWork:true,action:{kind:'REVIEW',label:'Review Needs You'}}} as ApplicationTrackerRow;
 vi.mocked(getApplicationTrackerRow).mockResolvedValue(row);
 const review=vi.fn();
 render(<ApplicationProgress row={row} dirty={false} revision={0} onReview={review} onEditLink={vi.fn()} onRemove={vi.fn()}/>);
 expect(await screen.findByText(label)).toBeVisible();
 await userEvent.click(screen.getByRole('button',{name:'Review Needs You'}));
 expect(review).toHaveBeenCalledExactlyOnceWith(kind);
 expect(screen.queryByRole('button',{name:'Start This Application'})).not.toBeInTheDocument();
});

it('reports inline review accurately instead of claiming a companion opened',async()=>{
 const row={applicationId:202,jobOpportunityId:203,status:'SAVED',applicationUrl:'https://fixture.example',nextBoundary:{kind:'APPLICATION_LINK',actionableUserWork:true,action:{kind:'REVIEW',label:'Review Needs You'}}} as ApplicationTrackerRow;
 vi.mocked(getApplicationTrackerRow).mockResolvedValue(row);
 const review=vi.fn().mockResolvedValue({kind:'INLINE_EDITOR',message:'Application link editor opened.'});
 render(<ApplicationProgress row={row} dirty={false} revision={0} onReview={review} onEditLink={vi.fn()} onRemove={vi.fn()}/>);
 await userEvent.click(await screen.findByRole('button',{name:'Review Needs You'}));
 expect(await screen.findByText('Application link editor opened.')).toBeVisible();
 expect(screen.queryByText(/Check the CareerOS companion/)).toBeNull();
});
it('routes a missing résumé to one material action instead of Start or Retry',async()=>{
 vi.mocked(getApplicationPreparation).mockResolvedValue({observationRetryAvailable:true} as never);
 const row={applicationId:202,jobOpportunityId:203,status:'SAVED',applicationUrl:'https://fixture.example',nextBoundary:{kind:'MATERIAL',actionableUserWork:true,action:{kind:'EDIT_MATERIALS',label:'Resolve Résumé Selection',reason:'Choose a résumé.'}}} as ApplicationTrackerRow;
 vi.mocked(getApplicationTrackerRow).mockResolvedValue(row);const review=vi.fn().mockResolvedValue({kind:'INLINE_EDITOR',message:'Résumé selector opened.'});
 render(<ApplicationProgress row={row} dirty={false} revision={0} onReview={review} onEditLink={vi.fn()} onRemove={vi.fn()}/>);
 await userEvent.click(await screen.findByRole('button',{name:'Resolve Résumé Selection'}));
 expect(review).toHaveBeenCalledWith('RESUME_SELECTION');
 expect(screen.queryByRole('button',{name:'Start This Application'})).toBeNull();expect(screen.queryByRole('button',{name:'Start a New Attempt'})).toBeNull();
 vi.mocked(getApplicationPreparation).mockResolvedValue({} as never);
});

it('offers a direct canonical tab fallback after a blocked companion',async()=>{
 const row={applicationId:202,jobOpportunityId:203,status:'SAVED',applicationUrl:'https://fixture.example',nextBoundary:{kind:'CAPTCHA',actionableUserWork:true,action:{kind:'REVIEW',label:'Review Needs You'}}} as ApplicationTrackerRow;
 vi.mocked(getApplicationTrackerRow).mockResolvedValue(row);
 render(<ApplicationProgress row={row} dirty={false} revision={0} onReview={vi.fn().mockResolvedValue({kind:'FAILED',message:'Companion opening was blocked.',fallbackUrl:'/human-review-controller?applicationId=202&taskId=7'})} onEditLink={vi.fn()} onRemove={vi.fn()}/>);
 await userEvent.click(await screen.findByRole('button',{name:'Review Needs You'}));
 expect(await screen.findByRole('link',{name:'Open current task in a tab'})).toHaveAttribute('href','/human-review-controller?applicationId=202&taskId=7');
 expect(screen.queryByText('CareerOS companion window opened.')).toBeNull();
});

it('offers applicant-reported Applied from an indeterminate failure without offering a fresh attempt',async()=>{
 const row={applicationId:202,jobOpportunityId:203,status:'SAVED',applicationDate:null,applicationUrl:'https://fixture.example',nextBoundary:{kind:'APPLICATION_EXECUTION',action:{kind:'CHECK_STATUS',label:'Check Submission Status',reason:'The earlier employer outcome remains uncertain.'}}} as ApplicationTrackerRow;
 vi.mocked(getApplicationTrackerRow).mockResolvedValue(row);const mark=vi.fn();
 render(<ApplicationProgress row={row} dirty={false} revision={0} onReview={vi.fn()} onEditLink={vi.fn()} onRemove={vi.fn()} onMarkApplied={mark}/>);
 await userEvent.click(await screen.findByRole('button',{name:'Mark as Applied'}));expect(mark).toHaveBeenCalledOnce();
 expect(screen.queryByRole('button',{name:'Start a New Attempt'})).toBeNull();expect(screen.queryByRole('button',{name:'Start This Application'})).toBeNull();
});

test('an unchanged backend blocker never offers Start or creates an equivalent blocked batch after reopening', async () => {
 const {createApplicationBatch} = await import('../api/applicationBatchesApi');
 vi.mocked(createApplicationBatch).mockClear();
 const row = {applicationId: 210, jobOpportunityId: 211, status: 'SAVED',
  applicationUrl: 'https://fixture.example/apply', nextBoundary: {kind: 'NONE',
   action: {kind: 'NONE', label: 'Automatic submission unavailable',
    reason: 'This provider cannot verify submission for this application.'}}} as ApplicationTrackerRow;
 vi.mocked(getApplicationTrackerRow).mockResolvedValue(row);
 for (let opening = 0; opening < 2; opening++) {
  const view = render(<ApplicationProgress row={row} dirty={false} revision={opening}
   onReview={vi.fn()} onEditLink={vi.fn()} onRemove={vi.fn()}/>);
  expect(await screen.findByText('This provider cannot verify submission for this application.')).toBeVisible();
  expect(screen.queryByRole('button', {name: /Start|Retry/})).toBeNull();
  view.unmount();
 }
 expect(createApplicationBatch).not.toHaveBeenCalled();
});

 test('authoritative preparation blockers offer one canonical review without another continuation',async()=>{
 const row={applicationId:215,jobOpportunityId:216,status:'PREPARING',applicationUrl:'https://fixture.example/application',nextBoundary:{kind:'PREPARATION',owner:'USER',actionableUserWork:true,compactStatus:'Needs You — Finish application preparation',action:{kind:'REVIEW_PREPARATION',label:'Review remaining requirements',batchId:240,reason:'2 required answers need review; 2 documents need selection or approval.',freshAuthorization:false}}} as ApplicationTrackerRow;
 vi.mocked(getApplicationTrackerRow).mockResolvedValue(row);const review=vi.fn();
 render(<ApplicationProgress row={row} dirty={false} revision={0} onReview={review} onEditLink={vi.fn()} onRemove={vi.fn()}/>);
 expect(await screen.findByText('Needs You — Finish application preparation')).toBeVisible();
 await userEvent.click(screen.getByRole('button',{name:'Review remaining requirements'}));
 expect(review).toHaveBeenCalledExactlyOnceWith('PREPARATION');
 expect(screen.queryByRole('button',{name:'Continue Application'})).toBeNull();
 expect(screen.queryByRole('button',{name:'Start This Application'})).toBeNull();
 });

it('shows immediate activity during the one authorized request and stops when it fails',async()=>{
 const row={applicationId:7,jobOpportunityId:8,status:'SAVED',applicationUrl:'https://fixture.example/application',nextBoundary:{kind:'INITIALIZE_PREPARATION',action:{kind:'START',label:'Start This Application',freshAuthorization:true}}} as ApplicationTrackerRow;
 vi.mocked(getApplicationTrackerRow).mockResolvedValue(row);vi.mocked(getApplicationBatches).mockResolvedValue([]);vi.mocked(getApplicationPreparation).mockResolvedValue(null as never);
 const {createApplicationBatch}=await import('../api/applicationBatchesApi');let fail!:(reason:Error)=>void;vi.mocked(createApplicationBatch).mockReturnValue(new Promise((_resolve,reject)=>{fail=reject;}));
 const view=render(<ApplicationProgress row={row} dirty={false} revision={0} onReview={vi.fn()} onEditLink={vi.fn()} onRemove={vi.fn()}/>);await userEvent.click(await screen.findByRole('button',{name:'Start This Application'}));expect(view.container.querySelector('.application-activity')).not.toBeNull();expect(screen.getByRole('status')).toHaveTextContent('Starting your authorized application');fail(new Error('Controlled launch unavailable'));await screen.findByText('Controlled launch unavailable');expect(view.container.querySelector('.application-activity')).toBeNull();
});

it('resumes an explicitly paused existing scope without granting another authorization',async()=>{
 const row={applicationId:7,jobOpportunityId:8,status:'SAVED',applicationUrl:'https://fixture.example/application',nextBoundary:{kind:'PREPARATION',action:{kind:'CONTINUE',batchId:9,label:'Continue Application',reason:'Previously paused application',freshAuthorization:false}}} as ApplicationTrackerRow;
 const api=await import('../api/applicationBatchesApi');vi.mocked(api.createApplicationBatch).mockClear();vi.mocked(api.batchAction).mockClear();vi.mocked(api.getApplicationBatches).mockResolvedValue([{id:9,state:'PAUSED',pauseRequested:true,items:[{applicationId:7,state:'WAITING_FOR_HUMAN'}]}] as never);vi.mocked(api.batchAction).mockResolvedValue({id:9,state:'RUNNING',items:[{applicationId:7,state:'QUEUED'}]} as never);vi.mocked(getApplicationTrackerRow).mockResolvedValue(row);render(<ApplicationProgress row={row} dirty={false} revision={0} onReview={vi.fn()} onEditLink={vi.fn()} onRemove={vi.fn()}/>);await userEvent.click(await screen.findByRole('button',{name:'Resume processing'}));expect(api.batchAction).toHaveBeenCalledExactlyOnceWith(9,'resume',false);expect(api.createApplicationBatch).not.toHaveBeenCalled();expect(screen.queryByText(/CareerOS will complete and submit/)).toBeNull();
});

it('distinguishes unchanged progress evidence from confirmed ongoing activity without restarting work',async()=>{
 const api=await import('../api/applicationBatchesApi');vi.mocked(api.createApplicationBatch).mockClear();const row={applicationId:7,jobOpportunityId:8,status:'SAVED',applicationUrl:'https://fixture.example/app',nextBoundary:{kind:'PROCESSING',action:{kind:'PROGRESS',batchId:9}}} as never;vi.mocked(getApplicationTrackerRow).mockResolvedValue(row);vi.mocked(getApplicationBatches).mockResolvedValue([{id:9,state:'RUNNING',items:[{applicationId:7,state:'RUNNING'}]}] as never);const view=render(<ApplicationProgress row={row} dirty={false} revision={0} onReview={vi.fn()} onEditLink={vi.fn()} onRemove={vi.fn()}/>);await screen.findByText('CareerOS is working on this application.');const now=Date.now();const time=vi.spyOn(Date,'now').mockReturnValue(now+31000);try{fireEvent(window,new Event('focus'));await screen.findByText('No new progress has been reported. CareerOS is checking the current status.');expect(view.container.querySelector('.application-activity')).toBeNull();expect(api.createApplicationBatch).not.toHaveBeenCalled();}finally{time.mockRestore();view.unmount();}
});
