import type {Page,Locator} from 'playwright';
import type {ClassifiedField} from '../QuestionContext.js';
import type {ObservedQuestionRecord} from '../domain.js';
import type {GuardedSelectionCapability,SelectionBinding} from '../GuardedFieldExecution.js';

/** Candidate primitives only. NOT registered in AshbyAdapter: live rendering/form correlation remains unverified. */
export class AshbyGuardedSelections implements GuardedSelectionCapability {
 readonly verification='UNVERIFIED' as const;
 readonly contractVersion='ASHBY_SCOPED_SINGLE_SELECT_V1';
 readonly supportedTypes=['SINGLE_SELECT'] as const;
 readonly explicitOptionalSkipSupported=true;
 constructor(private readonly manifest:()=>readonly ClassifiedField[]){}
 private async control(page:Page,b:SelectionBinding):Promise<Locator>{
  const matches=this.manifest().filter(f=>f.canonicalId===b.canonicalId&&f.context.sourceFormId===b.context.sourceFormId&&f.context.sectionId===b.context.sectionId&&f.context.fieldId===b.context.fieldId&&f.context.providerQuestionId===b.context.providerQuestionId&&JSON.stringify(f.context)===JSON.stringify(b.context));
  if(matches.length!==1||!matches[0]!.visible||matches[0]!.required!==b.required||matches[0]!.fieldType!=='ValueSelect')throw new Error('Ashby scoped selection binding unavailable');
  const f=matches[0]!,escape=(s:string)=>s.replaceAll('\\','\\\\').replaceAll('"','\\"');
  // Field-entry identity and provider field path are both required; never section ordinal or label alone.
  const entry=page.locator(`[data-field-entry-id="${escape(f.renderEntryId)}"][data-field-path="${escape(f.context.fieldId)}"]`);
  if(await entry.count()!==1||!await entry.isVisible())throw new Error('Ashby selection entry is missing, hidden or ambiguous');
  const control=entry.locator('select');const radios=entry.locator('input[type=radio]');if(await control.count()>0&&await radios.count()>0)throw new Error('Mixed selection controls unsupported');if(await control.count()===0&&await radios.count()>0){if(!await radios.first().isVisible())throw new Error('Ashby radio unavailable');}else if(await control.count()!==1||!await control.isVisible()||!await control.isEnabled())throw new Error('Ashby selection control unsupported');
  if(!await entry.evaluate((el,scope)=>{const form=el.closest('.ashby-survey-form-container');const section=el.closest('[data-section-id]');return form?.getAttribute('data-source-form-id')===scope.form&&section?.getAttribute('data-section-id')===scope.section;},{form:b.context.sourceFormId,section:b.context.sectionId}))throw new Error('Ashby survey form boundary missing');
  if(await entry.locator('[data-conditional], [aria-controls]').count()||await entry.getAttribute('data-conditional')!==null)throw new Error('Ashby conditional survey unsupported');
  return await control.count()===1?control:entry;
 }
 async preflight(page:Page,b:SelectionBinding,q:ObservedQuestionRecord){const control=await this.control(page,b);
  if(await control.evaluate(n=>n instanceof HTMLSelectElement)){const options=await control.locator('option').evaluateAll(nodes=>nodes.map(node=>({id:node.getAttribute('data-option-id'),value:(node as HTMLOptionElement).value,disabled:(node as HTMLOptionElement).disabled})));if(await control.getAttribute('multiple')!==null||await control.evaluate((node:HTMLSelectElement)=>node.required)!==b.required)throw new Error('Ashby selection shape changed');for(const option of q.options)if(options.filter(o=>o.id===option.externalOptionId&&o.value===option.value&&!o.disabled).length!==1)throw new Error('Ashby exact option identity unavailable');if(options.filter(o=>o.value!=='').length!==q.options.length)throw new Error('Ashby options changed');}
  else{if(await control.locator('input:not([type=radio]),textarea,select').count())throw new Error('Mixed radio controls unsupported');await this.radioOptions(control,b,q);}
 }
 private async radioOptions(entry:Locator,b:SelectionBinding,q:ObservedQuestionRecord){
  const radios=entry.locator('input[type=radio]');
  const actual=await radios.evaluateAll(nodes=>nodes.map(n=>{const r=n as HTMLInputElement;const label=Array.from(r.labels??[]).map(l=>l.textContent?.trim()??'').join(' ');return{id:r.id,name:r.name,stable:r.dataset.optionId??null,value:r.hasAttribute('value')?r.value:label,label,required:r.required,disabled:r.disabled,visible:r.getClientRects().length>0,checked:r.checked,groupCount:Array.from(r.ownerDocument.querySelectorAll<HTMLInputElement>('input[type=radio]')).filter(other=>other.name===r.name).length};}));
  if(actual.length!==q.options.length||actual.length===0||new Set(actual.map(o=>o.value)).size!==actual.length||new Set(actual.map(o=>o.id)).size!==actual.length||new Set(actual.map(o=>o.name)).size!==1||actual.some(o=>!o.visible||o.disabled||o.required!==b.required||!o.name||o.groupCount!==actual.length)||actual.filter(o=>o.checked).length>1)throw new Error('Ashby radio shape changed');
  const prefix='[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}';
  const mapped=q.options.map((expected,index)=>{
   const current=actual[index]!;const suffix=`_${b.context.fieldId}-labeled-radio-${index}`;
   // An ephemeral prefix is accepted only with exact provider field/ordinal grammar,
   // full unchanged ordered option values AND labels, and the verified form/section manifest.
   const rendered=(id:string)=>id.endsWith(suffix)&&new RegExp(`^${prefix}$`,'i').test(id.slice(0,-suffix.length));
   const identity=current.stable!==null?current.stable===expected.externalOptionId:current.id===expected.externalOptionId||rendered(expected.externalOptionId)&&rendered(current.id)&&current.name===current.id.slice(0,-`-labeled-radio-${index}`.length);
   if(!identity||current.value!==expected.value||current.label!==expected.label)throw new Error('Ashby radio option identity changed');
   return {...current,externalOptionId:expected.externalOptionId};
  });
  return mapped;
 }
 async readSelection(page:Page,b:SelectionBinding,q:ObservedQuestionRecord){const control=await this.control(page,b);if(!await control.evaluate(n=>n instanceof HTMLSelectElement)){const checked=(await this.radioOptions(control,b,q)).filter(o=>o.checked);return checked.length?{externalOptionId:checked[0]!.externalOptionId,value:checked[0]!.value}:null;}
  return control.evaluate((node:HTMLSelectElement)=>{const selected=Array.from(node.selectedOptions);if(selected.length===0||selected.length===1&&selected[0]!.value==='')return null;if(selected.length!==1||!selected[0]!.dataset.optionId)throw new Error('Ashby selected identity ambiguous');return{externalOptionId:selected[0]!.dataset.optionId!,value:selected[0]!.value};});}
 async selectExact(page:Page,b:SelectionBinding,q:ObservedQuestionRecord){await this.preflight(page,b,q);const control=await this.control(page,b);if(b.disposition!=='ANSWER'||b.selectedValue===null)throw new Error('Approved answer required');
  if(await control.evaluate(n=>n instanceof HTMLSelectElement))await control.selectOption({value:b.selectedValue});
  else{const options=await this.radioOptions(control,b,q);const matches=options.filter(o=>o.externalOptionId===b.selectedOptionId&&o.value===b.selectedValue);if(matches.length!==1)throw new Error('Radio answer ambiguous');const target=control.locator('input[type=radio]').nth(options.indexOf(matches[0]!));await target.check();}
  await this.preflight(page,b,q);const after=await this.readSelection(page,b,q);if(after?.externalOptionId!==b.selectedOptionId||after.value!==b.selectedValue)throw new Error('Selection readback mismatch');
 }
}
