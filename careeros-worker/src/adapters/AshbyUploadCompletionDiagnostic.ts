import type { Locator, Page, Request } from "playwright";
import type {
  ResumeUploadDiagnostic,
  UploadNetworkObservation,
  UploadProviderVerificationOutcome,
  UploadWidgetObservation,
  UploadControlSample,
  AshbyMutationCandidate,
  UploadBoundaryTimelineEvent,
  UploadControlTransition,
} from "../domain.js";

export const ASHBY_UPLOAD_DIAGNOSTIC_TIMEOUT_MS = 10_000;
const POLL_MS = 50,
  SETTLE_MS = 250,
  MAX_RELEVANT_REQUESTS = 20;
const MAX_TIMELINE = 64,
  MAX_MUTATION_CANDIDATES = 20;
let bindingSequence = 0;

export async function observeAshbyUploadCompletion(
  page: Page,
  input: Locator,
  interaction: () => Promise<void>,
  timeoutMs = ASHBY_UPLOAD_DIAGNOSTIC_TIMEOUT_MS,
  externalId = "_systemfield_resume",
): Promise<ResumeUploadDiagnostic> {
  const started = new WeakMap<Request, { sequence: number; at: number }>();
  const candidates = new Map<
    Request,
    { sequence: number; at: number; phase: AshbyMutationCandidate["phase"] }
  >();
  const network: UploadNetworkObservation[] = [];
  let sequence = 0,
    pendingCount = 0,
    interactionStarted = false;
  let uploadHandleCreated = false,
    uploadTargetPresent = false,
    fileValueAttached = false,
    fileAssociationRecognized = false;
  let targetFieldCorrelated = false,
    providerErrorsPresent = false,
    handleSeen = false;
  const handleRequests = new WeakSet<Request>(),
    fileAssociationRequests = new WeakSet<Request>(),
    classificationTasks: Promise<void>[] = [];
  const transferRequests = new Map<
    Request,
    {
      at: number;
      url: string;
      state: "PENDING" | "COMPLETED" | "FAILED";
      status: number | null;
      durationMs: number;
    }
  >();
  let uploadTargetUrl: string | null = null;
  const mutationCandidates: AshbyMutationCandidate[] = [];
  const timeline: UploadBoundaryTimelineEvent[] = [];
  let candidateSequence = 0;
  let timelineSequence = 0,
    phase: AshbyMutationCandidate["phase"] = "BEFORE_INPUT";
  const timelineEvent = (type: UploadBoundaryTimelineEvent["type"]) => {
    if (timeline.length < MAX_TIMELINE) {
      timeline.push({ sequence: ++timelineSequence, type, interactionPhase: phase });
    }
  };
  const binding = `__careerosUploadBoundary${++bindingSequence}`;
  await page.exposeBinding(binding, (_source, type: string) => {
    if (type === "INPUT_EVENT") {
      phase = "INPUT_TO_CHANGE";
    } else if (type === "CHANGE_EVENT") {
      phase = "CHANGE_TO_RESOLVED";
    }
    timelineEvent(type as UploadBoundaryTimelineEvent["type"]);
  });
  await installControlBoundary(page, input, binding);
  timelineEvent("BEFORE_FILE_INTERACTION");
  const onRequest = (request: Request) => {
    const operation = ashbyUploadOperation(request);
    if (operation === "ApiCreateFileUploadHandle") {
      handleSeen = true;
      handleRequests.add(request);
    }
    if (operation === "ApiSetFormValueToFile") {
      fileAssociationRecognized = true;
      fileAssociationRequests.add(request);
      if (requestTargetsExternalId(request, externalId)) {
        targetFieldCorrelated = true;
      }
    }
    if (
      interactionStarted &&
      handleSeen &&
      operation === null &&
      isPotentialStorageMutation(request)
    ) {
      transferRequests.set(request, {
        at: Date.now(),
        url: request.url(),
        state: "PENDING",
        status: null,
        durationMs: 0,
      });
    }
    if (
      interactionStarted &&
      (operation !== null || isLikelyUploadRequest(request)) &&
      sequence < MAX_RELEVANT_REQUESTS
    ) {
      started.set(request, { sequence: ++sequence, at: Date.now() });
      pendingCount++;
      timelineEvent("CLASSIFIED_UPLOAD_REQUEST_STARTED");
      return;
    }
    if (
      interactionStarted &&
      isAshbyMutationCandidate(request) &&
      candidateSequence < MAX_MUTATION_CANDIDATES
    ) {
      candidates.set(request, { sequence: ++candidateSequence, at: Date.now(), phase });
      timelineEvent("UNCLASSIFIED_ASHBY_MUTATION_STARTED");
    }
  };
  const onResponse = (response: import("playwright").Response) => {
    const value = started.get(response.request());
    if (handleRequests.has(response.request())) {
      classificationTasks.push(
        response
          .json()
          .then((body) => {
            const evidence = classifyHandleResponse(body);
            providerErrorsPresent ||= evidence.errorsPresent;
            uploadHandleCreated = evidence.handlePresent;
            uploadTargetPresent = evidence.targetPresent && evidence.metadataPresent;
            uploadTargetUrl = evidence.targetUrl;
          })
          .catch(() => {
            providerErrorsPresent = true;
          }),
      );
    }
    if (fileAssociationRequests.has(response.request())) {
      classificationTasks.push(
        response
          .json()
          .then((body) => {
            const evidence = classifyAssociationResponse(body, externalId);
            providerErrorsPresent ||= evidence.errorsPresent;
            targetFieldCorrelated &&= evidence.targetCorrelated;
            fileValueAttached = evidence.typedFileAtTarget;
          })
          .catch(() => undefined),
      );
    }
    if (value) {
      started.delete(response.request());
      pendingCount--;
      network.push(observation(response.request(), value, "COMPLETED", response.status()));
      timelineEvent("REQUEST_COMPLETED");
    }
    const candidate = candidates.get(response.request());
    if (candidate) {
      candidates.delete(response.request());
      mutationCandidates.push(
        candidateObservation(response.request(), candidate, "COMPLETED", response.status()),
      );
      timelineEvent("REQUEST_COMPLETED");
    }
    const transfer = transferRequests.get(response.request());
    if (transfer) {
      transfer.state = "COMPLETED";
      transfer.status = response.status();
      transfer.durationMs = Math.min(60000, Date.now() - transfer.at);
    }
  };
  const onFailed = (request: Request) => {
    const value = started.get(request);
    if (value) {
      started.delete(request);
      pendingCount--;
      network.push(observation(request, value, "FAILED", null));
      timelineEvent("REQUEST_FAILED");
    }
    const candidate = candidates.get(request);
    if (candidate) {
      candidates.delete(request);
      mutationCandidates.push(candidateObservation(request, candidate, "FAILED", null));
      timelineEvent("REQUEST_FAILED");
    }
    const transfer = transferRequests.get(request);
    if (transfer?.state === "PENDING") {
      transfer.state = "FAILED";
      transfer.durationMs = Math.min(60000, Date.now() - transfer.at);
    }
  };
  page.on("request", onRequest);
  page.on("response", onResponse);
  page.on("requestfailed", onFailed);
  const began = Date.now();
  try {
    interactionStarted = true;
    await interaction();
    phase = "AFTER_RESOLVED";
    await captureControlPoint(page, "SET_INPUT_FILES_RESOLVED");
    timelineEvent("SET_INPUT_FILES_RESOLVED");
    let widget = await inspectUploadWidget(input),
      lastChange = Date.now(),
      signature = JSON.stringify(widget);
    while (Date.now() - began < timeoutMs) {
      const next = await inspectUploadWidget(input),
        nextSignature = JSON.stringify(next);
      if (nextSignature !== signature) {
        signature = nextSignature;
        lastChange = Date.now();
        widget = next;
      }
      if (widget.successState || widget.errorState) {
        await Promise.allSettled(classificationTasks);
        return withClassifications(
          await finish(
            page,
            providerOutcome(widget, network, false, pendingCount, contractEvidence()),
            network,
            widget,
            false,
            began,
            pendingCount,
            finalCandidates(candidates, mutationCandidates),
            timeline,
          ),
          contractEvidence(),
        );
      }
      const requestsStarted = sequence > 0,
        requestsFinished = network.length === sequence;
      if (requestsFinished && requestsStarted && Date.now() - lastChange >= SETTLE_MS) {
        await Promise.allSettled(classificationTasks);
        const evidence = contractEvidence();
        if (evidence.accepted || evidence.rejected || Date.now() - lastChange >= SETTLE_MS * 4) {
          return withClassifications(
            await finish(
              page,
              providerOutcome(widget, network, false, pendingCount, evidence),
              network,
              widget,
              false,
              began,
              pendingCount,
              finalCandidates(candidates, mutationCandidates),
              timeline,
            ),
            evidence,
          );
        }
      }
      await page.waitForTimeout(Math.min(POLL_MS, Math.max(1, timeoutMs - (Date.now() - began))));
    }
    widget = await inspectUploadWidget(input);
    await Promise.allSettled(classificationTasks);
    const evidence = contractEvidence();
    return withClassifications(
      await finish(
        page,
        providerOutcome(widget, network, true, pendingCount, evidence),
        network,
        widget,
        true,
        began,
        pendingCount,
        finalCandidates(candidates, mutationCandidates),
        timeline,
      ),
      evidence,
    );
  } finally {
    page.off("request", onRequest);
    page.off("response", onResponse);
    page.off("requestfailed", onFailed);
    await cleanupControlBoundary(page).catch(() => undefined);
    pendingCount = 0;
  }
  function contractEvidence() {
    const matching = [...transferRequests.values()].filter((item) =>
      matchesUploadTarget(item.url, uploadTargetUrl),
    );
    const directTransferSucceeded = matching.some(
      (item) => item.state === "COMPLETED" && (item.status ?? 0) >= 200 && (item.status ?? 0) < 300,
    );
    const transferFailed = matching.some(
      (item) => item.state === "FAILED" || (item.status ?? 0) >= 400,
    );
    return {
      uploadHandleCreated,
      uploadTargetPresent,
      directTransferAttempted: matching.length > 0,
      directTransferSucceeded,
      directTransferFailed: transferFailed,
      directTransferDurationMs: Math.max(0, ...matching.map((item) => item.durationMs)),
      fileAssociationRecognized,
      targetFieldCorrelated,
      fileValueAttached,
      providerErrorsPresent,
      accepted:
        uploadHandleCreated &&
        uploadTargetPresent &&
        directTransferSucceeded &&
        fileAssociationRecognized &&
        targetFieldCorrelated &&
        fileValueAttached &&
        !providerErrorsPresent,
      rejected: providerErrorsPresent || transferFailed,
    };
  }
}

