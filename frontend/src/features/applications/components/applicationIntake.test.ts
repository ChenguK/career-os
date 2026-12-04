import {expect,it} from 'vitest';
import {extractApplication,missingDetails,salaryFields} from './applicationIntake';
it('does not assume work eligibility or invent missing facts',()=>{const d=extractApplication('We are looking for experienced people. Remote work may be available.','');expect(d.company).toBe('');expect(d.input.remoteType).toBe('UNKNOWN');expect(missingDetails(d)).toEqual(expect.arrayContaining(['company','title','salary','arrangement']));});
it('preserves hourly units and unknown compensation',()=>{expect(salaryFields('CAD 40–60 per hour')).toMatchObject({salaryMin:40,salaryMax:60,salaryCurrency:'CAD',salaryNotes:'CAD 40–60 per hour'});expect(salaryFields('')).toMatchObject({salaryMin:null,salaryMax:null});expect(salaryFields('150000').salaryNotes).toBe('150000');});
it('does not mistake a benefits number for the maximum salary',()=>{expect(salaryFields('USD 100000 annually with 401k')).toMatchObject({salaryMin:100000,salaryMax:100000});});
it('retains email application instructions without inventing an application URL',()=>{const draft=extractApplication('Example Labs\nSenior Engineer\nApply: Send a résumé by email.','');expect(draft.input.applicationUrl).toBe('');expect(draft.input.jobDescription).toContain('Send a résumé by email');});

it('does not label a project budget as applicant compensation',()=>{const draft=extractApplication('Example Labs\nSenior Engineer\nOur projects have budgets of $10000–$20000.\nRemote','');expect(draft.salaryAnswered).toBe(false);expect(draft.input.salaryMin).toBeNull();});
