import {createHash} from "node:crypto";
import { chromium, type Browser, type Page } from "playwright";
import { afterAll, beforeAll, describe, expect, it, vi } from "vitest";

import { AshbyAdapter, AshbyFormOpeningError } from "./AshbyAdapter.js";
import { buildAshbyExactIdentitySelector } from "./AshbyExactIdentitySelector.js";

describe("AshbyAdapter", () => {
  const adapter = new AshbyAdapter();
  let browser: Browser;
  beforeAll(async () => { browser = await chromium.launch(); });
  afterAll(async () => { await browser.close(); });

  async function fixture(html: string): Promise<Page> {
    const page = await browser.newPage();
    await page.route("https://jobs.ashbyhq.com/**", route => route.fulfill({
      status: 200, contentType: "text/html", body: html,
    }));
    await page.goto("https://jobs.ashbyhq.com/acme/job-123");
    return page;
  }

  it("uploads an exact cover-letter control through the production file capability", async () => {
    const page = await fixture(`<form data-ashby-application-form><fieldset data-state="empty">
      <input type="file" id="cover_letter" onchange="this.parentElement.dataset.state='uploaded'">
      </fieldset></form>`);
    const production = new AshbyAdapter({ uploadDiagnosticTimeoutMs: 500 });
    expect(await production.inspectFileControl(page, "cover_letter")).toBe("EMPTY");
    const upload = await production.prepareSingleFile(page, "cover_letter", {
      name: "Approved.pdf", mimeType: "application/pdf", buffer: Buffer.from("fixture") });
    expect(upload.result.interactionAttempted).toBe(true);
    expect(await production.verifyPreparedFileIdentity(page, "cover_letter", {
      filename: "Approved.pdf", bytes: 7, mime: "application/pdf" })).toBe(true);
    expect(await production.inspectFileControl(page, "cover_letter")).toBe("EXISTING_FILE_PRESENT");
    // The legacy résumé-only entry point remains restricted.
    expect(await production.inspectResumeUploadControl(page, "cover_letter")).toBe("MISSING");
    await page.close();
  });

  it("fails and stops subsequent fields when the employer rejects the filled text value", async () => {
    const page = await fixture(`<input id="answer" oninput="this.value=''">
      <input id="later" value="untouched">`);
    const base = { source: "APPLICANT_PROFILE" as const, sourceRecordId: 1,
      sourceVerifiedAt: "2026-08-18T10:00:00Z", canonicalKey: "name",
      answerType: "TEXT" as const, textValue: "Approved", booleanValue: null, numberValue: null };
    const results = await adapter.prepareFields(page, [
      { ...base, id: 1, externalId: "answer" }, { ...base, id: 2, externalId: "later" }]);
    expect(results.map(value => value.outcome)).toEqual(["FAILED", "SKIPPED"]);
    expect(await page.locator('#later').inputValue()).toBe("untouched");
    await page.close();
  });

  it("does not mistake selected file bytes for a completed or retained employer upload", async () => {
    const page = await fixture(`<fieldset data-state="uploading"><input type="file" id="cover_letter"><button type="button">Upload</button></fieldset>`);
    expect((await adapter.inspectMaterialRetention(page,"cover_letter")).outcome).toBe("INDETERMINATE");
    await page.locator('#cover_letter').setInputFiles({name:"Approved.pdf",mimeType:"application/pdf",buffer:Buffer.from("fixture")});
    expect((await adapter.inspectMaterialRetention(page,"cover_letter")).outcome).toBe("INDETERMINATE");
    await page.locator('fieldset').evaluate(node=>{node.removeAttribute('data-state');node.querySelector('button')?.remove();});
    expect((await adapter.inspectMaterialRetention(page,"cover_letter")).outcome).toBe("INDETERMINATE");
    await page.locator('fieldset').evaluate(node=>{node.dataset.state='uploaded';});
    expect((await adapter.inspectMaterialRetention(page,"cover_letter")).outcome).toBe("ATTACHED_VERIFIED");
    await page.locator('fieldset').evaluate(node=>{node.hidden=true;});
    expect((await adapter.inspectMaterialRetention(page,"cover_letter")).outcome).toBe("INDETERMINATE");
    await page.close();
  });

  it("recognizes a retained filename with a plain Change control after the file input was reset", async () => {
    const page = await fixture(`<fieldset><input type="file" id="cover_letter"><span>Approved.pdf</span><button type="button">Change</button></fieldset>`);
    expect((await adapter.inspectMaterialRetention(page, "cover_letter")).outcome).toBe("ATTACHED_VERIFIED");
    expect(await adapter.verifyPreparedFileIdentity(page, "cover_letter", {filename:"Approved.pdf",bytes:3,mime:"application/pdf"})).toBe(true);
    await page.close();
  });

  it("does not verify a hidden expected filename beside a different visible attachment", async () => {
    const page = await fixture(`<fieldset data-state="uploaded"><input type="file" id="cover_letter"><span hidden>Approved.pdf</span><span>Other.pdf</span><button type="button">Change</button></fieldset>`);
    expect(await adapter.verifyPreparedFileIdentity(page, "cover_letter", {filename:"Approved.pdf",bytes:3,mime:"application/pdf"})).toBe(false);
    await page.close();
  });

  it("refuses an attachment name shared by multiple file fields in one unassociated section", async () => {
    const page = await fixture(`<fieldset data-state="uploaded"><input type="file" id="cover_letter"><input type="file" id="resume"><span>Approved.pdf</span><button type="button">Change</button></fieldset>`);
    expect(await adapter.verifyPreparedFileIdentity(page, "cover_letter", {filename:"Approved.pdf",bytes:3,mime:"application/pdf"})).toBe(false);
    await page.close();
  });

  it("accepts a field-specific visible expected filename without requiring an Upload button", async () => {
    const page = await fixture(`<fieldset><input type="file" id="cover_letter"><span>Approved.pdf</span></fieldset>`);
    expect(await adapter.verifyPreparedFileIdentity(page, "cover_letter", {filename:"Approved.pdf",bytes:3,mime:"application/pdf"})).toBe(true);
    await page.close();
  });

  it("reuses an approved value without firing another employer input interaction",async()=>{
    const page=await fixture(`<input id="answer" value="Approved" oninput="document.body.dataset.changed='yes'">`);
    const results=await adapter.prepareFields(page,[{id:1,externalId:"answer",canonicalKey:"name",answerType:"TEXT",textValue:"Approved",booleanValue:null,numberValue:null,source:"APPLICANT_PROFILE",sourceRecordId:1,sourceVerifiedAt:"2026-10-28T10:00:00Z"}]);
    expect(results[0]?.outcome).toBe("PREPARED");expect(await page.locator('body').getAttribute('data-changed')).toBeNull();await page.close();
  });

  it.each([["uploading","UPLOAD_PENDING"],["failed","VISIBLE_FAILURE"],["empty","CLEARLY_ABSENT"]])("classifies browser attachment state %s",async(state,expected)=>{
    const page=await fixture(`<fieldset data-state="${state}"><input type="file" id="cover_letter"></fieldset>`);
    expect((await adapter.inspectMaterialRetention(page,"cover_letter")).attachmentState).toBe(expected);await page.close();
  });
  it("distinguishes different local documents sharing the same filename and byte count",async()=>{
    const page=await fixture(`<fieldset data-state="uploaded"><input type="file" id="cover_letter"><span>Same.pdf</span></fieldset>`);
    await page.locator('#cover_letter').setInputFiles({name:"Same.pdf",mimeType:"application/pdf",buffer:Buffer.from("BBB")});
    expect(await adapter.verifyPreparedFileIdentity(page,"cover_letter",{filename:"Same.pdf",bytes:3,mime:"application/pdf",sha256:createHash('sha256').update('AAA').digest('hex')})).toBe(false);
    expect(await adapter.verifyPreparedFileIdentity(page,"cover_letter",{filename:"Same.pdf",bytes:3,mime:"application/pdf",sha256:createHash('sha256').update('BBB').digest('hex')})).toBe(true);await page.close();
  });

  it("uses current filename-only attachment evidence for required and final checks without caching success",async()=>{
    const page=await fixture(`<form data-ashby-application-form><fieldset><input type="file" required id="cover_letter"><span>Approved.pdf</span></fieldset><div class="ashby-application-form-submit-button"><button type="button">Submit Application</button></div></form>`);
    expect(await adapter.verifyPreparedFileIdentity(page,"cover_letter",{filename:"Approved.pdf",bytes:3,mime:"application/pdf"})).toBe(true);
    expect((await adapter.inspectRequiredState(page,["cover_letter"],[])).controls[0]?.satisfied).toBe(true);
    expect(await adapter.inspectSubmissionControl(page,"ashby:public-applicant-submit")).toBe("READY");
    await page.locator('fieldset').evaluate(node=>node.dataset.state='failed');
    expect((await adapter.inspectRequiredState(page,["cover_letter"],[])).controls[0]?.satisfied).toBe(false);
    expect(await adapter.inspectSubmissionControl(page,"ashby:public-applicant-submit")).not.toBe("READY");await page.close();
  });

  it("does not confuse a visible filename with completion of a separate Upload document action",async()=>{
    const page=await fixture(`<fieldset><input type="file" id="cover_letter"><span>Approved.pdf</span><button type="button">Upload document</button></fieldset>`);
    expect(await adapter.verifyPreparedFileIdentity(page,"cover_letter",{filename:"Approved.pdf",bytes:3,mime:"application/pdf"})).toBe(false);await page.close();
  });

  it("does not classify a different visible filename as a clearly empty field",async()=>{
    const page=await fixture(`<fieldset><input type="file" id="cover_letter"><span>Other.pdf</span></fieldset>`);
    expect((await adapter.inspectMaterialRetention(page,"cover_letter","Approved.pdf")).outcome).toBe("INDETERMINATE");
    expect(await adapter.verifyPreparedFileIdentity(page,"cover_letter",{filename:"Approved.pdf",bytes:3,mime:"application/pdf"})).toBe(false);
    await page.locator('#cover_letter').setInputFiles({name:"Approved.pdf",mimeType:"application/pdf",buffer:Buffer.from("pdf")});await page.locator('fieldset').evaluate(node=>node.dataset.state='uploaded');
    expect(await adapter.verifyPreparedFileIdentity(page,"cover_letter",{filename:"Approved.pdf",bytes:3,mime:"application/pdf"})).toBe(false);await page.close();
  });

  it("owns CSS required markers by exact checkbox name for the four Turquoise questions",async()=>{
    const ids=["670a3ba1-90a9-4055-be41-c24e8e47e497","question_8004973006","question_8004974006","eb6310fc-9439-418a-bd78-75d4095d91c2"];
    const entries=ids.map((id,i)=>`<div class="ashby-application-form-field-entry"><label for="${id}" class="ashby-application-form-question-title cosmetic-${i}" data-needed="yes">Question ${i}</label><div><input name="${id}" type="checkbox"><button type="button">Yes</button><button type="button">No</button></div></div>`).join('');
    const page=await fixture(`<style>label[data-needed=yes]::after{content:'*'}</style><form data-ashby-application-form>${entries}<div class="ashby-application-form-field-entry"><label for="optional" class="ashby-application-form-question-title">Preferred name</label><input name="optional" id="optional"></div></form>`);
    const observed=await adapter.collectObservation(page);expect(observed.questions.filter(q=>q.required).map(q=>q.externalQuestionId)).toEqual(ids);expect(observed.questions.find(q=>q.externalQuestionId==='optional')?.required).toBe(false);expect(observed.questions.filter(q=>q.required).every(q=>q.answerType==='BOOLEAN')).toBe(true);
    await page.locator('.ashby-application-form-question-title').evaluateAll(labels=>labels.forEach(label=>{label.classList.add('new-build-hash');label.parentElement?.parentElement?.append(label.parentElement);}));
    expect((await adapter.collectObservation(page)).questions.filter(q=>q.required).map(q=>q.externalQuestionId).sort()).toEqual([...ids].sort());await page.close();
  });
  it("detects accessible required labels, explicit conflicts, and unavailable conditional controls",async()=>{
    const page=await fixture(`<form data-ashby-application-form><div data-field-id="name"><label for="name">Name<span aria-label="Required">*</span></label><input id="name" name="name"></div><div data-field-id="conditional" hidden><label for="conditional">Conditional</label><input id="conditional" name="conditional" required disabled></div></form>`);
    const q=(await adapter.collectObservation(page)).questions;expect(q.find(q=>q.externalQuestionId==='name')?.required).toBe(true);expect(q.find(q=>q.externalQuestionId==='conditional')?.availability).toBe('DISABLED');await page.locator('#name').evaluate(input=>input.setAttribute('aria-required','false'));await expect(adapter.collectObservation(page)).rejects.toMatchObject({code:'ASHBY_REQUIREDNESS_UNDETERMINED'});await page.close();
  });
  it("does not borrow a neighboring question's required marker",async()=>{
    const page=await fixture(`<form data-ashby-application-form><div class="ashby-application-form-field-entry"><label for="a">Required <span aria-label="Required">*</span></label><input id="a" name="a"></div><div class="ashby-application-form-field-entry"><label for="b">Optional</label><input id="b" name="b"></div></form>`);const q=(await adapter.collectObservation(page)).questions;expect(q.map(q=>q.required)).toEqual([true,false]);await page.close();
  });
  it("normalizes required and optional native groups without decorative-star false positives",async()=>{
    const field=(id:string,required:boolean,control:string)=>`<fieldset data-field-id="${id}" ${required?'aria-required="true"':''}><legend>${id}</legend>${control}</fieldset>`;
    const markup=[field('text-required',true,'<label for="tr">Text</label><input id="tr" name="tr">'),field('text-optional',false,'<label for="to">Optional <span>*</span></label><input id="to" name="to">'),field('radio-required',true,'<label for="rr">Choice</label><input id="rr" name="rr" type="radio" value="a">'),field('radio-optional',false,'<label for="ro">Choice</label><input id="ro" name="ro" type="radio" value="a">'),field('select-required',true,'<label for="sr">Select</label><select id="sr" name="sr"><option value="a">A</option></select>'),field('select-optional',false,'<label for="so">Select</label><select id="so" name="so"><option value="a">A</option></select>'),field('checkbox-required',true,'<label><input id="cr" name="cr" type="checkbox">Declaration</label>'),field('checkbox-optional',false,'<label><input id="co" name="co" type="checkbox">Optional declaration</label>'),field('accessible',false,'<label for="ar">Question<span style="position:absolute;clip:rect(0,0,0,0)">Required</span></label><input id="ar" name="ar">')].join('');
    const page=await fixture(`<form data-ashby-application-form><p>* explanation only *</p>${markup}</form>`);const q=(await adapter.collectObservation(page)).questions;expect(q.filter(q=>q.required).map(q=>q.externalQuestionId)).toEqual(['text-required','radio-required','select-required','checkbox-required','accessible']);expect(q.filter(q=>!q.required)).toHaveLength(4);await page.close();
  });
  it("verifies the exact selected cover-letter file as a material before final submission",async()=>{
    const page=await fixture(`<form data-ashby-application-form><fieldset data-state="uploaded"><label for="cover_letter">Cover letter</label><input id="cover_letter" name="cover_letter" type="file" required><button data-action="remove" type="button">Remove</button></fieldset><button type="submit">Submit Application</button></form>`);
    await page.locator('#cover_letter').setInputFiles({name:"Approved.pdf",mimeType:"application/pdf",buffer:Buffer.from("pdf")});
    expect((await adapter.inspectMaterialRetention(page,"cover_letter")).outcome).toBe("ATTACHED_VERIFIED");
    expect(await adapter.verifyPreparedFileIdentity(page,"cover_letter",{filename:"Approved.pdf",bytes:3,mime:"application/pdf"})).toBe(true);
    expect(await adapter.verifyPreparedFileIdentity(page,"cover_letter",{filename:"Other.pdf",bytes:3,mime:"application/pdf"})).toBe(false);
    const required=await adapter.inspectRequiredState(page,["cover_letter"],[]);expect(required.controls[0]).toMatchObject({externalId:"cover_letter",kind:"MATERIAL",satisfied:true});
    await page.close();
  });
  it("refuses final file identity when a different-size replacement is present",async()=>{
    const page=await fixture(`<form data-ashby-application-form><fieldset data-state="uploaded"><input id="_systemfield_resume" type="file"><button data-action="remove">Remove</button></fieldset></form>`);
    await page.locator('#_systemfield_resume').setInputFiles({name:"Approved.pdf",mimeType:"application/pdf",buffer:Buffer.from("different bytes")});
    expect(await adapter.verifyPreparedFileIdentity(page,"_systemfield_resume",{filename:"Approved.pdf",bytes:3,mime:"application/pdf"})).toBe(false);await page.close();
  });
  it("detects only public Ashby job URLs", () => {
    expect(adapter.canHandle(new URL("https://jobs.ashbyhq.com/acme/job-123")))
      .toBe(true);
    expect(adapter.canHandle(new URL("http://jobs.ashbyhq.com/acme/job-123")))
      .toBe(false);
    expect(adapter.canHandle(new URL("https://example.com/acme/job-123")))
      .toBe(false);
    expect(adapter.canHandle(new URL("https://user:secret@jobs.ashbyhq.com/acme/job-123")))
      .toBe(false);
  });

  it.each([
    ["posting", "https://jobs.ashbyhq.com/simpleclosure/requisition-123#application",
      "https://jobs.ashbyhq.com/simpleclosure/requisition-123"],
    ["application", "https://jobs.ashbyhq.com/simpleclosure/requisition-123/application",
      "https://jobs.ashbyhq.com/simpleclosure/requisition-123/application"],
    ["application trailing slash", "https://jobs.ashbyhq.com/simpleclosure/requisition-123/application/",
      "https://jobs.ashbyhq.com/simpleclosure/requisition-123/application/"],
  ])("inspects deterministic Ashby identity for the %s route", async (_kind, input, normalized) => {
    const page = { url: () => input } as unknown as Page;
    await expect(adapter.inspectIdentity(page)).resolves.toEqual({
      normalizedFormUrl: normalized,
      externalRequisitionId: "requisition-123",
      externalFormKey: "ashby:simpleclosure:requisition-123",
    });
  });

  it.each([
    "https://jobs.ashbyhq.com/simpleclosure",
    "https://jobs.ashbyhq.com/simpleclosure/requisition-123/unexpected",
    "https://jobs.ashbyhq.com/simpleclosure/requisition-123/application/extra",
  ])("rejects unsupported Ashby identity route %s", async (url) => {
    const page = { url: () => url } as unknown as Page;
    await expect(adapter.inspectIdentity(page)).rejects.toThrow(
      "Ashby adapter cannot identify this application route",
    );
  });

  it("collects stable ordered questions, required metadata, and structured options", async () => {
    const page = await fixture(`<form data-ashby-application-form>
      <div data-field-id="email" data-required="true"><label>Email address</label><input name="email" type="email" required></div>
      <div data-question-id="experience"><label>Years of experience</label><input name="experience" type="number"></div>
      <fieldset data-field-id="location"><legend>Preferred location</legend><select name="location" required>
        <option value="">Choose</option><option data-option-id="ny" value="new-york">New York</option><option value="remote">Remote</option>
      </select></fieldset>
      <fieldset data-field-id="work"><legend>Work arrangements</legend>
        <label for="remote">Remote</label><input id="remote" data-option-id="remote-id" name="work" type="checkbox" value="remote">
        <label for="hybrid">Hybrid</label><input id="hybrid" name="work" type="checkbox" value="hybrid">
      </fieldset>
      <div data-field-id="why"><label>Why this role?</label><textarea name="why"></textarea></div>
      <button type="submit">Submit Application</button>
    </form>`);
    const questions = (await adapter.collectObservation(page)).questions;
    expect(questions.map(question => [question.externalQuestionId, question.answerType,
      question.required])).toEqual([
      ["email", "TEXT", true], ["experience", "NUMBER", false],
      ["location", "SINGLE_SELECT", true], ["work", "MULTI_SELECT", false],
      ["why", "TEXT", false],
    ]);
    expect(questions[2]?.options).toEqual([
      { externalOptionId: "ny", value: "new-york", label: "New York", displayOrder: 0 },
      { externalOptionId: "remote", value: "remote", label: "Remote", displayOrder: 1 },
    ]);
    expect(questions[3]?.options.map(option => option.label)).toEqual(["Remote", "Hybrid"]);
    await page.close();
  });

  it("opens the form using only the exact Ashby apply control", async () => {
    const page = await fixture(`<button type="button" onclick="document.querySelector('form').hidden=false">Apply for this Job</button>
      <form data-ashby-application-form hidden><div data-field-id="name"><label>Name</label><input name="name"></div>
      <button type="submit" onclick="window.submitClicks=(window.submitClicks||0)+1">Submit Application</button></form>`);
    await adapter.openApplicationForm(page);
    expect(await page.locator("form").isVisible()).toBe(true);
    expect(await page.evaluate(() => (window as typeof window & { submitClicks?: number }).submitClicks ?? 0)).toBe(0);
    await page.close();
  });

  it.each([
    ["link", `<a href="#application" onclick="document.querySelector('form').hidden=false">Apply for this Job</a>`],
    ["button", `<button type="button" onclick="document.querySelector('form').hidden=false">Apply for this Job</button>`],
  ])("waits for a delayed exact Apply %s before collecting questions", async (_kind, control) => {
    const page = await fixture(`<div id="entry"></div><form data-ashby-application-form hidden>
      <div data-field-id="email"><label>Email</label><input name="email"></div>
      <button type="submit" onclick="window.submitClicks=(window.submitClicks||0)+1">Submit Application</button></form>
      <script>setTimeout(() => document.querySelector('#entry').innerHTML=${JSON.stringify(control)}, 30)</script>`);
    await adapter.openApplicationForm(page);
    expect((await adapter.collectObservation(page)).questions.map(question => question.externalQuestionId))
      .toEqual(["email"]);
    expect(await page.evaluate(() => (window as typeof window & { submitClicks?: number }).submitClicks ?? 0)).toBe(0);
    await page.close();
  });

  it("deterministically prefers the exact link when both Apply controls appear", async () => {
    const page = await fixture(`<a href="#application" onclick="window.linkClicks=(window.linkClicks||0)+1;document.querySelector('form').hidden=false">Apply for this Job</a>
      <button type="button" onclick="window.buttonClicks=(window.buttonClicks||0)+1;document.querySelector('form').hidden=false">Apply for this Job</button>
      <form data-ashby-application-form hidden><div data-field-id="name"><label>Name</label><input name="name"></div></form>`);
    await adapter.openApplicationForm(page);
    expect(await page.evaluate(() => ({
      link: (window as typeof window & { linkClicks?: number }).linkClicks ?? 0,
      button: (window as typeof window & { buttonClicks?: number }).buttonClicks ?? 0,
    }))).toEqual({ link: 1, button: 0 });
    await page.close();
  });

  it("waits for the application form to hydrate after Apply", async () => {
    const page = await fixture(`<button type="button" onclick="setTimeout(() => document.querySelector('form').hidden=false, 30)">Apply for this Job</button>
      <form data-ashby-application-form hidden><div data-field-id="name"><label>Name</label><input name="name"></div></form>`);
    await adapter.openApplicationForm(page);
    expect(await page.locator("form").isVisible()).toBe(true);
    await page.close();
  });

  it("fails safely within a bounded timeout when no supported entry appears", async () => {
    const shortTimeoutAdapter = new AshbyAdapter({ hydrationTimeoutMs: 25, formOpenTimeoutMs: 25 });
    const page = await fixture(`<button type="submit" onclick="window.submitClicks=(window.submitClicks||0)+1">Submit Application</button>`);
    const startedAt = Date.now();
    const failure = await shortTimeoutAdapter.openApplicationForm(page).catch(error => error);
    expect(failure).toBeInstanceOf(AshbyFormOpeningError);
    expect(failure).toMatchObject({ code: "ASHBY_FORM_ENTRY_NOT_FOUND",
      safeUserMessage: "The Ashby application form could not be opened." });
    expect(Date.now() - startedAt).toBeLessThan(1_000);
    expect(await page.evaluate(() => (window as typeof window & { submitClicks?: number }).submitClicks ?? 0)).toBe(0);
    await page.close();
  });

  it("leaves an already visible form read-only", async () => {
    const page = await fixture(`<form data-ashby-application-form><div data-field-id="name"><label>Name</label><input name="name"></div>
      <button type="submit" onclick="window.submitClicks=(window.submitClicks||0)+1">Submit Application</button></form>`);
    await adapter.openApplicationForm(page);
    expect(await page.evaluate(() => (window as typeof window & { submitClicks?: number }).submitClicks ?? 0)).toBe(0);
    await page.close();
  });

  it("recognizes the production non-form root and separates material requirements", async () => {
    const page = await fixture(`<div id="form" role="tabpanel">
      <div class="ashby-job-posting-right-pane"><div><div class="ashby-application-form-container">
      <label for="_systemfield_name">Name</label><input id="_systemfield_name" name="_systemfield_name" required>
      <label for="_systemfield_email">Email</label><input id="_systemfield_email" name="_systemfield_email" type="email" required>
      <label for="_systemfield_resume">Resume</label><input id="_systemfield_resume" type="file" required accept=".pdf,.doc,.docx">
      <label for="portfolio_file">Portfolio attachment</label><input id="portfolio_file" type="file">
      <label for="candidate_cover_letter">Cover Letter</label><input id="candidate_cover_letter" type="file" accept=".docx">
      <label for="custom-id">Experience</label><input id="custom-id" required>
      <div class="ashby-application-form-field-entry"><label>Are you legally authorized to work in the United States?</label>
        <div><input type="checkbox" tabindex="-1" name="work-auth"><button onclick="window.yesClicks=(window.yesClicks||0)+1">Yes</button><button onclick="window.noClicks=(window.noClicks||0)+1">No</button></div>
      </div>
      <div class="ashby-application-form-field-entry"><label>Will you require visa sponsorship now or in the future?</label>
        <div><input type="checkbox" tabindex="-1" name="sponsorship"><button onclick="window.yesClicks=(window.yesClicks||0)+1">Yes</button><button onclick="window.noClicks=(window.noClicks||0)+1">No</button></div>
      </div>
      <div class="ashby-application-form-field-entry"><label>Are you located in the New York City area and willing to go into the office 2 days a week?</label>
        <div><input type="checkbox" tabindex="-1" name="nyc-office"><button onclick="window.yesClicks=(window.yesClicks||0)+1">Yes</button><button onclick="window.noClicks=(window.noClicks||0)+1">No</button></div>
      </div>
      <fieldset><legend>Work modes</legend>
        <label for="remote">Remote</label><input id="remote" name="work_modes" type="checkbox" value="remote">
        <label for="hybrid">Hybrid</label><input id="hybrid" name="work_modes" type="checkbox" value="hybrid">
      </fieldset>
      <fieldset><legend>Authorized?</legend>
        <label for="yes">Yes</label><input id="yes" name="authorized" type="radio" value="yes">
        <label for="no">No</label><input id="no" name="authorized" type="radio" value="no">
      </fieldset>
      <textarea name="g-recaptcha-response"></textarea>
      <button type="submit" onclick="window.submitClicks=(window.submitClicks||0)+1">Submit Application</button>
      </div></div></div>
    </div>`);
    expect(await page.locator("form, main").count()).toBe(0);
    await adapter.openApplicationForm(page);
    const observation = await adapter.collectObservation(page);
    expect(observation.questions.map(question => [question.externalQuestionId,
      question.answerType, question.required])).toEqual([
      ["_systemfield_name", "TEXT", true],
      ["_systemfield_email", "TEXT", true],
      ["custom-id", "TEXT", true],
      ["work-auth", "BOOLEAN", false],
      ["sponsorship", "BOOLEAN", false],
      ["nyc-office", "BOOLEAN", false],
      ["work_modes", "MULTI_SELECT", false],
      ["authorized", "SINGLE_SELECT", false],
    ]);
    expect(observation.questions.slice(3, 6).map(question => question.options.map(option => option.label)))
      .toEqual([["Yes", "No"], ["Yes", "No"], ["Yes", "No"]]);
    expect(observation.questions[6]?.options.map(option => [option.value, option.label]))
      .toEqual([["remote", "Remote"], ["hybrid", "Hybrid"]]);
    expect(observation.questions[7]?.options.map(option => [option.value, option.label]))
      .toEqual([["yes", "Yes"], ["no", "No"]]);
    expect(observation.materialRequirements).toEqual([
      { externalFieldId: "_systemfield_resume", materialType: "RESUME", label: "Resume",
        required: true, acceptTypes: ".pdf,.doc,.docx", displayOrder: 0,
        pageKey: "application" },
      { externalFieldId: "portfolio_file", materialType: "OTHER",
        label: "Portfolio attachment", required: false, acceptTypes: null,
        displayOrder: 1, pageKey: "application" },
      { externalFieldId: "candidate_cover_letter", materialType: "COVER_LETTER",
        label: "Cover Letter", required: false, acceptTypes: ".docx",
        displayOrder: 2, pageKey: "application" },
    ]);
    expect(observation.questions.some(question => question.externalQuestionId.includes("recaptcha")))
      .toBe(false);
    expect(await page.evaluate(() => ({
      yes: (window as typeof window & { yesClicks?: number }).yesClicks ?? 0,
      no: (window as typeof window & { noClicks?: number }).noClicks ?? 0,
      submit: (window as typeof window & { submitClicks?: number }).submitClicks ?? 0,
      checked: Array.from(document.querySelectorAll<HTMLInputElement>(
        ".ashby-application-form-field-entry input[type=checkbox]",
      )).some(input => input.checked),
    }))).toEqual({ yes: 0, no: 0, submit: 0, checked: false });
    await page.close();
  });

  it("uses supported structural metadata for a required custom Yes/No widget", async () => {
    const page = await fixture(`<form>
      <div class="ashby-application-form-field-entry" aria-required="true"><label>Can you travel?</label>
        <div><input type="checkbox" tabindex="-1" name="travel"><button>Yes</button><button>No</button></div>
      </div>
    </form>`);
    const observation = await adapter.collectObservation(page);
    expect(observation.questions).toEqual([{
      externalQuestionId: "travel", questionText: "Can you travel?", answerType: "BOOLEAN",
      fieldEvidence:{constraints:{observed:true,pattern:null,min:null,max:null,inputMode:null,validationMessage:null,customError:false},placeholder:null,instructions:null,interactionKind:"PLAIN",accessibleLabel:"Can you travel?",inputName:"travel",inputId:null,inputType:"checkbox",autocomplete:null,scopeLabel:null},
      required: true, pageKey: "application", displayOrder: 0,
      options: [
        { externalOptionId: "true", value: "Yes", label: "Yes", displayOrder: 0 },
        { externalOptionId: "false", value: "No", label: "No", displayOrder: 1 },
      ],
    }]);
    await page.close();
  });

  it("uses exact labels for grouped radios without native value attributes", async () => {
    const page = await fixture(`<form data-ashby-application-form>
      <fieldset><legend>Are you authorized?</legend>
        <label for="authorized-yes">Yes</label><input id="authorized-yes" data-option-id="provider-yes" name="authorized" type="radio">
        <label for="authorized-no">No</label><input id="authorized-no" name="authorized" type="radio">
      </fieldset>
      <button type="submit" onclick="window.submitClicks=(window.submitClicks||0)+1">Submit Application</button>
    </form>`);
    expect(await page.locator('input[type="radio"]').evaluateAll(inputs =>
      inputs.map(input => ({ attribute: input.getAttribute("value"), property: (input as HTMLInputElement).value }))))
      .toEqual([{ attribute: null, property: "on" }, { attribute: null, property: "on" }]);

    const observation = await adapter.collectObservation(page);

    expect(observation.questions).toEqual([{
      externalQuestionId: "authorized", questionText: "Are you authorized?",
      fieldEvidence:{constraints:{observed:true,pattern:null,min:null,max:null,inputMode:null,validationMessage:null,customError:false},placeholder:null,instructions:null,interactionKind:"PLAIN",accessibleLabel:"Are you authorized?",inputName:"authorized",inputId:"authorized-yes",inputType:"radio",autocomplete:null,scopeLabel:"Are you authorized?"},
      answerType: "SINGLE_SELECT", required: false, pageKey: "application", displayOrder: 0,
      options: [
        { externalOptionId: "provider-yes", value: "Yes", label: "Yes", displayOrder: 0 },
        { externalOptionId: "authorized-no", value: "No", label: "No", displayOrder: 1 },
      ],
    }]);
    expect(await page.locator('input[type="radio"]:checked').count()).toBe(0);
    expect(await page.evaluate(() => (window as typeof window & { submitClicks?: number }).submitClicks ?? 0)).toBe(0);
    await page.close();
  });

  it("preserves order and exact labels for a three-option radio group without values", async () => {
    const page = await fixture(`<form data-ashby-application-form>
      <fieldset><legend>Response</legend>
        <label for="response-yes">Yes</label><input id="response-yes" name="response" type="radio">
        <label for="response-no">No</label><input id="response-no" name="response" type="radio">
        <label for="response-private">Prefer not to answer</label><input id="response-private" name="response" type="radio">
      </fieldset>
    </form>`);
    const question = (await adapter.collectObservation(page)).questions[0];
    expect([question?.externalQuestionId, question?.answerType]).toEqual(["response", "SINGLE_SELECT"]);
    expect(question?.options.map(option => [option.value, option.label])).toEqual([
      ["Yes", "Yes"], ["No", "No"], ["Prefer not to answer", "Prefer not to answer"],
    ]);
    expect(await page.locator('input[type="radio"]:checked').count()).toBe(0);
    await page.close();
  });

  it("fails safely for duplicate label-derived radio values", async () => {
    const page = await fixture(`<form data-ashby-application-form>
      <fieldset><legend>Response</legend>
        <label for="first">Yes</label><input id="first" name="response" type="radio">
        <label for="second">Yes</label><input id="second" name="response" type="radio">
      </fieldset>
    </form>`);
    await expect(adapter.collectObservation(page)).rejects.toMatchObject({
      code: "ASHBY_UNSUPPORTED_LAYOUT",
      safeUserMessage: "The application form was opened, but CareerOS could not interpret one or more question layouts.",
    });
    expect(await page.locator('input[type="radio"]:checked').count()).toBe(0);
    await page.close();
  });

  it.each([
    ["checkbox", "MULTI_SELECT"],
    ["radio", "SINGLE_SELECT"],
  ] as const)("keeps distinct provider control identities when %s values both default to on",
    async (type, answerType) => {
      const page = await fixture(`<form data-ashby-application-form><fieldset data-field-id="choice">
        <legend>Sanitized choices</legend>
        <label for="choice-a">First</label><input id="choice-a" name="choice-a" type="${type}" value="on">
        <label for="choice-b">Second</label><input id="choice-b" name="choice-b" type="${type}" value="on">
      </fieldset></form>`);
      const [question] = (await adapter.collectObservation(page)).questions;
      expect(question?.answerType).toBe(answerType);
      expect(question?.options.map(option => [option.externalOptionId, option.value]))
        .toEqual([["choice-a", "on"], ["choice-b", "on"]]);
      await page.close();
    });

  it("fails safely when a missing-value radio has no deterministic label", async () => {
    const page = await fixture(`<form data-ashby-application-form>
      <fieldset><legend>Response</legend><input id="unlabelled" name="response" type="radio"></fieldset>
    </form>`);
    await expect(adapter.collectObservation(page)).rejects.toMatchObject({
      code: "ASHBY_UNSUPPORTED_LAYOUT",
      safeUserMessage: "The application form was opened, but CareerOS could not interpret one or more question layouts.",
    });
    expect(await page.locator('input[type="radio"]:checked').count()).toBe(0);
    await page.close();
  });

  it("keeps standalone and grouped checkbox semantics unchanged", async () => {
    const page = await fixture(`<form data-ashby-application-form>
      <label for="terms">Accept terms</label><input id="terms" name="terms" type="checkbox">
      <fieldset><legend>Work modes</legend>
        <label for="onsite">Onsite</label><input id="onsite" name="modes" type="checkbox" value="onsite">
        <label for="hybrid-mode">Hybrid</label><input id="hybrid-mode" name="modes" type="checkbox" value="hybrid">
      </fieldset>
    </form>`);
    const questions = (await adapter.collectObservation(page)).questions;
    expect(questions.map(question => [question.externalQuestionId, question.answerType]))
      .toEqual([["terms", "BOOLEAN"], ["modes", "MULTI_SELECT"]]);
    expect(questions[0]?.options).toEqual([]);
    expect(questions[1]?.options.map(option => option.value)).toEqual(["onsite", "hybrid"]);
    expect(await page.locator('input[type="checkbox"]:checked').count()).toBe(0);
    await page.close();
  });

  it("fails safely when a custom Yes/No widget lacks its direct question label", async () => {
    const page = await fixture(`<form>
      <div class="ashby-application-form-field-entry"><span>Can you travel?</span>
        <div><input type="checkbox" tabindex="-1" name="travel"><button>Yes</button><button>No</button></div>
      </div>
    </form>`);
    await expect(adapter.collectObservation(page)).rejects.toMatchObject({
      code: "ASHBY_UNSUPPORTED_LAYOUT",
      safeUserMessage: "The application form was opened, but CareerOS could not interpret one or more question layouts.",
    });
    await page.close();
  });

  it.each([
    ["name", `<input id="_systemfield_email" name="_systemfield_email" type="email">`],
    ["email", `<input id="_systemfield_name" name="_systemfield_name">`],
  ])("rejects the production container when the %s anchor is missing", async (_anchor, fields) => {
    const shortTimeoutAdapter = new AshbyAdapter({ hydrationTimeoutMs: 25, formOpenTimeoutMs: 25 });
    const page = await fixture(`<div id="form" role="tabpanel">
      <div class="ashby-application-form-container">${fields}</div>
    </div>`);
    await expect(shortTimeoutAdapter.openApplicationForm(page)).rejects.toMatchObject({
      code: "ASHBY_FORM_ENTRY_NOT_FOUND",
    });
    await page.close();
  });

  it("rejects an application-form-container outside the exact tabpanel context", async () => {
    const shortTimeoutAdapter = new AshbyAdapter({ hydrationTimeoutMs: 25, formOpenTimeoutMs: 25 });
    const page = await fixture(`<div class="ashby-application-form-container">
      <input id="_systemfield_name" name="_systemfield_name">
      <input id="_systemfield_email" name="_systemfield_email" type="email">
    </div>`);
    await expect(shortTimeoutAdapter.openApplicationForm(page)).rejects.toMatchObject({
      code: "ASHBY_FORM_ENTRY_NOT_FOUND",
    });
    await page.close();
  });

  it("uses only the prioritized legacy root when both supported roots exist", async () => {
    const page = await fixture(`<form data-ashby-application-form>
      <label for="legacy">Legacy</label><input id="legacy" name="legacy">
    </form>
    <div id="form" role="tabpanel"><div class="ashby-application-form-container">
      <label for="_systemfield_name">Name</label><input id="_systemfield_name" name="_systemfield_name">
      <label for="_systemfield_email">Email</label><input id="_systemfield_email" name="_systemfield_email">
      <label for="production">Production</label><input id="production" name="production">
    </div></div>`);
    await adapter.openApplicationForm(page);
    expect((await adapter.collectObservation(page)).questions.map(question => question.externalQuestionId))
      .toEqual(["legacy"]);
    await page.close();
  });

  it("fails safely when no supported application root exists", async () => {
    const page = await fixture(`<main><label for="other">Other</label><input id="other"></main>`);
    await expect(adapter.collectObservation(page)).rejects.toMatchObject({
      code: "ASHBY_APPLICATION_ROOT_NOT_FOUND",
      safeUserMessage: "The Ashby application form could not be opened.",
    });
    await page.close();
  });

  it("rejects missing stable question identities without using label text", async () => {
    const missing = await fixture(`<form><div class="ashby-application-form-field"><label>Name</label><input></div></form>`);
    await expect(adapter.collectObservation(missing)).rejects.toMatchObject({
      code: "ASHBY_STABLE_FIELD_ID_MISSING",
    });
    await missing.close();
  });

  it.each([
    ["optional", false],
    ["required", true],
  ])("observes a provider-identified %s Ashby searchable select", async (_kind, required) => {
    const page = await fixture(`<form data-ashby-application-form>
      <div class="ashby-application-form-field-entry"><div
        data-field-path="custom_location" data-field-entry-id="entry-location"
        ${required ? 'aria-required="true"' : ""}>
        <label>Sanitized question</label><div class="ashby-application-form-input-autocomplete">
          <input type="text" role="combobox" aria-autocomplete="list"
            aria-haspopup="listbox" aria-expanded="false">
        </div>
      </div></div>
    </form>`);
    const observation = await adapter.collectObservation(page);
    expect(observation.questions).toEqual([{
      externalQuestionId: "custom_location", questionText: "Sanitized question",
      fieldEvidence:{constraints:{observed:true,pattern:null,min:null,max:null,inputMode:null,validationMessage:null,customError:false},placeholder:null,instructions:null,interactionKind:"AUTOCOMPLETE",accessibleLabel:"Sanitized question",inputName:null,inputId:null,inputType:"text",autocomplete:null,scopeLabel:null},
      answerType: "SINGLE_SELECT", required, pageKey: "application",
      displayOrder: 0, options: [],
    }]);
    await page.close();
  });

  it("observes a searchable select when the provider owner is the field entry", async () => {
    const page = await fixture(`<form data-ashby-application-form>
      <div class="ashby-application-form-field-entry" data-field-path="owner_is_entry"
        data-field-entry-id="entry-owner" aria-required="true">
        <label>Sanitized question</label><input type="text" role="combobox"
          aria-autocomplete="list" aria-haspopup="listbox">
      </div>
    </form>`);
    expect((await adapter.collectObservation(page)).questions).toEqual([{
      externalQuestionId: "owner_is_entry", questionText: "Sanitized question",
      fieldEvidence:{constraints:{observed:true,pattern:null,min:null,max:null,inputMode:null,validationMessage:null,customError:false},placeholder:null,instructions:null,interactionKind:"AUTOCOMPLETE",accessibleLabel:"Sanitized question",inputName:null,inputId:null,inputType:"text",autocomplete:null,scopeLabel:null},
      answerType: "SINGLE_SELECT", required: true, pageKey: "application",
      displayOrder: 0, options: [],
    }]);
    await page.close();
  });

  it("observes a searchable select when the provider owner contains the field entry", async () => {
    const page = await fixture(`<form data-ashby-application-form>
      <div data-field-path="owner_contains_entry" data-field-entry-id="entry-owner">
        <div class="ashby-application-form-field-entry"><label>Sanitized question</label>
          <div class="ashby-application-form-input-autocomplete"><input type="text" role="combobox"
            aria-autocomplete="list" aria-haspopup="listbox"></div>
        </div>
      </div>
    </form>`);
    const [question] = (await adapter.collectObservation(page)).questions;
    expect([question?.externalQuestionId, question?.answerType])
      .toEqual(["owner_contains_entry", "SINGLE_SELECT"]);
    await page.close();
  });

  it("observes a provider-owned searchable select whose fieldset has no field-entry wrapper", async () => {
    const page = await fixture(`<form data-ashby-application-form>
      <div data-field-path="provider_select" data-field-entry-id="entry-select">
        <fieldset><label>Sanitized question</label>
          <div class="ashby-application-form-input-autocomplete">
            <input type="text" role="combobox" aria-autocomplete="list"
              aria-haspopup="listbox" aria-expanded="false">
          </div>
        </fieldset>
      </div>
    </form>`);
    expect((await adapter.collectObservation(page)).questions).toEqual([{
      externalQuestionId: "provider_select", questionText: "Sanitized question",
      fieldEvidence:{constraints:{observed:true,pattern:null,min:null,max:null,inputMode:null,validationMessage:null,customError:false},placeholder:null,instructions:null,interactionKind:"AUTOCOMPLETE",accessibleLabel:"Sanitized question",inputName:null,inputId:null,inputType:"text",autocomplete:null,scopeLabel:null},
      answerType: "SINGLE_SELECT", required: false, pageKey: "application",
      displayOrder: 0, options: [],
    }]);
    await page.close();
  });

  it("distinguishes multiple provider-owned searchable fieldsets without field-entry wrappers", async () => {
    const page = await fixture(`<form data-ashby-application-form>
      <div data-field-path="first_select" data-field-entry-id="entry-1"><fieldset>
        <label>Same sanitized wording</label><div class="ashby-application-form-input-autocomplete">
          <input type="text" role="combobox" aria-autocomplete="list" aria-haspopup="listbox">
        </div></fieldset></div>
      <div data-field-path="second_select" data-field-entry-id="entry-2"><fieldset>
        <label>Same sanitized wording</label><div class="ashby-application-form-input-autocomplete">
          <input type="text" role="combobox" aria-autocomplete="list" aria-haspopup="listbox">
        </div></fieldset></div>
    </form>`);
    expect((await adapter.collectObservation(page)).questions.map(question => question.externalQuestionId))
      .toEqual(["first_select", "second_select"]);
    await page.close();
  });

  it("rejects a provider owner without a field-entry wrapper when it spans multiple editable controls", async () => {
    const page = await fixture(`<form data-ashby-application-form>
      <div data-field-path="ambiguous_select" data-field-entry-id="entry-select"><fieldset>
        <label>Sanitized question</label><div class="ashby-application-form-input-autocomplete">
          <input type="text" role="combobox" aria-autocomplete="list" aria-haspopup="listbox">
        </div><input name="second-control">
      </fieldset></div>
    </form>`);
    await expect(adapter.collectObservation(page)).rejects.toMatchObject({
      code: "ASHBY_SEARCHABLE_SELECT_IDENTITY_MISSING",
    });
    await page.close();
  });

  it("distinguishes multiple searchable selects by provider field path, not wording or order", async () => {
    const page = await fixture(`<form data-ashby-application-form>
      <div class="ashby-application-form-field-entry"><div data-field-path="first_path" data-field-entry-id="entry-1">
        <label>Same sanitized wording</label><input type="text" role="combobox" aria-autocomplete="list" aria-haspopup="listbox">
      </div></div>
      <div class="ashby-application-form-field-entry"><div data-field-path="second_path" data-field-entry-id="entry-2">
        <label>Same sanitized wording</label><input type="text" role="combobox" aria-autocomplete="list" aria-haspopup="listbox">
      </div></div>
    </form>`);
    expect((await adapter.collectObservation(page)).questions.map(question =>
      question.externalQuestionId)).toEqual(["first_path", "second_path"]);
    await page.close();
  });

  it("fails specifically when an Ashby searchable select has no provider field owner", async () => {
    const page = await fixture(`<form data-ashby-application-form>
      <div class="ashby-application-form-field-entry"><label>Sanitized question</label>
        <input type="text" role="combobox" aria-autocomplete="list" aria-haspopup="listbox">
      </div>
    </form>`);
    await expect(adapter.collectObservation(page)).rejects.toMatchObject({
      code: "ASHBY_SEARCHABLE_SELECT_IDENTITY_MISSING",
    });
    await page.close();
  });

  it("fails specifically when an Ashby searchable-select field path is blank", async () => {
    const page = await fixture(`<form data-ashby-application-form>
      <div class="ashby-application-form-field-entry"><div data-field-path="  " data-field-entry-id="entry-location">
        <label>Sanitized question</label><input type="text" role="combobox"
          aria-autocomplete="list" aria-haspopup="listbox">
      </div></div>
    </form>`);
    await expect(adapter.collectObservation(page)).rejects.toMatchObject({
      code: "ASHBY_SEARCHABLE_SELECT_IDENTITY_MISSING",
    });
    await page.close();
  });

  it("fails when a searchable-select field path is duplicated elsewhere in the application root", async () => {
    const page = await fixture(`<form data-ashby-application-form>
      <div class="ashby-application-form-field-entry"><div data-field-path="shared_path" data-field-entry-id="entry-location">
        <label>Sanitized question</label><input type="text" role="combobox"
          aria-autocomplete="list" aria-haspopup="listbox">
      </div></div>
      <div class="ashby-application-form-field-entry"><div data-field-path="shared_path"
        data-field-entry-id="entry-other"><label>Other sanitized question</label>
        <input id="other-control"></div></div>
    </form>`);
    await expect(adapter.collectObservation(page)).rejects.toMatchObject({
      code: "ASHBY_SEARCHABLE_SELECT_IDENTITY_AMBIGUOUS",
    });
    await page.close();
  });

  it("fails specifically when nested Ashby field owners make searchable identity ambiguous", async () => {
    const page = await fixture(`<form data-ashby-application-form>
      <div class="ashby-application-form-field-entry"><div data-field-path="outer" data-field-entry-id="entry-outer">
        <div data-field-path="inner" data-field-entry-id="entry-inner"><label>Sanitized question</label>
          <input type="text" role="combobox" aria-autocomplete="list" aria-haspopup="listbox">
        </div>
      </div></div>
    </form>`);
    await expect(adapter.collectObservation(page)).rejects.toMatchObject({
      code: "ASHBY_SEARCHABLE_SELECT_IDENTITY_AMBIGUOUS",
    });
    await page.close();
  });

  it("rejects section/form identity as a searchable-select field identity", async () => {
    const page = await fixture(`<form id="form-level" data-ashby-application-form
      data-field-path="form-path" data-field-entry-id="form-entry">
      <section id="section-level" data-field-path="section-path" data-field-entry-id="section-entry">
        <div class="ashby-application-form-field-entry">
        <label>Sanitized question</label><input type="text" role="combobox"
          aria-autocomplete="list" aria-haspopup="listbox">
      </div></section>
    </form>`);
    await expect(adapter.collectObservation(page)).rejects.toMatchObject({
      code: "ASHBY_SEARCHABLE_SELECT_IDENTITY_MISSING",
    });
    await page.close();
  });

  it("does not traverse beyond the approved application root for searchable identity", async () => {
    const page = await fixture(`<div data-field-path="outside-root" data-field-entry-id="outside-entry">
      <form data-ashby-application-form><div class="ashby-application-form-field-entry">
        <label>Sanitized question</label><input type="text" role="combobox"
          aria-autocomplete="list" aria-haspopup="listbox">
      </div></form>
    </div>`);
    await expect(adapter.collectObservation(page)).rejects.toMatchObject({
      code: "ASHBY_SEARCHABLE_SELECT_IDENTITY_MISSING",
    });
    await page.close();
  });

  it("rejects a shared containing provider owner spanning multiple field entries", async () => {
    const page = await fixture(`<form data-ashby-application-form>
      <div data-field-path="shared-section" data-field-entry-id="shared-entry">
        <div class="ashby-application-form-field-entry"><label>Sanitized question</label>
          <input type="text" role="combobox" aria-autocomplete="list" aria-haspopup="listbox">
        </div>
        <div class="ashby-application-form-field-entry"><label for="other">Other</label>
          <input id="other">
        </div>
      </div>
    </form>`);
    await expect(adapter.collectObservation(page)).rejects.toMatchObject({
      code: "ASHBY_SEARCHABLE_SELECT_IDENTITY_MISSING",
    });
    await page.close();
  });

  it("keeps an internal combobox under an existing provider group from becoming an independent question", async () => {
    const page = await fixture(`<form data-ashby-application-form>
      <div data-field-id="existing-provider-field"><label>Sanitized question</label>
        <input type="text" role="combobox" aria-autocomplete="list" aria-haspopup="listbox">
      </div>
    </form>`);
    const questions = (await adapter.collectObservation(page)).questions;
    expect(questions.map(question => [question.externalQuestionId, question.answerType]))
      .toEqual([["existing-provider-field", "TEXT"]]);
    await page.close();
  });

  it("preserves stronger wrapper identity for a searchable control", async () => {
    const page = await fixture(`<form data-ashby-application-form>
      <div class="ashby-application-form-field-entry"><div data-field-id="stronger-id"
        data-field-path="fallback-path" data-field-entry-id="entry-location">
        <label>Sanitized question</label><input type="text" role="combobox"
          aria-autocomplete="list" aria-haspopup="listbox">
      </div></div>
    </form>`);
    const [question] = (await adapter.collectObservation(page)).questions;
    expect([question?.externalQuestionId, question?.answerType])
      .toEqual(["stronger-id", "SINGLE_SELECT"]);
    await page.close();
  });

  it("does not classify an unrelated direct-id combobox as an Ashby searchable select", async () => {
    const page = await fixture(`<form data-ashby-application-form>
      <label for="ordinary-control">Sanitized question</label>
      <input id="ordinary-control" type="text" role="combobox"
        aria-autocomplete="list" aria-haspopup="listbox">
    </form>`);
    const [question] = (await adapter.collectObservation(page)).questions;
    expect([question?.externalQuestionId, question?.answerType])
      .toEqual(["ordinary-control", "TEXT"]);
    await page.close();
  });

  it("prepares exact approved fields while auditing skips and safe failures", async () => {
    const fill = vi.fn().mockResolvedValue(undefined);
    const check = vi.fn().mockRejectedValue(new Error("private browser detail"));
    const locator = vi.fn((selector: string) => selector.includes("external-missing")
      ? { count: async () => 0 } : selector.includes("willing")
        ? { count: async () => 1, check, uncheck: vi.fn() }
        : { count: async () => 1, fill, inputValue: async () => "Ada",evaluate:vi.fn().mockResolvedValueOnce(false).mockResolvedValue(true) });
    const page = { locator } as unknown as Page;
    const base = { source: "APPLICANT_PROFILE" as const, sourceRecordId: 1,
      sourceVerifiedAt: "2026-08-18T10:00:00Z" };
    const results = await adapter.prepareFields(page, [
      { ...base, id: 1, externalId: "_systemfield_name", canonicalKey: "first_name", answerType: "TEXT",
        textValue: "Ada", booleanValue: null, numberValue: null },
      { ...base, id: 2, externalId: "external-missing", canonicalKey: "not_the_dom_identity", answerType: "TEXT",
        textValue: "x", booleanValue: null, numberValue: null },
      { ...base, id: 3, externalId: "willing", canonicalKey: "willing_to_relocate", answerType: "BOOLEAN",
        textValue: null, booleanValue: true, numberValue: null },
    ]);
    expect(fill).toHaveBeenCalledWith("Ada");
    expect(locator.mock.calls[0]?.[0]).toContain("_systemfield_name");
    expect(locator.mock.calls[0]?.[0]).not.toContain("first_name");
    expect(results.map(r => r.outcome)).toEqual(["PREPARED","FAILED","SKIPPED"]);
    expect(check).not.toHaveBeenCalled();
    expect(results[2]?.safeMessage).toContain("Not attempted");
  });

  it("targets the frozen external ID and never falls back to the canonical key", async () => {
    const page = await fixture(`<form>
      <input name="full_name" value="canonical must remain untouched">
      <input name="_systemfield_name" value="">
    </form>`);
    const [result] = await adapter.prepareFields(page, [{
      id: 1, externalId: "_systemfield_name", canonicalKey: "full_name", answerType: "TEXT",
      textValue: "Ada Lovelace", booleanValue: null, numberValue: null,
      source: "PREPARATION_APPROVAL", sourceRecordId: 14,
      sourceVerifiedAt: "2026-08-20T10:00:00Z",
    }]);
    expect(result?.outcome).toBe("PREPARED");
    expect(await page.locator('[name="_systemfield_name"]').inputValue()).toBe("Ada Lovelace");
    expect(await page.locator('[name="full_name"]').inputValue()).toBe("canonical must remain untouched");
    await page.close();
  });

  it("excludes unrelated page-level textarea and select from direct exact identity matching", async () => {
    const page = await fixture(`<main><textarea>unrelated</textarea>
      <select><option value="unrelated">Unrelated</option></select></main>
      <form><input id="approved-external" name="approved-external" value=""></form>`);
    const [result] = await adapter.prepareFields(page, [{
      id: 1, externalId: "approved-external", canonicalKey: "semantic-only", answerType: "TEXT",
      textValue: "approved", booleanValue: null, numberValue: null,
      source: "PREPARATION_APPROVAL", sourceRecordId: 23,
      sourceVerifiedAt: "2026-08-20T10:00:00Z",
    }]);
    expect(result?.outcome).toBe("PREPARED");
    expect(await page.locator('[id="approved-external"]').inputValue()).toBe("approved");
    expect(await page.locator("textarea").inputValue()).toBe("unrelated");
    expect(await page.locator("main select").inputValue()).toBe("unrelated");
    await page.close();
  });

  it("keeps textarea and select branches scoped to exact provider wrappers", async () => {
    const page = await fixture(`<main><textarea>outside textarea</textarea>
      <select><option value="outside">Outside</option></select></main><form>
      <div data-field-id="field-text"><textarea></textarea></div>
      <div data-field-id="field-select"><select><option value="chosen">Chosen</option></select></div>
      <div data-question-id="question-text"><textarea></textarea></div>
      <div data-question-id="question-select"><select><option value="chosen">Chosen</option></select></div>
    </form>`);
    const base = { answerType: "TEXT" as const, booleanValue: null, numberValue: null,
      source: "PREPARATION_APPROVAL" as const, sourceRecordId: 23,
      sourceVerifiedAt: "2026-08-20T10:00:00Z" };
    const results = await adapter.prepareFields(page, [
      { ...base, id: 1, externalId: "field-text", canonicalKey: "one", textValue: "one" },
      { ...base, id: 2, externalId: "question-text", canonicalKey: "three", textValue: "three" },
    ]);
    expect(results.map(result => result.outcome)).toEqual(["PREPARED", "PREPARED"]);
    expect(await page.locator(buildAshbyExactIdentitySelector("field-select")).count()).toBe(1);
    expect(await page.locator(buildAshbyExactIdentitySelector("question-select")).count()).toBe(1);
    expect(await page.locator('[data-field-id="field-text"] textarea').inputValue()).toBe("one");
    expect(await page.locator('[data-question-id="question-text"] textarea').inputValue()).toBe("three");
    expect(await page.locator("main textarea").inputValue()).toBe("outside textarea");
    expect(await page.locator("main select").inputValue()).toBe("outside");
    await page.close();
  });

  it("deduplicates one control matching the same external identity through id and name", async () => {
    const page = await fixture(`<form><input id="same-node" name="same-node"></form>`);
    const [result] = await adapter.prepareFields(page, [{
      id: 1, externalId: "same-node", canonicalKey: "semantic", answerType: "TEXT",
      textValue: "prepared once", booleanValue: null, numberValue: null,
      source: "PREPARATION_APPROVAL", sourceRecordId: 23,
      sourceVerifiedAt: "2026-08-20T10:00:00Z",
    }]);
    expect(result?.outcome).toBe("PREPARED");
    expect(await page.locator("#same-node").inputValue()).toBe("prepared once");
    await page.close();
  });

  it("prepares only uniquely identified approved Ashby controls and leaves all other controls untouched", async () => {
    const linkedinId = "f388f576-2544-4cec-b102-a3c14a3a494e";
    const page = await fixture(`<form>
      <input id="_systemfield_name" value="">
      <input id="_systemfield_email" value="">
      <input id="${linkedinId}" value="">
      <input name="full_name" value="canonical untouched">
      <label>email</label><input name="label-only" value="label untouched">
      <input name="duplicate-external" value="duplicate one">
      <input name="duplicate-external" value="duplicate two">
      <input name="optional-contextual" value="optional untouched">
      <input type="file" name="resume">
      <button type="submit" onclick="window.submitClicks=(window.submitClicks||0)+1">Submit</button>
    </form>`);
    const base = { answerType: "TEXT" as const, booleanValue: null, numberValue: null,
      source: "PREPARATION_APPROVAL" as const, sourceRecordId: 14,
      sourceVerifiedAt: "2026-08-20T10:00:00Z" };
    const results = await adapter.prepareFields(page, [
      { ...base, id: 1, externalId: "_systemfield_name", canonicalKey: "full_name", textValue: "Ada Lovelace" },
      { ...base, id: 2, externalId: "_systemfield_email", canonicalKey: "email", textValue: "ada@example.test" },
      { ...base, id: 3, externalId: linkedinId, canonicalKey: "linkedin_url", textValue: "https://linkedin.test/in/ada" },
      { ...base, id: 4, externalId: "different-name", canonicalKey: "full_name", textValue: "must not fill" },
      { ...base, id: 5, externalId: "missing-email-id", canonicalKey: "email", textValue: "must not fill" },
      { ...base, id: 6, externalId: "duplicate-external", canonicalKey: "duplicate", textValue: "must not fill" },
      { ...base, id: 7, externalId: "", canonicalKey: "missing_identity", textValue: "must not fill" },
    ]);
    expect(results.map(result => result.outcome)).toEqual([
      "PREPARED", "PREPARED", "PREPARED", "FAILED", "SKIPPED", "SKIPPED", "SKIPPED",
    ]);
    expect(await page.locator('#_systemfield_name').inputValue()).toBe("Ada Lovelace");
    expect(await page.locator('#_systemfield_email').inputValue()).toBe("ada@example.test");
    expect(await page.locator(`[id="${linkedinId}"]`).inputValue()).toBe("https://linkedin.test/in/ada");
    expect(await page.locator('[name="full_name"]').inputValue()).toBe("canonical untouched");
    expect(await page.locator('[name="label-only"]').inputValue()).toBe("label untouched");
    expect(await page.locator('[name="duplicate-external"]').evaluateAll(inputs =>
      inputs.map(input => (input as HTMLInputElement).value))).toEqual(["duplicate one", "duplicate two"]);
    expect(await page.locator('[name="optional-contextual"]').inputValue()).toBe("optional untouched");
    expect(await page.locator('[type="file"]').evaluate(input => (input as HTMLInputElement).files?.length)).toBe(0);
    expect(await page.evaluate(() => (window as typeof window & { submitClicks?: number }).submitClicks ?? 0)).toBe(0);
    await page.close();
  });

  it.each([
    ["missing first identity", false],
    ["ambiguous first identity", true],
  ])("stops before all later fields after %s", async (_case, ambiguous) => {
    const firstControls=ambiguous
      ? `<input name="first-external"><input name="first-external">` : "";
    const page=await fixture(`<form>${firstControls}
      <input name="second-external" value="second untouched">
      <input name="third-external" value="third untouched">
      <input type="file" name="resume"><button type="submit" onclick="window.submitClicks=1">Submit</button>
    </form>`);
    const base={answerType:"TEXT" as const,booleanValue:null,numberValue:null,
      source:"PREPARATION_APPROVAL" as const,sourceRecordId:23,
      sourceVerifiedAt:"2026-08-20T18:51:10Z"};
    const results=await adapter.prepareFields(page,[
      {...base,id:1,externalId:"first-external",canonicalKey:"first",textValue:"approved first"},
      {...base,id:2,externalId:"second-external",canonicalKey:"second",textValue:"approved second"},
      {...base,id:3,externalId:"third-external",canonicalKey:"third",textValue:"approved third"},
    ]);
    expect(results.map(result=>result.outcome)).toEqual(["FAILED","SKIPPED","SKIPPED"]);
    expect(await page.locator('[name="second-external"]').inputValue()).toBe("second untouched");
    expect(await page.locator('[name="third-external"]').inputValue()).toBe("third untouched");
    expect(await page.locator('[type="file"]').evaluate(input=>(input as HTMLInputElement).files?.length)).toBe(0);
    expect(await page.evaluate(()=>(window as typeof window&{submitClicks?:number}).submitClicks??0)).toBe(0);
    await page.close();
  });

  it.each([["missing",false],["ambiguous",true]])(
    "preserves an earlier reversible preparation but leaves the third field untouched after a %s second field",
    async(_case,ambiguous)=>{
    const secondControls=ambiguous
      ? `<input name="second-external"><input name="second-external">` : "";
    const page=await fixture(`<form>
      <input name="first-external" value="">
      ${secondControls}
      <input name="third-external" value="third untouched">
    </form>`);
    const base={answerType:"TEXT" as const,booleanValue:null,numberValue:null,
      source:"PREPARATION_APPROVAL" as const,sourceRecordId:23,
      sourceVerifiedAt:"2026-08-20T18:51:10Z"};
    const results=await adapter.prepareFields(page,[
      {...base,id:1,externalId:"first-external",canonicalKey:"first",textValue:"approved first"},
      {...base,id:2,externalId:"second-external",canonicalKey:"second",textValue:"approved second"},
      {...base,id:3,externalId:"third-external",canonicalKey:"third",textValue:"approved third"},
    ]);
    expect(results.map(result=>result.outcome)).toEqual(["PREPARED","FAILED","SKIPPED"]);
    expect(await page.locator('[name="first-external"]').inputValue()).toBe("approved first");
    expect(await page.locator('[name="third-external"]').inputValue()).toBe("third untouched");
    await page.close();
  });

  it("targets only the exact approved resume file ID and reports conservative completion",async()=>{
    const page=await fixture(`<form>
      <input type="text" id="_systemfield_name" value="untouched">
      <input type="file" id="unrelated-file">
      <input type="file" id="_systemfield_resume">
      <button type="submit" onclick="window.submitClicks=1">Submit</button>
    </form>`);
    expect(await adapter.inspectResumeUploadControl(page,"_systemfield_resume")).toBe("EMPTY");
    const result=await adapter.prepareResumeUpload(page,"_systemfield_resume",{
      name:"resume.pdf",mimeType:"application/pdf",buffer:Buffer.from("sanitized fixture"),
    });
    expect(result).toMatchObject({status:"INTERACTION_COMPLETED_PENDING_PROVIDER_VERIFICATION",interactionAttempted:true});
    expect(await page.locator('#_systemfield_resume').evaluate((input:HTMLInputElement)=>input.files?.length)).toBe(1);
    expect(await page.locator('#unrelated-file').evaluate((input:HTMLInputElement)=>input.files?.length)).toBe(0);
    expect(await page.locator('#_systemfield_name').inputValue()).toBe("untouched");
    expect(await page.evaluate(()=>(window as typeof window&{submitClicks?:number}).submitClicks??0)).toBe(0);
    await page.close();
  });

  it("fails closed for missing ambiguous and existing resume controls without replacement",async()=>{
    const missing=await fixture(`<form><input type="file" id="other"></form>`);
    expect(await adapter.inspectResumeUploadControl(missing,"_systemfield_resume")).toBe("MISSING");
    await missing.close();
    const ambiguous=await fixture(`<form><input type="file" id="_systemfield_resume"><input type="file" id="_systemfield_resume"></form>`);
    expect(await adapter.inspectResumeUploadControl(ambiguous,"_systemfield_resume")).toBe("AMBIGUOUS");
    await ambiguous.close();
    const existing=await fixture(`<form><input type="file" id="_systemfield_resume"></form>`);
    await existing.locator('#_systemfield_resume').setInputFiles({name:"existing.pdf",mimeType:"application/pdf",buffer:Buffer.from("existing")});
    const result=await adapter.prepareResumeUpload(existing,"_systemfield_resume",{
      name:"replacement.pdf",mimeType:"application/pdf",buffer:Buffer.from("replacement")});
    expect(result).toMatchObject({status:"FAILED_EXISTING_FILE",interactionAttempted:false});
    expect(await existing.locator('#_systemfield_resume').evaluate((input:HTMLInputElement)=>input.files?.[0]?.name)).toBe("existing.pdf");
    await existing.close();
  });

  it("requires the provider-owned finalization container rather than a generic submit button",async()=>{
    const page=await fixture(`<form data-ashby-application-form>
      <button type="submit" onclick="window.submitClicks=(window.submitClicks||0)+1">Submit Application</button>
    </form>`);
    expect(await adapter.inspectSubmissionControl(page,"ashby:public-applicant-submit")).toBe("MISSING");
    expect(await adapter.inspectSubmissionControl(page,"canonical:submit")).toBe("MISSING");
    expect((await adapter.finalizeOnce(page,"ashby:public-applicant-submit")).interactionAttempted).toBe(false);
    await page.close();
  });

  it("captures and exactly restores text Boolean native-select and duplicate-value checkbox answers",async()=>{
    const page=await fixture(`<form data-ashby-application-form>
      <div data-field-id="story"><label>Story</label><textarea name="story">full human narrative</textarea></div>
      <div data-field-id="consent"><label>Consent</label><input name="consent" type="checkbox" checked></div>
      <fieldset data-field-id="state"><legend>State</legend><select name="state"><option value="">Choose</option><option data-option-id="ny" value="NY" selected>New York</option></select></fieldset>
      <fieldset data-field-id="roles"><legend>Roles</legend>
        <label for="role-a">One</label><input id="role-a" data-option-id="stable-a" name="roles" type="checkbox" checked>
        <label for="role-b">Two</label><input id="role-b" data-option-id="stable-b" name="roles" type="checkbox" checked>
      </fieldset></form>`);
    const observed=(await adapter.collectObservation(page)).questions.map(question=>({...question,fingerprint:"a".repeat(64),active:true}));
    const captured=await adapter.captureApplicationAnswers(page,observed,new Map());
    expect(captured.map(item=>[item.externalFieldId,JSON.parse(item.valueJson)])).toEqual([
      ["story","full human narrative"],["consent",true],["state",{externalOptionId:"ny",value:"NY"}],
      ["roles",[{externalOptionId:"stable-a",value:"on"},{externalOptionId:"stable-b",value:"on"}]],
    ]);
    await page.locator('[name="story"]').fill("");await page.locator('[name="consent"]').uncheck();await page.locator('[name="state"]').selectOption("");for(const control of await page.locator('[name="roles"]').all())await control.uncheck();
    await adapter.restoreApplicationAnswers(page,captured.map(item=>({externalId:item.externalFieldId,canonicalKey:null,inputType:item.controlType,approvedValue:item.valueJson,valueFormat:"JSON" as const})),observed);
    expect((await adapter.captureApplicationAnswers(page,observed,new Map())).map(item=>item.valueJson)).toEqual(captured.map(item=>item.valueJson));
    await page.close();
  });

  it("captures and restores a grouped control through exact option identities when its provider group identity is not an input selector",async()=>{
    const page=await fixture(`<form data-ashby-application-form><fieldset data-field-path="Acquaintance"><legend>Relationship</legend>
      <label for="relationship-a">One</label><input id="relationship-a" data-option-id="stable-a" name="provider_relationship[]" type="checkbox" checked>
      <label for="relationship-b">Two</label><input id="relationship-b" data-option-id="stable-b" name="provider_relationship[]" type="checkbox" checked>
    </fieldset></form>`);
    const question={...(await adapter.collectObservation(page)).questions[0]!,fingerprint:"b".repeat(64),active:true};
    expect(question.externalQuestionId).toBe("Acquaintance");
    expect(await page.locator(buildAshbyExactIdentitySelector(question.externalQuestionId)).count()).toBe(0);
    const captured=await adapter.captureApplicationAnswers(page,[question],new Map());
    expect(JSON.parse(captured[0]!.valueJson)).toEqual([
      {externalOptionId:"stable-a",value:"on"},{externalOptionId:"stable-b",value:"on"},
    ]);
    for(const control of await page.locator('[name="provider_relationship[]"]').all())await control.uncheck();
    await adapter.restoreApplicationAnswers(page,captured.map(item=>({externalId:item.externalFieldId,canonicalKey:null,inputType:item.controlType,approvedValue:item.valueJson,valueFormat:"JSON" as const})),[question]);
    expect(await page.locator('[name="provider_relationship[]"]:checked').count()).toBe(2);
    await page.close();
  });

  it("captures a conditionally absent optional control as an explicit unknown empty value and still fails closed for a missing required control",async()=>{
    const page=await fixture(`<form data-ashby-application-form><textarea name="present">kept</textarea></form>`);
    const base={questionText:"Conditional answer",answerType:"TEXT" as const,pageKey:"application",displayOrder:1,options:[],fingerprint:"c".repeat(64),active:true};
    const optional={...base,externalQuestionId:"conditional-optional",required:false};
    const captured=await adapter.captureApplicationAnswers(page,[optional],new Map());
    expect(captured).toEqual([{externalFieldId:"conditional-optional",questionFingerprint:"c".repeat(64),canonicalKey:null,controlType:"TEXT",valueJson:'""',provenance:"UNKNOWN"}]);
    await expect(adapter.restoreApplicationAnswers(page,captured.map(item=>({externalId:item.externalFieldId,canonicalKey:null,inputType:item.controlType,approvedValue:item.valueJson,valueFormat:"JSON" as const})),[optional])).resolves.toBeUndefined();
    await expect(adapter.captureApplicationAnswers(page,[{...optional,required:true}],new Map())).rejects.toThrow("conditional-optional was missing");
    await page.close();
  });

  it("waits for exact provider option identities when a conditional multi-select attaches asynchronously",async()=>{
    const page=await fixture(`<form data-ashby-application-form><div id="conditional"></div></form>`);
    const question={externalQuestionId:"conditional-group",questionText:"Conditional group",answerType:"MULTI_SELECT" as const,required:false,pageKey:"application",displayOrder:0,
      options:[{externalOptionId:"stable-a",value:"on",label:"One",displayOrder:0},{externalOptionId:"stable-b",value:"on",label:"Two",displayOrder:1}],fingerprint:"d".repeat(64),active:true};
    await page.evaluate(()=>setTimeout(()=>{document.querySelector("#conditional")!.innerHTML='<input data-option-id="stable-a" type="checkbox"><input data-option-id="stable-b" type="checkbox">';},100));
    const captured={externalId:"conditional-group",canonicalKey:null,inputType:"MULTI_SELECT" as const,approvedValue:JSON.stringify([{externalOptionId:"stable-b",value:"on"}]),valueFormat:"JSON" as const};
    await adapter.restoreApplicationAnswers(page,[captured],[question]);
    expect(await page.locator('[data-option-id="stable-a"]').isChecked()).toBe(false);
    expect(await page.locator('[data-option-id="stable-b"]').isChecked()).toBe(true);
    await page.close();
  });

  it("records exact per-field progress and verifies an empty optional group that rerenders away",async()=>{
    const page=await fixture(`<form data-ashby-application-form><div id="conditional"><input data-option-id="stable-a" type="checkbox" checked onclick="this.parentElement.remove()"><input data-option-id="stable-b" type="checkbox" checked></div></form>`);
    const question={externalQuestionId:"conditional-group",questionText:"Conditional group",answerType:"MULTI_SELECT" as const,required:false,pageKey:"application",displayOrder:0,
      options:[{externalOptionId:"stable-a",value:"on",label:"One",displayOrder:0},{externalOptionId:"stable-b",value:"on",label:"Two",displayOrder:1}],fingerprint:"e".repeat(64),active:true};
    const events:import("./AtsAdapter.js").RestorationProgress[]=[];
    await adapter.restoreApplicationAnswers(page,[{externalId:"conditional-group",canonicalKey:null,inputType:"MULTI_SELECT",approvedValue:"[]",valueFormat:"JSON"}],[question],async event=>{events.push(event);});
    expect(events.map(event=>event.state)).toEqual(["INTERACTION_STARTED","RESTORED","VERIFIED"]);
    expect(events.every(event=>event.externalId==="conditional-group")).toBe(true);
    await page.close();
  });

  it("reacquires the same exact option identities after a spontaneous pre-interaction rerender",async()=>{
    const page=await fixture(`<form data-ashby-application-form><div id="group"><input data-option-id="stable-a" type="checkbox"><input data-option-id="stable-b" type="checkbox"></div></form>`);
    const question={externalQuestionId:"group",questionText:"Group",answerType:"MULTI_SELECT" as const,required:true,pageKey:"application",displayOrder:0,
      options:[{externalOptionId:"stable-a",value:"on",label:"One",displayOrder:0},{externalOptionId:"stable-b",value:"on",label:"Two",displayOrder:1}],fingerprint:"2".repeat(64),active:true};
    await page.evaluate(()=>setTimeout(()=>{document.querySelector("#group")!.innerHTML='<input data-option-id="stable-a" type="checkbox"><input data-option-id="stable-b" type="checkbox">';},0));
    await adapter.restoreApplicationAnswers(page,[{externalId:"group",canonicalKey:null,inputType:"MULTI_SELECT",approvedValue:JSON.stringify([{externalOptionId:"stable-b",value:"on"}]),valueFormat:"JSON"}],[question]);
    expect(await page.locator('[data-option-id="stable-a"]').isChecked()).toBe(false);
    expect(await page.locator('[data-option-id="stable-b"]').isChecked()).toBe(true);
    await page.close();
  });

  it("fails closed when an exact intended option never returns after rerender",async()=>{
    const page=await fixture(`<form data-ashby-application-form><div id="group"><input data-option-id="stable-a" type="checkbox"><input data-option-id="stable-b" type="checkbox"></div></form>`);
    const question={externalQuestionId:"group",questionText:"Group",answerType:"MULTI_SELECT" as const,required:true,pageKey:"application",displayOrder:0,
      options:[{externalOptionId:"stable-a",value:"on",label:"One",displayOrder:0},{externalOptionId:"stable-b",value:"on",label:"Two",displayOrder:1}],fingerprint:"3".repeat(64),active:true};
    await page.evaluate(()=>setTimeout(()=>{document.querySelector("#group")!.innerHTML='<input data-option-id="stable-a" type="checkbox">';},0));
    await expect(adapter.restoreApplicationAnswers(page,[{externalId:"group",canonicalKey:null,inputType:"MULTI_SELECT",approvedValue:JSON.stringify([{externalOptionId:"stable-b",value:"on"}]),valueFormat:"JSON"}],[question])).rejects.toThrow("missing");
    expect(await page.locator('[data-option-id="stable-a"]').isChecked()).toBe(false);
    await page.close();
  });

  it("fails closed when rerender makes an exact option identity ambiguous",async()=>{
    const page=await fixture(`<form data-ashby-application-form><div id="group"><input data-option-id="stable-a" type="checkbox"><input data-option-id="stable-b" type="checkbox"></div></form>`);
    const question={externalQuestionId:"group",questionText:"Group",answerType:"MULTI_SELECT" as const,required:true,pageKey:"application",displayOrder:0,
      options:[{externalOptionId:"stable-a",value:"on",label:"One",displayOrder:0},{externalOptionId:"stable-b",value:"on",label:"Two",displayOrder:1}],fingerprint:"4".repeat(64),active:true};
    await page.evaluate(()=>setTimeout(()=>{document.querySelector("#group")!.innerHTML='<input data-option-id="stable-a" type="checkbox"><input data-option-id="stable-b" type="checkbox"><input data-option-id="stable-b" type="checkbox">';},0));
    await expect(adapter.restoreApplicationAnswers(page,[{externalId:"group",canonicalKey:null,inputType:"MULTI_SELECT",approvedValue:JSON.stringify([{externalOptionId:"stable-b",value:"on"}]),valueFormat:"JSON"}],[question])).rejects.toThrow("ambiguous");
    await page.close();
  });

  it("reacquires after option A rerenders the group and never clicks A twice before selecting B",async()=>{
    const page=await fixture(`<form data-ashby-application-form><div id="group"><input data-option-id="stable-a" type="checkbox"><input data-option-id="stable-b" type="checkbox"></div><output id="a">0</output><output id="b">0</output></form>`);
    await page.evaluate(()=>{const install=()=>{const a=document.querySelector<HTMLInputElement>('[data-option-id="stable-a"]')!,b=document.querySelector<HTMLInputElement>('[data-option-id="stable-b"]')!;a.onclick=()=>{document.querySelector("#a")!.textContent=String(Number(document.querySelector("#a")!.textContent)+1);document.querySelector("#group")!.innerHTML='<input data-option-id="stable-a" type="checkbox" checked><input data-option-id="stable-b" type="checkbox">';install();};b.onclick=()=>{document.querySelector("#b")!.textContent=String(Number(document.querySelector("#b")!.textContent)+1);};};install();});
    const question={externalQuestionId:"group",questionText:"Group",answerType:"MULTI_SELECT" as const,required:true,pageKey:"application",displayOrder:0,
      options:[{externalOptionId:"stable-a",value:"on",label:"One",displayOrder:0},{externalOptionId:"stable-b",value:"on",label:"Two",displayOrder:1}],fingerprint:"5".repeat(64),active:true};
    await adapter.restoreApplicationAnswers(page,[{externalId:"group",canonicalKey:null,inputType:"MULTI_SELECT",approvedValue:JSON.stringify([{externalOptionId:"stable-a",value:"on"},{externalOptionId:"stable-b",value:"on"}]),valueFormat:"JSON"}],[question]);
    expect(await page.locator("#a").textContent()).toBe("1");expect(await page.locator("#b").textContent()).toBe("1");
    expect(await page.locator('[data-option-id="stable-a"]').isChecked()).toBe(true);expect(await page.locator('[data-option-id="stable-b"]').isChecked()).toBe(true);
    await page.close();
  });

  it("records failure and later fields as not attempted without exposing captured values",async()=>{
    const page=await fixture(`<form data-ashby-application-form><input name="present"></form>`);
    const questions=[
      {externalQuestionId:"missing",questionText:"Missing",answerType:"TEXT" as const,required:true,pageKey:"application",displayOrder:0,options:[],fingerprint:"f".repeat(64),active:true},
      {externalQuestionId:"present",questionText:"Present",answerType:"TEXT" as const,required:true,pageKey:"application",displayOrder:1,options:[],fingerprint:"1".repeat(64),active:true},
    ];
    const events:import("./AtsAdapter.js").RestorationProgress[]=[];
    await expect(adapter.restoreApplicationAnswers(page,[
      {externalId:"missing",canonicalKey:null,inputType:"TEXT",approvedValue:'"private answer"',valueFormat:"JSON"},
      {externalId:"present",canonicalKey:null,inputType:"TEXT",approvedValue:'"later answer"',valueFormat:"JSON"},
    ],questions,async event=>{events.push(event);})).rejects.toThrow("field identity");
    expect(events.map(event=>[event.externalId,event.state,event.failureCategory])).toEqual([
      ["missing","FAILED","FIELD_NOT_FOUND"],["present","NOT_ATTEMPTED",null],
    ]);
    expect(JSON.stringify(events)).not.toContain("private answer");
    await page.close();
  });

  it("does not inspect unrelated provider controls when there are no captured answers to restore",async()=>{
    await expect(adapter.restoreApplicationAnswers({} as Page,[],[])).resolves.toBeUndefined();
  });
});

