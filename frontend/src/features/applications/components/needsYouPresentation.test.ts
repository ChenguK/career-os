import{beforeEach,describe,expect,it,vi}from"vitest";
import{applicationActionFeedback,presentNeedsYouTask,presentExecutionActivity,returnToCareerOS,registerCareerOSMainWindow,CAREEROS_MAIN_WINDOW}from"./needsYouPresentation";
const captcha={id:411,applicationId:2517,batchId:null,category:"COMPLETE_HUMAN_CHALLENGE",compactStatus:"CAPTCHA" as const,explanation:"Complete CAPTCHA",state:"IN_PROGRESS" as const,externalControlId:null,preparationSessionId:4813};
describe("typed Needs You presentation boundary",()=>{beforeEach(()=>{vi.restoreAllMocks();vi.spyOn(window,"open").mockReturnValue({} as Window)});
 it("opens a durable typed CAPTCHA task from an explicit click",()=>{presentNeedsYouTask(captcha,"USER_CLICK");expect(window.open).toHaveBeenCalledWith("/human-review-controller?applicationId=2517&taskId=411","careeros-human-review","popup,width=420,height=680")});
 it.each(["Transaction silently rolled back because it has been marked as rollback-only","400 Bad Request","409 Conflict","500 Internal Server Error","worker failed","dispatch failed"])("rejects an arbitrary technical presentation: %s",message=>{presentNeedsYouTask({title:"Needs You",message} as never,"USER_CLICK");expect(window.open).not.toHaveBeenCalled()});
 it("rejects resolved, unsupported, and untyped presentation reasons",()=>{presentNeedsYouTask({...captcha,state:"RESOLVED"},"USER_CLICK");presentNeedsYouTask({...captcha,compactStatus:"SYSTEM_ERROR"} as never,"USER_CLICK");presentNeedsYouTask(captcha,"TASK_EXISTS" as never);expect(window.open).not.toHaveBeenCalled()});
});

describe("Return to CareerOS",()=>{
 beforeEach(()=>{vi.restoreAllMocks();Object.defineProperty(window,"opener",{configurable:true,value:null});window.name="";});
 it("focuses the existing same-origin main tab without opening or navigating the controller",()=>{const focus=vi.fn(),postMessage=vi.fn();Object.defineProperty(window,"opener",{configurable:true,value:{closed:false,location:{origin:window.location.origin,pathname:"/applications"},document:{hasFocus:()=>true},focus,postMessage}});const open=vi.spyOn(window,"open");const href=window.location.href;expect(returnToCareerOS()).toBe(true);expect(focus).toHaveBeenCalledOnce();expect(postMessage).toHaveBeenCalledWith({type:"CAREEROS_HUMAN_REVIEW_UPDATED"},window.location.origin);expect(open).not.toHaveBeenCalled();expect(window.location.href).toBe(href);});
 it("preserves the small window and requests a named main tab when the opener was severed",()=>{const focus=vi.fn(),replace=vi.fn();const open=vi.spyOn(window,"open").mockReturnValue({focus,location:{href:"about:blank",replace},document:{hasFocus:()=>true}} as unknown as Window);const href=window.location.href;expect(returnToCareerOS()).toBe(true);expect(open).toHaveBeenCalledWith("",CAREEROS_MAIN_WINDOW);expect(focus).toHaveBeenCalledOnce();expect(replace).toHaveBeenCalledWith("/applications");expect(window.location.href).toBe(href);});
 it("focuses an existing named main tab without reloading its document",()=>{const replace=vi.fn(),focus=vi.fn();vi.spyOn(window,"open").mockReturnValue({location:{href:`${window.location.origin}/applications?selected=9`,origin:window.location.origin,pathname:"/applications",replace},focus,document:{hasFocus:()=>true}} as unknown as Window);expect(returnToCareerOS()).toBe(true);expect(focus).toHaveBeenCalledOnce();expect(replace).not.toHaveBeenCalled();});
 it("offers manual tab switching if the browser silently refuses focus",()=>{Object.defineProperty(window,"opener",{configurable:true,value:{closed:false,location:{origin:window.location.origin,pathname:"/applications"},document:{hasFocus:()=>false},focus:vi.fn(),postMessage:vi.fn()}});const open=vi.spyOn(window,"open");expect(returnToCareerOS()).toBe(false);expect(open).not.toHaveBeenCalled();});
 it("handles a cross-origin opener and popup blocking without touching either document",()=>{Object.defineProperty(window,"opener",{configurable:true,value:{closed:false,get location(){throw new DOMException("Blocked","SecurityError");}}});const open=vi.spyOn(window,"open").mockReturnValue(null);const href=window.location.href;expect(returnToCareerOS()).toBe(false);expect(open).toHaveBeenCalledWith("",CAREEROS_MAIN_WINDOW);expect(window.location.href).toBe(href);});
 it("never treats the controller itself as a named main tab",()=>{const focus=vi.spyOn(window,"focus").mockImplementation(()=>undefined);vi.spyOn(window,"open").mockReturnValue(window);const href=window.location.href;expect(returnToCareerOS()).toBe(false);expect(focus).not.toHaveBeenCalled();expect(window.location.href).toBe(href);});
 it("registers an unnamed main tab and preserves another existing window name",()=>{registerCareerOSMainWindow();expect(window.name).toBe(CAREEROS_MAIN_WINDOW);window.name="other";registerCareerOSMainWindow();expect(window.name).toBe("other");});
});

it("opens a task-free execution outcome in the existing companion without creating authority",()=>{vi.spyOn(window,"open").mockReturnValue({focus:vi.fn()} as unknown as Window);presentExecutionActivity(12,"USER_CLICK");expect(window.open).toHaveBeenCalledWith("/human-review-controller?applicationId=12&activity=preparation","careeros-human-review","popup,width=420,height=680");});

it.each([
 ['INLINE_EDITOR','Application editor opened.'],['COMPANION','CareerOS companion window opened.'],
 ['EMPLOYER_BROWSER','Return to the employer browser to continue.'],['ALREADY_OPEN','The current task is already open.'],
] as const)('reports the confirmed %s outcome without inventing a companion', (kind,message)=>{
 expect(applicationActionFeedback({kind})).toEqual({message,failed:false});
});
it('does not treat missing or failed action outcomes as opening success',()=>{
 expect(applicationActionFeedback(undefined).failed).toBe(true);
 expect(applicationActionFeedback({kind:'FAILED'}).failed).toBe(true);
 expect(applicationActionFeedback({kind:'UNAVAILABLE'}).failed).toBe(true);
});

it('does not report a closed returned window as an opened companion',()=>{
 vi.spyOn(window,'open').mockReturnValue({closed:true} as Window);
 expect(presentNeedsYouTask(captcha,'USER_CLICK')).toBeNull();
 expect(presentExecutionActivity(2517,'USER_CLICK')).toBeNull();
});

it('returns an opening failure when browser policy throws',()=>{
 vi.spyOn(window,'open').mockImplementation(()=>{throw new Error('Blocked by browser policy');});
 expect(presentNeedsYouTask(captcha,'USER_CLICK')).toBeNull();
});
