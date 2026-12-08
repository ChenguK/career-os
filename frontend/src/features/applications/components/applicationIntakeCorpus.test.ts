import { describe, expect, it } from 'vitest';
import postings from '../../../fixtures/applicationIntakePostings.json';
import { extractApplication, missingDetails, salaryFields } from './applicationIntake';

describe('previously captured public posting text, not fresh employer observations',()=>{
 for(const source of postings) it(`${source.company}: independently checked source fields`,()=>{
  const d=extractApplication(source.text,source.url);
  expect(d.company).toBe(source.company);expect(d.input.positionTitle).toBe(source.title);
  expect(d.input.jobDescription).toBe(source.text);expect(d.input.applicationUrl).toBe(source.url);
  expect(d.input.remoteType).toBe(source.expected.remoteType);expect(d.input.location).toContain(source.expected.locationContains);
  expect(d.input.salaryMin).toBe(source.expected.salaryMin);expect(d.input.salaryMax).toBe(source.expected.salaryMax);
  expect(missingDetails(d)).toEqual(source.expected.missing);
 });
});
const controlled=[
 ['Technical Writer - Remote\nExample Technologies\nFull-time\nApply on company site\nSalary: USD 95K–115K', 'Example Technologies','Technical Writer - Remote','REMOTE',95000,115000],
 ['Example Technologies\nCommunity Catalyst\nWork from home\nCompensation: Competitive','Example Technologies','Community Catalyst','REMOTE',null,null],
 ['Company: Example University\nPosition: Simulation Lab Facilitator\nWork arrangement: Hybrid, three days per week\nSalary: Starting at £45,000','Example University','Simulation Lab Facilitator','HYBRID',45000,null],
 ['Company: Example Research\nPosition: Research Fellow\nLocation: Remote — New Jersey\nPay: Up to CAD 120,000','Example Research','Research Fellow','REMOTE',null,120000],
 ['Company: Example Education\nPosition: Administrative Coordinator\nLocation: On-site\nSalary: $35–$45 per hour','Example Education','Administrative Coordinator','ONSITE',35,45],
] as const;
for(const [text,company,title,remoteType,min,max] of controlled)it(`controlled layout: ${title}`,()=>{const d=extractApplication(text,'');expect(d.company).toBe(company);expect(d.input.positionTitle).toBe(title);expect(d.input.remoteType).toBe(remoteType);expect(d.input.salaryMin).toBe(min);expect(d.input.salaryMax).toBe(max);expect(missingDetails(d)).toEqual([]);});
it.each([
 ['$100,000–$120,000 per year',100000,120000,'XXX'],['$35–$45 per hour',35,45,'XXX'],['USD 95K–115K',95000,115000,'USD'],['Starting at $85,000',85000,null,'XXX'],['$100,000 annually',100000,100000,'XXX'],['Up to $120,000',null,120000,'XXX'],['£45,000–£55,000',45000,55000,'GBP'],['CAD 80,000–95,000',80000,95000,'CAD'],['Compensation: Competitive',null,null,'XXX'],['Salary not disclosed',null,null,'XXX'],['Pay depends on experience',null,null,'XXX'],['Salary: 80000–95000',80000,95000,'XXX'],
])('compensation preserves bounds and currency: %s',(text,min,max,currency)=>{expect(salaryFields(text)).toEqual({salaryMin:min,salaryMax:max,salaryCurrency:currency,salaryNotes:text});});
it('does not classify hybrid job duties or remote benefits as work arrangement',()=>{const d=extractApplication('Company: Example Labs\nPosition: Community Catalyst\nThis is a hybrid role that blends research and teaching.\nBenefits include occasional remote work.','');expect(d.input.remoteType).toBe('UNKNOWN');});

it('keeps multiple explicit identities unresolved with their actual alternatives',()=>{const d=extractApplication('Company: Research Foundation\nEmployer: Example Staffing\nPosition: Research Fellow\nPosition: Senior Fellow\nLocation: Remote — New Jersey\nSalary: Competitive','');expect(d.company).toBe('');expect(d.input.positionTitle).toBe('');expect(d.alternatives?.company).toEqual(['Research Foundation','Example Staffing']);expect(d.alternatives?.title).toEqual(['Research Fellow','Senior Fellow']);expect(missingDetails(d)).toEqual(['company','title']);});
it('does not call remote-first with required office attendance fully remote',()=>{const d=extractApplication('Company: Example Technologies\nPosition: Community Catalyst\nRemote-first\nOffice attendance is required three days per week.\nSalary: Competitive','');expect(d.input.remoteType).toBe('HYBRID');});
it('retains geography without asserting worldwide eligibility',()=>{const d=extractApplication('Company: Example Technologies\nPosition: Community Catalyst\nRemote within the United States\nSalary: Competitive','');expect(d.input.location).toBe('Remote within the United States');expect(d.input.remoteType).toBe('REMOTE');});
it('preserves explicitly nonnumeric compensation without inventing a wage',()=>{for(const line of ['Compensation: Competitive','Salary not disclosed','Pay depends on experience']){const d=extractApplication('Company: Example University\nPosition: Community Catalyst\nRemote\n'+line,'');expect(d.input.salaryNotes).toBe(line);expect(d.input.salaryMin).toBeNull();expect(d.input.salaryMax).toBeNull();expect(d.input.salaryCurrency).toBe('XXX');}});
it('does not mistake experience durations or project budgets for salary bounds',()=>{expect(salaryFields('We seek 3–5 years of experience; salary USD 100000 annually')).toMatchObject({salaryMin:100000,salaryMax:100000});expect(salaryFields('Manage $500000 budgets; salary USD 100000 annually')).toMatchObject({salaryMin:100000,salaryMax:100000});expect(salaryFields('Salary USD 100000 annually from the employer, with a maximum bonus')).toMatchObject({salaryMin:100000,salaryMax:100000});});
it('scopes currency to compensation rather than unrelated budget or bonus currencies',()=>{expect(salaryFields('Manage CAD 500000 budgets; salary USD 100000 annually')).toMatchObject({salaryCurrency:'USD',salaryMin:100000});expect(salaryFields('$120000–$160000 USD / year')).toMatchObject({salaryCurrency:'USD',salaryMin:120000,salaryMax:160000});expect(salaryFields('Salary $100000 annually, plus a CAD 1000 bonus')).toMatchObject({salaryCurrency:'XXX',salaryMin:100000,salaryMax:100000});});
it('does not confuse a title containing Technology with an employer name',()=>{const d=extractApplication('Technology Coordinator\nExample University\nRemote\nSalary: 80000–95000','');expect(d.company).toBe('Example University');expect(d.input.positionTitle).toBe('Technology Coordinator');expect(d.input.salaryMin).toBe(80000);expect(d.input.salaryMax).toBe(95000);expect(d.input.salaryCurrency).toBe('XXX');expect(missingDetails(d)).toEqual([]);});
