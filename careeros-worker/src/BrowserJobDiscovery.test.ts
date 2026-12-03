import {afterAll,beforeAll,expect,it} from 'vitest';
import {chromium,type Browser} from 'playwright';
import {publicJobUrl,publicJobAddress,readBrowserJob} from './BrowserJobDiscovery.js';
let browser:Browser;beforeAll(async()=>{browser=await chromium.launch();});afterAll(async()=>{await browser?.close();});
const description='Build accessible software and maintain reliable documentation. Work with engineers to verify product behavior and explain technical systems clearly to applicants and customers.';
async function read(body:string){const context=await browser.newContext();await context.route('**/*',r=>r.fulfill({contentType:'text/html',body}));const page=await context.newPage();await page.goto('https://www.indeed.com/m/viewjob?jk=fixture');try{return await readBrowserJob(page,page.url());}finally{await context.close();}}
it('reads an Indeed-style visible posting without a source adapter or applicant authority',async()=>{const result=await read(`<main><h1>Technical Writer</h1><p data-company-name>Fixture Company</p><div id=jobDescriptionText>${description}</div></main>`);expect(result).toMatchObject({state:'DISCOVERED',company:'Fixture Company',title:'Technical Writer',text:description,method:'BROWSER_VISIBLE'});});
it('preserves useful fields and names missing facts instead of rejecting the source',async()=>{const result=await read('<h1>Technical Writer</h1><div id=jobDescriptionText>'+description+'</div>');expect(result.state).toBe('INFORMATION_INCOMPLETE');expect(result.missing).toEqual(['Employer']);expect(result.title).toBe('Technical Writer');});
it('does not save search results as one posting',async()=>{const result=await read('<h1>Jobs</h1><h1>Another job</h1>');expect(result.state).toBe('MISSING_JOB_IDENTITY');});
it('does not trust hidden metadata description absent from the visible page',async()=>{const result=await read(`<h1>Writer</h1><script type="application/ld+json">${JSON.stringify({'@type':'JobPosting',hiringOrganization:{name:'Fixture'},description})}</script>`);expect(result.state).toBe('INFORMATION_INCOMPLETE');});
it.each(['http://example.com','https://localhost/jobs','https://127.0.0.1/jobs','https://user:secret@example.com','https://example.com:8080/jobs'])('rejects unsafe intake before navigation: %s',u=>expect(()=>publicJobUrl(u)).toThrow('UNSAFE_URL'));
it.each(['127.0.0.1','10.0.0.1','169.254.169.254','172.16.0.2','192.168.1.1','100.64.0.1','::1','::ffff:127.0.0.1'])('blocks nonpublic resolved addresses: %s',a=>expect(publicJobAddress(a)).toBe(false));

it('does not mistake the observed access-error heading for a job title',async()=>{expect(await read('<h1>Request Blocked</h1>')).toMatchObject({state:'PAGE_INACCESSIBLE',title:null,company:null,text:null});});

it('does not retain the observed verification heading as a job title',async()=>{expect(await read('<h1>Additional Verification Required</h1>')).toMatchObject({state:'POSSIBLE_VERIFICATION',title:null});});
