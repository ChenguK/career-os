import {render,screen} from '@testing-library/react';
import {expect,test,vi} from 'vitest';
import ApplicationProgress from './ApplicationProgress';
import {getApplicationTrackerRow} from '../api/applicationsApi';
import type {ApplicationTrackerRow} from '../types/applicationTracker';
vi.mock('../api/applicationBatchesApi',()=>({getApplicationBatches:vi.fn().mockResolvedValue([]),batchAction:vi.fn(),createApplicationBatch:vi.fn()}));
vi.mock('../api/applicationsApi',()=>({getApplicationTrackerRow:vi.fn(),getApplicationExecutionOperation:vi.fn().mockResolvedValue(null),getProviderUploadOperation:vi.fn().mockResolvedValue(null),getActiveSupervisedBrowserSession:vi.fn().mockResolvedValue(null),getApplicationPreparation:vi.fn().mockResolvedValue(null),continueJobContext:vi.fn(),preparationAction:vi.fn()}));
vi.mock('../../../shared/api/apiClient',()=>({apiRequest:vi.fn().mockResolvedValue({blocked:true,message:'This position requires five office days. Your job search requires remote work.',version:'current',requirements:['Five days per week in the office.']})}));
test('eligibility is a direct editor decision rather than technical failure or controller-only recovery',async()=>{
 const row={applicationId:7,jobOpportunityId:8,status:'SAVED',applicationUrl:'https://fixture.example/application',nextBoundary:{kind:'ELIGIBILITY',owner:'USER',actionableUserWork:true,compactStatus:'Not a match',controllerType:'LOCAL_WRITING',batchPolicy:'PAUSE',resultCode:'JOB_ELIGIBILITY_CONFLICT',safeReason:'This role requires office attendance.'}} as ApplicationTrackerRow;
 vi.mocked(getApplicationTrackerRow).mockResolvedValue(row);const review=vi.fn();
 render(<ApplicationProgress row={row} dirty={false} revision={0} onReview={review} onEditLink={vi.fn()} onRemove={vi.fn()}/>);
 expect(await screen.findByText('Not a match — Review required')).toBeVisible();expect(await screen.findByRole('button',{name:'Skip This Application'})).toBeVisible();expect(screen.getByRole('button',{name:'Review Job Requirements'})).toBeVisible();expect(screen.queryByRole('button',{name:'Review Needs You'})).not.toBeInTheDocument();expect(screen.queryByRole('button',{name:'Start This Application'})).not.toBeInTheDocument();expect(screen.queryByText('Failed')).not.toBeInTheDocument();expect(review).not.toHaveBeenCalled();
});
