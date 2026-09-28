import{beforeEach,describe,expect,it,vi}from"vitest";
import{presentNeedsYouTask}from"./needsYouPresentation";
const captcha={id:411,applicationId:2517,batchId:null,category:"COMPLETE_HUMAN_CHALLENGE",compactStatus:"CAPTCHA" as const,explanation:"Complete CAPTCHA",state:"IN_PROGRESS" as const,externalControlId:null,preparationSessionId:4813};
describe("typed Needs You presentation boundary",()=>{beforeEach(()=>{vi.restoreAllMocks();vi.spyOn(window,"open").mockReturnValue({} as Window)});
 it("opens a durable typed CAPTCHA task from an explicit click",()=>{presentNeedsYouTask(captcha,"USER_CLICK");expect(window.open).toHaveBeenCalledWith("/human-review-controller?applicationId=2517&taskId=411","careeros-human-review","popup,width=420,height=680")});
 it.each(["Transaction silently rolled back because it has been marked as rollback-only","400 Bad Request","409 Conflict","500 Internal Server Error","worker failed","dispatch failed"])("rejects an arbitrary technical presentation: %s",message=>{presentNeedsYouTask({title:"Needs You",message} as never,"USER_CLICK");expect(window.open).not.toHaveBeenCalled()});
 it("rejects resolved, unsupported, and untyped presentation reasons",()=>{presentNeedsYouTask({...captcha,state:"RESOLVED"},"USER_CLICK");presentNeedsYouTask({...captcha,compactStatus:"SYSTEM_ERROR"} as never,"USER_CLICK");presentNeedsYouTask(captcha,"TASK_EXISTS" as never);expect(window.open).not.toHaveBeenCalled()});
});