export function ashbyUploadOperation(
  request: Pick<Request, "url" | "method" | "postDataJSON">,
): "ApiCreateFileUploadHandle" | "ApiSetFormValueToFile" | null {
  let url: URL;
  try {
    url = new URL(request.url());
  } catch {
    return null;
  }
  if (
    request.method() !== "POST" ||
    !(url.hostname === "jobs.ashbyhq.com" || url.hostname.endsWith(".ashbyhq.com"))
  ) {
    return null;
  }
  try {
    const body = request.postDataJSON() as { operationName?: unknown };
    return body.operationName === "ApiCreateFileUploadHandle" ||
      body.operationName === "ApiSetFormValueToFile"
      ? body.operationName
      : null;
  } catch {
    return null;
  }
}

export function ashbyTypedFileAssociationConfirmed(
  body: unknown,
  externalId = "_systemfield_resume",
): boolean {
  return classifyAssociationResponse(body, externalId).typedFileAtTarget;
}

type ContractEvidence = {
  uploadHandleCreated: boolean;
  uploadTargetPresent: boolean;
  directTransferAttempted: boolean;
  directTransferSucceeded: boolean;
  directTransferFailed: boolean;
  directTransferDurationMs: number;
  fileAssociationRecognized: boolean;
  targetFieldCorrelated: boolean;
  fileValueAttached: boolean;
  providerErrorsPresent: boolean;
  accepted: boolean;
  rejected: boolean;
};
function withClassifications(
  value: ResumeUploadDiagnostic,
  e: ContractEvidence,
): ResumeUploadDiagnostic {
  return {
    ...value,
    uploadHandleCreated: e.uploadHandleCreated,
    uploadTargetPresent: e.uploadTargetPresent,
    directTransferAttempted: e.directTransferAttempted,
    directTransferSucceeded: e.directTransferSucceeded,
    directTransferFailed: e.directTransferFailed,
    directTransferDurationMs: e.directTransferDurationMs,
    fileAssociationRecognized: e.fileAssociationRecognized,
    targetFieldCorrelated: e.targetFieldCorrelated,
    fileValueAttached: e.fileValueAttached,
    providerErrorsPresent: e.providerErrorsPresent,
  };
}

