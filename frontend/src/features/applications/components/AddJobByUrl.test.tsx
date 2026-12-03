import {render,screen,waitFor} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {it,expect,vi,afterEach} from 'vitest';
import AddJobByUrl from './AddJobByUrl';
import {apiRequest} from '../../../shared/api/apiClient';
vi.mock('../../../shared/api/apiClient',()=>({apiRequest:vi.fn()}));
afterEach(()=>vi.clearAllMocks());
const url='https://jobs.lever.co/example/54c461be-4792-41f2-ad95-d88d0193f393/apply';
it('requires only a URL, reports progress, shows unknowns and opens the saved canonical job',async()=>{
 const saved=vi.fn().mockResolvedValue(undefined),open=vi.fn().mockResolvedValue(undefined);let resolve!:(value:unknown)=>void;
 vi.mocked(apiRequest).mockImplementation(()=>new Promise(r=>{resolve=r;}) as never);
 render(<AddJobByUrl onSaved={saved} onOpen={open}/>);const user=userEvent.setup();await user.click(screen.getByRole('button',{name:'Add Job by URL'}));await user.type(screen.getByLabelText('Job posting or application URL'),url);await user.click(screen.getByRole('button',{name:'Add Job'}));expect(screen.getByText('Reading the public posting and checking its identity…')).toBeInTheDocument();
 resolve({state:'JOB_ADDED',message:'Job added.',job:{id:19,companyName:'Example',positionTitle:'Engineer',remoteType:'UNKNOWN',location:null,salaryMin:null,salaryMax:null,jobDescription:'Verified qualifications'},applicationId:20,provider:'LEVER',missing:['Work arrangement unspecified'],eligibility:{blocked:false},sourceUrl:'https://api.lever.co/v0/postings/example/job',observedAt:null});
 await screen.findByText('Job added.');expect(saved).toHaveBeenCalledOnce();expect(apiRequest).toHaveBeenCalledWith('/api/jobs/url-intake',expect.objectContaining({body:JSON.stringify({url})}));expect(screen.getByText('Compensation not published')).toBeInTheDocument();await user.click(screen.getByRole('button',{name:'Open Job'}));expect(open).toHaveBeenCalledWith(19);expect(apiRequest).toHaveBeenCalledTimes(1);
});
it('retains an unavailable URL for retry and does not authorize execution',async()=>{vi.mocked(apiRequest).mockResolvedValue({state:'POSTING_UNAVAILABLE',message:'Posting unavailable.',job:null,missing:[]});const saved=vi.fn();render(<AddJobByUrl onSaved={saved} onOpen={vi.fn()}/>);const user=userEvent.setup();await user.click(screen.getByRole('button',{name:'Add Job by URL'}));await user.type(screen.getByLabelText('Job posting or application URL'),url);await user.click(screen.getByRole('button',{name:'Add Job'}));await screen.findByText('Posting unavailable.');expect(screen.getByRole('link',{name:'Add Details Manually'})).toHaveAttribute('href','/jobs');expect(screen.getByLabelText('Job posting or application URL')).toHaveValue(url);expect(screen.getByRole('button',{name:'Posting unavailable'})).toBeDisabled();await user.clear(screen.getByLabelText('Job posting or application URL'));await user.type(screen.getByLabelText('Job posting or application URL'),'https://fixture.example/another-job');expect(screen.getByRole('button',{name:'Add Job'})).toBeEnabled();expect(saved).not.toHaveBeenCalled();});
it('explains a transport failure and permits retry',async()=>{vi.mocked(apiRequest).mockRejectedValue(new Error('Posting inspection unavailable'));render(<AddJobByUrl onSaved={vi.fn()} onOpen={vi.fn()}/>);const user=userEvent.setup();await user.click(screen.getByRole('button',{name:'Add Job by URL'}));await user.type(screen.getByLabelText('Job posting or application URL'),url);await user.click(screen.getByRole('button',{name:'Add Job'}));await waitFor(()=>expect(screen.getByRole('alert')).toHaveTextContent('Posting inspection unavailable'));expect(screen.getByRole('button',{name:'Add Job'})).toBeEnabled();});

it('routes captured facts to the owned prefilled review instead of a blank manual form',async()=>{
 const id='00000000-0000-4000-8000-000000000208';
 const status={sessionId:id,state:'ENDED',active:false,url:'https://fixture.example/job',command:'NONE',commandVersion:0,result:{state:'INFORMATION_INCOMPLETE',message:'Review missing details.',job:null,missing:['Employer'],preview:{'Job title':'Technical Writer',Description:'Captured public job details'}}};
 vi.mocked(apiRequest).mockImplementation(async path=>path==='/api/jobs/url-intake'?{sessionId:id}:status);
 render(<AddJobByUrl onSaved={vi.fn()} onOpen={vi.fn()}/>);const user=userEvent.setup();await user.click(screen.getByRole('button',{name:'Add Job by URL'}));await user.type(screen.getByLabelText('Job posting or application URL'),status.url);await user.click(screen.getByRole('button',{name:'Add Job'}));
 expect(await screen.findByLabelText('Position title')).toHaveValue('Technical Writer');expect(screen.getByLabelText('Job description')).toHaveValue('Captured public job details');expect(screen.getByRole('button',{name:'Approve and Save Job'})).toBeVisible();expect(screen.queryByRole('link',{name:'Add Details Manually'})).toBeNull();
});
