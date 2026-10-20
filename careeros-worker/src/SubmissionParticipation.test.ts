import {it,expect} from 'vitest';
import {correlateSubmissionParticipation,enforceSubmissionParticipation,type ExpectedSubmissionForm,type CorrelatedFormResult} from './SubmissionParticipation.js';
const expected:ExpectedSubmissionForm[]=[{formId:'main',classification:'APPLICATION',disposition:'ANSWER',required:true},{formId:'survey-a',classification:'SURVEY',disposition:'ANSWER',required:false},{formId:'survey-b',classification:'SURVEY',disposition:'SKIP',required:false}];
const complete:CorrelatedFormResult[]=expected.map(f=>({...f,outcome:'ACCEPTED'}));
it('requires all exact expected forms, including a verified optional skip',()=>{expect(correlateSubmissionParticipation(expected,complete,true)).toBe('FULLY_VERIFIED');expect(correlateSubmissionParticipation(expected,[...complete].reverse(),true)).toBe('FULLY_VERIFIED');});
it('distinguishes partial, rejected, unknown and fully verified outcomes',()=>{expect(correlateSubmissionParticipation(expected,complete.slice(0,1),true)).toBe('PARTIAL');expect(correlateSubmissionParticipation(expected,complete.map(f=>({...f,outcome:'REJECTED'})),true)).toBe('REJECTED');expect(correlateSubmissionParticipation(expected,complete.map((f,i)=>({...f,outcome:i===1?'REJECTED':'ACCEPTED'})),true)).toBe('PARTIAL');expect(correlateSubmissionParticipation(expected,complete,false)).toBe('UNKNOWN');});
it('rejects duplicate identities, unexpected forms and a required skip',()=>{expect(correlateSubmissionParticipation(expected,[...complete,complete[0]!],true)).toBe('UNKNOWN');expect(correlateSubmissionParticipation(expected,[...complete,{formId:'extra',classification:'SURVEY',outcome:'ACCEPTED'}],true)).toBe('UNKNOWN');expect(correlateSubmissionParticipation(expected.map(f=>({...f,required:true})),complete,true)).toBe('UNKNOWN');});

it('core prevents adapter acceptance without complete verified identity receipts',()=>{const attempt={interactionAttempted:true,outcome:'ACCEPTED' as const,confirmationStatePresent:true,providerSubmissionReferenceHash:'a'.repeat(64),safeMessage:'Synthetic receipt'};expect(enforceSubmissionParticipation(attempt,expected).outcome).toBe('INDETERMINATE');expect(enforceSubmissionParticipation({...attempt,identityCorrelationVerified:true,formResults:complete.slice(0,1)},expected).outcome).toBe('INDETERMINATE');expect(enforceSubmissionParticipation({...attempt,identityCorrelationVerified:true,formResults:complete},expected).outcome).toBe('ACCEPTED');});

it('visible application confirmation does not fabricate survey receipts or accept incomplete confirmation',()=>{
 const receipt={interactionAttempted:true,outcome:'ACCEPTED' as const,confirmationStatePresent:true,applicationConfirmationSource:'VISIBLE_APPLICATION_SUCCESS' as const,providerSubmissionReferenceHash:'a'.repeat(64),safeMessage:'Visible application receipt'};
 expect(enforceSubmissionParticipation(receipt,expected)).toEqual(receipt);
 expect(enforceSubmissionParticipation({...receipt,confirmationStatePresent:false},expected).outcome).toBe('INDETERMINATE');
 expect(enforceSubmissionParticipation({...receipt,providerSubmissionReferenceHash:null},expected).outcome).toBe('INDETERMINATE');
 expect(enforceSubmissionParticipation(receipt,expected.map(f=>({...f,required:true}))).outcome).toBe('INDETERMINATE');
});
