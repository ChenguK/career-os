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

  it("reuses native HTML observation, preparation, and upload without exposing submission",async()=>{
    const page=await browser.newPage();
    await page.setContent(`<form><label for="first_name">First name</label><input id="first_name" required>
      <label for="resume">Resume</label><input id="resume" name="resume" type="file" required>
      <button type="submit">Submit application</button></form>`);
    const adapter=new GreenhouseAdapter();
    // setContent retains about:blank, so identity uses a sanitized page-shaped fixture below.
    const identityPage={url:()=>"https://boards.greenhouse.io/acme/jobs/12345"} as Parameters<typeof adapter.inspectIdentity>[0];
    expect(await adapter.inspectIdentity(identityPage)).toMatchObject({externalRequisitionId:"12345",externalFormKey:"greenhouse:12345"});
    expect(declaredCapabilities(adapter)).toEqual(new Set(["OBSERVATION","FIELD_PREPARATION","SINGLE_FILE_UPLOAD"]));
    expect(adapter.capabilities.submission).toBeUndefined();
    await page.close();
  });
});
