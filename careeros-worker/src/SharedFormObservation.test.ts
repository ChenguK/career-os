import {beforeAll,afterAll,it,expect} from 'vitest';
import {chromium,type Browser} from 'playwright';
import {collectSharedFormObservation} from './SharedFormObservation.js';
let browser:Browser;beforeAll(async()=>{browser=await chromium.launch();});afterAll(async()=>{await browser.close();});
it('collects partial readable controls and their exact unsupported interaction identities without mutations',async()=>{
 const page=await browser.newPage();try{await page.setContent(`<form novalidate>
 <label for=email>Email</label><input id=email type=email required>
 <fieldset aria-required=true><legend>Preferred schedule</legend><label><input id=day type=radio name=schedule value=day>Day</label><label><input id=night type=radio name=schedule value=night>Night</label></fieldset>
 <fieldset class=checkbox aria-required=true><legend>Work areas</legend><label><input id=one type=checkbox name=areas value=one>One</label><label><input id=two type=checkbox name=areas value=two>Two</label></fieldset>
 <label for=country>Country</label><input id=country role=combobox aria-controls=choices aria-required=true><div id=choices role=listbox><div id=us role=option>United States</div></div>
 <label for=conditional>Current conditional question</label><textarea id=conditional data-depends-on=country></textarea>
 <label for=resume>Résumé</label><input id=resume type=file required>
 </form>`);const result=await collectSharedFormObservation(page,'form');expect(result.questions).toHaveLength(5);expect(result.questions.find(q=>q.externalQuestionId==='name:areas')).toMatchObject({questionText:'Work areas',answerType:'MULTI_SELECT',required:true,fieldEvidence:{interactionKind:'CUSTOM_SELECTION'},options:[{value:'one',label:'One'},{value:'two',label:'Two'}]});expect(result.questions.find(q=>q.externalQuestionId==='id:country')).toMatchObject({answerType:'SINGLE_SELECT',required:true,options:[{externalOptionId:'id:us',label:'United States'}]});expect(result.questions.find(q=>q.externalQuestionId==='id:conditional')?.fieldEvidence?.conditionalControlId).toBe('country');expect(result.materialRequirements).toHaveLength(1);expect(await page.locator('#email').inputValue()).toBe('');expect(await page.locator('#day').isChecked()).toBe(false);
 }finally{await page.close();}
});
it('fails explicitly when a visible required control cannot be identified rather than silently omitting it',async()=>{const page=await browser.newPage();try{await page.setContent('<form><label>Email<input id=email></label><input required aria-label="Unknown"></form>');await expect(collectSharedFormObservation(page,'form')).rejects.toThrow('CUSTOM_FIELD_IDENTITY_MISSING');}finally{await page.close();}});

it('preserves explicit visible required markers without inventing optionality',async()=>{const page=await browser.newPage();try{await page.setContent('<form><label for=name>Name *</label><input id=name><fieldset><legend>Choose a schedule *</legend><label><input id=one name=schedule type=radio value=one>One</label><label><input id=two name=schedule type=radio value=two>Two</label></fieldset></form>');const observation=await collectSharedFormObservation(page,'form');expect(observation.questions.map(q=>q.required)).toEqual([true,true]);}finally{await page.close();}});