// Ordinary native selections retain the existing exact-option contract; survey execution stays guarded.
describe('canonical native applicant facts',()=>{
 let browser:Browser;beforeAll(async()=>{browser=await chromium.launch();});afterAll(async()=>browser.close());
 it.each(['valid','wrong identity','duplicate value','conditional change'])('prepares a country only for a unique approved native option: %s',async mode=>{const page=await browser.newPage();try{await page.setContent(`<form data-ashby-application-form><label for="country">Country</label><select id="country" required><option value="">Choose</option><option id="usa" value="US">United States</option>${mode==='duplicate value'?'<option id="other" value="US">Other</option>':''}</select></form>`);const adapter=new AshbyAdapter();const observed=await adapter.collectObservation(page);const option=observed.questions[0]!.options[0]!;if(mode==='conditional change')await page.locator('#country').evaluate(e=>e.addEventListener('change',()=>e.insertAdjacentHTML('afterend','<label for=changed>New requirement</label><input id=changed required>')));const results=await adapter.prepareFields(page,[{id:194,externalId:'country',canonicalKey:'country',answerType:'SINGLE_SELECT',textValue:JSON.stringify({externalOptionId:mode==='wrong identity'?'wrong':option.externalOptionId,value:'US'}),booleanValue:null,numberValue:null,source:'PREPARATION_APPROVAL',sourceRecordId:194,sourceVerifiedAt:'2026-10-30T00:00:00Z'}]);expect(results[0]?.outcome).toBe(mode==='valid'?'PREPARED':'FAILED');expect(await page.locator('#country').inputValue()).toBe(mode==='valid'||mode==='conditional change'?'US':'');}finally{await page.close();}});
});
