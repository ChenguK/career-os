import {afterAll,beforeAll,it,expect} from 'vitest';
import {chromium,type Browser} from 'playwright';
import {AshbyAdapter} from './AshbyAdapter.js';
import {renderedRadioFixture,renderedRadioUrl} from '../fixtures/ashbyRenderedRadio.js';
import {optionSetHash,type SelectionBinding} from '../GuardedFieldExecution.js';
import {assertApprovedProviderSurface} from '../ApprovedFieldExecutionIdentity.js';
let browser:Browser;beforeAll(async()=>{browser=await chromium.launch({headless:false});});afterAll(async()=>{await browser.close();});
async function fixture(required=false){
 const adapter=new AshbyAdapter(),page=await browser.newPage();const content=renderedRadioFixture(required);
 await page.route('**/*',route=>route.fulfill({contentType:'text/html',body:content.html}));await page.goto(renderedRadioUrl);
 const observed=await adapter.capabilities.readOnlyObservation!.collectClassifiedObservation!(page,content.manifest);
 const question={...observed.questions[0]!,fingerprint:'b'.repeat(64),active:true};
 const binding:SelectionBinding={schemaVersion:'GUARDED_SELECTION_V1',canonicalId:question.externalQuestionId,context:question.context!,questionFingerprint:question.fingerprint,formFingerprint:'a'.repeat(64),answerVersion:'c'.repeat(64),contractVersion:'ASHBY_RENDERED_RADIO_V2',disposition:'ANSWER',required,inputType:'SINGLE_SELECT',optionSetHash:optionSetHash(question.options),selectedOptionId:question.options[1]!.externalOptionId,selectedValue:question.options[1]!.value,availability:'AVAILABLE',conditionalState:'NONE'};
 return {adapter,page,question,binding,cap:adapter.capabilities.guardedSelections!,content};
}
it.each([false,true])('uses actual rendered radio structure and exact readback (required=%s)',async required=>{
 const f=await fixture(required);try{expect(f.cap.verification).toBe('VERIFIED');await f.cap.preflight(f.page,f.binding,f.question);expect(await f.cap.readSelection(f.page,f.binding,f.question)).toBeNull();await f.cap.selectExact(f.page,f.binding,f.question);expect(await f.cap.readSelection(f.page,f.binding,f.question)).toEqual({externalOptionId:f.binding.selectedOptionId,value:f.binding.selectedValue});expect(await f.page.locator('input:checked').count()).toBe(1);if(required)expect((await f.adapter.inspectRequiredState(f.page,[f.question.externalQuestionId],[])).controls[0]?.satisfied).toBe(true);}finally{await f.page.close();}
});
it('keeps stable option identity across fresh render IDs without changing approved semantics',async()=>{
 const f=await fixture();try{const next=renderedRadioFixture(false,'33333333-3333-4333-8333-333333333333');await f.page.setContent(next.html);const observed=await f.adapter.capabilities.readOnlyObservation!.collectClassifiedObservation!(f.page,next.manifest);expect(observed.questions[0]!.options).toEqual(f.question.options);assertApprovedProviderSurface(observed,[f.question],[],[f.question.externalQuestionId]);await f.cap.selectExact(f.page,f.binding,f.question);}finally{await f.page.close();}
});
it.each(['missing manifest','wrong section','extra question','changed label','disabled','disabled fieldset','conditional','custom dropdown'])('blocks %s before selecting',async fault=>{
 const f=await fixture();try{
 if(fault==='missing manifest')await f.page.reload();
 if(fault==='wrong section')await f.page.locator('.ashby-application-form-section-container').evaluate(node=>node.before(document.createElement('div')));
 if(fault==='wrong section')await f.page.locator('.ashby-application-form-container > div').first().evaluate(node=>node.className='ashby-application-form-section-container');
 if(fault==='extra question')await f.page.locator('[data-field-entry-id]').evaluate(node=>node.after(node.cloneNode(true)));
 if(fault==='changed label')await f.page.locator('label').nth(2).evaluate(node=>node.textContent='Changed');
 if(fault==='disabled')await f.page.locator('input').first().evaluate(node=>node.disabled=true);
 if(fault==='disabled fieldset')await f.page.locator('fieldset').evaluate(node=>node.disabled=true);
 if(fault==='conditional')await f.page.locator('[data-field-entry-id]').evaluate(node=>node.setAttribute('data-conditional','true'));
 if(fault==='custom dropdown')await f.page.locator('fieldset').evaluate(node=>node.append(document.createElement('select')));
 await expect(f.cap.selectExact(f.page,f.binding,f.question)).rejects.toThrow();expect(await f.page.locator('input:checked').count()).toBe(0);
 }finally{await f.page.close();}
});
it('leaves an approved optional skip empty and refuses to erase an existing answer',async()=>{
 const f=await fixture();try{f.binding.disposition='SKIP';f.binding.selectedOptionId=null;f.binding.selectedValue=null;await f.cap.preflight(f.page,f.binding,f.question);expect(await f.cap.readSelection(f.page,f.binding,f.question)).toBeNull();await expect(f.cap.selectExact(f.page,f.binding,f.question)).rejects.toThrow('Approved answer required');}finally{await f.page.close();}
});

it('rejects an unverified extra render prefix even when supplied by the current manifest',async()=>{
 const f=await fixture();try{const changed=renderedRadioFixture(false,'33333333-3333-4333-8333-333333333333_extra');await f.page.setContent(changed.html);await f.adapter.capabilities.readOnlyObservation!.collectClassifiedObservation!(f.page,changed.manifest);await expect(f.cap.selectExact(f.page,f.binding,f.question)).rejects.toThrow();expect(await f.page.locator('input:checked').count()).toBe(0);}finally{await f.page.close();}
});
