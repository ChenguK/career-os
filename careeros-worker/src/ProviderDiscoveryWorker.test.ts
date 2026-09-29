import {expect,it,vi} from "vitest";
import {runProviderDiscovery} from "./ProviderDiscoveryWorker.js";

it("rejects overbroad authority before navigation or provider contact",async()=>{
  const page={goto:vi.fn()} as never,client={getProviderDiscoveryAuthority:vi.fn().mockResolvedValue({status:"AUTHORIZED",applicationId:7,answerMutationAuthorized:true,materialAccessAuthorized:false,captchaAuthorized:false,authenticationChangeAuthorized:false,submissionAuthorized:false})} as never;
  await expect(runProviderDiscovery({applicationId:7,authorizationId:3,normalizedFormUrl:"https://example.test/apply",page,client,observation:{} as never,candidate:{} as never})).rejects.toThrow("DISCOVERY_AUTHORITY_INVALID");
  expect((page as unknown as {goto:ReturnType<typeof vi.fn>}).goto).not.toHaveBeenCalled();
});
