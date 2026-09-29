import {afterAll,beforeAll,expect,it} from "vitest";
import {chromium,type Browser} from "playwright";
import {revealApplicationDisclosures,revealRequiredRepeatableGroups} from "./ProgressiveFormDiscovery.js";
import {GenericHtmlAdapter} from "./adapters/GenericHtmlAdapter.js";

let browser:Browser;
beforeAll(async()=>{browser=await chromium.launch();});
afterAll(async()=>{await browser.close();});
async function fixture(body:string,script=""){
  const page=await browser.newPage();await page.setContent(`<form>${body}</form><script>${script}</script>`);return page;
}

it("discovers initial and collapsed required fields through the canonical observation",async()=>{
  const page=await fixture('<label for="visible">Visible</label><input id="visible" required><button id="more" type="button" aria-expanded="false" aria-controls="drawer">More questions</button><section id="drawer" hidden><label for="hidden">Hidden</label><input id="hidden" required></section>',
    `more.onclick=()=>{more.setAttribute('aria-expanded','true');drawer.hidden=false}`);
  const observed=await new GenericHtmlAdapter().collectObservation(page);
  expect(observed.questions.map(q=>q.externalQuestionId)).toEqual(["id:visible","id:hidden"]);
  expect(observed.questions.every(q=>q.required)).toBe(true);await page.close();
});

it("discovers a required field inserted only after expansion",async()=>{
  const page=await fixture('<button id="more" type="button" aria-expanded="false" aria-controls="drawer">More questions</button><section id="drawer" hidden></section>',
    `more.onclick=()=>{more.setAttribute('aria-expanded','true');drawer.hidden=false;drawer.innerHTML='<label for="late">Late</label><input id="late" required>'}`);
  expect((await new GenericHtmlAdapter().collectObservation(page)).questions[0]?.externalQuestionId).toBe("id:late");await page.close();
});

it("opens nested disclosures and ignores an already-expanded disclosure",async()=>{
  const page=await fixture('<button id="outer" type="button" aria-expanded="false" aria-controls="one">Outer</button><section id="one" hidden><button id="inner" type="button" aria-expanded="false" aria-controls="two">Inner</button><section id="two" hidden><label for="deep">Deep</label><input id="deep"></section></section><button id="open" type="button" aria-expanded="true" aria-controls="existing">Open</button><section id="existing"></section>',
    `outer.onclick=()=>{outer.setAttribute('aria-expanded','true');one.hidden=false};inner.onclick=()=>{inner.setAttribute('aria-expanded','true');two.hidden=false}`);
  const result=await revealApplicationDisclosures(page,page.locator("form"));
  expect(result.opened).toBe(2);expect(result.openedIds).toHaveLength(2);await page.close();
});
it("opens a native details disclosure",async()=>{
  const page=await fixture('<details id="drawer"><summary id="summary">Additional questions</summary><label for="inside">Inside</label><input id="inside" required></details>');
  expect((await revealApplicationDisclosures(page,page.locator("form"))).opened).toBe(1);
  expect(await page.locator("#drawer").getAttribute("open")).not.toBeNull();await page.close();
});
it("opens a required dynamically inserted repeatable group with stable child identity",async()=>{
  const page=await fixture('<button id="add" type="button">Add item</button>',`add.onclick=()=>add.insertAdjacentHTML('beforebegin','<label for="project-a-name">Name</label><input id="project-a-name" required>')`);
  const result=await revealRequiredRepeatableGroups(page,page.locator("form"),[{externalGroupId:"provider:projects",selector:"#add",required:true}]);
  expect(result.openedIds).toEqual(["provider:projects"]);expect(await page.locator("#project-a-name").count()).toBe(1);await page.close();
});
it("does not instantiate an optional repeatable group",async()=>{
  const page=await fixture('<button id="add" type="button">Add item</button>',`add.onclick=()=>document.body.dataset.clicked='yes'`);
  expect(await revealRequiredRepeatableGroups(page,page.locator("form"),[{externalGroupId:"provider:projects",selector:"#add",required:false}])).toMatchObject({opened:0});
  expect(await page.locator("body").getAttribute("data-clicked")).toBeNull();await page.close();
});
it("supports nested disclosure then required repeatable creation",async()=>{
  const page=await fixture('<button id="drawer-button" type="button" aria-expanded="false" aria-controls="drawer">Open</button><section id="drawer" hidden><button id="add" type="button">Add item</button></section>',`const drawerButton=document.querySelector('#drawer-button');drawerButton.onclick=()=>{drawerButton.setAttribute('aria-expanded','true');drawer.hidden=false};add.onclick=()=>add.insertAdjacentHTML('beforebegin','<input id="nested-project-name" required>')`);
  await revealApplicationDisclosures(page,page.locator("form"));
  const result=await revealRequiredRepeatableGroups(page,page.locator("form"),[{externalGroupId:"provider:projects",selector:"#add",required:true}]);
  expect(result.opened).toBe(1);expect(await page.locator("#nested-project-name").count()).toBe(1);await page.close();
});