it('recognizes inaccessible validation proxies only beside one identified labelled combobox',async()=>{
 const page=await browser.newPage();try{
 await page.setContent(`<form><label id=country-label for=country>Country *</label><div><input id=country role=combobox aria-labelledby=country-label aria-controls=country-menu><input required aria-hidden=true tabindex=-1 style="position:absolute;opacity:0"></div><div id=country-menu role=listbox><div id=country-us role=option>United States</div></div><label>Email<input id=email></label></form>`);
 const result=await collectSharedFormObservation(page,'form');
 expect(result.questions.map(q=>q.externalQuestionId)).toEqual(['id:country','id:email']);
 expect(result.questions[0]).toMatchObject({questionText:'Country',required:true,answerType:'SINGLE_SELECT'});
 expect(await page.locator('#country').inputValue()).toBe('');
 }finally{await page.close();}
});
it.each([true,false])('retains readable questions and options while unresolved control required=%s stays non-executable',async required=>{
 const page=await browser.newPage();try{
 await page.setContent(`<form><label>Email<input id=email value="do-not-record-applicant-value"></label><label>Unmapped question<input ${required?'required':''} aria-label="Unmapped question"></label><label for=choice>Schedule</label><select id=choice><option value=day>Day</option><option value=night>Night</option></select></form>`);
 const failure=await collectSharedFormObservation(page,'form').catch(e=>e);
 expect(failure.code).toBe('CUSTOM_FIELD_IDENTITY_MISSING');
 expect(failure.inspection).toMatchObject({complete:false,stage:'SHARED_CONTROLS',issues:[{cause:'MISSING_IDENTITY',label:'Unmapped question',required,position:1,visible:true,enabled:true}],controls:[{externalId:'id:email'},{externalId:'id:choice',options:['Day','Night']}]});
 expect(JSON.stringify(failure.inspection)).not.toContain('do-not-record-applicant-value');
 }finally{await page.close();}
});
it('does not discard an unidentified input merely because it is hidden from assistive technology',async()=>{
 const page=await browser.newPage();try{
 await page.setContent('<form><label>Email<input id=email></label><input aria-hidden=true tabindex=-1 style="opacity:0" required></form>');
 await expect(collectSharedFormObservation(page,'form')).rejects.toMatchObject({inspection:{issues:[{cause:'MISSING_IDENTITY'}]}});
 }finally{await page.close();}
});
it('isolates duplicate identities and preserves unrelated readable controls',async()=>{
 const page=await browser.newPage();try{
 await page.setContent('<form><label>First<input id=duplicate></label><label>Second<input id=duplicate></label><label>Email<input id=email></label></form>');
 const failure=await collectSharedFormObservation(page,'form').catch(e=>e);
 expect(failure.code).toBe('CUSTOM_FIELD_IDENTITY_AMBIGUOUS');
 expect(failure.inspection.controls.map((q:{externalId:string})=>q.externalId)).toEqual(['id:email']);
 expect(failure.inspection.issues[0]).toMatchObject({cause:'DUPLICATE_IDENTITY',id:'duplicate'});
 }finally{await page.close();}
});
it('reinspection observes dynamic control resolution without using a positional execution identity',async()=>{
 const page=await browser.newPage();try{
 await page.setContent('<form><label>Question<input required></label><label>Email<input id=email></label></form>');
 await expect(collectSharedFormObservation(page,'form')).rejects.toMatchObject({inspection:{complete:false}});
 await page.locator('input').first().evaluate(input=>input.id='employer-issued-question');
 const result=await collectSharedFormObservation(page,'form');
 expect(result.questions.map(q=>q.externalQuestionId)).toContain('id:employer-issued-question');
 }finally{await page.close();}
});

it('does not assign a validation proxy to one of two possible comboboxes',async()=>{
 const page=await browser.newPage();try{
 await page.setContent('<form><label id=a-label for=a>A</label><label id=b-label for=b>B</label><div><input id=a role=combobox aria-labelledby=a-label><input id=b role=combobox aria-labelledby=b-label><input required aria-hidden=true tabindex=-1 style="opacity:0"></div></form>');
 await expect(collectSharedFormObservation(page,'form')).rejects.toMatchObject({inspection:{issues:[{cause:'MISSING_IDENTITY'}]}});
 }finally{await page.close();}
});

it('does not infer a proxy relationship merely from sharing a form',async()=>{
 const page=await browser.newPage();try{
 await page.setContent('<form><label for=a>A</label><input id=a role=combobox><input aria-label="Unrelated required question" required aria-hidden=true tabindex=-1 style="opacity:0"></form>');
 await expect(collectSharedFormObservation(page,'form')).rejects.toMatchObject({inspection:{issues:[{label:'Unrelated required question'}]}});
 }finally{await page.close();}
});
