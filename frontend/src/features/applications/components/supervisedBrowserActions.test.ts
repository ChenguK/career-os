import {beforeEach,expect,it,vi} from 'vitest';
import {commandSupervisedBrowserSession,getSupervisedBrowserSession,type SupervisedBrowserSession} from '../api/applicationsApi';
import {openSupervisedEmployerApplication} from './supervisedBrowserActions';
vi.mock('../api/applicationsApi',()=>({commandSupervisedBrowserSession:vi.fn(),getSupervisedBrowserSession:vi.fn()}));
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
