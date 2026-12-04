import {beforeEach,expect,it,vi} from 'vitest';
import {render,screen,waitFor} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import ReadOnlyInspectionControls from './ReadOnlyInspectionControls';
import {getActiveSupervisedBrowserSession,getSupervisedBrowserSession,commandSupervisedBrowserSession,type HumanReviewTask,type SupervisedBrowserSession} from '../api/applicationsApi';
vi.mock('../api/applicationsApi',()=>({getLatestSupervisedBrowserSession:vi.fn().mockResolvedValue(null),presentSupervisedController:vi.fn().mockResolvedValue({present:true}),getActiveSupervisedBrowserSession:vi.fn(),getSupervisedBrowserSession:vi.fn(),commandSupervisedBrowserSession:vi.fn()}));
const task={id:7,applicationId:9,preparationSessionId:3,state:'IN_PROGRESS',externalControlId:'CAREEROS_READ_ONLY_INSPECTION:private-id'} as HumanReviewTask;
const session={sessionId:'opaque-private',applicationId:9,preparationSessionId:3,state:'WAITING_FOR_HUMAN',command:'NONE',commandVersion:0,active:true,finalizationState:null} as SupervisedBrowserSession;
beforeEach(()=>{vi.resetAllMocks();vi.mocked(getActiveSupervisedBrowserSession).mockResolvedValue(session);vi.mocked(getSupervisedBrowserSession).mockResolvedValue(session);vi.mocked(commandSupervisedBrowserSession).mockResolvedValue(session);});
it('exposes keyboard-accessible view and return commands without execution or technical history',async()=>{const user=userEvent.setup();render(<ReadOnlyInspectionControls applicationId={9} task={task} onClose={vi.fn()}/>);const view=await screen.findByRole('button',{name:'Open Employer Application'});await waitFor(()=>expect(view).toBeEnabled());await user.tab();expect(view).toHaveFocus();await user.keyboard('{Enter}');expect(commandSupervisedBrowserSession).toHaveBeenCalledWith('opaque-private',9,7,'focus');await waitFor(()=>expect(screen.getByRole('button',{name:'Return Control to CareerOS'})).toBeEnabled());await user.click(screen.getByRole('button',{name:'Return Control to CareerOS'}));expect(commandSupervisedBrowserSession).toHaveBeenCalledWith('opaque-private',9,7,'hand-back');expect(screen.queryByText(/private-id|opaque-private|INDETERMINATE|Upload Documents|Submit Application/)).toBeNull();});
it.each(['Save for Later','Close Session'])('%s cancels the existing browser instead of starting another workflow',async label=>{const user=userEvent.setup();render(<ReadOnlyInspectionControls applicationId={9} task={task} onClose={vi.fn()}/>);const button=await screen.findByRole('button',{name:label});await waitFor(()=>expect(button).toBeEnabled());await user.click(button);expect(commandSupervisedBrowserSession).toHaveBeenCalledOnce();expect(commandSupervisedBrowserSession).toHaveBeenCalledWith('opaque-private',9,7,'cancel');});
it('does not send commands to a different preparation session',async()=>{vi.mocked(getActiveSupervisedBrowserSession).mockResolvedValue({...session,preparationSessionId:99});render(<ReadOnlyInspectionControls applicationId={9} task={task} onClose={vi.fn()}/>);expect(await screen.findByRole('alert')).toBeVisible();expect(screen.getByRole('button',{name:'Return Control to CareerOS'})).toBeDisabled();expect(commandSupervisedBrowserSession).not.toHaveBeenCalled();});
it('explains reinspection without displaying internal failure codes',async()=>{vi.mocked(getActiveSupervisedBrowserSession).mockResolvedValue({...session,state:'FAILED',active:false,terminalClassification:'INSPECTION_REVIEW_CHANGED'});render(<ReadOnlyInspectionControls applicationId={9} task={task} onClose={vi.fn()}/>);expect(await screen.findByText(/no edits were adopted/)).toBeVisible();expect(screen.queryByText('INSPECTION_REVIEW_CHANGED')).toBeNull();});

