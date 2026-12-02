import {beforeAll,afterAll,it,expect} from 'vitest';
import {chromium,type Browser} from 'playwright';
import {collectSharedFormObservation} from './adapters/GenericHtmlAdapter.js';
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
