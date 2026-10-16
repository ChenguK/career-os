import type {Page,Locator} from 'playwright';
import type {ClassifiedField} from '../QuestionContext.js';
import type {ObservedQuestionRecord} from '../domain.js';
import type {GuardedSelectionCapability,SelectionBinding} from '../GuardedFieldExecution.js';

/** Candidate primitives only. NOT registered in AshbyAdapter: live rendering/form correlation remains unverified. */
export class AshbyGuardedSelections implements GuardedSelectionCapability {
 readonly verification='UNVERIFIED' as const;
 readonly contractVersion='ASHBY_SCOPED_SINGLE_SELECT_V1';
 readonly supportedTypes=['SINGLE_SELECT'] as const;
 readonly explicitOptionalSkipSupported=false;
 constructor(private readonly manifest:()=>readonly ClassifiedField[]){}
 private async control(page:Page,b:SelectionBinding):Promise<Locator>{
  const matches=this.manifest().filter(f=>f.canonicalId===b.canonicalId&&f.context.sourceFormId===b.context.sourceFormId&&f.context.sectionId===b.context.sectionId&&f.context.fieldId===b.context.fieldId&&f.context.providerQuestionId===b.context.providerQuestionId);
  if(matches.length!==1||!matches[0]!.visible||matches[0]!.required!==b.required||matches[0]!.fieldType!=='ValueSelect')throw new Error('Ashby scoped selection binding unavailable');
  const f=matches[0]!,escape=(s:string)=>s.replaceAll('\\','\\\\').replaceAll('"','\\"');
  // Field-entry identity and provider field path are both required; never section ordinal or label alone.
  const entry=page.locator(`[data-field-entry-id="${escape(f.renderEntryId)}"][data-field-path="${escape(f.context.fieldId)}"]`);
  if(await entry.count()!==1||!await entry.isVisible())throw new Error('Ashby selection entry is missing, hidden or ambiguous');
  const control=entry.locator('select');if(await control.count()!==1||!await control.isVisible()||!await control.isEnabled())throw new Error('Ashby selection control unsupported');
  if(!await entry.evaluate((el,scope)=>{const form=el.closest('.ashby-survey-form-container');const section=el.closest('[data-section-id]');return form?.getAttribute('data-source-form-id')===scope.form&&section?.getAttribute('data-section-id')===scope.section;},{form:b.context.sourceFormId,section:b.context.sectionId}))throw new Error('Ashby survey form boundary missing');
  if(await entry.locator('[data-conditional], [aria-controls]').count()||await entry.getAttribute('data-conditional')!==null)throw new Error('Ashby conditional survey unsupported');
  return control;
 }
 async preflight(page:Page,b:SelectionBinding,q:ObservedQuestionRecord){const control=await this.control(page,b);const options=await control.locator('option').evaluateAll(nodes=>nodes.map(node=>({id:node.getAttribute('data-option-id'),value:(node as HTMLOptionElement).value,disabled:(node as HTMLOptionElement).disabled})));if(await control.getAttribute('multiple')!==null||await control.evaluate((node:HTMLSelectElement)=>node.required)!==b.required)throw new Error('Ashby selection shape changed');for(const option of q.options)if(options.filter(o=>o.id===option.externalOptionId&&o.value===option.value&&!o.disabled).length!==1)throw new Error('Ashby exact option identity unavailable');if(options.filter(o=>o.value!=='').length!==q.options.length)throw new Error('Ashby options changed');}
 async readSelection(page:Page,b:SelectionBinding){const control=await this.control(page,b);return control.evaluate((node:HTMLSelectElement)=>{const selected=Array.from(node.selectedOptions);if(selected.length===0||selected.length===1&&selected[0]!.value==='')return null;if(selected.length!==1||!selected[0]!.dataset.optionId)throw new Error('Ashby selected identity ambiguous');return{externalOptionId:selected[0]!.dataset.optionId!,value:selected[0]!.value};});}
 async selectExact(page:Page,b:SelectionBinding,q:ObservedQuestionRecord){await this.preflight(page,b,q);const control=await this.control(page,b);if(b.disposition!=='ANSWER'||b.selectedValue===null)throw new Error('Ashby optional survey skip behavior unverified');await control.selectOption({value:b.selectedValue});}
}