export function classifyHandleResponse(body: unknown) {
  const errors = hasErrors(body);
  const root =
    findObjectByKey(body, "fileUploadHandle") ?? findObjectByKey(body, "createFileUploadHandle");
  const targetUrl = findString(root, ["url", "uploadUrl", "targetUrl"]);
  const handlePresent = !!findString(root, ["handle", "uploadHandle", "id"]);
  const metadataPresent = hasUploadMetadata(root);
  return {
    errorsPresent: errors,
    handlePresent: handlePresent && !errors,
    targetPresent: targetUrl !== null,
    metadataPresent,
    targetUrl,
  };
}
export function classifyAssociationResponse(body: unknown, externalId: string) {
  const errors = hasErrors(body);
  const root = findObjectByKey(body, "setFormValueToFile");
  const formError = containsType(root, /error/i) || hasReturnedFormErrors(root);
  const entries = findObjects(root, (value) => identity(value) === externalId);
  const attached = entries.some((entry) => isReturnedSingleFile(entry.fieldValue));
  return {
    errorsPresent: errors || formError,
    targetCorrelated: entries.length === 1,
    typedFileAtTarget: entries.length === 1 && attached,
  };
}
function requestTargetsExternalId(request: Pick<Request, "postDataJSON">, externalId: string) {
  try {
    const body = request.postDataJSON() as { variables?: unknown };
    return findObjects(body.variables, (value) => identity(value) === externalId).length === 1;
  } catch {
    return false;
  }
}
function identity(value: Record<string, unknown>) {
  for (const key of ["fieldPath", "externalId", "fieldId", "path", "questionId", "field"]) {
    if (value[key] !== undefined) {
      return value[key];
    }
  }
  return null;
}
function hasErrors(body: unknown) {
  return (
    body !== null &&
    typeof body === "object" &&
    Array.isArray((body as { errors?: unknown }).errors) &&
    (body as { errors: unknown[] }).errors.length > 0
  );
}
function hasReturnedFormErrors(value: unknown) {
  let found = false;
  walk(value, (item) => {
    for (const key of ["formErrors", "errorMessages"]) {
      const errors = item[key];
      if (
        (Array.isArray(errors) && errors.length > 0) ||
        (typeof errors === "string" && errors.length > 0)
      ) {
        found = true;
        return;
      }
    }
  });
  return found;
}
function isReturnedSingleFile(value: unknown) {
  if (value === null || typeof value !== "object" || Array.isArray(value)) {
    return false;
  }
  const file = value as Record<string, unknown>;
  return (
    (file.__typename === undefined || file.__typename === "File") &&
    typeof file.id === "string" &&
    file.id.length > 0 &&
    typeof file.filename === "string" &&
    file.filename.length > 0
  );
}
function containsType(value: unknown, pattern: RegExp): boolean {
  return (
    findObjects(
      value,
      (item) => typeof item.__typename === "string" && pattern.test(item.__typename),
    ).length > 0
  );
}
function findObjectByKey(value: unknown, key: string): Record<string, unknown> | null {
  let found: Record<string, unknown> | null = null;
  walk(value, (item) => {
    const candidate = item[key];
    if (!found && candidate && typeof candidate === "object" && !Array.isArray(candidate)) {
      found = candidate as Record<string, unknown>;
    }
  });
  return found;
}
function findString(value: unknown, keys: string[]): string | null {
  let found: string | null = null;
  walk(value, (item) => {
    for (const key of keys) {
      if (!found && typeof item[key] === "string" && (item[key] as string).length > 0) {
        found = item[key] as string;
      }
    }
  });
  return found;
}
function hasUploadMetadata(value: unknown) {
  let found = false;
  walk(value, (item) => {
    for (const key of ["fields", "formFields", "headers"]) {
      const candidate = item[key];
      if (candidate !== null && typeof candidate === "object" && !Array.isArray(candidate)) {
        found = true;
        return;
      }
      if (typeof candidate === "string") {
        try {
          const parsed = JSON.parse(candidate) as unknown;
          if (parsed !== null && typeof parsed === "object" && !Array.isArray(parsed)) {
            found = true;
            return;
          }
        } catch {
          /* invalid provider metadata */
        }
      }
    }
  });
  return found;
}
function findObjects(value: unknown, predicate: (value: Record<string, unknown>) => boolean) {
  const found: Record<string, unknown>[] = [];
  walk(value, (item) => {
    if (predicate(item)) {
      found.push(item);
    }
  });
  return found;
}
function walk(
  value: unknown,
  visit: (value: Record<string, unknown>) => void,
  seen = new Set<unknown>(),
) {
  if (value === null || typeof value !== "object" || seen.has(value)) {
    return;
  }
  seen.add(value);
  if (!Array.isArray(value)) {
    visit(value as Record<string, unknown>);
  }
  for (const child of Object.values(value)) {
    walk(child, visit, seen);
  }
}
function isPotentialStorageMutation(request: Request) {
  try {
    new URL(request.url());
  } catch {
    return false;
  }
  return (
    ["POST", "PUT"].includes(request.method()) && ["fetch", "xhr"].includes(request.resourceType())
  );
}
function matchesUploadTarget(requestUrl: string, targetUrl: string | null) {
  if (!targetUrl) {
    return false;
  }
  try {
    const request = new URL(requestUrl),
      target = new URL(targetUrl);
    return request.origin === target.origin && request.pathname === target.pathname;
  } catch {
    return false;
  }
}

