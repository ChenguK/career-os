import {
  classifiedQuestionIdentity,
  type ClassifiedField,
  type QuestionContext,
} from "../QuestionContext.js";
import { createHash } from "node:crypto";
import type { Request, Route } from "playwright";
import type { InspectionRequestEvidence, ProviderDataVerificationEvidence } from "./AtsAdapter.js";
export const ASHBY_HYDRATION_CONTRACT = "ASHBY_PUBLIC_FORM_READ_V1";
export const ashbyReadDocuments = Object.freeze({
  ApiJobPosting: "1e47d74f4e2d5c51dc83e6d610d6815a0cb4dc1df6d0f0fbe8647cf75a188c99",
  ApiOrganizationFromHostedJobsPageName:
    "58bd8614bf5154e4b05ff753a39b4d9abce2337885fba7aa1a6794aa62b55b18",
} as const);
type Operation = keyof typeof ashbyReadDocuments;
type Json = Record<string, unknown>;
const object = (x: unknown): x is Json => !!x && typeof x === "object" && !Array.isArray(x);
const keys = (x: Json, allowed: readonly string[]) =>
  Object.keys(x).every((k) => allowed.includes(k));
const text = (x: unknown, max = 4096): x is string =>
  typeof x === "string" && x.length > 0 && x.length <= max;
const uuid = (x: unknown): x is string =>
  typeof x === "string" && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(x);
export interface AshbyReadContract {
  operation: Operation;
  query: string;
  variables: Json;
  slug: string;
  job: string;
  url: string;
  verification: ProviderDataVerificationEvidence;
}
function scope(value: string) {
  const u = new URL(value),
    p = u.pathname.split("/").filter(Boolean);
  if (
    u.origin !== "https://jobs.ashbyhq.com" ||
    u.username ||
    u.password ||
    u.search ||
    u.hash ||
    p.length < 2 ||
    p.length > 3 ||
    (p.length === 3 && p[2] !== "application") ||
    !/^[a-z0-9][a-z0-9-]{0,99}$/.test(p[0]!) ||
    !uuid(p[1])
  ) {
    return null;
  }
  return { slug: p[0]!, job: p[1]! };
}
/** Identity, query roots and route-derived public variables establish an anonymous inspection read.
 * Temporary unfilled rendering state is incidental; no applicant/application/session identifiers are accepted.
 * This contract is used ONLY by a fresh guarded-inspection capability session. */
