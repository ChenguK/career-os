import { createHash } from "node:crypto";
import type { Request } from "playwright";
import type { InspectionRequestEvidence } from "./AtsAdapter.js";

// Public query identities reconstructed from integrity-checked Ashby build ASTs and
// matched to saved inspection hashes. Neither has verified server-side semantics,
// intercepted variable/header contracts, or response evidence. This is NOT an allowlist.
const knownUnverifiedDocuments = new Set([
  "1e47d74f4e2d5c51dc83e6d610d6815a0cb4dc1df6d0f0fbe8647cf75a188c99",
  "58bd8614bf5154e4b05ff753a39b4d9abce2337885fba7aa1a6794aa62b55b18",
]);
/** Classification is provider-owned; unverified query syntax is never a read permission. */
export function classifyAshbyInspectionRequest(
  request: Request,
  authorizedUrl: string,
): InspectionRequestEvidence {
  const method = request.method();
  const safeMethod = ["GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"].includes(method)
    ? (method as InspectionRequestEvidence["method"])
    : "OTHER";
  const base: InspectionRequestEvidence = {
    method: safeMethod,
    origin: "UNEXPECTED",
    route: "UNKNOWN",
    classification: "UNKNOWN_REQUEST",
    permitted: false,
    hydration: "UNKNOWN",
    operationHash: null,
  };
  try {
    const u = new URL(request.url()),
      job = new URL(authorizedUrl);
    if (u.protocol !== "https:" || u.username || u.password || (u.port && u.port !== "443")) {
      return base;
    }
    const provider = ["jobs.ashbyhq.com", "api.ashbyhq.com"].includes(u.hostname);
    const resource = ["script", "stylesheet", "image", "font", "media"].includes(
      request.resourceType(),
    );
    base.origin = provider ? "PROVIDER" : resource ? "ASSET" : "OTHER";
    if (u.pathname === "/api/non-user-graphql") {
      base.route = "GRAPHQL";
      base.verification = {
        operationType: "UNKNOWN",
        knownDocument: false,
        contractMatched: false,
        responseReceived: false,
        condition: "DESTINATION_MISMATCH",
      };
      if (!provider || u.hostname !== job.hostname || method !== "POST") {
        return base;
      }
      try {
        const raw = request.postData();
        if (!raw || Buffer.byteLength(raw) > 65536) {
          base.verification.condition = raw ? "BODY_LIMIT" : "MALFORMED_BODY";
          return base;
        }
        const parsed: unknown = JSON.parse(raw);
        if (Array.isArray(parsed)) {
          return {
            ...base,
            classification: "UNKNOWN_POST",
            verification: {
              ...base.verification,
              operationType: "BATCH",
              condition: "BATCH_UNSUPPORTED",
            },
          };
        }
        if (!parsed || typeof parsed !== "object") {
          base.verification.condition = "MALFORMED_BODY";
          return base;
        }
        const body = parsed as { query?: unknown; operationName?: unknown; extensions?: unknown };
        const operation = typeof body.operationName === "string" ? body.operationName : "";
        const query = typeof body.query === "string" ? body.query : "";
        base.operationHash = createHash("sha256")
          .update(operation + "|" + query)
          .digest("hex");
        base.verification.knownDocument = knownUnverifiedDocuments.has(base.operationHash);
        base.verification.condition = base.verification.knownDocument
          ? "UNVERIFIED_SEMANTICS"
          : "UNVERIFIED_DOCUMENT";
        if (!query && body.extensions) {
          return {
            ...base,
            classification: "UNKNOWN_POST",
            verification: {
              ...base.verification,
              operationType: "PERSISTED",
              condition: "PERSISTED_QUERY_UNVERIFIED",
            },
          };
        }
        const knownMutation = [
          "ApiSubmitMultipleFormsAction",
          "ApiCreateFileUploadHandle",
          "ApiSetFormValueToFile",
          "ApiSetFormValue",
        ];
        if (knownMutation.includes(operation) || /^\s*mutation\b/.test(query)) {
          return {
            ...base,
            classification: "APPLICATION_MUTATION",
            hydration: "NO",
            verification: {
              ...base.verification,
              operationType: "MUTATION",
              condition: "NON_QUERY",
            },
          };
        }
        if (/^\s*query\b/.test(query)) {
          return {
            ...base,
            classification: "GRAPHQL_QUERY_UNVERIFIED",
            verification: { ...base.verification, operationType: "QUERY" },
          };
        }
        if (/^\s*subscription\b/.test(query)) {
          return {
            ...base,
            classification: "UNKNOWN_POST",
            verification: {
              ...base.verification,
              operationType: "SUBSCRIPTION",
              condition: "NON_QUERY",
            },
          };
        }
      } catch {
        base.verification.condition =
          "MALFORMED_BODY"; /* Neither the body nor parse error is persisted. */
      }
      return { ...base, classification: "UNKNOWN_POST" };
    }
    if (/(?:^|[/_-])(upload|submit|save|draft)(?:[/_-]|$)/i.test(u.pathname)) {
      return {
        ...base,
        route: "APPLICATION_ACTION",
        classification: "APPLICATION_MUTATION",
        hydration: "NO",
      };
    }
    if (!["GET", "HEAD"].includes(method)) {
      return { ...base, classification: method === "POST" ? "UNKNOWN_POST" : "UNKNOWN_REQUEST" };
    }
    if (resource) {
      return {
        ...base,
        route: "PUBLIC_ASSET",
        classification: "PUBLIC_RESOURCE_READ",
        permitted: true,
        hydration: "NO",
      };
    }
    if (request.isNavigationRequest()) {
      return {
        ...base,
        route: "APPLICATION_VIEW",
        classification: "PUBLIC_PAGE_READ",
        permitted: true,
        hydration: "YES",
      };
    }
    // No data-read exceptions for foreign origins, persisted query ids, or unknown GraphQL.
    if (
      provider &&
      u.hostname === job.hostname &&
      !u.search &&
      [job.pathname, job.pathname.replace(/\/application\/?$/, "") + "/application"].includes(
        u.pathname,
      )
    ) {
      return {
        ...base,
        route: "PROVIDER_DATA",
        classification: "PUBLIC_DATA_READ",
        permitted: true,
        hydration: "YES",
      };
    }
    return base;
  } catch {
    return base;
  }
}