it.each([
  ['<button id="submit" type="submit" aria-expanded="false" aria-controls="x">Submit application</button>'],
  ['<button id="navigate" type="button" aria-expanded="false" aria-controls="x">Next page</button>'],
  ['<button id="delete" type="button" aria-expanded="false" aria-controls="x">Delete</button>'],
  ['<button type="button">More</button>'],
])("never clicks unsafe or ambiguous controls",async button=>{
  const page=await fixture(`${button}<section id="x" hidden></section>`,`document.querySelector('button').onclick=()=>document.body.dataset.clicked='yes'`);
  expect((await revealApplicationDisclosures(page,page.locator("form"))).opened).toBe(0);
  expect(await page.locator("body").getAttribute("data-clicked")).toBeNull();await page.close();
});

it("does not loop when a disclosure rerenders with the same stable identity",async()=>{
  const page=await fixture('<button id="more" type="button" aria-expanded="false" aria-controls="x">More</button><section id="x" hidden></section>',
    `more.onclick=()=>{const clone=more.cloneNode(true);clone.setAttribute('aria-expanded','true');more.replaceWith(clone);x.hidden=false}`);
  expect((await revealApplicationDisclosures(page,page.locator("form"))).opened).toBe(1);await page.close();
});

it("reports an unapproved required field during final required-state verification",async()=>{
  const page=await fixture('<label for="approved">Approved</label><input id="approved" required value="yes"><button id="more" type="button" aria-expanded="false" aria-controls="x">More</button><section id="x" hidden><label for="missed">Missed</label><input id="missed" required></section>',
    `more.onclick=()=>{more.setAttribute('aria-expanded','true');x.hidden=false}`);
  const result=await new GenericHtmlAdapter().inspectRequiredState(page,["id:approved"],[]);
  expect(result.unapprovedRequiredExternalIds).toEqual(["id:missed"]);await page.close();
});

it("discovers optional fields without classifying them as unapproved required",async()=>{
  const page=await fixture('<button id="more" type="button" aria-expanded="false" aria-controls="x">More</button><section id="x" hidden><label for="optional">Optional</label><input id="optional"></section>',
    `more.onclick=()=>{more.setAttribute('aria-expanded','true');x.hidden=false}`);
  const observed=await new GenericHtmlAdapter().collectObservation(page);
  expect(observed.questions[0]).toMatchObject({externalQuestionId:"id:optional",required:false});await page.close();
});

it("allows a provider selector to augment candidates without bypassing core safety",async()=>{
  const page=await fixture('<div id="more" role="button" aria-expanded="false" aria-controls="x" data-provider-disclosure>Questions</div><section id="x" hidden></section>',
    `more.onclick=()=>{more.setAttribute('aria-expanded','true');x.hidden=false}`);
  const result=await revealApplicationDisclosures(page,page.locator("form"),{additionalCandidateSelector:"[data-provider-disclosure]"});
  expect(result.opened).toBe(1);await page.close();
});
