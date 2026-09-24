import type {PreparationExecutionTerminalStatus} from "./domain.js";

export interface PreparationExecutionEvidence {
  browserStarted:boolean;
  providerContactStarted:boolean;
  providerMutationStarted:boolean;
  fieldInteractionStarted:boolean;
}

export interface PreparationFailureClassification {
  terminalStatus:Extract<PreparationExecutionTerminalStatus,
    "FAILED_LOCAL"|"FAILED_AFTER_CONTACT"|"FAILED_AFTER_MUTATION">;
  safeFailureClassification:string;
}

/** Provider-neutral, evidence-derived failure semantics. It never uses provider identity. */
export function classifyPreparationFailure(e:PreparationExecutionEvidence):PreparationFailureClassification{
  if(e.providerMutationStarted||e.fieldInteractionStarted)return{
    terminalStatus:"FAILED_AFTER_MUTATION",safeFailureClassification:"PREPARATION_FAILED_AFTER_MUTATION"};
  if(e.providerContactStarted)return{
    terminalStatus:"FAILED_AFTER_CONTACT",safeFailureClassification:"PREPARATION_FAILED_AFTER_CONTACT"};
  return{terminalStatus:"FAILED_LOCAL",safeFailureClassification:e.browserStarted?
    "BROWSER_CONTEXT_OR_PAGE_FAILED":"LOCAL_PRE_PROVIDER_FAILURE"};
}