function isLikelyUploadRequest(request: Request): boolean {
  let url: URL;
  try {
    url = new URL(request.url());
  } catch {
    return false;
  }
  return (
    (url.hostname === "jobs.ashbyhq.com" || url.hostname.endsWith(".ashbyhq.com")) &&
    ["POST", "PUT", "PATCH"].includes(request.method()) &&
    ["fetch", "xhr"].includes(request.resourceType()) &&
    /(?:^|[-_/])(upload|attachment|file|resume)(?:[-_/]|$)/i.test(url.pathname)
  );
}

function isAshbyMutationCandidate(request: Request): boolean {
  let url: URL;
  try {
    url = new URL(request.url());
  } catch {
    return false;
  }
  return (
    (url.hostname === "jobs.ashbyhq.com" || url.hostname.endsWith(".ashbyhq.com")) &&
    ["POST", "PUT", "PATCH"].includes(request.method()) &&
    ["fetch", "xhr"].includes(request.resourceType()) &&
    !/(?:^|[-_/])(upload|attachment|file|resume)(?:[-_/]|$)/i.test(url.pathname)
  );
}

function observation(
  request: Request,
  value: { sequence: number; at: number },
  state: "COMPLETED" | "FAILED",
  status: number | null,
): UploadNetworkObservation {
  const url = new URL(request.url());
  return {
    sequence: value.sequence,
    method: request.method() as "POST" | "PUT" | "PATCH",
    host: url.hostname,
    pathname: sanitizeDiagnosticPath(url.pathname),
    resourceType: request.resourceType() as "fetch" | "xhr",
    state,
    status,
    durationMs: Math.max(0, Date.now() - value.at),
  };
}

