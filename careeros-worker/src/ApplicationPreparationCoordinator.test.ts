import {readFile} from "node:fs/promises";
import {describe,expect,it,vi} from "vitest";
import type {AtsAdapter,AtsCapabilities} from "./adapters/AtsAdapter.js";
import {AtsAdapterRegistry} from "./adapters/AtsAdapterRegistry.js";
import {AshbyAdapter} from "./adapters/AshbyAdapter.js";
import {GenericHtmlAdapter} from "./adapters/GenericHtmlAdapter.js";
import {GreenhouseAdapter} from "./adapters/GreenhouseAdapter.js";
import {ApplicationPreparationCoordinator,type ApplicationRequirement,
  type PreparationActionExecutor} from "./ApplicationPreparationCoordinator.js";

const lineage={applicationId:12,sessionId:33,snapshotId:40,snapshotFingerprint:"a".repeat(64),preparationApprovalId:28};
const fieldCapability={openApplicationForm:async()=>undefined,prepareFields:async()=>[]};
const uploadCapability={openApplicationForm:async()=>undefined,inspectFileControl:async()=>"EMPTY" as const,
  prepareSingleFile:async()=>({result:{status:"FAILED_PROVIDER" as const,interactionAttempted:false,safeMessage:"fixture"},
    diagnostic:{outcome:"PROVIDER_STATE_INDETERMINATE" as const,network:[],widget:{candidateCount:1,enabled:true,
      attachmentPresent:false,removeControlPresent:false,replaceControlPresent:false,statusRolePresent:false,
      progressPresent:false,errorState:false,successState:false,additionalActionPresent:false},timedOut:false,
      observationDurationMs:0,pendingRequestCount:0}})};
const verificationCapability={observeSingleFileInteraction:async()=>({outcome:"PROVIDER_STATE_INDETERMINATE" as const,
  network:[],widget:{candidateCount:1,enabled:true,attachmentPresent:false,removeControlPresent:false,
    replaceControlPresent:false,statusRolePresent:false,progressPresent:false,errorState:false,successState:false,
    additionalActionPresent:false},timedOut:false,observationDurationMs:0,pendingRequestCount:0})};

function adapter(provider:string,host:string,capabilities:AtsCapabilities):AtsAdapter {
  return {provider,canHandle:url=>url.hostname===host,capabilities};
}
function requirement(id:string,classification:ApplicationRequirement["classification"],required=true,
  overrides:Partial<ApplicationRequirement>={}):ApplicationRequirement {
  return {id,providerControlId:id,controlType:"TEXT",required,classification,state:"UNSATISFIED",
    approvedValueAvailable:true,useAuthorized:true,deterministic:true,answerScope:"APPLICATION_ONLY",
    safePrompt:null,...overrides};
}
function executor(state:"SATISFIED"|"PROVIDER_VERIFICATION_PENDING"="SATISFIED") {
  return {execute:vi.fn(async(_provider:string,_capability:string,value:ApplicationRequirement)=>({requirementId:value.id,state,
    safeMessage:"fixture result"}))} satisfies PreparationActionExecutor;
}