export function matchAshbyRead(
  request: Request,
  authorized: string,
): { contract?: AshbyReadContract; verification: ProviderDataVerificationEvidence } {
  const verification: ProviderDataVerificationEvidence = {
    operationType: "UNKNOWN",
    knownDocument: false,
    contractMatched: false,
    responseReceived: false,
    condition: "DESTINATION_MISMATCH",
    contractVersion: ASHBY_HYDRATION_CONTRACT,
    decision: "INSUFFICIENT_EVIDENCE",
  };
  const reject = (condition: ProviderDataVerificationEvidence["condition"]) => ({
    verification: { ...verification, condition },
  });
  try {
    const expected = scope(authorized),
      u = new URL(request.url());
    if (
      !expected ||
      u.origin !== "https://jobs.ashbyhq.com" ||
      u.username ||
      u.password ||
      u.hash ||
      u.pathname !== "/api/non-user-graphql"
    ) {
      return reject("DESTINATION_MISMATCH");
    }
    if (request.method() !== "POST" || request.resourceType() !== "fetch") {
      return reject("METHOD_OR_RESOURCE");
    }
    if (
      (request.headers?.()["content-type"] ?? "").split(";")[0]?.trim().toLowerCase() !==
      "application/json"
    ) {
      return reject("CONTENT_TYPE");
    }
    const raw = request.postData();
    if (!raw || Buffer.byteLength(raw) > 65536) {
      return reject("BODY_LIMIT");
    }
    const body: unknown = JSON.parse(raw);
    if (
      !object(body) ||
      !keys(body, ["operationName", "query", "variables"]) ||
      !object(body.variables) ||
      typeof body.operationName !== "string" ||
      typeof body.query !== "string"
    ) {
      return reject("MALFORMED_BODY");
    }
    const operation = body.operationName as Operation;
    const hash = createHash("sha256")
      .update(operation + "|" + body.query)
      .digest("hex");
    verification.operationType = "QUERY";
    verification.knownDocument =
      Object.hasOwn(ashbyReadDocuments, operation) && ashbyReadDocuments[operation] === hash;
    if (!verification.knownDocument) {
      return reject("UNVERIFIED_DOCUMENT");
    }
    if (u.searchParams.size !== 1 || u.searchParams.get("op") !== operation) {
      return reject("ENDPOINT_PARAMETERS");
    }
    const v = body.variables;
    if (v.organizationHostedJobsPageName !== expected.slug) {
      return reject("VARIABLE_MISMATCH");
    }
    if (
      operation === "ApiJobPosting"
        ? !keys(v, ["organizationHostedJobsPageName", "jobPostingId"]) ||
          v.jobPostingId !== expected.job
        : !keys(v, ["organizationHostedJobsPageName", "searchContext"]) ||
          (v.searchContext !== undefined &&
            v.searchContext !== null &&
            v.searchContext !== "JobPosting")
    ) {
      return reject("VARIABLE_MISMATCH");
    }
    verification.contractMatched = true;
    verification.condition = "VERIFIED_CONTRACT";
    verification.decision = "VERIFIED_INSPECTION_READ";
    return {
      verification,
      contract: {
        ...expected,
        operation,
        query: body.query,
        variables: v,
        url: u.toString(),
        verification,
      },
    };
  } catch {
    return reject("MALFORMED_BODY");
  }
}
const jobFields = [
  "__typename",
  "id",
  "title",
  "departmentName",
  "departmentExternalName",
  "locationName",
  "locationAddress",
  "workplaceType",
  "employmentType",
  "descriptionHtml",
  "isListed",
  "isConfidential",
  "teamNames",
  "secondaryLocationNames",
  "compensationTierSummary",
  "compensationTiers",
  "applicationDeadline",
  "compensationTierGuideUrl",
  "scrapeableCompensationSalarySummary",
  "compensationPhilosophyHtml",
  "applicationLimitCalloutHtml",
  "shouldAskForTextingConsent",
  "shouldAskForWhatsAppConsent",
  "candidateTextingPrivacyPolicyUrl",
  "candidateTextingTermsAndConditionsUrl",
  "legalEntityNameForTextingConsent",
  "automatedProcessingLegalNotice",
  "applicationForm",
  "surveyForms",
  "recaptchaAction",
];
const orgFields = [
  "__typename",
  "organizationId",
  "name",
  "publicWebsite",
  "customJobsPageUrl",
  "hostedJobsPageSlug",
  "allowJobPostIndexing",
  "isDemoOrg",
  "theme",
  "appConfirmationTrackingPixelHtml",
  "recruitingPrivacyPolicyUrl",
  "activeFeatureFlags",
  "timezone",
  "candidateScheduleCancellationReasonRequirementStatus",
  "showCookieBanner",
];
const themeFields = [
  "__typename",
  "colors",
  "showJobFilters",
  "showLocationAddress",
  "showTeams",
  "showAutofillApplicationsBox",
  "logoWordmarkImageUrl",
  "logoSquareImageUrl",
  "applicationSubmittedSuccessMessage",
  "jobBoardTopDescriptionHtml",
  "jobBoardBottomDescriptionHtml",
  "jobPostingBackUrl",
];
type ResponseEvidence = NonNullable<ProviderDataVerificationEvidence["responseEvidence"]>;
type Condition = ProviderDataVerificationEvidence["condition"];
class ContractFailure extends Error {
  constructor(
    readonly condition: Condition,
    readonly evidence: ResponseEvidence,
  ) {
    super("Response contract rejected");
  }
}
class DiagnosticBranchFailure extends Error {}
class DiagnosticWorkLimit extends Error {}
const MAX_MISMATCHES = 16,
  MAX_DIAGNOSTIC_WORK = 4096;
