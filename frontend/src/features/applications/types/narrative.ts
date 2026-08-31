export type NarrativeCategory="COVER_LETTER"|"ADDITIONAL_INFORMATION"|"WHY_THIS_COMPANY"|"WHY_THIS_ROLE"|"CUSTOM_APPLICATION_RESPONSE"|"OTHER_OPTIONAL_NARRATIVE";
export type NarrativeStatus="DRAFT"|"APPROVED"|"REJECTED"|"REVISED"|"STALE";
export interface GeneratedNarrative {id:number;applicationId:number;externalControlId:string;promptText:string;
  providerRequired:boolean;policyRequired:boolean;semanticCategory:NarrativeCategory;confidence:number;text:string;
  status:NarrativeStatus;generatedAt:string;updatedAt:string;}
export interface GenerationAssessment {eligible:boolean;blockers:string[];jobDescriptionHash:string|null;
  profileAuthorityHash:string|null;instructionsHash:string|null;resumeAuthorityHash:string|null;}
