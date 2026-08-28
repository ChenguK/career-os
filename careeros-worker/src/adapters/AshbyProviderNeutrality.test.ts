import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";

const repositoryRoot = resolve(process.cwd(), "..");
const providerTerms = /ASHBY_SEARCHABLE_SELECT|data-field-path|data-field-entry-id/;

describe("Ashby searchable-select provider boundary", () => {
  it.each([
    "careeros-worker/src/ApplicationPreparationCoordinator.ts",
    "careeros-worker/src/domain.ts",
    "careeros-worker/src/submissionWorker.ts",
    "backend/src/main/java/com/chengukargbo/careeros/preparation/ApplicationPreparationService.java",
    "backend/src/main/java/com/chengukargbo/careeros/preparation/PreparationApprovalService.java",
    "backend/src/main/java/com/chengukargbo/careeros/preparation/SubmissionService.java",
  ])("keeps Ashby widget mechanics out of generic code: %s", file => {
    expect(readFileSync(resolve(repositoryRoot, file), "utf8")).not.toMatch(providerTerms);
  });

  it("contains no acceptance-target special cases in production adapter code", () => {
    const source = readFileSync(resolve(repositoryRoot,
      "careeros-worker/src/adapters/AshbyAdapter.ts"), "utf8");
    expect(source).not.toMatch(/Luminary|Application 410|Form Target 398|4b2bda4191ce|940ed392/);
  });
});
