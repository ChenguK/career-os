import type { ApprovedFieldPlanItem,FormObservation,ObservedQuestionRecord } from "./domain.js";
const changed=(message:string,code:string)=>Object.assign(new Error(message),{terminalClassification:"APPROVED_PLAN_STALE",safeCode:code,safeScopeMessage:message.slice(0,500)});

export function assertApprovedProviderSurface(observed:FormObservation,questions:readonly ObservedQuestionRecord[],materials:readonly {externalId:string;materialType?:string|null}[],restoredExternalIds:readonly string[]=[]):void{
  const required=questions.filter(question=>question.active&&question.required);
  const expectedQuestions=new Set(required.map(q=>q.externalQuestionId)),expectedMaterials=new Set(materials.map(m=>m.externalId));
  const actualQuestions=observed.questions.filter(q=>q.required),actualMaterials=observed.materialRequirements.filter(m=>m.required);
  if(actualQuestions.some(q=>!expectedQuestions.has(q.externalQuestionId))||actualMaterials.some(m=>!expectedMaterials.has(m.externalFieldId))||required.some(q=>!actualQuestions.some(current=>current.externalQuestionId===q.externalQuestionId))||materials.some(m=>!observed.materialRequirements.some(current=>current.externalFieldId===m.externalId)))throw changed("Current application surface contains required fields that need review","REQUIRED_FORM_MEMBERSHIP_CHANGED");
  const text=(value:string)=>value.normalize("NFKC").replace(/\s*\*+\s*$/,"").replace(/\s+/g," ").trim().replace(/:$/,"").toLowerCase();
  const options=(values:ObservedQuestionRecord["options"])=>JSON.stringify((values??[]).map(v=>({id:v.externalOptionId,value:v.value,label:text(v.label)})).sort((a,b)=>a.id.localeCompare(b.id)));
  if(observed.questions.some(q=>!questions.some(old=>old.active&&old.externalQuestionId===q.externalQuestionId)&&/certif|attest|declar|consent|salary|compensation|sponsor|work authori[sz]|legal|agree to/i.test(q.questionText)))throw changed("A new employer disclosure requires applicant review","NEW_APPLICANT_DISCLOSURE");
  const restored=new Set(restoredExternalIds);
  if(restoredExternalIds.some(id=>!questions.some(q=>q.active&&q.externalQuestionId===id)))throw changed("An approved employer question is unavailable and needs review","APPROVED_QUESTION_MISSING");
  for(const question of questions.filter(q=>q.active&&(q.required||restored.has(q.externalQuestionId)))){const matches=observed.questions.filter(q=>q.externalQuestionId===question.externalQuestionId);if(matches.length!==1||matches[0].answerType!==question.answerType||text(matches[0].questionText)!==text(question.questionText)||options(matches[0].options)!==options(question.options))throw changed("An approved employer question changed and needs review: "+question.questionText.slice(0,250),"APPROVED_QUESTION_SEMANTICS_CHANGED");}
  for(const material of materials){const matches=observed.materialRequirements.filter(m=>m.externalFieldId===material.externalId);if(matches.length!==1||material.materialType&&matches[0].materialType!==material.materialType)throw changed("An approved document field changed and needs review: "+(material.materialType==="RESUME"?"Résumé":material.materialType==="COVER_LETTER"?"Cover letter":"Selected document"),"APPROVED_DOCUMENT_FIELD_CHANGED");}
}

export function assertUploadAccepts(observed:FormObservation,contract:{externalId:string;materialType:string;materialFilename:string;materialMimeType:string}):void{
  const matches=observed.materialRequirements.filter(m=>m.externalFieldId===contract.externalId);
  if(matches.length!==1||matches[0].materialType!==contract.materialType)throw new Error("Approved upload field changed");
  const accepts=(matches[0].acceptTypes??"").split(",").map(v=>v.trim().toLowerCase()).filter(Boolean),mime=contract.materialMimeType.toLowerCase(),filename=contract.materialFilename.toLowerCase();
  if(accepts.length&&!accepts.some(value=>value==="*/*"||value===mime||value.startsWith(".")&&filename.endsWith(value)||value.endsWith("/*")&&mime.startsWith(value.slice(0,-1))))throw new Error("Employer file format restrictions changed; no upload was attempted");
}

export type ApprovedFieldIdentityClassification =
  "CANONICAL_AND_EXTERNAL_IDENTITY" | "EXTERNAL_IDENTITY_ONLY" |
  "INSUFFICIENT_EXECUTION_IDENTITY";

export function classifyApprovedFieldIdentity(
  field: Pick<ApprovedFieldPlanItem, "externalId" | "canonicalKey">,
): ApprovedFieldIdentityClassification {
  if (!field.externalId?.trim()) return "INSUFFICIENT_EXECUTION_IDENTITY";
  return field.canonicalKey?.trim()
    ? "CANONICAL_AND_EXTERNAL_IDENTITY"
    : "EXTERNAL_IDENTITY_ONLY";
}

export function hasApprovedFieldValue(field: ApprovedFieldPlanItem): boolean {
  if (field.answerType === "TEXT") return field.textValue !== null;
  if (field.answerType === "BOOLEAN") return field.booleanValue !== null;
  if (field.answerType === "NUMBER")
    return field.numberValue !== null && Number.isFinite(field.numberValue);
  if (field.answerType === "SINGLE_SELECT") {
    if (field.textValue === null) return false;
    try {
      const selection=JSON.parse(field.textValue) as {externalOptionId?:unknown;value?:unknown};
      return typeof selection.externalOptionId==="string" && selection.externalOptionId.length>0 &&
        typeof selection.value==="string";
    } catch { return false; }
  }
  return false;
}
