import {afterAll,beforeAll,describe,expect,it} from "vitest";
import {chromium,type Browser} from "playwright";
import {GreenhouseAdapter} from "./GreenhouseAdapter.js";
import {declaredCapabilities} from "./AtsAdapter.js";

describe("Greenhouse adapter foundation",()=>{
  let browser:Browser;
  beforeAll(async()=>{browser=await chromium.launch();});
  afterAll(async()=>{await browser.close();});

  it("recognizes only supported public hosted job origins",()=>{
    const adapter=new GreenhouseAdapter();
    expect(adapter.canHandle(new URL("https://boards.greenhouse.io/acme/jobs/12345"))).toBe(true);
    expect(adapter.canHandle(new URL("https://job-boards.greenhouse.io/acme/jobs/12345"))).toBe(true);
    expect(adapter.canHandle(new URL("https://api.greenhouse.io/v1/jobs/12345"))).toBe(false);
    expect(adapter.canHandle(new URL("https://user:secret@boards.greenhouse.io/acme/jobs/12345"))).toBe(false);
  });

  it("reuses native HTML observation, preparation, and upload with explicit provider execution capabilities",async()=>{
    const page=await browser.newPage();
    await page.setContent(`<form><label for="first_name">First name</label><input id="first_name" required>
      <label for="resume">Resume</label><input id="resume" name="resume" type="file" required>
      <button type="submit">Submit application</button></form>`);
    const adapter=new GreenhouseAdapter();
    // setContent retains about:blank, so identity uses a sanitized page-shaped fixture below.
    const identityPage={url:()=>"https://boards.greenhouse.io/acme/jobs/12345"} as Parameters<typeof adapter.inspectIdentity>[0];
    expect(await adapter.inspectIdentity(identityPage)).toMatchObject({externalRequisitionId:"12345",externalFormKey:"greenhouse:12345"});
    expect(declaredCapabilities(adapter)).toEqual(new Set(["OBSERVATION","FIELD_PREPARATION","SINGLE_FILE_UPLOAD","MATERIAL_RETENTION_VERIFICATION","REQUIRED_STATE_VERIFICATION","HUMAN_CHALLENGE","HUMAN_ANSWER_CAPTURE","SUBMISSION"]));
    expect(adapter.capabilities.submission?.submissionSupported).toBe(true);
    await page.close();
  });
});

describe("Greenhouse application-form discovery",()=>{
  let browser:Browser;
  const fields=`<label for="first_name">First Name</label><input id="first_name" required>
    <label for="last_name">Last Name</label><input id="last_name" required>
    <label for="resume">Resume/CV</label><input type="file" id="resume" required>
    <button type="submit">Submit application</button>`;
  beforeAll(async()=>{browser=await chromium.launch();});
  afterAll(async()=>{await browser.close();});
  async function fixture(html:string){
    const page=await browser.newPage();
    // Every request is fulfilled locally; this never contacts Greenhouse.
    await page.route("**/*",route=>route.fulfill({contentType:"text/html",body:html}));
    await page.goto("https://job-boards.greenhouse.io/fixture/jobs/12345");
    return page;
  }
  it("observes the identified GET application below the fold without scrolling or clicking Apply",async()=>{
    const page=await fixture(`<div style="height:3000px">Job description</div><form id="application-form" method="get">${fields}</form>`);
    try{
      const adapter=new GreenhouseAdapter();
      await adapter.openApplicationForm(page);
      const observation=await adapter.collectObservation(page);
      expect(observation.questions.map(q=>q.externalQuestionId)).toEqual(["id:first_name","id:last_name"]);
      expect(observation.materialRequirements).toMatchObject([{externalFieldId:"id:resume",materialType:"RESUME",required:true}]);
      expect(await page.evaluate(()=>scrollY)).toBe(0);
      expect(await page.locator("#first_name").inputValue()).toBe("");
      expect(await page.locator("#resume").evaluate((e:HTMLInputElement)=>e.files?.length)).toBe(0);
      expect(adapter.capabilities.submission?.submissionSupported).toBe(true);
    }finally{await page.close();}
  },20000);
  it("captures posting context without applicant form values",async()=>{
    const text="Responsibilities: Build reliable frontend applications and collaborate with the engineering team. Qualifications: TypeScript and React experience.";
    const page=await fixture(`<h1>Software Engineer</h1><div class="job__description">${text}</div><form method="post">${fields}</form>`);
    try{
      await page.locator('#first_name').fill('PRIVATE APPLICANT VALUE');
      const adapter=new GreenhouseAdapter();
      expect((await adapter.collectObservation(page)).jobContext).toBeUndefined();
      const result=await adapter.collectObservation(page,undefined,{captureJobContext:true});
      expect(result.jobContext).toEqual({sourceUrl:page.url(),postingUrl:page.url(),title:'Software Engineer',text});
      expect(result.jobContext!.text).not.toContain('PRIVATE');
    }finally{await page.close();}
  });
  it.each(['missing','ambiguous','form-containing'])("does not capture %s description",async mode=>{
    const text='Responsibilities: Build reliable software. '.repeat(5);
    const description=mode==='missing'?'':mode==='ambiguous'?`<div id="content">${text}</div><div class="job__description">${text}</div>`:`<div id="content">${text}<input value="PRIVATE"></div>`;
    const page=await fixture(`<h1>Software Engineer</h1>${description}<form method="post">${fields}</form>`);
    try{expect((await new GreenhouseAdapter().collectObservation(page,undefined,{captureJobContext:true})).jobContext).toBeUndefined();}finally{await page.close();}
  });
  it("retains legacy native-form discovery",async()=>{
    const page=await fixture(`<form method="post">${fields}</form>`);
    try{expect((await new GreenhouseAdapter().collectObservation(page)).questions).toHaveLength(2);}finally{await page.close();}
  });
  it("excludes search and unidentified GET forms",async()=>{
    const page=await fixture(`<form id="application-form" role="search" method="get">${fields}</form>
      <form method="get"><input id="search"></form><form method="post"><input id="actual"></form>`);
    try{expect((await new GreenhouseAdapter().collectObservation(page)).questions.map(q=>q.externalQuestionId)).toEqual(["id:actual"]);}finally{await page.close();}
  });
  it("does not widen generic discovery to GET application forms",async()=>{
    const page=await fixture(`<form id="application-form" method="get">${fields}</form><form method="post"><input id="native"></form>`);
    try{
      const {GenericHtmlAdapter}=await import("./GenericHtmlAdapter.js");
      expect((await new GenericHtmlAdapter().collectObservation(page)).questions.map(q=>q.externalQuestionId)).toEqual(["id:native"]);
      await expect(new GreenhouseAdapter().openApplicationForm(page)).rejects.toThrow("APPLICATION_FORM_AMBIGUOUS");
    }finally{await page.close();}
  });
  it("preserves the unsupported custom-validation stop",async()=>{
    const page=await fixture(`<form id="application-form" method="get" novalidate>${fields}</form>`);
    try{await expect(new GreenhouseAdapter().openApplicationForm(page)).rejects.toThrow("CUSTOM_VALIDATION_UNSUPPORTED");}finally{await page.close();}
  });
  it("does not accept a GET form from its id alone",async()=>{
    const page=await fixture(`<form id="application-form" method="get"><input id="search"></form>`);
    try{await expect(new GreenhouseAdapter().openApplicationForm(page)).rejects.toThrow("APPLICATION_FORM_NOT_FOUND");}finally{await page.close();}
  },20000);
});
