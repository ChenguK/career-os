/** Structural reproduction of the public Brand Designer form inspected read-only on
 * 2026-10-27: jobs.ashbyhq.com/turquoise-health/2bdb55b3-a515-467f-83db-9a16a10db814/application.
 * Synthetic identities/text; real wrapper structure, absent explicit values and render-ID grammar.
 * No applicant answers or employer response bodies are stored here. */
import {classifiedQuestionIdentity,type ClassifiedField,type QuestionContext} from '../QuestionContext.js';
export const renderedRadioJob='11111111-1111-4111-8111-111111111111';
export const renderedRadioUrl=`https://jobs.ashbyhq.com/careeros-fixture/${renderedRadioJob}/application`;
export function renderedRadioFixture(required=false,prefix='22222222-2222-4222-8222-222222222222'){
 const field='_systemfield_eeoc_gender';
 const context:QuestionContext={classification:'SURVEY',provider:'ASHBY',jobKey:'careeros-fixture/'+renderedRadioJob,sourceFormId:'survey-definition',sectionId:'section:0',sectionLabel:'',providerQuestionId:field,fieldId:field,observationVersion:'ASHBY_FORM_CLASSIFICATION_V1',confidence:'VERIFIED'};
 const entryId=prefix+'_'+field;
 const manifest:ClassifiedField[]=[{context,canonicalId:classifiedQuestionIdentity(context),renderEntryId:entryId,required,visible:true,fieldType:'ValueSelect'}];
 const html=`<style>.fixture-required::after{content:'*'}</style><form data-ashby-application-form><div class="ashby-survey-form-container"><div class="ashby-application-form-container"><div class="ashby-application-form-section-container"><div data-field-path="${field}" data-field-entry-id="${entryId}"><fieldset class="ashby-application-form-input-radio-group"><label class="ashby-application-form-question-title ${required?'fixture-required':''}" for="${field}">Fixture choice</label>${['Fixture A','Fixture B','Decline'].map((label,i)=>`<div class="ashby-application-form-input-radio-group-option"><span data-disabled="false"><input type="radio" id="${entryId}-labeled-radio-${i}" name="${entryId}" class="ashby-application-form-input-radio-group-option-radio"></span><label for="${entryId}-labeled-radio-${i}">${label}</label></div>`).join('')}</fieldset></div></div></div></div></form>`;
 return {html,manifest};
}
