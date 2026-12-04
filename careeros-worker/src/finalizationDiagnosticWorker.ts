import { chromium } from "playwright";
import { CareerOsClient } from "./backend/CareerOsClient.js";
import { AshbyAdapter } from "./adapters/AshbyAdapter.js";

const applicationId = Number(process.env.CAREEROS_APPLICATION_ID);
const preparationSessionId = Number(process.env.CAREEROS_PREPARATION_SESSION_ID);
const normalizedFormUrl = process.env.CAREEROS_FORM_URL;
const apiUrl = process.env.CAREEROS_API_URL ?? "http://127.0.0.1:8080";
if (
  !Number.isSafeInteger(applicationId) ||
  !Number.isSafeInteger(preparationSessionId) ||
  !normalizedFormUrl
) {
  throw new Error("Finalization diagnostic identity is incomplete");
}
const client = new CareerOsClient(apiUrl);
const supervised = await client.createSupervisedBrowserSession(applicationId, preparationSessionId);
const browser = await chromium.launch({ headless: true });
try {
  const context = await browser.newContext();
  const page = await context.newPage();
  const adapter = new AshbyAdapter();
  await page.goto(normalizedFormUrl, { waitUntil: "domcontentloaded" });
  await adapter.openApplicationForm(page);
  const evidence = await adapter.inspectFinalizationEvidence(page, "ashby:public-applicant-submit");
  await client.recordSupervisedBrowserFinalizationEvidence(
    supervised.sessionId,
    adapter.provider,
    evidence,
  );
  await client.setSupervisedBrowserSessionState(supervised.sessionId, "ENDED");
  process.stdout.write(
    `${JSON.stringify({ supervisedBrowserSessionId: supervised.sessionId, evidence })}\n`,
  );
} catch (error) {
  await client
    .setSupervisedBrowserSessionState(supervised.sessionId, "FAILED")
    .catch(() => undefined);
  throw error;
} finally {
  await browser.close();
}
