import {expect,test,vi} from "vitest";
import {apiRequest} from "../../../shared/api/apiClient";
import {createApplicationBatch,batchAction} from "./applicationBatchesApi";
vi.mock("../../../shared/api/apiClient",()=>({apiRequest:vi.fn().mockResolvedValue({id:1})}));
test("batch creation carries explicit full execution consent for the selected application IDs only",async()=>{
 await createApplicationBatch([12,34]);
 expect(apiRequest).toHaveBeenCalledWith("/api/application-batches",expect.objectContaining({method:"POST",body:JSON.stringify({applicationIds:[12,34],preparationAuthorized:true,submissionAuthorized:true,writingAuthorized:true})}));
 expect(JSON.parse(vi.mocked(apiRequest).mock.calls[0][1]!.body as string)).toHaveProperty("submissionAuthorized",true);
 expect(JSON.parse(vi.mocked(apiRequest).mock.calls[0][1]!.body as string)).toHaveProperty("writingAuthorized",true);
});

test("explicit resume supplies explicit full execution scope for the selected batch",async()=>{await batchAction(200,"resume");expect(apiRequest).toHaveBeenLastCalledWith("/api/application-batches/200/resume",expect.objectContaining({body:JSON.stringify({preparationAuthorized:true,submissionAuthorized:true,writingAuthorized:true})}));});

test("automatic continuation never grants or renews batch consent",async()=>{await batchAction(200,"resume",false);expect(apiRequest).toHaveBeenLastCalledWith("/api/application-batches/200/resume",{method:"POST"});});
