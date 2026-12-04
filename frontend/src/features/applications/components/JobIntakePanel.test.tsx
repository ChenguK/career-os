import {beforeEach,expect,it,vi} from 'vitest';
import {render,screen,waitFor} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import JobIntakePanel from './JobIntakePanel';
import {apiRequest} from '../../../shared/api/apiClient';
vi.mock('../../../shared/api/apiClient',()=>({apiRequest:vi.fn()}));
const id='00000000-0000-4000-8000-000000000207';
const result={state:'INFORMATION_INCOMPLETE',message:'Review captured details.',job:null,postingUrl:'https://fixture.example/job/207',missing:['Employer'],preview:{'Job title':'Technical Writer',Description:'Existing captured description'}};
const status={sessionId:id,state:'ENDED',url:'https://fixture.example/job/207',active:false,command:'NONE',commandVersion:0,controllerPresent:false,launchClaimed:false,result};
beforeEach(()=>vi.resetAllMocks());
it('returns captured details to the unified drawer instead of maintaining a second form',async()=>{vi.mocked(apiRequest).mockResolvedValue(status);render(<JobIntakePanel id={id}/>);expect(await screen.findByRole('link',{name:'Return to Add Application'})).toHaveAttribute('href',`/applications?addApplication=url&intakeId=${id}`);expect(screen.queryByLabelText('Position title')).toBeNull();expect(vi.mocked(apiRequest).mock.calls.filter(([,o])=>o?.method==='POST')).toHaveLength(0);});
it('a blocked companion is reported and does not claim browser launch',async()=>{vi.mocked(apiRequest).mockResolvedValue({...status,state:'INITIALIZED',active:true,result:{...result,state:'VERIFICATION_REQUIRED'}});vi.spyOn(window,'open').mockReturnValue(null);render(<JobIntakePanel id={id}/>);await userEvent.click(await screen.findByRole('button',{name:'Open browser to complete verification'}));expect(await screen.findByRole('alert')).toHaveTextContent('has not been launched');expect(vi.mocked(apiRequest).mock.calls.filter(([,o])=>o?.method==='POST')).toHaveLength(0);vi.restoreAllMocks();});
it('the companion announces presence but does not allow handback before a visible browser is ready',async()=>{vi.mocked(apiRequest).mockResolvedValue({...status,state:'INITIALIZED',active:true,result:{...result,state:'VERIFICATION_REQUIRED'}});render(<JobIntakePanel id={id} companion/>);await waitFor(()=>expect(apiRequest).toHaveBeenCalledWith(expect.stringContaining('/presence'),{method:'POST'}));expect(screen.getByRole('button',{name:'Continue with CareerOS'})).toBeDisabled();});

it('describes a possible verification condition without claiming a CAPTCHA was observed',async()=>{
 vi.mocked(apiRequest).mockResolvedValue({...status,state:'INITIALIZED',active:true,result:{...result,state:'POSSIBLE_VERIFICATION'}});
 render(<JobIntakePanel id={id}/>);expect(await screen.findByRole('heading',{name:'Check employer verification'})).toBeVisible();expect(screen.getByText(/has not assumed a CAPTCHA/)).toBeVisible();
});

it('offers access review without claiming a CAPTCHA after the observed HTTP rejection',async()=>{vi.mocked(apiRequest).mockResolvedValue({...status,state:'INITIALIZED',active:true,result:{...result,state:'PAGE_INACCESSIBLE',preview:{}}});render(<JobIntakePanel id={id}/>);expect(await screen.findByRole('heading',{name:'Review website access'})).toBeVisible();expect(screen.getByRole('button',{name:'Open browser to review access'})).toBeVisible();expect(screen.getByText(/has not identified a CAPTCHA/)).toBeVisible();});

it('explains when only a verification heading was observed and no CAPTCHA widget was detected',async()=>{vi.mocked(apiRequest).mockResolvedValue({...status,state:'WAITING_FOR_HUMAN',active:true,result:{...result,state:'POSSIBLE_VERIFICATION',diagnostic:{challengeFrameCount:0}}});render(<JobIntakePanel id={id}/>);expect(await screen.findByText(/has not detected a CAPTCHA widget/)).toBeVisible();});

it('offers ended intake recovery directly in Paste Details without an unavailable handback',async()=>{vi.mocked(apiRequest).mockResolvedValue({...status,result:{state:'PAGE_INACCESSIBLE',preview:{},diagnostic:{localSaveDeferred:true}}});render(<JobIntakePanel id={id}/>);expect(await screen.findByRole('link',{name:'Paste Details'})).toHaveAttribute('href',`/applications?addApplication=url&method=details&intakeId=${id}`);expect(screen.queryByRole('button',{name:'Continue with CareerOS'})).toBeNull();});
