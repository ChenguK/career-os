import {it,expect} from 'vitest';
import {classifiedQuestionIdentity,type QuestionContext} from './QuestionContext.js';
const context:QuestionContext={classification:'SURVEY',provider:'ASHBY',jobKey:'fixture/job',sourceFormId:'survey',sectionId:'section:0',sectionLabel:'Synthetic section',providerQuestionId:'q',fieldId:'q',observationVersion:'ASHBY_FORM_CLASSIFICATION_V1',confidence:'VERIFIED'};
it('distinguishes provider, employer/job, form, section and question independently of display labels',()=>{
 const id=classifiedQuestionIdentity(context);expect(id).toMatch(/^survey:[a-f0-9]{64}$/);expect(classifiedQuestionIdentity({...context,sectionLabel:'Renamed section'})).toBe(id);
 for(const field of ['provider','jobKey','sourceFormId','sectionId','providerQuestionId'] as const)expect(classifiedQuestionIdentity({...context,[field]:'other'})).not.toBe(id);
 expect(classifiedQuestionIdentity({...context,classification:'APPLICATION'})).toBe('q');
});
it('refuses unknown classification or missing source identity',()=>{expect(()=>classifiedQuestionIdentity({...context,classification:'UNKNOWN'})).toThrow();expect(()=>classifiedQuestionIdentity({...context,sourceFormId:''})).toThrow();});
