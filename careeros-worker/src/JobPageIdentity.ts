import type { Page } from "playwright";
import { ObservationContractError } from "./ObservationContract.js";

export interface AuthorizedJobIdentity {
  company: string;
  title: string;
}

function normalize(value: string): string {
  return value
    .normalize("NFKC")
    .toLowerCase()
    .replace(/[^\p{L}\p{N}]+/gu, " ")
    .trim()
    .replace(/\bfront end\b/g, "frontend")
    .replace(/\bback end\b/g, "backend")
    .replace(/\bfull stack\b/g, "fullstack");
}

interface Posting {
  title: string;
  company: string;
  identifier: string | null;
}

function postings(texts: string[]): Posting[] {
  const result: Posting[] = [];
  const visit = (value: unknown, depth = 0): void => {
    if (depth > 4 || result.length > 16 || !value || typeof value !== "object") {
      return;
    }
    if (Array.isArray(value)) {
      for (const item of value.slice(0, 32)) {
        visit(item, depth + 1);
      }
      return;
    }
    const record = value as Record<string, unknown>;
    if (
      record["@type"] === "JobPosting" ||
      (Array.isArray(record["@type"]) && record["@type"].includes("JobPosting"))
    ) {
      const organization = record.hiringOrganization;
      const company =
        organization && typeof organization === "object"
          ? (organization as Record<string, unknown>).name
          : organization;
      const identifier = record.identifier;
      const id =
        identifier && typeof identifier === "object"
          ? (identifier as Record<string, unknown>).value
          : identifier;
      if (typeof record.title === "string" && typeof company === "string") {
        result.push({
          title: record.title,
          company,
          identifier: typeof id === "string" || typeof id === "number" ? String(id) : null,
        });
      }
    }
    if (record["@graph"]) {
      visit(record["@graph"], depth + 1);
    }
  };
  for (const text of texts.slice(0, 16)) {
    if (text.length > 100000) {
      continue;
    }
    try {
      visit(JSON.parse(text));
    } catch {
      /* Malformed page metadata provides no identity evidence. */
    }
  }
  return result;
}

/** Exact normalized titles or a previously verified posting identifier. No fuzzy title matching. */
export async function verifyJobPageIdentity(
  page: Page,
  identity: AuthorizedJobIdentity,
  verifiedIdentifier: string | null,
): Promise<string | null> {
  const company = normalize(identity.company),
    title = normalize(identity.title);
  const structured = postings(
    await page.locator('script[type="application/ld+json"]').allTextContents(),
  );
  const body = normalize(await page.locator("body").innerText());
  const visibleTitles = await page
    .locator('h1,h2,h3,[role="heading"],[itemprop="title"],[data-job-title],p,span,div,strong')
    .evaluateAll((elements) =>
      elements
        .slice(0, 2000)
        .filter(
          (element) =>
            element.getClientRects().length > 0 &&
            (element.childElementCount === 0 || /^H[123]$/.test(element.tagName)),
        )
        .map((element) => (element as HTMLElement).innerText ?? element.textContent ?? ""),
    );
  const visibleTitle = visibleTitles.some((value) => normalize(value) === title);
  const visibleCompany = (" " + body + " ").includes(" " + company + " ");
  if (!company || !title || structured.length > 1) {
    throw new ObservationContractError("APPLICATION_DESTINATION_IDENTITY_UNVERIFIED");
  }
  const posting = structured[0];
  let structuredTitleMismatch = false;
  if (posting) {
    if (
      normalize(posting.company) !== company ||
      (verifiedIdentifier && posting.identifier && posting.identifier !== verifiedIdentifier)
    ) {
      throw new ObservationContractError("APPLICATION_DESTINATION_MISMATCH");
    }
    const samePosting = !!verifiedIdentifier && posting.identifier === verifiedIdentifier;
    if (normalize(posting.title) === title || samePosting) {
      return posting.identifier ?? verifiedIdentifier;
    }
    structuredTitleMismatch = true;
  }
  if (verifiedIdentifier) {
    const identifiers = await page
      .locator("[data-requisition-id],[data-job-id]")
      .evaluateAll((elements) =>
        elements
          .filter((element) => element.getClientRects().length > 0)
          .slice(0, 32)
          .map(
            (element) =>
              element.getAttribute("data-requisition-id") ?? element.getAttribute("data-job-id"),
          ),
      );
    const unique = [...new Set(identifiers.filter((value): value is string => !!value))];
    if (unique.length > 0) {
      if (unique.length !== 1 || unique[0] !== verifiedIdentifier) {
        throw new ObservationContractError("APPLICATION_DESTINATION_MISMATCH");
      }
      if (visibleCompany) {
        return verifiedIdentifier;
      }
    }
  }
  if (visibleCompany && visibleTitle) {
    return verifiedIdentifier;
  }
  if (structuredTitleMismatch) {
    throw new ObservationContractError("APPLICATION_DESTINATION_MISMATCH");
  }
  throw new ObservationContractError("APPLICATION_DESTINATION_IDENTITY_UNVERIFIED");
}
