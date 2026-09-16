import { chromium, type Browser } from "playwright";
import { afterAll, beforeAll, expect, it } from "vitest";
import { GenericHtmlAdapter } from "./GenericHtmlAdapter.js";

let browser: Browser;
beforeAll(async () => { browser = await chromium.launch(); });
afterAll(async () => { await browser.close(); });

it("waits for an asynchronous application and excludes site search", async () => {
  const page = await browser.newPage();
  await page.setContent('<form role="search" method="get"><input id="search" required></form><script>setTimeout(()=>{document.body.insertAdjacentHTML("beforeend", \'<form method="post"><label for="email">Email</label><input id="email" required></form>\')},100)</script>');
  const observed = await new GenericHtmlAdapter().collectObservation(page);
  expect(observed.questions.map(q => q.externalQuestionId)).toEqual(["id:email"]);
  expect(observed.questions[0].required).toBe(true);
  await page.close();
});

it("rejects ambiguous application forms", async () => {
  const page = await browser.newPage();
  await page.setContent('<form><input id="a"></form><form><input id="b"></form>');
  await expect(new GenericHtmlAdapter().collectObservation(page)).rejects.toThrow("unique standards-based");
  await page.close();
});

it("fails closed for custom validation instead of inventing required state", async () => {
  const page = await browser.newPage();
  await page.setContent('<form novalidate><input id="a"></form>');
  await expect(new GenericHtmlAdapter().collectObservation(page)).rejects.toThrow("explicit provider observation contract");
  await page.close();
});