interface Collection {
  items: ResponseEvidence[];
  count: number;
  work: number;
  truncated: boolean;
  complete: boolean;
}
/** Paths and expectations are code constants. Unknown keys and values never enter evidence. */
function evaluateAshbyReadResponse(
  body: Buffer,
  c: Pick<AshbyReadContract, "operation" | "job" | "slug">,
  collection?: Collection,
): { condition: Condition; evidence: ResponseEvidence } {
  let stage: ResponseEvidence["stage"] = "BODY",
    identity: ResponseEvidence["identity"] = "NOT_CHECKED";
  const kind = (v: unknown): ResponseEvidence["observed"] =>
    v === undefined
      ? "MISSING"
      : v === null
        ? "NULL"
        : Array.isArray(v)
          ? "ARRAY"
          : typeof v === "object"
            ? "OBJECT"
            : typeof v === "string"
              ? "STRING"
              : typeof v === "boolean"
                ? "BOOLEAN"
                : "NUMBER";
  const evidence = (
    path: string,
    rule: ResponseEvidence["rule"],
    expected: ResponseEvidence["expected"],
    value: unknown,
  ): ResponseEvidence => ({
    schemaVersion: "ASHBY_RESPONSE_DIAGNOSTICS_V1",
    stage,
    path,
    rule,
    expected,
    observed: kind(value),
    responseBytes: body.length,
    identity,
  });
  const spend = () => {
    if (collection && ++collection.work > MAX_DIAGNOSTIC_WORK) {
      collection.complete = false;
      collection.truncated = true;
      throw new DiagnosticWorkLimit();
    }
  };
  const check = (
    ok: unknown,
    path: string,
    rule: ResponseEvidence["rule"],
    expected: ResponseEvidence["expected"],
    value: unknown,
    condition: Condition = "RESPONSE_SCHEMA",
  ) => {
    spend();
    if (ok) {
      return true;
    }
    const failure = evidence(path, rule, expected, value);
    if (!collection) {
      throw new ContractFailure(condition, failure);
    }
    collection.count++;
    if (collection.items.length < MAX_MISMATCHES) {
      collection.items.push(failure);
    } else {
      collection.truncated = true;
    }
    return false;
  };
  const branch = (fn: () => void) => {
    try {
      fn();
    } catch (error) {
      if (!collection || !(error instanceof DiagnosticBranchFailure)) {
        throw error;
      }
    }
  };
  const obj = (v: unknown, p: string): Json => {
    if (!check(object(v), p, "TYPE", "OBJECT", v)) {
      throw new DiagnosticBranchFailure();
    }
    return v as Json;
  };
  const allowed = (v: Json, p: string, list: readonly string[]) => {
    for (const key of Object.keys(v)) {
      spend();
      if (!list.includes(key)) {
        check(false, p, "ALLOWED_KEYS", "KNOWN_FIELDS", v);
        return;
      }
    }
  };
  const str = (v: unknown, p: string) => check(text(v), p, "BOUNDED_TEXT", "NONEMPTY_STRING", v);
  const bool = (v: unknown, p: string) => check(typeof v === "boolean", p, "TYPE", "BOOLEAN", v);
  // Only callers for the two verified FormRender roots invoke this field-entry helper.
  const visibility = (v: unknown, p: string) => {
    if (v !== null) {
      bool(v, p);
    }
  };
  const arr = (v: unknown, p: string, max: number, min = 0): unknown[] => {
    if (!check(Array.isArray(v), p, "TYPE", "ARRAY", v)) {
      return [];
    }
    const a = v as unknown[];
    if (!check(a.length >= min && a.length <= max, p, "ARRAY_BOUND", "BOUNDED_ARRAY", v)) {
      return [];
    }
    return a;
  };
  const form = (value: unknown, p: string) =>
    branch(() => {
      const f = obj(value, p);
      allowed(f, p, [
        "__typename",
        "id",
        "formControls",
        "errorMessages",
        "formErrors",
        "sections",
        "sourceFormDefinitionId",
      ]);
      if (
        !check(
          f.__typename === "FormRender",
          p + ".__typename",
          "VARIANT",
          "KNOWN_VARIANT",
          f.__typename,
        )
      ) {
        return;
      }
      str(f.id, p + ".id");
      const sections = arr(f.sections, p + ".sections", 64),
        controls = arr(f.formControls, p + ".formControls", 1, 1);
      arr(f.errorMessages, p + ".errorMessages", 0);
      arr(f.formErrors, p + ".formErrors", 0);
      if (f.sourceFormDefinitionId !== null) {
        str(f.sourceFormDefinitionId, p + ".sourceFormDefinitionId");
      }
      for (const value of controls) {
        branch(() => {
          const cp = p + ".formControls[]",
            control = obj(value, cp);
          allowed(control, cp, ["__typename", "identifier", "title"]);
          str(control.identifier, cp + ".identifier");
          str(control.title, cp + ".title");
        });
      }
      let fields = 0;
      const identities = new Set<string>();
      for (const value of sections) {
        branch(() => {
          const sp = p + ".sections[]",
            section = obj(value, sp);
          allowed(section, sp, [
            "__typename",
            "title",
            "descriptionHtml",
            "fieldEntries",
            "isHidden",
          ]);
          if (section.isHidden !== null) {
            bool(section.isHidden, sp + ".isHidden");
          }
          for (const value of arr(section.fieldEntries, sp + ".fieldEntries", 232)) {
            branch(() => {
              const ep = sp + ".fieldEntries[]",
                entry = obj(value, ep);
              if (!check(++fields <= 232, ep, "ARRAY_BOUND", "BOUNDED_ARRAY", value)) {
                return;
              }
              allowed(entry, ep, [
                "__typename",
                "id",
                "field",
                "fieldValue",
                "isRequired",
                "descriptionHtml",
                "isHidden",
              ]);
              str(entry.id, ep + ".id");
              if (text(entry.id)) {
                check(!identities.has(entry.id), ep + ".id", "UNIQUE_ID", "UNIQUE_ID", entry.id);
                identities.add(entry.id);
              }
              bool(entry.isRequired, ep + ".isRequired");
              visibility(entry.isHidden, ep + ".isHidden");
              branch(() => {
                const field = obj(entry.field, ep + ".field");
                str(field.path, ep + ".field.path");
                check(
                  [
                    "String",
                    "Email",
                    "File",
                    "Date",
                    "Number",
                    "Boolean",
                    "LongText",
                    "ValueSelect",
                    "MultiValueSelect",
                    "Phone",
                    "Score",
                    "SocialLink",
                  ].includes(String(field.type)),
                  ep + ".field.type",
                  "VARIANT",
                  "KNOWN_VARIANT",
                  field.type,
                );
                str(field.title, ep + ".field.title");
              });
              if (entry.fieldValue !== null) {
                branch(() => {
                  const vp = ep + ".fieldValue",
                    v = obj(entry.fieldValue, vp);
                  if (
                    !check(
                      v.__typename === "JSONBox",
                      vp + ".__typename",
                      "VARIANT",
                      "KNOWN_VARIANT",
                      v.__typename,
                    )
                  ) {
                    return;
                  }
                  allowed(v, vp, ["__typename", "value"]);
                  if (
                    check(Object.hasOwn(v, "value"), vp + ".value", "PRESENCE", "PRESENT", v.value)
                  ) {
                    check(
                      v.value === null ||
                        v.value === "" ||
                        (Array.isArray(v.value) && v.value.length === 0),
                      vp + ".value",
                      "EMPTY_INITIAL_VALUE",
                      "EMPTY_VALUE",
                      v.value,
                    );
                  }
                });
              }
            });
          }
        });
      }
      if (!collection || collection.count === 0) {
        check(fields > 0, p + ".sections[].fieldEntries", "ARRAY_BOUND", "NONEMPTY_ARRAY", []);
      }
    });
  try {
    if (!check(body.length <= 2097152, "$", "SIZE", "BOUNDED_BODY", undefined, "RESPONSE_BOUND")) {
      throw new DiagnosticBranchFailure();
    }
    stage = "JSON_PARSE";
    let parsed: unknown;
    try {
      parsed = JSON.parse(body.toString());
    } catch {
      throw new ContractFailure(
        "RESPONSE_SCHEMA",
        evidence("$", "JSON_PARSE", "VALID_JSON", undefined),
      );
    }
    stage = "ENVELOPE";
    const envelope = obj(parsed, "$");
    allowed(envelope, "$", ["data", "errors"]);
    check(
      envelope.errors === undefined ||
        (Array.isArray(envelope.errors) && envelope.errors.length === 0),
      "$.errors",
      "GRAPHQL_ERRORS",
      "ABSENT_OR_EMPTY_ARRAY",
      envelope.errors,
      "GRAPHQL_ERROR",
    );
    const data = obj(envelope.data, "$.data");
    stage = "SCHEMA";
    if (c.operation === "ApiJobPosting") {
      allowed(data, "$.data", ["jobPosting"]);
      const p = "$.data.jobPosting",
        j = obj(data.jobPosting, p);
      allowed(j, p, jobFields);
      if (
        !check(
          j.__typename === "JobPostingDetails",
          p + ".__typename",
          "VARIANT",
          "KNOWN_VARIANT",
          j.__typename,
        )
      ) {
        throw new DiagnosticBranchFailure();
      }
      str(j.title, p + ".title");
      bool(j.isListed, p + ".isListed");
      bool(j.isConfidential, p + ".isConfidential");
      const surveys = arr(j.surveyForms, p + ".surveyForms", 16);
      form(j.applicationForm, p + ".applicationForm");
      for (const survey of surveys) {
        form(survey, p + ".surveyForms[]");
      }
      if (collection && collection.count) {
        throw new DiagnosticBranchFailure();
      }
      stage = "IDENTITY";
      identity = j.id === c.job ? "MATCH" : "MISMATCH";
      check(
        identity === "MATCH",
        p + ".id",
        "ROUTE_IDENTITY",
        "MATCHING_IDENTITY",
        j.id,
        "RESPONSE_IDENTITY",
      );
    } else {
      allowed(data, "$.data", ["organization"]);
      const p = "$.data.organization",
        org = obj(data.organization, p);
      allowed(org, p, orgFields);
      if (
        !check(
          org.__typename === "Organization",
          p + ".__typename",
          "VARIANT",
          "KNOWN_VARIANT",
          org.__typename,
        )
      ) {
        throw new DiagnosticBranchFailure();
      }
      check(uuid(org.organizationId), p + ".organizationId", "UUID", "UUID", org.organizationId);
      str(org.name, p + ".name");
      for (const flag of arr(org.activeFeatureFlags, p + ".activeFeatureFlags", 500)) {
        check(
          text(flag, 256),
          p + ".activeFeatureFlags[]",
          "BOUNDED_TEXT",
          "NONEMPTY_STRING",
          flag,
        );
      }
      bool(org.showCookieBanner, p + ".showCookieBanner");
      branch(() => allowed(obj(org.theme, p + ".theme"), p + ".theme", themeFields));
      if (collection && collection.count) {
        throw new DiagnosticBranchFailure();
      }
      stage = "IDENTITY";
      identity = org.hostedJobsPageSlug === c.slug ? "MATCH" : "MISMATCH";
      check(
        identity === "MATCH",
        p + ".hostedJobsPageSlug",
        "ROUTE_IDENTITY",
        "MATCHING_IDENTITY",
        org.hostedJobsPageSlug,
        "RESPONSE_IDENTITY",
      );
    }
    return {
      condition: "RESPONSE_VALIDATED",
      evidence: evidence("$", "VALIDATED", "VALID_RESPONSE", parsed),
    };
  } catch (error) {
    if (
      collection &&
      (error instanceof DiagnosticBranchFailure || error instanceof DiagnosticWorkLimit)
    ) {
      return { condition: "RESPONSE_SCHEMA", evidence: collection.items[0]! };
    }
    if (error instanceof ContractFailure) {
      return { condition: error.condition, evidence: error.evidence };
    }
    throw error;
  }
}
/** Authoritative decision is fixed before the diagnostic-only second pass. */
export function inspectAshbyReadResponse(
  body: Buffer,
  c: Pick<AshbyReadContract, "operation" | "job" | "slug">,
) {
  const result = evaluateAshbyReadResponse(body, c);
  if (result.condition === "RESPONSE_VALIDATED") {
    return result;
  }
  const collection: Collection = { items: [], count: 0, work: 0, truncated: false, complete: true };
  try {
    evaluateAshbyReadResponse(body, c, collection);
  } catch {
    collection.complete = false;
    collection.truncated = true;
  }
  // Parsing/bounds failures may not enter the structural visitor.
  if (!collection.items.length) {
    collection.items.push(result.evidence);
  }
  return {
    ...result,
    mismatches: {
      schemaVersion: "ASHBY_RESPONSE_MISMATCHES_V1" as const,
      items: collection.items,
      totalMismatchCount: collection.complete ? Math.max(1, collection.count) : null,
      truncated: collection.truncated,
      workUnits: Math.min(collection.work, MAX_DIAGNOSTIC_WORK),
    },
  };
}
export function validateAshbyReadResponse(
  body: Buffer,
  c: Pick<AshbyReadContract, "operation" | "job" | "slug">,
): Condition {
  return inspectAshbyReadResponse(body, c).condition;
}
export function ashbyReadHydration(authorized: string) {
  const contracts = new WeakMap<Request, AshbyReadContract>();
  const active: AshbyReadContract[] = [];
  let failed = false;
  let fields: ClassifiedField[] | null = null;
  let classificationFailure: string | null = null;
  function classify(
    request: Request,
    ordinary: InspectionRequestEvidence,
  ): InspectionRequestEvidence {
    if (ordinary.route !== "GRAPHQL" || ordinary.classification === "APPLICATION_MUTATION") {
      return ordinary;
    }
    const match = matchAshbyRead(request, authorized);
    if (match.contract && !failed) {
      if (active.filter((c) => c.operation === match.contract!.operation).length >= 2) {
        return {
          ...ordinary,
          permitted: false,
          hydration: "YES",
          verification: {
            ...match.verification,
            contractMatched: false,
            decision: "INSUFFICIENT_EVIDENCE",
            condition: "REQUEST_LIMIT",
          },
        };
      }
      active.push(match.contract);
      contracts.set(request, match.contract);
      return {
        ...ordinary,
        classification: "VERIFIED_READ_ONLY_HYDRATION",
        permitted: true,
        hydration: "YES",
        verification: match.verification,
      };
    }
    return {
      ...ordinary,
      permitted: false,
      hydration: "YES",
      verification: {
        ...match.verification,
        knownDocument:
          match.verification.knownDocument || ordinary.verification?.knownDocument === true,
        operationType: ordinary.verification?.operationType ?? match.verification.operationType,
      },
    };
  }
  async function intercept(route: Route): Promise<boolean> {
    const request = route.request(),
      c = contracts.get(request);
    if (!c) {
      if (new URL(request.url()).pathname === "/api/non-user-graphql") {
        failed = true;
        await route.abort();
        return true;
      }
      return false;
    }
    let response: Awaited<ReturnType<Route["fetch"]>> | undefined;
    const reject = async (condition: ProviderDataVerificationEvidence["condition"]) => {
      failed = true;
      c.verification.condition = condition;
      if (condition === "HEADER_MISMATCH") {
        c.verification.contractMatched = false;
        c.verification.decision = "INSUFFICIENT_EVIDENCE";
      }
      await route.abort().catch(() => undefined);
      return true;
    };
    try {
      const headers = await request.allHeaders();
      if (headers.authorization || headers["proxy-authorization"]) {
        return await reject("HEADER_MISMATCH");
      }
      response = await route.fetch({
        maxRedirects: 0,
        maxRetries: 0,
        timeout: 10000,
        headers: {
          "content-type": "application/json",
          accept: "application/json",
          origin: "https://jobs.ashbyhq.com",
          referer: `https://jobs.ashbyhq.com/${c.slug}/${c.job}/application`,
          cookie: "",
          authorization: "",
          "proxy-authorization": "",
          "x-ashby-client-request-timestamp": new Date().toISOString(),
        },
        postData: JSON.stringify({
          operationName: c.operation,
          query: c.query,
          variables: c.variables,
        }),
      });
      c.verification.responseReceived = true;
      if ((response.status() >= 300 && response.status() < 400) || response.url() !== c.url) {
        return await reject("RESPONSE_REDIRECT");
      }
      if (response.status() !== 200) {
        return await reject("RESPONSE_STATUS");
      }
      const responseHeaders = response.headers();
      if (
        (responseHeaders["content-type"] ?? "").split(";")[0]?.trim().toLowerCase() !==
        "application/json"
      ) {
        return await reject("RESPONSE_CONTENT_TYPE");
      }
      if (Number(responseHeaders["content-length"] ?? 0) > 2097152) {
        return await reject("RESPONSE_BOUND");
      }
      const body = await response.body(),
        validation = inspectAshbyReadResponse(body, c),
        condition = validation.condition;
      c.verification.responseEvidence = validation.evidence;
      if ("mismatches" in validation) {
        c.verification.responseMismatches = validation.mismatches;
      }
      if (condition !== "RESPONSE_VALIDATED") {
        return await reject(condition);
      }
      c.verification.condition = condition;
      if (c.operation === "ApiJobPosting") {
        classificationFailure = null;
        try {
          const jobData = JSON.parse(body.toString()).data.jobPosting as Json;
          const bound: ClassifiedField[] = [];
          for (const [classification, forms] of [
            ["APPLICATION", [jobData.applicationForm]],
            ["SURVEY", jobData.surveyForms],
          ] as const) {
            for (const raw of forms as Json[]) {
              if (!text(raw.sourceFormDefinitionId)) {
                if (classification === "SURVEY") {
                  throw new Error("ASHBY_SURVEY_IDENTITY_AMBIGUOUS");
                }
                continue;
              }
              for (const [index, section] of (raw.sections as Json[]).entries()) {
                for (const entry of section.fieldEntries as Json[]) {
                  const field = entry.field as Json;
                  if (
                    classification === "SURVEY" &&
                    ![
                      "String",
                      "Email",
                      "Phone",
                      "LongText",
                      "Number",
                      "Boolean",
                      "ValueSelect",
                      "MultiValueSelect",
                      "File",
                    ].includes(String(field.type))
                  ) {
                    throw new Error("ASHBY_SURVEY_FIELD_TYPE_UNSUPPORTED");
                  }
                  if (
                    classification === "SURVEY" &&
                    ["condition", "conditions", "visibilityCondition"].some(
                      (key) => field[key] !== undefined && field[key] !== null,
                    )
                  ) {
                    throw new Error("ASHBY_SURVEY_CONDITIONAL_UNSUPPORTED");
                  }
                  if (field.type === "File") {
                    if (classification === "SURVEY") {
                      throw new Error("ASHBY_SURVEY_FIELD_TYPE_UNSUPPORTED");
                    }
                    continue;
                  }
                  const context: QuestionContext = {
                    classification,
                    provider: "ASHBY",
                    jobKey: c.slug + "/" + c.job,
                    sourceFormId: raw.sourceFormDefinitionId,
                    sectionId: "section:" + index,
                    sectionLabel: typeof section.title === "string" ? section.title : "",
                    providerQuestionId: field.path as string,
                    fieldId: field.path as string,
                    observationVersion: "ASHBY_FORM_CLASSIFICATION_V1",
                    confidence: "VERIFIED",
                  };
                  bound.push({
                    context,
                    canonicalId: classifiedQuestionIdentity(context),
                    renderEntryId: entry.id as string,
                    required: entry.isRequired as boolean,
                    visible: section.isHidden !== true && entry.isHidden !== true,
                    fieldType: field.type as string,
                  });
                }
              }
            }
          }
          if (
            bound.some(
              (f, i) =>
                bound.findIndex(
                  (v) => v.canonicalId === f.canonicalId || v.renderEntryId === f.renderEntryId,
                ) !== i,
            )
          ) {
            throw new Error("ASHBY_SURVEY_IDENTITY_AMBIGUOUS");
          }
          fields = bound;
        } catch (error) {
          fields = null;
          classificationFailure =
            error instanceof Error && error.message.startsWith("ASHBY_SURVEY_")
              ? error.message
              : "ASHBY_SURVEY_CLASSIFICATION_UNSUPPORTED";
        }
      }
      await route.fulfill({ status: 200, headers: { "content-type": "application/json" }, body });
      return true;
    } catch {
      return await reject("RESPONSE_UNAVAILABLE");
    } finally {
      await response?.dispose().catch(() => undefined);
    }
  }
  async function settled() {
    const deadline = Date.now() + 10000;
    while (
      active.some((c) => c.verification.condition === "VERIFIED_CONTRACT") &&
      Date.now() < deadline
    ) {
      await new Promise((resolve) => setTimeout(resolve, 25));
    }
    for (const c of active) {
      if (c.verification.condition === "VERIFIED_CONTRACT") {
        c.verification.condition = "RESPONSE_UNAVAILABLE";
        failed = true;
      }
    }
  }
  return {
    classify,
    intercept,
    settled,
    classifiedFields: () => fields,
    classificationFailure: () => classificationFailure,
    failed: () => failed,
  };
}
