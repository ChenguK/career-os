import { afterAll, beforeAll, describe, expect, it } from "vitest";
import { chromium, type Browser, type Page } from "playwright";

import { observeAshbyIdentityAmbiguity } from "./AshbyIdentityAmbiguityDiagnostic.js";

describe("Ashby identity ambiguity diagnostic", () => {
  let browser: Browser;
  beforeAll(async () => { browser = await chromium.launch(); });
  afterAll(async () => { await browser.close(); });

  async function fixture(body: string): Promise<Page> {
    const page = await browser.newPage();
    await page.setContent(`<form data-ashby-application-form>${body}</form>`);
    return page;
  }

  it("captures a hydration-style duplicate immediately and retains evidence after removal", async () => {
    const page = await fixture(`<input id="_systemfield_email" name="_systemfield_email">`);
    await page.evaluate(() => {
      setTimeout(() => {
        const duplicate = document.createElement("input");
        duplicate.id = "_systemfield_email"; duplicate.name = "_systemfield_email";
        document.querySelector("form")?.append(duplicate);
        setTimeout(() => duplicate.remove(), 20);
      }, 10);
    });
    const report = await observeAshbyIdentityAmbiguity(page, ["_systemfield_email"],
      { durationMs: 80 });
    expect(report.countTransitions[0]?.counts).toEqual([1, 2, 1]);
    expect(report.ambiguityEvents[0]?.rawExactMatchCount).toBe(2);
    expect(report.ambiguityEvents[0]?.candidates).toHaveLength(2);
    expect(report.observerDisconnected).toBe(true);
    expect(report.pendingRecordsHandled).toBe(true);
    await page.close();
  });

  it("captures wrapper-derived candidates without treating structure as a resolution rule", async () => {
    const page = await fixture(`<div data-field-id="_systemfield_email">
      <input name="primary"><input name="mirror">
    </div>`);
    const report = await observeAshbyIdentityAmbiguity(page, ["_systemfield_email"],
      { durationMs: 0 });
    expect(report.ambiguityEvents[0]?.candidates).toHaveLength(2);
    expect(report.ambiguityEvents[0]?.candidates.every(candidate =>
      candidate.ancestry === "DATA_FIELD_CONTAINER")).toBe(true);
    expect(report.ambiguityEvents[0]?.candidates.every(candidate =>
      candidate.matchedIdentityAttributes.includes("data-field-id"))).toBe(true);
    await page.close();
  });

  it("records two truly ambiguous editable controls without choosing one", async () => {
    const page = await fixture(`<input name="same"><input name="same">`);
    const report = await observeAshbyIdentityAmbiguity(page, ["same"], { durationMs: 0 });
    expect(report.ambiguityEvents[0]?.rawExactMatchCount).toBe(2);
    expect(report.ambiguityEvents[0]?.candidates.map(candidate =>
      candidate.supportedEditableControl)).toEqual([true, true]);
    await page.close();
  });

  it("captures bounded identity-attribute transitions without character data", async () => {
    const page = await fixture(`<input id="stable" name="stable"><input id="changing">`);
    await page.evaluate(() => {
      setTimeout(() => document.querySelector("#changing")?.setAttribute("name", "stable"), 10);
      setTimeout(() => document.querySelector("#changing")?.removeAttribute("name"), 25);
    });
    const report = await observeAshbyIdentityAmbiguity(page, ["stable"],
      { durationMs: 70, maxMutationRecords: 2 });
    expect(report.mutations).toHaveLength(2);
    expect(report.mutations.map(mutation => mutation.type))
      .toEqual(["IDENTITY_ATTRIBUTE_CHANGED", "IDENTITY_ATTRIBUTE_CHANGED"]);
    expect(report.countTransitions[0]?.counts).toEqual([1, 2, 1]);
    await page.close();
  });

  it("observes only the application root with the bounded identity attribute filter", async () => {
    const page = await browser.newPage();
    await page.setContent(`<main id="outside"></main><form data-ashby-application-form>
      <span id="inside-text">safe</span><input name="stable"></form>`);
    await page.evaluate(() => {
      setTimeout(() => {
        const outside = document.createElement("input");
        outside.name = "stable"; document.querySelector("#outside")?.append(outside);
        const text = document.querySelector("#inside-text")?.firstChild;
        if (text) text.nodeValue = "character mutation";
        document.querySelector('[name="stable"]')?.setAttribute("class", "ignored-class");
        setTimeout(() => outside.remove(), 10);
      }, 10);
    });
    const report = await observeAshbyIdentityAmbiguity(page, ["stable"], { durationMs: 60 });
    expect(report.countTransitions[0]?.counts).toEqual([1]);
    expect(report.mutations).toEqual([]);
    expect(report.ambiguityEvents).toEqual([]);
    await page.close();
  });

  it("keeps one and zero states minimal and excludes private page content", async () => {
    const sentinel = "PRIVATE_NAME_EMAIL_LINKEDIN_TOKEN";
    const page = await fixture(`<label>${sentinel}</label>
      <input name="one" value="${sentinel}" placeholder="${sentinel}">
      <button type="submit" onclick="window.submitClicks=1">${sentinel}</button>
      <input type="file" name="resume">`);
    const report = await observeAshbyIdentityAmbiguity(page, ["one", "zero"],
      { durationMs: 0 });
    expect(report.countTransitions).toEqual([
      { externalId: "one", counts: [1] }, { externalId: "zero", counts: [0] },
    ]);
    expect(report.ambiguityEvents).toEqual([]);
    const serialized = JSON.stringify(report);
    expect(serialized).not.toContain(sentinel);
    for (const forbidden of ["value", "innerHTML", "outerHTML", "textContent",
      "label", "placeholder", "cookie", "token", "url", "selector"]) {
      expect(serialized.toLowerCase()).not.toContain(forbidden.toLowerCase());
    }
    expect(await page.locator('[name="one"]').inputValue()).toBe(sentinel);
    expect(await page.locator('[type="file"]').evaluate(input =>
      (input as HTMLInputElement).files?.length)).toBe(0);
    expect(await page.evaluate(() =>
      (window as typeof window & { submitClicks?: number }).submitClicks ?? 0)).toBe(0);
    await page.close();
  });

  it("does not diagnose unrelated global textarea or select as wrapper-derived matches", async () => {
    const page = await browser.newPage();
    await page.setContent(`<main><textarea></textarea><select><option>Outside</option></select></main>
      <form data-ashby-application-form><input id="approved" name="approved"></form>`);
    const report = await observeAshbyIdentityAmbiguity(page, ["approved"], { durationMs: 0 });
    expect(report.countTransitions).toEqual([{ externalId: "approved", counts: [1] }]);
    expect(report.ambiguityEvents).toEqual([]);
    await page.close();
  });

  it("enforces duration, identity, event, and mutation bounds", async () => {
    const page = await fixture(`<input name="same"><input name="same">`);
    await expect(observeAshbyIdentityAmbiguity(page, [], { durationMs: 0 }))
      .rejects.toThrow("bounded");
    await expect(observeAshbyIdentityAmbiguity(page, ["same"], { durationMs: 10_001 }))
      .rejects.toThrow("bound is invalid");
    const report = await observeAshbyIdentityAmbiguity(page, ["same"],
      { durationMs: 0, maxAmbiguityEventsPerIdentity: 1, maxMutationRecords: 1 });
    expect(report.ambiguityEvents).toHaveLength(1);
    expect(report.truncated).toBe(true);
    await page.close();
  });

  it("fails before observer installation when no supported root exists", async () => {
    const page = await browser.newPage();
    await page.setContent(`<main><input name="_systemfield_email"></main>`);
    await expect(observeAshbyIdentityAmbiguity(page, ["_systemfield_email"],
      { durationMs: 0 })).rejects.toThrow("ASHBY_APPLICATION_ROOT_NOT_FOUND");
    await page.close();
  });
});
