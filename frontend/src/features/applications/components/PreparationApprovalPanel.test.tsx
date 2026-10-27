import {render,screen} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {expect,test,vi} from 'vitest';
import PreparationApprovalPanel from './PreparationApprovalPanel';
import {batchAction,createApplicationBatch,getApplicationBatch} from '../api/applicationBatchesApi';
import type {HumanReviewTask} from '../api/applicationsApi';
vi.mock('../api/applicationBatchesApi',()=>({batchAction:vi.fn(),createApplicationBatch:vi.fn(),getApplicationBatch:vi.fn()}));
test('cancelled legacy task requires a fresh explicit full-scope start without renewing old authority on load',async()=>{
 vi.mocked(getApplicationBatch).mockResolvedValue({id:200,state:'CANCELLED'} as never);vi.mocked(createApplicationBatch).mockResolvedValue({id:300,state:'CREATED'} as never);vi.mocked(batchAction).mockResolvedValue({id:300,state:'RUNNING'} as never);
 render(<PreparationApprovalPanel task={{applicationId:9,batchId:200} as HumanReviewTask} onClose={vi.fn()}/>);
 expect(screen.getByText(/complete and submit/)).toBeVisible();expect(batchAction).not.toHaveBeenCalled();expect(createApplicationBatch).not.toHaveBeenCalled();
 await userEvent.click(screen.getByRole('button',{name:'Start This Application'}));expect(createApplicationBatch).toHaveBeenCalledWith([9]);expect(batchAction).toHaveBeenCalledWith(300,'start');
});

test('an existing running owner prevents duplicate execution and does not renew authority',async()=>{
 vi.mocked(getApplicationBatch).mockReset().mockResolvedValue({id:200,state:'RUNNING'} as never);vi.mocked(createApplicationBatch).mockClear();vi.mocked(batchAction).mockClear();
 render(<PreparationApprovalPanel task={{applicationId:9,batchId:200} as HumanReviewTask} onClose={vi.fn()}/>);await userEvent.click(screen.getByRole('button',{name:'Start This Application'}));expect(await screen.findByRole('alert')).toHaveTextContent('already processing');expect(createApplicationBatch).not.toHaveBeenCalled();expect(batchAction).not.toHaveBeenCalled();
});