function candidateObservation(
  request: Request,
  value: { sequence: number; at: number; phase: AshbyMutationCandidate["phase"] },
  state: "STARTED" | "COMPLETED" | "FAILED",
  status: number | null,
): AshbyMutationCandidate {
  const url = new URL(request.url());
  return {
    sequence: value.sequence,
    method: request.method() as "POST" | "PUT" | "PATCH",
    host: url.hostname,
    pathname: sanitizeDiagnosticPath(url.pathname),
    resourceType: request.resourceType() as "fetch" | "xhr",
    state,
    status,
    durationMs: Math.max(0, Date.now() - value.at),
    phase: value.phase,
  };
}

function finalCandidates(
  pending: Map<Request, { sequence: number; at: number; phase: AshbyMutationCandidate["phase"] }>,
  completed: AshbyMutationCandidate[],
): AshbyMutationCandidate[] {
  return [
    ...completed,
    ...[...pending.entries()].map(([request, value]) =>
      candidateObservation(request, value, "STARTED", null),
    ),
  ].sort((a, b) => a.sequence - b.sequence);
}

const SENSITIVE_FILE_EXTENSION =
  /\.(?:pdf|docx?|txt|rtf|odt|jpe?g|png|gif|webp|heic|zip|tar|gz|tgz|rar|7z|csv|xlsx?)$/i;

export function sanitizeDiagnosticPath(pathname: string): string {
  return pathname
    .split("/")
    .map((part) => {
      if (part.length > 1 && !part.startsWith(".") && SENSITIVE_FILE_EXTENSION.test(part)) {
        return ":file";
      }
      if (
        /^[0-9a-f]{8}-[0-9a-f-]{27,}$/i.test(part) ||
        /^\d+$/.test(part) ||
        part.length > 48 ||
        /(?=.{16,48}$)(?=.*[a-zA-Z])(?=.*\d)[a-zA-Z0-9._-]+$/.test(part)
      ) {
        return ":id";
      }
      return part.replace(/[^a-zA-Z0-9._-]/g, "");
    })
    .join("/")
    .slice(0, 120);
}

