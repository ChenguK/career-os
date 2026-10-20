import {render,screen} from '@testing-library/react';
import {expect,it,vi} from 'vitest';
import ApplicantLedReference from './ApplicantLedReference';
import {getQuestionReview} from '../../questions/questionReviewApi';
import {getApplicationContinuation} from '../api/applicationContinuationApi';
vi.mock('../../questions/questionReviewApi',()=>({getQuestionReview:vi.fn()}));
vi.mock('../api/applicationContinuationApi',()=>({getApplicationContinuation:vi.fn()}));
it('shows approved count and Yes/No, and distinguishes selection from attachment',async()=>{
 vi.mocked(getQuestionReview).mockResolvedValue({approved:2,items:[{externalId:'a',questionText:'Eligible?',answerType:'BOOLEAN',state:'APPROVED',answer:'true'},{externalId:'b',questionText:'Relocation?',answerType:'BOOLEAN',state:'APPROVED',answer:'false'}]} as never);
 vi.mocked(getApplicationContinuation).mockResolvedValue({materials:[{id:1,type:'RESUME',filename:'Resume.pdf',ready:true}]} as never);
 render(<ApplicantLedReference applicationId={7}/>);
 expect(await screen.findByText('2 saved approved answers')).toBeVisible();
 expect(screen.getByText('Yes')).toBeInTheDocument();expect(screen.getByText('No')).toBeInTheDocument();expect(screen.queryByText('true')).toBeNull();
 expect(screen.getByText(/Selected in CareerOS/)).toBeInTheDocument();expect(screen.getByRole('link',{name:'Resume.pdf',hidden:true})).toBeInTheDocument();
});
