import {apiRequest} from '../../shared/api/apiClient';
import type {ReviewItem,ReviewPacket} from './questionReviewApi';
export type ExperienceContext='PROFESSIONAL_UNSPECIFIED'|'UNSPECIFIED_EXPERIENCE'|'PAID_EMPLOYMENT'|'PAID_FREELANCE_CONTRACT'|'UNPAID_PROFESSIONAL'|'PERSONAL_PROJECT'|'TRAINING_COURSEWORK'|'VOLUNTEER'|'UNVERIFIED_RESUME_INFERENCE';
export interface Experience {duration:number;unit:string;approximate:boolean;context:ExperienceContext;organization:string|null;workDescription:string|null;scope:string;engagementRevisionId:number|null;startDate?:string|null;endDate?:string|null;}
export interface ClarificationDecision {kind:string;topic:string|null;prompt:string;known:string[];missing:string[];narrative:boolean;aiAllowed:boolean;writingAvailable:boolean;parentQuestionId:string|null;knowledgeId:number|null;experience:Experience|null;engagements:{id:number;description:string}[];}
export interface ClarificationInput extends Omit<Experience,'context'> {context:ExperienceContext|null;externalId:string;expectedFingerprint:string;parentRevisionId:number|null;}
export interface ClarificationSuggestion {knowledgeId:number;text:string;message:string;generated:boolean;provider:string|null;model:string|null;requiresFactConfirmation?:boolean;}
const base=(app:number)=>`/api/applications/${app}/question-review/clarification`;
export const getClarification=(app:number,item:Pick<ReviewItem,'externalId'|'fingerprint'>)=>apiRequest<ClarificationDecision>(`${base(app)}?${new URLSearchParams({externalId:item.externalId,expectedFingerprint:item.fingerprint})}`);
export const suggestClarification=(app:number,input:ClarificationInput)=>apiRequest<ClarificationSuggestion>(`${base(app)}/draft`,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(input)});
export const confirmClarification=(app:number,item:ReviewItem,knowledgeId:number,answer:string,factsConfirmed=true)=>apiRequest<ReviewPacket>(`${base(app)}/confirm`,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({externalId:item.externalId,expectedFingerprint:item.fingerprint,knowledgeId,answer,factsConfirmed})});