async function inspectUploadWidget(input: Locator): Promise<UploadWidgetObservation> {
  const count = await input.count();
  if (count !== 1) {
    return emptyWidget(count);
  }
  return input.evaluate((element: HTMLInputElement) => {
    const scope = (element.closest("[data-upload-state],[data-state],[data-testid],fieldset") ??
      element.parentElement?.parentElement ??
      element.parentElement) as HTMLElement | null;
    const controls = scope
      ? Array.from(scope.querySelectorAll<HTMLElement>('button,[role="button"]')).filter(
          (node) =>
            node.getClientRects().length > 0 && getComputedStyle(node).visibility !== "hidden",
        )
      : [];
    const action = (control: HTMLElement) =>
      `${control.dataset.action ?? ""} ${control.dataset.testid ?? ""} ${control.getAttribute("aria-label") ?? ""} ${control.innerText}`.toLowerCase();
    const states = scope
      ? [
          scope,
          ...Array.from(
            scope.querySelectorAll<HTMLElement>("[data-upload-state],[data-state],[data-status]"),
          ),
        ]
      : [];
    const state = states
      .map(
        (node) =>
          `${node.dataset.uploadState ?? ""} ${node.dataset.state ?? ""} ${node.dataset.status ?? ""}`,
      )
      .join(" ")
      .toLowerCase();
    const remove = controls.some((control) =>
      /(?:^|[-_])(remove|delete|clear)(?:[-_]|$)/.test(action(control)),
    );
    const replace = controls.some((control) =>
      /(?:^|[-_])(replace|change)(?:[-_]|$)/.test(action(control)),
    );
    const markedSuccess = /(uploaded|attached|complete|success)/.test(state) || remove || replace;
    const error =
      /(error|failed|rejected)/.test(state) ||
      element.getAttribute("aria-invalid") === "true" ||
      (!!scope &&
        Array.from(scope.querySelectorAll<HTMLElement>('[role="alert"]')).some(
          (node) => node.getClientRects().length > 0 && !!node.innerText.trim(),
        ));
    const progress =
      /(uploading|processing|progress|pending)/.test(state) ||
      (scope?.querySelector('[role="progressbar"],[aria-busy="true"]') ?? null) !== null;
    const additional = controls.some((control) => {
      // Ashby's observed Upload File button opens the hidden native chooser;
      // it remains reusable after attachment and is not a second upload step.
      if (
        element.hidden &&
        !control.dataset.action &&
        /^upload file$/i.test(control.innerText.trim())
      ) {
        return false;
      }
      return (
        /(?:^|[\s_-])(upload|attach|save|continue|confirm)(?:[\s_-]|$)/.test(action(control)) &&
        control.getAttribute("type") !== "submit"
      );
    });
    const selectedName = element.files?.length === 1 ? element.files[0]?.name : null;
    // Native input value alone only proves selection. The employer must render
    // that exact filename outside the input, with no remaining upload action.
    const filenameVisible =
      !!selectedName &&
      !!scope &&
      [scope, ...Array.from(scope.querySelectorAll<HTMLElement>("span,a,p,div"))].some(
        (node) =>
          node.getClientRects().length > 0 &&
          getComputedStyle(node).visibility !== "hidden" &&
          node.innerText.trim() === selectedName,
      );
    const visible =
      !!scope &&
      scope.getClientRects().length > 0 &&
      getComputedStyle(scope).visibility !== "hidden";
    const success =
      visible && (markedSuccess || filenameVisible) && !progress && !error && !additional;
    return {
      candidateCount: 1,
      enabled: !element.disabled,
      attachmentPresent: success,
      removeControlPresent: remove,
      replaceControlPresent: replace,
      statusRolePresent: (scope?.querySelector('[role="status"],[aria-live]') ?? null) !== null,
      progressPresent: progress,
      errorState: error,
      successState: success,
      additionalActionPresent: additional,
    };
  });
}

function emptyWidget(candidateCount: number): UploadWidgetObservation {
  return {
    candidateCount,
    enabled: false,
    attachmentPresent: false,
    removeControlPresent: false,
    replaceControlPresent: false,
    statusRolePresent: false,
    progressPresent: false,
    errorState: false,
    successState: false,
    additionalActionPresent: false,
  };
}

function providerOutcome(
  widget: UploadWidgetObservation,
  network: UploadNetworkObservation[],
  timedOut: boolean,
  pendingCount: number,
  e: ContractEvidence,
): UploadProviderVerificationOutcome {
  if (
    e.rejected ||
    widget.errorState ||
    network.some((item) => item.state === "FAILED" || (item.status ?? 0) >= 400)
  ) {
    return "PROVIDER_REJECTED";
  }
  if (
    !widget.progressPresent &&
    !widget.additionalActionPresent &&
    (e.accepted || widget.successState)
  ) {
    return "PROVIDER_ACCEPTED";
  }
  if (timedOut && pendingCount > 0) {
    return "PROVIDER_PROCESSING_TIMEOUT";
  }
  return "PROVIDER_STATE_INDETERMINATE";
}