it('announces completion only after an accepted read-only handback reaches ENDED',async()=>{const done=vi.fn();vi.mocked(commandSupervisedBrowserSession).mockResolvedValue({...session,state:'ENDED',active:false});render(<ReadOnlyInspectionControls applicationId={9} task={task} onClose={vi.fn()} onResolved={done}/>);const button=await screen.findByRole('button',{name:'Return Control to CareerOS'});await waitFor(()=>expect(button).toBeEnabled());await userEvent.click(button);await waitFor(()=>expect(done).toHaveBeenCalledWith('Employer form review completed. Your saved application is unchanged.'));});
it('deferring a read-only review is not activity completion',async()=>{const done=vi.fn();vi.mocked(commandSupervisedBrowserSession).mockResolvedValue({...session,state:'CANCELLED',active:false});render(<ReadOnlyInspectionControls applicationId={9} task={task} onClose={vi.fn()} onResolved={done}/>);const button=await screen.findByRole('button',{name:'Save for Later'});await waitFor(()=>expect(button).toBeEnabled());await userEvent.click(button);expect(done).not.toHaveBeenCalled();});

it('uses the retained inspection controller for sign-in and an explicit handback',async()=>{
 const inspection={...task,externalControlId:'CAREEROS_READ_ONLY_INSPECTION:INITIAL_OBSERVATION_SIGN_IN_3'};
 render(<ReadOnlyInspectionControls applicationId={9} task={inspection} onClose={vi.fn()}/>);
 expect(screen.getByRole('heading',{name:'Application needs your help'})).toBeVisible();
 const button=await screen.findByRole('button',{name:'Continue with CareerOS'});
 await waitFor(()=>expect(button).toBeEnabled());
 await userEvent.click(button);
 expect(commandSupervisedBrowserSession).toHaveBeenCalledExactlyOnceWith('opaque-private',9,7,'hand-back');
});

it('does not offer functional handback after a retained inspection is lost',async()=>{
 vi.mocked(getActiveSupervisedBrowserSession).mockResolvedValue({...session,state:'FAILED',active:false,terminalClassification:'INSPECTION_BACKEND_RESTARTED'});
 render(<ReadOnlyInspectionControls applicationId={9} task={{...task,externalControlId:'CAREEROS_READ_ONLY_INSPECTION:INITIAL_OBSERVATION_VERIFICATION_3'}} onClose={vi.fn()}/>);
 expect(await screen.findByText(/inspection browser is no longer available/)).toBeVisible();
 expect(screen.queryByRole('button',{name:'Continue with CareerOS'})).toBeNull();
 expect(screen.getByRole('link',{name:'Review Application'})).toHaveAttribute('href','/applications?reviewApplication=9');
 expect(screen.queryByRole('button',{name:'Return to employer browser'})).toBeNull();
 expect(commandSupervisedBrowserSession).not.toHaveBeenCalled();
});

it('identifies a partial-observation question and waits for verified completion after handback',async()=>{
 const done=vi.fn();const inspection={...task,externalControlId:'CAREEROS_READ_ONLY_INSPECTION:INITIAL_OBSERVATION_CONTROL_3',explanation:'Review application question: Employment preference. Continuing does not prove it is resolved.'};
 vi.mocked(commandSupervisedBrowserSession).mockResolvedValue({...session,state:'REVALIDATING'});
 render(<ReadOnlyInspectionControls applicationId={9} task={inspection} onClose={vi.fn()} onResolved={done}/>);
 expect(screen.getByRole('heading',{name:'Review application question'})).toBeVisible();
 expect(screen.getByText(/Employment preference/)).toBeVisible();
 const button=await screen.findByRole('button',{name:'Continue with CareerOS'});await waitFor(()=>expect(button).toBeEnabled());
 await userEvent.click(button);expect(done).not.toHaveBeenCalled();
 expect(commandSupervisedBrowserSession).toHaveBeenCalledExactlyOnceWith('opaque-private',9,7,'hand-back');
 expect(screen.queryByRole('button',{name:/submit|upload/i})).toBeNull();
});
