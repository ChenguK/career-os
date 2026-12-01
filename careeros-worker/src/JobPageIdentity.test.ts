import {chromium,type Browser} from 'playwright';
import {afterAll,beforeAll,expect,it} from 'vitest';
import {verifyJobPageIdentity} from './JobPageIdentity.js';
let browser:Browser;
beforeAll(async()=>{browser=await chromium.launch();});
afterAll(async()=>{await browser.close();});

it.each([
 ['Full-Stack Software Engineer','Full Stack Software Engineer'],
 ['Frontend Engineer','Front-End Engineer'],
 ['Backend Engineer','Back-End Engineer'],
])('accepts punctuation equivalence and titles outside headings: %s',async(title,visible)=>{
 const page=await browser.newPage();
 try{await page.setContent(`<p>Fixture Company</p><div>${visible}</div>`);
  expect(await verifyJobPageIdentity(page,{company:'Fixture Company',title},null)).toBeNull();
 }finally{await page.close();}
});

it.each(['Software Developer','Engineer'])('accepts %s only with the verified posting identity',async(title)=>{
 const page=await browser.newPage();const identity={company:'Fixture Company',title:'Senior Software Engineer, Distributed Systems'};
 const posting=(title:string,id:string)=>`<script type="application/ld+json">${JSON.stringify({'@type':'JobPosting',title,hiringOrganization:{name:'Fixture Company'},identifier:{value:id}})}</script>`;
 try{
  await page.setContent(posting(identity.title,'req-42'));
  const trusted=await verifyJobPageIdentity(page,identity,null);
  expect(trusted).toBe('req-42');
  await page.setContent(posting(title,'req-42'));
  expect(await verifyJobPageIdentity(page,identity,trusted)).toBe('req-42');
  await expect(verifyJobPageIdentity(page,identity,null)).rejects.toThrow('APPLICATION_DESTINATION_MISMATCH');
  await page.setContent(posting(identity.title,'req-99'));
  await expect(verifyJobPageIdentity(page,identity,trusted)).rejects.toThrow('APPLICATION_DESTINATION_MISMATCH');
 }finally{await page.close();}
});

it('uses an explicit visible requisition identifier with an abbreviated title',async()=>{
 const page=await browser.newPage();
 try{
  await page.setContent('<p>Fixture Company</p><div data-requisition-id="req-42">Engineer</div>');
  expect(await verifyJobPageIdentity(page,{company:'Fixture Company',title:'Senior Software Engineer'},'req-42')).toBe('req-42');
  await expect(verifyJobPageIdentity(page,{company:'Other Company',title:'Senior Software Engineer'},'req-42')).rejects.toThrow('APPLICATION_DESTINATION_IDENTITY_UNVERIFIED');
 }finally{await page.close();}
});

it('preserves visible exact-title evidence when posting metadata uses an abbreviated title',async()=>{
 const page=await browser.newPage();
 try {
  await page.setContent('<h1>Senior Software Engineer</h1><p>Fixture Company</p><script type="application/ld+json">{"@type":"JobPosting","title":"Engineer","hiringOrganization":{"name":"Fixture Company"}}</script>');
  expect(await verifyJobPageIdentity(page,{company:'Fixture Company',title:'Senior Software Engineer'},null)).toBeNull();
 } finally { await page.close(); }
});