function diagnostic(
  outcome: UploadProviderVerificationOutcome,
  network: UploadNetworkObservation[],
  widget: UploadWidgetObservation,
  timedOut: boolean,
  began: number,
  pendingRequestCount: number,
): ResumeUploadDiagnostic {
  return {
    outcome,
    network: [...network].sort((a, b) => a.sequence - b.sequence),
    widget,
    timedOut,
    observationDurationMs: Math.max(0, Date.now() - began),
    pendingRequestCount,
  };
}

async function finish(
  page: Page,
  outcomeValue: UploadProviderVerificationOutcome,
  network: UploadNetworkObservation[],
  widget: UploadWidgetObservation,
  timedOut: boolean,
  began: number,
  pendingRequestCount: number,
  mutationCandidates: AshbyMutationCandidate[],
  timeline: UploadBoundaryTimelineEvent[],
): Promise<ResumeUploadDiagnostic> {
  await captureControlPoint(page, "OBSERVATION_ENDED");
  if (timeline.length < MAX_TIMELINE) {
    timeline.push({
      sequence: (timeline.at(-1)?.sequence ?? 0) + 1,
      type: "OBSERVATION_ENDED",
      interactionPhase: "AFTER_RESOLVED",
    });
  }
  const controlSamples = await readControlSamples(page);
  return {
    ...diagnostic(outcomeValue, network, widget, timedOut, began, pendingRequestCount),
    triggerBoundary: {
      controlTransition: classifyControlTransition(controlSamples),
      controlSamples,
      mutationCandidates: [...mutationCandidates].sort((a, b) => a.sequence - b.sequence),
      timeline: timeline.slice(0, MAX_TIMELINE),
    },
  };
}

async function installControlBoundary(page: Page, input: Locator, binding: string): Promise<void> {
  const handle = await input.elementHandle();
  if (!handle) {
    throw new Error("Approved resume control was unavailable");
  }
  await page.evaluate(
    ({ element, bindingName }) => {
      type State = {
        original: Element;
        tokens: WeakMap<Element, number>;
        seen: WeakSet<Event>;
        next: number;
        samples: UploadControlSample[];
        inputListener: (event: Event) => void;
        changeListener: (event: Event) => void;
        observer: MutationObserver;
        root: Element;
      };
      const host = window as typeof window & { __careerosUploadBoundary?: State };
      const original = element as Element,
        root = original.closest(
          '[data-testid="application-form"],form[data-ashby-application-form],form,.ashby-application-form-container',
        );
      if (!root) {
        throw new Error("Approved application root was unavailable");
      }
      const state = {
        original,
        tokens: new WeakMap<Element, number>(),
        seen: new WeakSet<Event>(),
        next: 1,
        samples: [],
      } as unknown as State;
      state.root = root;
      const token = (node: Element | null) => {
        if (!node) {
          return null;
        }
        const existing = state.tokens.get(node);
        if (existing) {
          return existing;
        }
        const value = state.next++;
        state.tokens.set(node, value);
        return value;
      };
      token(original);
      const exact = () =>
        Array.from(root.querySelectorAll('input[type="file"]')).filter(
          (node) => node.id === "_systemfield_resume",
        );
      const sample = (point: UploadControlSample["point"], target: EventTarget | null) => {
        const matches = exact(),
          current = matches.length === 1 ? matches[0] : null;
        state.samples.push({
          point,
          sequence: state.samples.length + 1,
          originalToken: token(original) ?? 1,
          eventTargetToken: target instanceof Element ? token(target) : null,
          currentExactToken: token(current),
          candidateCount: matches.length,
          originalConnected: original.isConnected,
          eventTargetIsOriginal: target === null ? null : target === original,
          currentExactIsOriginal: current === original,
        });
      };
      const notify = (type: string) => {
        const callback = (window as unknown as Record<string, (value: string) => void>)[
          bindingName
        ];
        callback(type);
      };
      state.inputListener = (event) => {
        if (state.seen.has(event)) {
          return;
        }
        state.seen.add(event);
        if (
          event.target === original ||
          (event.target instanceof HTMLInputElement && event.target.id === "_systemfield_resume")
        ) {
          sample("INPUT_EVENT", event.target);
          notify("INPUT_EVENT");
        }
      };
      state.changeListener = (event) => {
        if (state.seen.has(event)) {
          return;
        }
        state.seen.add(event);
        if (
          event.target === original ||
          (event.target instanceof HTMLInputElement && event.target.id === "_systemfield_resume")
        ) {
          sample("CHANGE_EVENT", event.target);
          notify("CHANGE_EVENT");
        }
      };
      original.addEventListener("input", state.inputListener, true);
      original.addEventListener("change", state.changeListener, true);
      root.addEventListener("input", state.inputListener, true);
      root.addEventListener("change", state.changeListener, true);
      state.observer = new MutationObserver(() => {
        const matches = exact();
        if (!original.isConnected) {
          notify("ORIGINAL_CONTROL_DISCONNECTED");
        }
        if (matches.length === 1 && matches[0] !== original) {
          notify("EXACT_CONTROL_REPLACED");
        }
      });
      state.observer.observe(root, { childList: true, subtree: true });
      host.__careerosUploadBoundary = state;
      sample("BEFORE_FILE_INTERACTION", null);
    },
    { element: handle, bindingName: binding },
  );
  await handle.dispose();
}

