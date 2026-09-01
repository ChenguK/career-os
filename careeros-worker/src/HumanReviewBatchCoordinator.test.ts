import {describe,expect,it,vi} from "vitest";
import {availabilityPrompt,runHumanReviewBatch} from "./HumanReviewBatchCoordinator.js";
import {deriveHumanActionRequest} from "./HumanActionRequest.js";

const task=deriveHumanActionRequest({challengePresent:true,requiredMaterialNeedsHumanVerification:false,
  optionalMaterialNeedsHumanVerification:false,generatedNarrativeNeedsReview:false,requiredFieldsNeedReview:true,finalReview:false});
const app=(applicationId:number,human=false)=>({applicationId,work:vi.fn(async()=>`auto-${applicationId}`),humanTask:human?task:undefined});

describe("human review batch coordinator",()=>{
  it("uses task-specific prompts and accepted requests remain untimed",()=>{expect(availabilityPrompt(task)).toMatch(/CAPTCHA/);const question={...task,category:"REVIEW_GENERATED_WRITTEN_RESPONSE" as const};expect(availabilityPrompt(question)).toMatch(/answer a question/);expect(question.completionTimer).toBeNull();});
  it("asks independently after each Yes and keeps evidence isolated",async()=>{const ask=vi.fn().mockResolvedValue("YES"),run=vi.fn(async(id:number)=>`human-${id}`);
    const result=await runHumanReviewBatch({applications:[app(1,true),app(2),app(3,true)],askAvailability:ask,runAcceptedHumanTask:run});
    expect(ask).toHaveBeenCalledTimes(2);expect(ask.mock.calls[0][2]).toBe(10000);expect(run.mock.calls.map(c=>c[0])).toEqual([1,3]);
    expect(result.completed).toEqual([{applicationId:1,value:"human-1"},{applicationId:2,value:"auto-2"},{applicationId:3,value:"human-3"}]);expect(result.queued).toEqual([]);
  });
  it.each(["SAVE_FOR_LATER","TIMEOUT"] as const)("%s defers later human tasks while ordinary work continues",async decision=>{const ask=vi.fn().mockResolvedValue(decision),run=vi.fn();
    const result=await runHumanReviewBatch({applications:[app(4,true),app(5),app(6,true)],askAvailability:ask,runAcceptedHumanTask:run});
    expect(ask).toHaveBeenCalledOnce();expect(run).not.toHaveBeenCalled();expect(result.completed.map(x=>x.applicationId)).toEqual([5]);expect(result.queued.map(x=>x.applicationId)).toEqual([4,6]);expect(result.availabilityMode).toBe("DEFER_HUMAN_TASKS");
  });
  it("a new invocation resets availability to ASK_EACH_TIME",async()=>{const ask=vi.fn().mockResolvedValueOnce("SAVE_FOR_LATER").mockResolvedValueOnce("YES"),run=vi.fn(async()=>"done");
    await runHumanReviewBatch({applications:[app(7,true)],askAvailability:ask,runAcceptedHumanTask:run});const second=await runHumanReviewBatch({applications:[app(8,true)],askAvailability:ask,runAcceptedHumanTask:run});expect(second.completed[0]).toEqual({applicationId:8,value:"done"});
  });
});
