import{describe,expect,it}from"vitest";
import{classifyPreparationFailure}from"./PreparationExecutionBoundary.js";

describe("provider-neutral preparation execution boundaries",()=>{
  it.each([
    ["failure before browser construction",[false,false,false,false],"FAILED_LOCAL","LOCAL_PRE_PROVIDER_FAILURE"],
    ["browser construction failure",[false,false,false,false],"FAILED_LOCAL","LOCAL_PRE_PROVIDER_FAILURE"],
    ["browser created but navigation not emitted",[true,false,false,false],"FAILED_LOCAL","BROWSER_CONTEXT_OR_PAGE_FAILED"],
    ["provider contact without mutation",[true,true,false,false],"FAILED_AFTER_CONTACT","PREPARATION_FAILED_AFTER_CONTACT"],
    ["provider mutation then failure",[true,true,true,false],"FAILED_AFTER_MUTATION","PREPARATION_FAILED_AFTER_MUTATION"],
    ["field interaction then failure",[true,true,false,true],"FAILED_AFTER_MUTATION","PREPARATION_FAILED_AFTER_MUTATION"],
  ])("classifies %s from evidence only",(_label,flags,status,classification)=>{
    const [browserStarted,providerContactStarted,providerMutationStarted,fieldInteractionStarted]=flags as boolean[];
    expect(classifyPreparationFailure({browserStarted,providerContactStarted,providerMutationStarted,fieldInteractionStarted}))
      .toEqual({terminalStatus:status,safeFailureClassification:classification});
  });

  it("is unchanged for a synthetic second provider because provider identity is absent",()=>{
    const evidence={browserStarted:true,providerContactStarted:true,providerMutationStarted:false,fieldInteractionStarted:false};
    expect(classifyPreparationFailure(evidence).terminalStatus).toBe("FAILED_AFTER_CONTACT");
  });
});