async function captureControlPoint(
  page: Page,
  point: "SET_INPUT_FILES_RESOLVED" | "OBSERVATION_ENDED",
): Promise<void> {
  await page.evaluate((value) => {
    const host = window as typeof window & {
      __careerosUploadBoundary?: {
        original: Element;
        tokens: WeakMap<Element, number>;
        next: number;
        samples: UploadControlSample[];
        root: Element;
      };
    };
    const state = host.__careerosUploadBoundary;
    if (!state) {
      return;
    }
    const token = (node: Element | null) => {
      if (!node) {
        return null;
      }
      const existing = state.tokens.get(node);
      if (existing) {
        return existing;
      }
      const next = state.next++;
      state.tokens.set(node, next);
      return next;
    };
    const matches = Array.from(state.root.querySelectorAll('input[type="file"]')).filter(
      (node) => node.id === "_systemfield_resume",
    );
    const current = matches.length === 1 ? matches[0] : null;
    state.samples.push({
      point: value,
      sequence: state.samples.length + 1,
      originalToken: token(state.original) ?? 1,
      eventTargetToken: null,
      currentExactToken: token(current),
      candidateCount: matches.length,
      originalConnected: state.original.isConnected,
      eventTargetIsOriginal: null,
      currentExactIsOriginal: current === state.original,
    });
  }, point);
}

async function readControlSamples(page: Page): Promise<UploadControlSample[]> {
  return page.evaluate(() => {
    const host = window as typeof window & {
      __careerosUploadBoundary?: { samples: UploadControlSample[] };
    };
    return host.__careerosUploadBoundary?.samples ?? [];
  });
}

async function cleanupControlBoundary(page: Page): Promise<void> {
  await page.evaluate(() => {
    const host = window as typeof window & {
      __careerosUploadBoundary?: {
        original: Element;
        root: Element;
        inputListener: (event: Event) => void;
        changeListener: (event: Event) => void;
        observer: MutationObserver;
      };
    };
    const state = host.__careerosUploadBoundary;
    if (!state) {
      return;
    }
    state.original.removeEventListener("input", state.inputListener, true);
    state.original.removeEventListener("change", state.changeListener, true);
    state.root.removeEventListener("input", state.inputListener, true);
    state.root.removeEventListener("change", state.changeListener, true);
    state.observer.disconnect();
    delete host.__careerosUploadBoundary;
  });
}

function classifyControlTransition(samples: UploadControlSample[]): UploadControlTransition {
  if (samples.some((sample) => sample.candidateCount > 1)) {
    return "CONTROL_BECAME_AMBIGUOUS";
  }
  const final = samples.at(-1);
  if (!final) {
    return "CONTROL_STATE_INDETERMINATE";
  }
  if (!final.originalConnected && final.candidateCount === 0) {
    return "CONTROL_DISCONNECTED_NO_REPLACEMENT";
  }
  if (
    samples.some(
      (sample) =>
        sample.currentExactToken !== null && sample.currentExactToken !== sample.originalToken,
    )
  ) {
    return "CONTROL_REPLACED";
  }
  if (
    samples.every(
      (sample) =>
        sample.originalConnected && sample.candidateCount === 1 && sample.currentExactIsOriginal,
    )
  ) {
    return "CONTROL_STABLE";
  }
  return "CONTROL_STATE_INDETERMINATE";
}
