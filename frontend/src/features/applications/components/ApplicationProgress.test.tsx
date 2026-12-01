import userEvent from '@testing-library/user-event';
import {render,screen} from '@testing-library/react';
import {expect,test,it,vi} from 'vitest';
import ApplicationProgress from './ApplicationProgress';
import {getApplicationBatches} from '../api/applicationBatchesApi';
import {getApplicationTrackerRow} from '../api/applicationsApi';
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
 expect(screen.getByRole('button',{name:'Retry This Application'})).toBeEnabled();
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
