import {getPreparationWorkflow} from '../../questions/questionsApi';
import {afterEach,beforeEach,expect,it,vi} from 'vitest';
import {commandSupervisedBrowserSession,getSupervisedBrowserSession,handBackHumanReviewTask,getHumanReviewTasks,reconcileCompletedHandBack, type HumanReviewTask,type SupervisedBrowserSession} from '../api/applicationsApi';
import {openSupervisedEmployerApplication,handBackOwnedBrowser} from './supervisedBrowserActions';
vi.mock('../api/applicationsApi',()=>({commandSupervisedBrowserSession:vi.fn(),getSupervisedBrowserSession:vi.fn(),handBackHumanReviewTask:vi.fn(),getHumanReviewTasks:vi.fn(),reconcileCompletedHandBack:vi.fn(),createUserOwnedProject:vi.fn(),recordHumanProviderHandBackIntent:vi.fn()}));
const session={sessionId:'owned',applicationId:7,preparationSessionId:3,state:'WAITING_FOR_HUMAN',command:'NONE',commandVersion:0,active:true} as SupervisedBrowserSession;
beforeEach(()=>vi.resetAllMocks());
it('waits for worker acknowledgement of focus on the existing owned session',async()=>{
 vi.mocked(getSupervisedBrowserSession).mockResolvedValueOnce(session).mockResolvedValueOnce({...session,command:'FOCUS',commandVersion:1}).mockResolvedValue({...session,commandVersion:1});
 vi.mocked(commandSupervisedBrowserSession).mockResolvedValue({...session,command:'FOCUS',commandVersion:1});
 expect(await openSupervisedEmployerApplication(session,7,11,100,1)).toMatchObject({command:'NONE',commandVersion:1});
 expect(commandSupervisedBrowserSession).toHaveBeenCalledExactlyOnceWith('owned',7,11,'focus');
});
it.each(['ENDED','FAILED','CANCELLED'] as const)('explains %s without relaunch or mutation',async state=>{
 vi.mocked(getSupervisedBrowserSession).mockResolvedValue({...session,state,active:false});
 await expect(openSupervisedEmployerApplication(session,7,11)).rejects.toThrow('Return to CareerOS');expect(commandSupervisedBrowserSession).not.toHaveBeenCalled();
});
it('routes unlaunched sessions to readiness without issuing focus',async()=>{
 vi.mocked(getSupervisedBrowserSession).mockResolvedValue({...session,state:'INITIALIZED'});
 await expect(openSupervisedEmployerApplication(session,7,11)).rejects.toThrow('Ready');expect(commandSupervisedBrowserSession).not.toHaveBeenCalled();
});
it('does not claim success when an unresponsive worker merely saved a command',async()=>{
 vi.mocked(getSupervisedBrowserSession).mockResolvedValue({...session,command:'FOCUS',commandVersion:1});vi.mocked(commandSupervisedBrowserSession).mockResolvedValue({...session,command:'FOCUS',commandVersion:1});
 await expect(openSupervisedEmployerApplication(session,7,11,1,1)).rejects.toThrow('did not respond');expect(commandSupervisedBrowserSession).toHaveBeenCalledTimes(1);
});

vi.mock('../../questions/questionsApi',()=>({getPreparationWorkflow:vi.fn()}));
afterEach(()=>vi.useRealTimers());

const reviewTask: HumanReviewTask = {id:11,applicationId:7,batchId:2,preparationSessionId:3,state:'IN_PROGRESS',
 category:'REVIEW_GENERATED_WRITTEN_RESPONSE',explanation:'Fixture question',externalControlId:null,
 compactStatus:'QUESTION',taskKind:'APPLICANT_QUESTION'};