describe("provider-neutral application preparation coordinator",()=>{
  it("prepares authorized Ashby-shaped deterministic fields and stops with bounded human needs",async()=>{
    const ashby=new AshbyAdapter();
    const coordinator=new ApplicationPreparationCoordinator(new AtsAdapterRegistry([ashby]));
    const execute=executor();
    const requirements=[
      requirement("_systemfield_name","KNOWN_PROFILE_VALUE"),
      requirement("_systemfield_email","KNOWN_PROFILE_VALUE"),
      requirement("linkedin_uuid","KNOWN_PROFILE_VALUE"),
      requirement("_systemfield_resume","MATERIAL_REQUIREMENT",true,{controlType:"FILE",useAuthorized:false}),
      requirement("work_auth_radio","CONTEXTUAL_DECISION",true,{approvedValueAvailable:false,useAuthorized:false,
        deterministic:false,safePrompt:"Work authorization decision"}),
      requirement("essay_uuid","CUSTOM_WRITTEN_RESPONSE",true,{approvedValueAvailable:false,useAuthorized:false,
        deterministic:false,safePrompt:"Role-specific written response"}),
      requirement("relocation_radio","OPTIONAL_UNANSWERED",false,{approvedValueAvailable:false,useAuthorized:false,
        deterministic:false,safePrompt:"Optional relocation preference"}),
    ];
    const result=await coordinator.coordinate({normalizedFormUrl:"https://jobs.ashbyhq.com/fixture/job",lineage,requirements},execute);
    expect(result.state).toBe("WAITING_FOR_USER_INPUT");
    expect(result.completedRequirementIds).toEqual(["_systemfield_email","_systemfield_name","linkedin_uuid"]);
    expect(result.humanInputRequests.map(value=>value.requirementId)).toEqual([
      "essay_uuid","relocation_radio","work_auth_radio"]);
    expect(result.humanInputRequests.find(value=>value.requirementId==="essay_uuid"))
      .toMatchObject({applicationOnly:true,reuseMayBeOffered:false});
    expect(execute.execute).toHaveBeenCalledTimes(3);
  });

  it("resumes immutable lineage without replaying completed steps and reaches submission readiness",async()=>{
    const ashby=new AshbyAdapter();
    const coordinator=new ApplicationPreparationCoordinator(new AtsAdapterRegistry([ashby]));
    const firstExecutor=executor();
    const firstRequirements=[requirement("name","KNOWN_PROFILE_VALUE"),
      requirement("resume","MATERIAL_REQUIREMENT",true,{controlType:"FILE",useAuthorized:false}),
      requirement("work_auth","CONTEXTUAL_DECISION",true,{approvedValueAvailable:false,useAuthorized:false,deterministic:false})];
    const first=await coordinator.coordinate({normalizedFormUrl:"https://jobs.ashbyhq.com/fixture/job",lineage,
      requirements:firstRequirements},firstExecutor);
    const resumedRequirements=firstRequirements.map(value=>value.id==="name"?value:{...value,
      approvedValueAvailable:true,useAuthorized:true,deterministic:true});
    const resumedExecutor=executor();
    const resumed=await coordinator.coordinate({normalizedFormUrl:"https://jobs.ashbyhq.com/fixture/job",lineage,
      requirements:resumedRequirements,manualReviewApproved:true,previousCheckpoint:first},resumedExecutor);
    expect(resumed.state).toBe("READY_FOR_SUBMISSION");
    expect(resumedExecutor.execute).toHaveBeenCalledTimes(2);
    expect(resumedExecutor.execute).not.toHaveBeenCalledWith("ASHBY","FIELD_PREPARATION",
      expect.objectContaining({id:"name"}));
  });

  it("runs a realistic human-in-the-loop application to submission readiness without submitting",async()=>{
    const coordinator=new ApplicationPreparationCoordinator(new AtsAdapterRegistry([new AshbyAdapter()]));
    const initial=[requirement("name","KNOWN_PROFILE_VALUE"),requirement("email","KNOWN_PROFILE_VALUE"),
      requirement("linkedin","KNOWN_PROFILE_VALUE"),requirement("portfolio","KNOWN_DETERMINISTIC_PREFERENCE",false),
      requirement("resume","MATERIAL_REQUIREMENT",true,{controlType:"FILE",useAuthorized:false}),
      requirement("work-auth","CONTEXTUAL_DECISION",true,{approvedValueAvailable:false,useAuthorized:false,deterministic:false}),
      requirement("sponsorship","CONTEXTUAL_DECISION",true,{approvedValueAvailable:false,useAuthorized:false,deterministic:false}),
      requirement("why-role","CUSTOM_WRITTEN_RESPONSE",true,{approvedValueAvailable:false,useAuthorized:false,deterministic:false}),
      requirement("relocation","OPTIONAL_UNANSWERED",false,{approvedValueAvailable:false,useAuthorized:false,deterministic:false})];
    const firstExecutor=executor();const first=await coordinator.coordinate({normalizedFormUrl:"https://jobs.ashbyhq.com/fixture/end-to-end",lineage,requirements:initial},firstExecutor);expect(first.state).toBe("WAITING_FOR_USER_INPUT");expect(first.humanInputRequests.map(value=>value.requirementId)).toEqual(["relocation","sponsorship","why-role","work-auth"]);expect(firstExecutor.execute).toHaveBeenCalledTimes(4);
    const answered=initial.map(value=>["work-auth","sponsorship","why-role"].includes(value.id)?{...value,approvedValueAvailable:true,useAuthorized:true,deterministic:true}:value);const secondExecutor=executor();const second=await coordinator.coordinate({normalizedFormUrl:"https://jobs.ashbyhq.com/fixture/end-to-end",lineage,requirements:answered,previousCheckpoint:first},secondExecutor);expect(second.state).toBe("WAITING_FOR_MATERIAL");expect(secondExecutor.execute).toHaveBeenCalledTimes(3);expect(secondExecutor.execute).not.toHaveBeenCalledWith("ASHBY","FIELD_PREPARATION",expect.objectContaining({id:"name"}));
    const pending=answered.map(value=>value.id==="resume"?{...value,state:"PROVIDER_VERIFICATION_PENDING" as const}:value);const third=await coordinator.coordinate({normalizedFormUrl:"https://jobs.ashbyhq.com/fixture/end-to-end",lineage,requirements:pending,previousCheckpoint:second},executor());expect(third.state).toBe("WAITING_FOR_PROVIDER_VERIFICATION");
    const attached=pending.map(value=>value.id==="resume"?{...value,state:"SATISFIED" as const}:value);const review=await coordinator.coordinate({normalizedFormUrl:"https://jobs.ashbyhq.com/fixture/end-to-end",lineage,requirements:attached,previousCheckpoint:third},executor());expect(review.state).toBe("READY_FOR_REVIEW");const ready=await coordinator.coordinate({normalizedFormUrl:"https://jobs.ashbyhq.com/fixture/end-to-end",lineage,requirements:attached,manualReviewApproved:true,previousCheckpoint:review},executor());expect(ready.state).toBe("READY_FOR_SUBMISSION");expect(ready.safeBlockers).toEqual([]);
  });

  it("handles different Greenhouse and Generic HTML identities through the same coordinator",async()=>{
    const greenhouse=new GreenhouseAdapter();
    const generic=new GenericHtmlAdapter();
    const coordinator=new ApplicationPreparationCoordinator(new AtsAdapterRegistry([greenhouse,generic]));
    const green=await coordinator.coordinate({normalizedFormUrl:"https://boards.greenhouse.io/acme/jobs/123",
      lineage,requirements:[requirement("id:first_name","KNOWN_PROFILE_VALUE"),
        requirement("name:why_us","CUSTOM_WRITTEN_RESPONSE",true,{approvedValueAvailable:false,useAuthorized:false,
          deterministic:false,safePrompt:"Company-specific response"})]},executor());
    const html=await coordinator.coordinate({normalizedFormUrl:"https://careers.example.test/apply",lineage,
      requirements:[requirement("name:applicant_email","KNOWN_PROFILE_VALUE"),
        requirement("anonymous-required","UNSUPPORTED_CONTROL")]},executor());
    expect(green).toMatchObject({provider:"GREENHOUSE",state:"WAITING_FOR_USER_INPUT"});
    expect(html).toMatchObject({provider:"GENERIC_HTML",state:"BLOCKED_UNSUPPORTED"});
  });

  it("waits for bounded provider verification and never treats preparation as submission authority",async()=>{
    const provider=adapter("SYNTHETIC_REST","rest.fixture",{singleFileUpload:uploadCapability,
      providerVerification:verificationCapability});
    const coordinator=new ApplicationPreparationCoordinator(new AtsAdapterRegistry([provider]));
    const result=await coordinator.coordinate({normalizedFormUrl:"https://rest.fixture/application",lineage,
      requirements:[requirement("document-token","MATERIAL_REQUIREMENT",true,{controlType:"FILE",
        state:"PROVIDER_VERIFICATION_PENDING"})]},executor());
    expect(result.state).toBe("WAITING_FOR_PROVIDER_VERIFICATION");
    expect(provider.capabilities?.submission).toBeUndefined();
  });

  it("requires separate material authority and separate final review",async()=>{
    const generic=new GenericHtmlAdapter();
    const coordinator=new ApplicationPreparationCoordinator(new AtsAdapterRegistry([generic]));
    const execute=executor();
    const waiting=await coordinator.coordinate({normalizedFormUrl:"https://materials.example.test/apply",lineage,
      requirements:[requirement("id:resume","MATERIAL_REQUIREMENT",true,{controlType:"FILE",useAuthorized:false})]},execute);
    expect(waiting.state).toBe("WAITING_FOR_MATERIAL");
    expect(execute.execute).not.toHaveBeenCalled();
    const prepared=await coordinator.coordinate({normalizedFormUrl:"https://materials.example.test/apply",lineage,
      requirements:[requirement("id:resume","MATERIAL_REQUIREMENT",true,{controlType:"FILE"})]},executor());
    expect(prepared.state).toBe("READY_FOR_REVIEW");
  });

  it("registers a fifth provider with different mechanics without modifying coordinator core",async()=>{
    const providers=[adapter("ASHBY","ashby.fixture",{fieldPreparation:fieldCapability}),
      adapter("GREENHOUSE","greenhouse.fixture",{fieldPreparation:fieldCapability}),
      adapter("GENERIC_HTML","html.fixture",{fieldPreparation:fieldCapability}),
      adapter("SYNTHETIC_REST","rest.fixture",{singleFileUpload:uploadCapability}),
      adapter("FIFTH_MESSAGE_BUS","queue.fixture",{fieldPreparation:fieldCapability})];
    const coordinator=new ApplicationPreparationCoordinator(new AtsAdapterRegistry(providers));
    const result=await coordinator.coordinate({normalizedFormUrl:"https://queue.fixture/envelope/42",lineage,
      requirements:[requirement("message-field-42","KNOWN_DETERMINISTIC_PREFERENCE")],manualReviewApproved:true},executor());
    expect(result).toMatchObject({provider:"FIFTH_MESSAGE_BUS",state:"READY_FOR_SUBMISSION"});
    const source=await readFile(new URL("./ApplicationPreparationCoordinator.ts",import.meta.url),"utf8");
    for(const leaked of ["ASHBY","GREENHOUSE","jobs.ashbyhq.com","non-user-graphql","switch(provider)"])
      expect(source).not.toContain(leaked);
  });

  it("fails closed when a checkpoint is resumed against changed immutable lineage",async()=>{
    const generic=adapter("GENERIC_HTML","html.fixture",{fieldPreparation:fieldCapability});
    const coordinator=new ApplicationPreparationCoordinator(new AtsAdapterRegistry([generic]));
    const first=await coordinator.coordinate({normalizedFormUrl:"https://html.fixture/apply",lineage,
      requirements:[requirement("id:name","KNOWN_PROFILE_VALUE")]},executor());
    const changed={...lineage,snapshotFingerprint:"b".repeat(64)};
    const resumed=await coordinator.coordinate({normalizedFormUrl:"https://html.fixture/apply",lineage:changed,
      requirements:first.requirements,previousCheckpoint:first},executor());
    expect(resumed.state).toBe("BLOCKED_PROVIDER_STATE");
    expect(resumed.safeBlockers).toEqual(["Preparation lineage changed; a new reviewed checkpoint is required"]);
  });
});