function request(task = reviewTask) {
 return {applicationId:7,task,session,preparedReview:false,providerDisposition:'COMPLETED_DIRECTLY' as const,
  signal:new AbortController().signal,pollMs:1,maximumAttempts:2};
}
it('returns the backend transition after the same owned browser ends and required questions are checked',async()=>{
 vi.mocked(getSupervisedBrowserSession).mockResolvedValue({...session,state:'ENDED',active:false});
 vi.mocked(getPreparationWorkflow).mockResolvedValue({needsInputCount:0,humanRequests:[]} as never);
 const transition={outcome:'NEXT_HUMAN_TASK',completedTask:false,message:'Another task needs attention.'};
 vi.mocked(handBackHumanReviewTask).mockResolvedValue(transition as never);
 vi.mocked(getHumanReviewTasks).mockResolvedValue([]);
 expect(await handBackOwnedBrowser(request())).toMatchObject({kind:'TRANSITION',transition});
 expect(commandSupervisedBrowserSession).toHaveBeenCalledExactlyOnceWith('owned',7,11,'hand-back');
 expect(handBackHumanReviewTask).toHaveBeenCalledExactlyOnceWith(7,11,false);
});
it('uses existing prepared-review reconciliation rather than completing a different task',async()=>{
 vi.mocked(getSupervisedBrowserSession).mockResolvedValue({...session,state:'ENDED',active:false});
 vi.mocked(getPreparationWorkflow).mockResolvedValue({needsInputCount:0,humanRequests:[]} as never);
 vi.mocked(reconcileCompletedHandBack).mockResolvedValue({outcome:'HUMAN_REVIEW_COMPLETE'} as never);
 vi.mocked(getHumanReviewTasks).mockResolvedValue([]);
 expect((await handBackOwnedBrowser({...request(),preparedReview:true})).kind).toBe('TRANSITION');
 expect(reconcileCompletedHandBack).toHaveBeenCalledExactlyOnceWith(7,11);
 expect(handBackHumanReviewTask).not.toHaveBeenCalled();
});
it.each([0,1])('requires acknowledgement before attachment review (command version %s)',async version=>{
 vi.mocked(getSupervisedBrowserSession).mockResolvedValue({...session,commandVersion:version});
 const result=await handBackOwnedBrowser(request({...reviewTask,externalControlId:'CAREEROS_ATTACHMENT_CHECK'}));
 expect(result.kind).toBe(version===1?'ATTACHMENT_REVIEW':'UNRESOLVED');
 expect(handBackHumanReviewTask).not.toHaveBeenCalled();
});
it.each(['FAILED','CANCELLED'] as const)('keeps %s revalidation unresolved',async state=>{
 vi.mocked(getSupervisedBrowserSession).mockResolvedValue({...session,state,active:false});
 expect(await handBackOwnedBrowser(request())).toMatchObject({kind:'UNRESOLVED'});
 expect(handBackHumanReviewTask).not.toHaveBeenCalled();
});
it('refuses changed browser identity without reconciling or completing a task',async()=>{
 vi.mocked(getSupervisedBrowserSession).mockResolvedValue({...session,applicationId:99,state:'ENDED'});
 await expect(handBackOwnedBrowser(request())).rejects.toThrow('session changed');
 expect(handBackHumanReviewTask).not.toHaveBeenCalled();
});
it('cancels pending observation and ignores a late browser response',async()=>{
 vi.useFakeTimers();
 const controller=new AbortController();
 let respond!:(value:SupervisedBrowserSession)=>void;
 vi.mocked(getSupervisedBrowserSession).mockReturnValue(new Promise(resolve=>{respond=resolve;}));
 const result=handBackOwnedBrowser({...request(),signal:controller.signal});
 await vi.advanceTimersByTimeAsync(1);
 expect(getSupervisedBrowserSession).toHaveBeenCalledOnce();
 controller.abort();respond({...session,state:'ENDED'});
 expect(await result).toEqual({kind:'ABORTED'});
 expect(handBackHumanReviewTask).not.toHaveBeenCalled();
 expect(vi.getTimerCount()).toBe(0);
});
it('cancels the polling delay before requesting another browser observation',async()=>{
 vi.useFakeTimers();
 const controller=new AbortController();
 const result=handBackOwnedBrowser({...request(),signal:controller.signal});
 await Promise.resolve();controller.abort();
 expect(await result).toEqual({kind:'ABORTED'});
 expect(getSupervisedBrowserSession).not.toHaveBeenCalled();
 expect(vi.getTimerCount()).toBe(0);
});
