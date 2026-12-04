import { launchEmployerBrowser, awaitOwnedController } from "./EmployerBrowserLaunch.js";
import { observeBrowser } from "./BrowserObservation.js";
import { enforceSubmissionParticipation } from "./SubmissionParticipation.js";
import { executeApprovedFields } from "./GuardedFieldExecution.js";
import { type Page } from "playwright";
import { stdout } from "node:process";
import type { WorkerDependencies } from "./worker.js";
import { runApplication, verificationRequest, triggerDiagnosticRequest } from "./worker.js";
import { AtsAdapterRegistry } from "./adapters/AtsAdapterRegistry.js";
import { runContinuousSupervisedApplicationSession } from "./ContinuousSupervisedApplicationSession.js";
import { evaluateMaterialSatisfaction } from "./MaterialSatisfactionPolicy.js";
import { createHash } from "node:crypto";
import type {
  FormObservation,
  ObservedQuestionRecord,
  SubmissionExecutionContract,
} from "./domain.js";
import { RecoveryStageFailure } from "./ObservationFailure.js";
import { classifyRepeatableGroupAutomation } from "./ProgressiveFormDiscovery.js";
import {
  boundedFormFailure,
  formDiagnostic,
  FormCompatibilityError,
} from "./FormCompatibilityDiagnostics.js";
import {
  assertApprovedProviderSurface,
  assertUploadAccepts,
} from "./ApprovedFieldExecutionIdentity.js";

export interface ContinuousExecutionIdentity {
  sessionId: number;
  snapshotId: number;
  preparationApprovalId: number;
  executionAuthorizationId: number;
  approvedFieldPlanId: number;
  materials: readonly {
    materialId: number;
    materialType: "RESUME" | "COVER_LETTER";
    externalId: string;
  }[];
  planHash: string;
  optionalExternalIds: readonly string[];
  postUploadRecovery?: boolean;
  uploadOperationId?: string;
  applicationExecutionId?: string;
  recovery?: { dispatchId: string; workerId: string; supervisedBrowserSessionId: string };
}

export async function runContinuousSupervisedPreparation(
  applicationId: number,
  deps: WorkerDependencies,
  id: ContinuousExecutionIdentity,
  submission?: SubmissionExecutionContract,
  reconstructionOnly = false,
) {
  if (id.applicationExecutionId && !id.uploadOperationId) {
    throw new Error("Full execution requires its delegated upload authority");
  }
  if (id.uploadOperationId && (submission || reconstructionOnly)) {
    throw new Error("Document upload permission cannot authorize submission or reconstruction");
  }
  const evidence = await deps.client.getPreparationExecutionEvidence(
    applicationId,
    id.executionAuthorizationId,
  );
  const attemptId = evidence.attemptId;
  if (!attemptId || !evidence.attempt) {
    throw new Error("Preparation execution attempt evidence is unavailable");
  }
  // A recovery dispatch is itself the current, durably-owned continuation contract. The
  // generic material decision describes whether a *new* recovery may be started and is
  // expected to close once that boundary has been claimed. Requiring it again here made
  // every correctly-started recovery fail before worker acknowledgement.
  if (reconstructionOnly && !evidence.attempt.terminalStatus) {
    throw new Error(
      "Completed-review reconstruction requires terminal historical execution evidence",
    );
  }
  // Completed-review reconstruction preserves the immutable execution lineage, but it is
  // not a retry of that terminal attempt. Fresh text-restoration and material-upload
  // authorities below own every new provider mutation, just as a recovery dispatch does.
  let ownsTerminal = false;
  const finishesRecoveredAttempt = !!id.postUploadRecovery && !evidence.attempt.terminalStatus;
  try {
    const eligibility =
      id.recovery || id.postUploadRecovery || reconstructionOnly
        ? undefined
        : await deps.client.getPreparationContinuationEligibility(
            applicationId,
            id.executionAuthorizationId,
          );
    if (eligibility && (!eligibility.eligible || eligibility.attemptId !== attemptId)) {
      throw new Error(
        `Preparation continuation is ineligible: ${eligibility.reasonCode ?? "UNKNOWN"}`,
      );
    }
    ownsTerminal = eligibility?.anchorMode === "ACTIVE_EXECUTION";
    const outcome = await runContinuousSupervisedPreparationInternal(
      applicationId,
      deps,
      id,
      attemptId,
      ownsTerminal,
      submission,
      reconstructionOnly,
    );
    if (ownsTerminal || finishesRecoveredAttempt) {
      await deps.client.markPreparationLocalExecutionStage(
        applicationId,
        id.executionAuthorizationId,
        attemptId,
        "EXECUTION_COMPLETION",
      );
      await deps.client.finishPreparationExecutionAttempt(
        applicationId,
        id.executionAuthorizationId,
        attemptId,
        "COMPLETED",
        null,
      );
    }
    return outcome;
  } catch (error) {
    if (id.uploadOperationId) {
      try {
        await deps.client.recordProviderFormDiagnostic(
          applicationId,
          id.uploadOperationId,
          attemptId,
          boundedFormFailure(error, "FINAL_FORM_VALIDATION"),
        );
      } catch {
        /* Terminal failure remains recorded independently. */
      }
    }
    if (ownsTerminal || finishesRecoveredAttempt) {
      try {
        await deps.client.finishPreparationExecutionAttempt(
          applicationId,
          id.executionAuthorizationId,
          attemptId,
          "FAILED_AFTER_MUTATION",
          "SUPERVISED_CONTINUATION_FAILED",
          "EXECUTION_COMPLETION",
          "SUPERVISED_CONTINUATION_FAILED",
        );
      } catch {
        /* Preserve the original bounded continuation failure. */
      }
    }
    throw error;
  }
}

async function runContinuousSupervisedPreparationInternal(
  applicationId: number,
  deps: WorkerDependencies,
  id: ContinuousExecutionIdentity,
  attemptId: number,
  tracksExecution: boolean,
  submission?: SubmissionExecutionContract,
  reconstructionOnly = false,
) {
  const requiresCompanion = !id.applicationExecutionId && !submission;
  if (id.postUploadRecovery && !id.applicationExecutionId) {
    throw new Error("Attachment recovery requires the original full application operation");
  }
  const recoveredDocuments = id.postUploadRecovery
    ? await deps.client.applicationExecutionRecoveryDocuments(
        applicationId,
        id.applicationExecutionId!,
      )
    : [];
  if (
    id.postUploadRecovery &&
    (recoveredDocuments.length !== id.materials.length ||
      id.materials.some(
        (m) =>
          !recoveredDocuments.some(
            (d) => d.materialId === m.materialId && d.externalId === m.externalId,
          ),
      ))
  ) {
    throw new Error("Saved attachment evidence does not match the authorized documents");
  }
  const recoveryStep = async <T>(stage: string, work: () => Promise<T>) => {
    try {
      return await work();
    } catch (error) {
      if (id.recovery) {
        throw new RecoveryStageFailure(stage, error);
      }
      throw error;
    }
  };
  if (id.recovery) {
    await recoveryStep("ACKNOWLEDGE_DISPATCH", () =>
      deps.client.acknowledgeRecoveryDispatch(id.recovery!.dispatchId, id.recovery!.workerId),
    );
  }
  const questions = await recoveryStep("LOAD_QUESTIONS", () =>
    deps.client.getSnapshotQuestions(applicationId, id.snapshotId),
  );
  const restoration = await recoveryStep("AUTHORIZE_RESTORATION", () =>
    deps.client.authorizeTextRestoration(applicationId, {
      sessionId: id.sessionId,
      preparationApprovalId: id.preparationApprovalId,
      approvedFieldPlanId: id.approvedFieldPlanId,
      acknowledged: true,
      recoveryDispatchId: id.recovery?.dispatchId,
    }),
  );
  if (id.recovery) {
    await recoveryStep("BIND_RESTORATION", () =>
      deps.client.bindRecoveryAuthority(id.recovery!.dispatchId, restoration.id, undefined),
    );
  }
  const restorationContract = await recoveryStep("LOAD_RESTORATION_CONTRACT", () =>
    deps.client.getTextRestorationContract(applicationId, id.sessionId, restoration.id),
  );
  if (
    restorationContract.applicationId !== applicationId ||
    restorationContract.sessionId !== id.sessionId ||
    restorationContract.status !== "CURRENT" ||
    !restorationContract.refillAuthorized ||
    restorationContract.uploadAuthorized ||
    restorationContract.contextualAnswerAuthorized ||
    restorationContract.submissionAuthorized ||
    restorationContract.items.length === 0 ||
    restorationContract.items.length !== restorationContract.expectedFieldCount ||
    restorationContract.items.some(
      (item) =>
        !item.externalId ||
        item.approvedValue === null ||
        !(["TEXT", "NUMBER", "BOOLEAN", "SINGLE_SELECT"] as string[]).includes(item.inputType),
    ) ||
    new Set(restorationContract.items.map((item) => item.externalId)).size !==
      restorationContract.items.length
  ) {
    throw new Error("Text restoration contract exceeds its authority");
  }
  const supervised = await recoveryStep("LOAD_LIFECYCLE", () =>
    id.recovery
      ? deps.client.getSupervisedBrowserSession(id.recovery.supervisedBrowserSessionId)
      : deps.client.createSupervisedBrowserSession(applicationId, id.sessionId),
  );
  let providerPage: Page | undefined;
  let challengeTask: Promise<{ id: number }> | undefined;
  let finalReviewTask: { id: number } | undefined;
  let humanProviderBoundary: { boundaryId: number; taskId: number } | undefined;
  let humanFinalizationBoundary: { boundaryId: number; taskId: number } | undefined;
  let recoveryBoundaryRecorded = false;
  const preparedObserverAbort = new AbortController();
  try {
    const adapters = deps.createAdapters?.() ?? deps.adapters ?? [];
    const registry = new AtsAdapterRegistry(adapters);
    const adapter = registry.resolve(new URL(restorationContract.normalizedFormUrl));
    const field = registry.capability(adapter, "fieldPreparation");
    const upload = registry.capability(adapter, "singleFileUpload");
    const observation = registry.capability(adapter, "observation");
    const sameDestination = (url: string) =>
      adapter.capabilities?.readOnlyObservation?.equivalentDestination(
        url,
        restorationContract.normalizedFormUrl,
      ) ?? url === restorationContract.normalizedFormUrl;
    const restoredBaseline = new Map<string, string>();
    const uploadAuthorizationIds: number[] = [];
    const uploadedDocuments: {
      externalId: string;
      filename: string;
      bytes: number;
      mime: string;
      sha256?: string;
    }[] = [];
    const captureCurrentAnswers = async (
      page: Page,
      current: readonly ObservedQuestionRecord[],
      baseline: ReadonlyMap<string, string>,
    ) => {
      const bindings = restorationContract.items.filter((i) => i.selectionBinding);
      const ids = new Set(bindings.map((i) => i.externalId));
      const values = await registry
        .capability(adapter, "humanAnswerCapture")
        .captureApplicationAnswers(
          page,
          current.filter((q) => !ids.has(q.externalQuestionId)),
          baseline,
        );
      for (const item of bindings) {
        const b = item.selectionBinding!,
          cap = adapter.capabilities?.guardedSelections,
          q = current.find((q) => q.externalQuestionId === item.externalId);
        if (
          !cap ||
          cap.verification !== "VERIFIED" ||
          cap.contractVersion !== b.contractVersion ||
          !q
        ) {
          throw new Error("Final selection readback capability unavailable");
        }
        await cap.preflight(page, b, q);
        const selected = await cap.readSelection(page, b, q);
        if (
          b.disposition === "SKIP"
            ? selected !== null
            : selected?.externalOptionId !== b.selectedOptionId ||
              selected?.value !== b.selectedValue
        ) {
          throw new Error("Final selection differs from approved scope");
        }
        values.push({
          externalFieldId: item.externalId,
          questionFingerprint: q.fingerprint,
          canonicalKey: item.canonicalKey,
          controlType: q.answerType,
          valueJson: JSON.stringify(selected),
          provenance: "CAREEROS_UNCHANGED",
        });
      }
      return values;
    };
    const executionStage = async (stage: string) => {
      if (id.applicationExecutionId) {
        await deps.client.applicationExecutionStage(
          applicationId,
          id.applicationExecutionId,
          stage,
        );
      }
    };
    const outcome = await runContinuousSupervisedApplicationSession({
      reuseExistingPage: deps.reuseExistingPage,
      normalizedFormUrl: restorationContract.normalizedFormUrl,
      adapters,
      launchHeadedBrowser: () =>
        launchEmployerBrowser(
          deps,
          requiresCompanion ? { applicationId, sessionId: supervised.sessionId } : undefined,
        ),
      ...(!requiresCompanion
        ? {
            launchAssistanceBrowser: () =>
              launchEmployerBrowser(deps, { applicationId, sessionId: supervised.sessionId }),
          }
        : {}),
      requiredExternalIds: [
        ...questions
          .filter((question) => question.active && question.required)
          .map((question) => question.externalQuestionId),
        ...id.materials.map((item) => item.externalId),
      ],
      optionalExternalIds: [
        ...new Set([
          ...id.optionalExternalIds,
          ...questions
            .filter((question) => question.active && !question.required)
            .map((question) => question.externalQuestionId),
        ]),
      ],
      executeTextRestoration: async (page: Page) => {
        if (requiresCompanion) {
          await awaitSupervisedController(deps, applicationId, supervised.sessionId);
        }
        await executionStage("RESTORING_ANSWERS");
        if (id.recovery && !recoveryBoundaryRecorded) {
          await deps.client.heartbeatRecoveryDispatch(id.recovery.dispatchId, id.recovery.workerId);
          await deps.client.beginRecoveryProviderInteraction(
            id.recovery.dispatchId,
            id.recovery.workerId,
          );
          recoveryBoundaryRecorded = true;
        }
        const begun = await deps.client.beginTextRestoration(
          applicationId,
          id.sessionId,
          restoration.id,
        );
        if (begun.status !== "CONSUMED") {
          throw new Error("Text restoration authorization was not consumed");
        }
        const raw = begun.items.filter(
          (item) => item.valueFormat === "RAW_TEXT" || item.selectionBinding,
        );
        const captured = begun.items.filter(
          (item): item is typeof item & { valueFormat: "JSON" } =>
            item.valueFormat === "JSON" && !item.selectionBinding,
        );
        const results = await executeApprovedFields(
          page,
          adapter,
          raw.map((item, index) => ({
            id: index + 1,
            externalId: item.externalId,
            canonicalKey: item.canonicalKey,
            answerType: item.inputType as "TEXT" | "NUMBER" | "BOOLEAN" | "SINGLE_SELECT",
            textValue:
              item.inputType === "TEXT" || item.inputType === "SINGLE_SELECT"
                ? item.approvedValue
                : null,
            booleanValue: item.inputType === "BOOLEAN" ? item.approvedValue === "true" : null,
            numberValue: item.inputType === "NUMBER" ? Number(item.approvedValue) : null,
            source: "PREPARATION_APPROVAL",
            sourceRecordId: id.preparationApprovalId,
            sourceVerifiedAt: new Date().toISOString(),
            selectionBinding: item.selectionBinding,
          })),
          questions,
          raw.some((i) => i.selectionBinding || i.externalId.startsWith("survey:"))
            ? {
                applicationExecutionId: id.applicationExecutionId ?? "",
                approvalId: id.preparationApprovalId,
                approvalVersion: restoration.approvalVersion ?? 0,
                formFingerprint: restoration.snapshotFingerprint ?? "",
                answerVersions: new Map(
                  raw
                    .filter((i) => i.selectionBinding)
                    .map((i) => [i.externalId, i.selectionBinding!.answerVersion]),
                ),
                expiresAt: restoration.expiresAt ?? "",
                explicitlyAuthorized: !!id.applicationExecutionId,
                historicalBlocker: false,
                requireCurrent: async () => {
                  if (!id.applicationExecutionId) {
                    throw new Error("Full applicant authorization required");
                  }
                  await executionStage("RESTORING_ANSWERS");
                  const identity = await observation.inspectIdentity(page);
                  if (!sameDestination(identity.normalizedFormUrl)) {
                    throw new Error("Selection destination changed");
                  }
                  assertApprovedSurface(
                    await observation.collectObservation(page),
                    questions,
                    id.materials,
                    restorationContract.items.map((i) => i.externalId),
                  );
                },
                progress: (event) =>
                  deps.client
                    .recordTextRestorationProgress(applicationId, id.sessionId, restoration.id, {
                      ...event,
                      failureCategory: event.failureCategory
                        ? event.interactionBegan
                          ? "READBACK_MISMATCH"
                          : "STALE_PROVIDER_STRUCTURE"
                        : null,
                    })
                    .then(() => undefined),
              }
            : undefined,
          field,
        );
        if (results.some((result) => result.outcome !== "PREPARED")) {
          throw new Error("Authorized text restoration failed");
        }
        if (captured.length) {
          await registry
            .capability(adapter, "humanAnswerCapture")
            .restoreApplicationAnswers(page, captured, questions, (event) =>
              deps.client.recordTextRestorationProgress(
                applicationId,
                id.sessionId,
                restoration.id,
                event,
              ),
            );
        }
        begun.items.forEach((item) =>
          restoredBaseline.set(
            item.externalId,
            item.valueFormat === "JSON" ? item.approvedValue : JSON.stringify(item.approvedValue),
          ),
        );
        const resultById = new Map(raw.map((item, index) => [item.externalId, results[index]]));
        await deps.client.recordTextRestorationResults(
          applicationId,
          id.sessionId,
          restoration.id,
          begun.items.map((item) => {
            const result = resultById.get(item.externalId);
            return {
              externalId: item.externalId,
              canonicalKey: item.canonicalKey,
              outcome:
                result && result.outcome !== "PREPARED"
                  ? result.outcome === "SKIPPED"
                    ? "SKIPPED_AFTER_ABORT"
                    : "FAILED_SETTING"
                  : "RESTORED",
              safeReason: result?.safeMessage ?? null,
            };
          }),
        );
        if (id.recovery) {
          await deps.client.markRecoveryPhase(
            id.recovery.dispatchId,
            id.recovery.workerId,
            "TEXT_RESTORATION_COMPLETED",
          );
        }
      },
      executeSingleFileUpload: async (page: Page) => {
        if (requiresCompanion) {
          await awaitSupervisedController(deps, applicationId, supervised.sessionId);
        }
        await executionStage("UPLOADING_DOCUMENTS");
        if (tracksExecution) {
          await deps.client.markPreparationLocalExecutionStage(
            applicationId,
            id.executionAuthorizationId,
            attemptId,
            "MATERIAL_UPLOAD",
          );
        }
        const satisfactions = [];
        for (const material of id.materials) {
          const previous = recoveredDocuments.find(
            (d) => d.materialId === material.materialId && d.externalId === material.externalId,
          );
          if (previous) {
            const retention = registry.capability(adapter, "materialRetentionVerification");
            let retries = 0;
            for (;;) {
              await executionStage("UPLOADING_DOCUMENTS");
              const current = await retention.inspectMaterialRetention(
                page,
                material.externalId,
                previous.filename,
              );
              const duplicateName = recoveredDocuments.some(
                (d) =>
                  d.materialId !== previous.materialId &&
                  d.filename === previous.filename &&
                  d.sha256 !== previous.sha256,
              );
              const matches =
                !duplicateName &&
                !!retention.verifyPreparedFileIdentity &&
                (await retention.verifyPreparedFileIdentity(page, material.externalId, previous));
              const observedAt = new Date().toISOString();
              const outcome = matches
                ? "ATTACHED_VERIFIED"
                : current.outcome === "ATTACHED_VERIFIED"
                  ? "INDETERMINATE"
                  : current.outcome;
              await deps.client.recordMaterialRetention(applicationId, previous.resultId, {
                outcome,
                evidence: current.evidence,
                observedAt,
                verificationKey: createHash("sha256")
                  .update(
                    JSON.stringify({
                      root: id.applicationExecutionId,
                      result: previous.resultId,
                      observedAt,
                      outcome,
                      evidence: current.evidence,
                    }),
                  )
                  .digest("hex"),
              });
              if (matches) {
                uploadedDocuments.push({ ...previous, externalId: material.externalId });
                satisfactions.push({
                  externalId: material.externalId,
                  state: "VERIFIED_ATTACHED" as const,
                });
                break;
              }
              if (
                current.outcome === "NOT_RETAINED" &&
                (await upload.inspectFileControl(page, material.externalId)) === "EMPTY"
              ) {
                break;
              }
              if (current.attachmentState === "UPLOAD_PENDING" && retries++ < 5) {
                await new Promise((resolve) => setTimeout(resolve, 500));
                continue;
              }
              const visible =
                current.attachmentState === "UPLOAD_PENDING"
                  ? "The employer still shows an upload in progress."
                  : current.attachmentState === "VISIBLE_FAILURE"
                    ? "The employer shows an upload error."
                    : duplicateName
                      ? "The selected documents have indistinguishable filenames. Return to CareerOS and edit the materials to give them distinct names; the changed selection will need current approval."
                      : current.visibleFilenames?.length
                        ? `The employer displays ${current.visibleFilenames.map((name) => `“${name}”`).join(", ")} in this field. The expected attachment cannot be reliably identified.`
                        : "The expected attachment cannot be reliably identified in its field.";
              finalReviewTask = await deps.client.queueRetainedBrowserFinalReview(
                applicationId,
                id.sessionId,
                supervised.sessionId,
                undefined,
                `Check attachment: ${previous.filename}. ${visible} In the open employer browser, check this document's field and resolve the upload or attachment issue, then choose Hand Back. Do not submit while CareerOS is checking attachments.`,
                `CAREEROS_ATTACHMENT_CHECK:${material.externalId}`,
              );
              await deps.client.setSupervisedBrowserSessionState(
                supervised.sessionId,
                "WAITING_FOR_HUMAN",
              );
              await deps.client.markHumanInterventionReturnChannelReady(
                applicationId,
                finalReviewTask.id,
              );
              const command = await waitForCareerOsCommand(deps, supervised.sessionId, () => page);
              if (command === "CANCEL") {
                throw new Error(
                  "Attachment review was paused or cancelled; no submission occurred",
                );
              }
              await deps.client.setSupervisedBrowserSessionState(supervised.sessionId, "ACTIVE");
              finalReviewTask = undefined;
              retries = 0;
            }
            if (satisfactions.some((item) => item.externalId === material.externalId)) {
              continue;
            }
          }
          const authorization = await deps.client.authorizeResumeUpload(applicationId, {
            sessionId: id.sessionId,
            snapshotId: id.snapshotId,
            preparationApprovalId: id.preparationApprovalId,
            executionAuthorizationId: id.executionAuthorizationId,
            approvedFieldPlanId: id.approvedFieldPlanId,
            careerMaterialId: material.materialId,
            expectedPlanHash: id.planHash,
            acknowledged: true,
            recoveryDispatchId: id.recovery?.dispatchId,
            providerUploadOperationId: id.uploadOperationId,
          });
          uploadAuthorizationIds.push(authorization.authorizationId);
          const contract = await deps.client.getResumeUploadContract(
            applicationId,
            id.sessionId,
            authorization.authorizationId,
          );
          if (id.recovery) {
            await deps.client.bindRecoveryAuthority(
              id.recovery.dispatchId,
              undefined,
              authorization.authorizationId,
            );
          }
          if (
            contract.externalId !== material.externalId ||
            contract.materialType !== material.materialType ||
            contract.materialId !== material.materialId ||
            contract.maximumUploadInteractions !== 1 ||
            !contract.uploadAuthorized ||
            contract.submissionAuthorized
          ) {
            throw new Error("Upload contract exceeds its authority");
          }
          if (id.uploadOperationId) {
            if (!sameDestination((await observation.inspectIdentity(page)).normalizedFormUrl)) {
              throw new FormCompatibilityError(
                formDiagnostic("FORM_DESTINATION_CHANGED", "FINAL_FORM_VALIDATION"),
              );
            }
            const current = await observation.collectObservation(page);
            assertApprovedSurface(
              current,
              questions,
              id.materials,
              restorationContract.items.map((item) => item.externalId),
            );
            assertUploadAccepts(current, contract);
          }
          if ((await upload.inspectFileControl(page, contract.externalId)) !== "EMPTY") {
            throw new Error("Approved resume control is not empty and unique");
          }
          const bytes = await deps.client.getAuthorizedMaterial(
            applicationId,
            authorization.authorizationId,
            contract.byteCapability,
          );
          if (bytes.byteLength !== contract.materialSize) {
            throw new Error("Authorized material byte count does not match");
          }
          if (tracksExecution) {
            await deps.client.markPreparationExecutionStage(
              applicationId,
              id.executionAuthorizationId,
              attemptId,
              "MATERIAL_INTERACTION_STARTED",
            );
          }
          await deps.client.beginResumeUploadInteraction(
            applicationId,
            id.sessionId,
            authorization.authorizationId,
          );
          const attempt = await upload.prepareSingleFile(page, contract.externalId, {
            name: contract.materialFilename,
            mimeType: contract.materialMimeType,
            buffer: Buffer.from(bytes),
          });
          const persisted = await deps.client.recordResumeUploadResult(
            applicationId,
            authorization.authorizationId,
            attempt.result,
            supervised.sessionId,
          );
          const verification = (await deps.client.recordResumeUploadProviderVerification(
            applicationId,
            persisted.resultId,
            verificationRequest(persisted.resultId, attempt.diagnostic),
          )) as { id: number };
          if (id.recovery) {
            await deps.client.bindRecoveryEvidence(
              id.recovery.dispatchId,
              persisted.resultId,
              verification.id,
            );
          }
          if (tracksExecution) {
            await deps.client.markPreparationLocalExecutionStage(
              applicationId,
              id.executionAuthorizationId,
              attemptId,
              "PROVIDER_VERIFICATION",
            );
          }
          if (tracksExecution) {
            await deps.client.markPreparationExecutionStage(
              applicationId,
              id.executionAuthorizationId,
              attemptId,
              "PROVIDER_VERIFICATION_COMPLETED",
            );
          }
          if (attempt.diagnostic.triggerBoundary) {
            await deps.client.recordResumeUploadTriggerDiagnostic(
              applicationId,
              persisted.resultId,
              triggerDiagnosticRequest(persisted.resultId, attempt.diagnostic),
            );
          }
          if (id.uploadOperationId && !id.postUploadRecovery) {
            const operation = await deps.client.providerUploadOperation(
              applicationId,
              id.uploadOperationId,
              "reconcile",
            );
            if (operation.state === "INDETERMINATE" || operation.state === "FAILED") {
              throw new Error(operation.message);
            }
          }
          const satisfaction = evaluateMaterialSatisfaction(
            true,
            attempt,
            contract.maximumUploadInteractions,
          );
          if (satisfaction === "NOT_SATISFIED") {
            throw new Error("Required material upload did not satisfy policy");
          }
          if (tracksExecution) {
            await deps.client.markPreparationExecutionStage(
              applicationId,
              id.executionAuthorizationId,
              attemptId,
              "MATERIAL_INTERACTION_COMPLETED",
            );
          }
          if (id.applicationExecutionId && satisfaction !== "VERIFIED_ATTACHED") {
            throw new Error("Full application execution requires confirmed document uploads");
          }
          uploadedDocuments.push({
            externalId: contract.externalId,
            filename: contract.materialFilename,
            bytes: contract.materialSize,
            mime: contract.materialMimeType,
            sha256: createHash("sha256").update(bytes).digest("hex"),
          });
          satisfactions.push({ externalId: contract.externalId, state: satisfaction });
        }
        if (id.postUploadRecovery && id.uploadOperationId) {
          await deps.client.providerUploadOperation(
            applicationId,
            id.uploadOperationId,
            "reconcile",
          );
        }
        await executionStage("UPLOADS_VERIFIED");
        return satisfactions;
      },
      onProviderPageReady: async (page) => {
        providerPage = page;
        await deps.client.setSupervisedBrowserSessionState(supervised.sessionId, "ACTIVE");
        if (challengeTask) {
          const task = await challengeTask;
          await deps.client.markHumanInterventionReturnChannelReady(applicationId, task.id);
        }
      },
      validateCurrentSurface: async (page) => {
        if (!sameDestination((await observation.inspectIdentity(page)).normalizedFormUrl)) {
          throw new FormCompatibilityError(
            formDiagnostic("FORM_DESTINATION_CHANGED", "FINAL_FORM_VALIDATION"),
          );
        }
        assertApprovedSurface(
          await observation.collectObservation(page),
          questions,
          id.materials,
          restorationContract.items.map((item) => item.externalId),
        );
        await executionStage("FORM_INSPECTED");
      },
      humanFinalizationRequest: async () => adapter.executionMode === "HUMAN_FINALIZATION",
      onHumanFinalizationReady: async (page) => {
        const identity = await observation.inspectIdentity(page);
        if (!identity.externalFormKey) {
          throw new Error("Provider form identity is unavailable for Human Finalization");
        }
        await deps.client.setSupervisedBrowserSessionState(
          supervised.sessionId,
          "WAITING_FOR_HUMAN",
        );
        humanFinalizationBoundary = await deps.client.createHumanFinalizationBoundary(
          applicationId,
          {
            preparationSessionId: id.sessionId,
            snapshotId: id.snapshotId,
            preparationApprovalId: id.preparationApprovalId,
            approvedFieldPlanId: id.approvedFieldPlanId,
            supervisedBrowserSessionId: supervised.sessionId,
            provider: adapter.provider,
            formExternalKey: identity.externalFormKey,
            preparedAnswerCount: restorationContract.items.length,
            materialAttached: id.materials.length > 0,
            humanOwnedActions: ["PROJECTS", "CAPTCHA_IF_PRESENT", "FINAL_REVIEW", "SUBMIT"],
          },
        );
        if (id.recovery) {
          await deps.client.markRecoveryWaitingForHuman(
            id.recovery.dispatchId,
            id.recovery.workerId,
          );
          await deps.client.bindRecoveryEvidence(
            id.recovery.dispatchId,
            undefined,
            undefined,
            humanFinalizationBoundary.taskId,
          );
        }
      },
      humanProviderInputRequest: async (page) => {
        if (adapter.executionMode === "HUMAN_FINALIZATION") {
          return null;
        }
        const structural = adapter.capabilities?.structuralDiscovery;
        if (!structural) {
          return null;
        }
        const identity = await observation.inspectIdentity(page);
        if (!identity.externalFormKey) {
          return null;
        }
        const candidates = (
          await structural.structuralDiscoveryCandidates(page, identity.externalFormKey)
        ).filter(
          (candidate) =>
            classifyRepeatableGroupAutomation(candidate) === "HUMAN_PROVIDER_INPUT_REQUIRED",
        );
        if (!candidates.length) {
          return null;
        }
        if (candidates.length !== 1) {
          throw new Error("Multiple human provider sections require ordered boundary support");
        }
        const candidate = candidates[0]!;
        humanProviderBoundary = await deps.client.createHumanProviderInputBoundary(applicationId, {
          preparationSessionId: id.sessionId,
          snapshotId: id.snapshotId,
          preparationApprovalId: id.preparationApprovalId,
          approvedFieldPlanId: id.approvedFieldPlanId,
          supervisedBrowserSessionId: supervised.sessionId,
          provider: adapter.provider,
          formExternalKey: identity.externalFormKey,
          externalGroupId: candidate.externalGroupId,
          reasonCode: candidate.automationDispositionReason ?? "PROVIDER_AUTOMATION_UNSAFE",
          sectionLabel: "Projects",
        });
        if (id.recovery) {
          await deps.client.markRecoveryWaitingForHuman(
            id.recovery.dispatchId,
            id.recovery.workerId,
          );
          await deps.client.bindRecoveryEvidence(
            id.recovery.dispatchId,
            undefined,
            undefined,
            humanProviderBoundary.taskId,
          );
        }
        return {
          category: "HUMAN_PROVIDER_INPUT_REQUIRED",
          heading: "Action needed in the open application",
          explanation:
            "Complete the Projects section in the open application, or leave it blank if you don't want to add a project. Then return here and choose Hand Back.",
          checklist: [
            "Complete or skip Projects in the provider application",
            "Return to CareerOS and choose Hand Back",
          ],
          revalidateAfterContinue: ["PROVIDER_STATE_CHANGED"],
          providerBrowserMustRemainOpen: true,
          completionTimer: null,
        };
      },
      onHumanProviderInputReady: async () => {
        if (!humanProviderBoundary) {
          throw new Error("Human provider input boundary evidence is unavailable");
        }
        await deps.client.setSupervisedBrowserSessionState(
          supervised.sessionId,
          "WAITING_FOR_HUMAN",
        );
        await deps.client.markHumanProviderInputReturnChannelReady(
          applicationId,
          humanProviderBoundary.boundaryId,
        );
        if (id.uploadOperationId && !id.applicationExecutionId) {
          await deps.client.providerUploadOperation(applicationId, id.uploadOperationId, "handoff");
        }
      },
      onHumanProviderInputHandBack: async () => {
        if (!humanProviderBoundary) {
          throw new Error("Human provider input boundary evidence is unavailable");
        }
        await deps.client.completeHumanProviderInputBoundary(
          applicationId,
          humanProviderBoundary.boundaryId,
        );
      },
      onHumanChallengeReady: async (_page, condition) => {
        await deps.client.setSupervisedBrowserSessionState(
          supervised.sessionId,
          "WAITING_FOR_HUMAN",
        );
        if (challengeTask) {
          const task = await challengeTask;
          await deps.client.recordBrowserAssistanceObservation(
            applicationId,
            task.id,
            supervised.sessionId,
            id.executionAuthorizationId,
            await observeBrowser(_page),
          );
        }
        if (!challengeTask) {
          if (id.recovery) {
            await deps.client.markRecoveryWaitingForHuman(
              id.recovery.dispatchId,
              id.recovery.workerId,
            );
          }
          challengeTask =
            condition === "AUTHENTICATION" || condition === "POSSIBLE_VERIFICATION"
              ? deps.client.queueHumanChallenge(
                  applicationId,
                  id.sessionId,
                  supervised.sessionId,
                  id.recovery?.dispatchId,
                  condition,
                )
              : deps.client.queueHumanChallenge(
                  applicationId,
                  id.sessionId,
                  supervised.sessionId,
                  id.recovery?.dispatchId,
                );
        }
        const task = await challengeTask;
        if (requiresCompanion) {
          await deps.client.markHumanInterventionReturnChannelReady(applicationId, task.id);
        }
      },
      revalidateAuthorization: async (page) => {
        // Read the existing scoped contract again; handback never renews consent.
        const current = await deps.client.getCurrentPreparationScope(applicationId);
        if (
          !restoration.expiresAt ||
          Date.parse(restoration.expiresAt) <= Date.now() ||
          current.approvalId !== id.preparationApprovalId ||
          current.currentPlanHash !== id.planHash ||
          current.integrity !== "MATCHING" ||
          !["CURRENT", "EXECUTED"].includes(current.status)
        ) {
          throw new Error("Preparation authorization expired or changed during browser assistance");
        }
        const identity = await observation.inspectIdentity(page);
        if (!sameDestination(identity.normalizedFormUrl)) {
          throw new Error("Employer destination changed during verification");
        }
        assertApprovedSurface(
          await observation.collectObservation(page),
          questions,
          id.materials,
          restorationContract.items.map((item) => item.externalId),
        );
        if (challengeTask) {
          const task = await challengeTask;
          await deps.client.recordBrowserAssistanceObservation(
            applicationId,
            task.id,
            supervised.sessionId,
            id.executionAuthorizationId,
            await observeBrowser(page),
          );
          challengeTask = undefined;
        }
      },
      onFinalReviewReady: async () => {
        if (!finalReviewTask) {
          if (id.uploadOperationId && !id.applicationExecutionId) {
            if (!providerPage) {
              throw new Error("Prepared review browser is unavailable");
            }
            const identity = await observation.inspectIdentity(providerPage);
            if (!identity.externalFormKey) {
              throw new Error("Prepared review identity is unavailable");
            }
            humanFinalizationBoundary = await deps.client.createHumanFinalizationBoundary(
              applicationId,
              {
                preparationSessionId: id.sessionId,
                snapshotId: id.snapshotId,
                preparationApprovalId: id.preparationApprovalId,
                approvedFieldPlanId: id.approvedFieldPlanId,
                supervisedBrowserSessionId: supervised.sessionId,
                provider: adapter.provider,
                formExternalKey: identity.externalFormKey,
                preparedAnswerCount: restorationContract.items.length,
                materialAttached: uploadedDocuments.length === id.materials.length,
                humanOwnedActions: ["PREPARED_REVIEW", "FINAL_REVIEW", "SUBMIT"],
              },
            );
            await providerPage.bringToFront().catch(() => undefined);
            finalReviewTask = { id: humanFinalizationBoundary.taskId };
            const boundaryId = humanFinalizationBoundary.boundaryId,
              observe = adapter.capabilities?.submission?.observeManualSubmission;
            if (observe) {
              void observe(providerPage, preparedObserverAbort.signal)
                .then(async (result) => {
                  const current = await deps.client.getHumanFinalization(applicationId);
                  if (current?.boundaryId === boundaryId && current.finalSubmissionConsent) {
                    await deps.client.recordManualObservation(
                      applicationId,
                      boundaryId,
                      result.outcome === "REJECTED"
                        ? "REJECTED"
                        : result.confirmationStatePresent
                          ? result.outcome
                          : "INDETERMINATE",
                      result.providerSubmissionReferenceHash,
                    );
                  }
                })
                .catch(() => {
                  /* An unobserved outcome remains unconfirmed. */
                });
            }
          } else {
            finalReviewTask = await deps.client.queueRetainedBrowserFinalReview(
              applicationId,
              id.sessionId,
              supervised.sessionId,
              id.recovery?.dispatchId,
            );
          }
          if (id.recovery) {
            await deps.client.markRecoveryWaitingForHuman(
              id.recovery.dispatchId,
              id.recovery.workerId,
            );
          }
        }
        await deps.client.markHumanInterventionReturnChannelReady(
          applicationId,
          finalReviewTask.id,
        );
        if (id.uploadOperationId && !id.applicationExecutionId) {
          await deps.client.providerUploadOperation(applicationId, id.uploadOperationId, "handoff");
        }
      },
      waitForContinue: async () =>
        waitForCareerOsCommand(deps, supervised.sessionId, () => providerPage),
      onHumanHandBack: async (page) => {
        try {
          await assertApprovedSurface(
            await observation.collectObservation(page),
            questions,
            id.materials,
            restorationContract.items.map((item) => item.externalId),
          );
          const identity = await observation.inspectIdentity(page);
          if (!identity.externalFormKey) {
            throw new Error("Provider form identity is unavailable for answer capture");
          }
          const values = await captureCurrentAnswers(page, questions, restoredBaseline);
          await deps.client.captureHumanApplicationAnswers(applicationId, {
            preparationSessionId: id.sessionId,
            snapshotId: id.snapshotId,
            preparationApprovalId: id.preparationApprovalId,
            supervisedBrowserSessionId: supervised.sessionId,
            provider: adapter.provider,
            formExternalKey: identity.externalFormKey,
            capturedAt: new Date().toISOString(),
            values,
          });
        } catch (error) {
          console.error(
            `CareerOS application-answer persistence failed: ${error instanceof Error ? error.message : "unknown persistence error"}`,
          );
          throw error;
        }
      },
      onSuccessfulCompletion: id.recovery
        ? async () => {
            await deps.client.completeRecoveryDispatch(
              id.recovery!.dispatchId,
              id.recovery!.workerId,
            );
          }
        : undefined,
      inspectFinalizationReadiness: undefined,
      holdForFinalReview: !submission && !reconstructionOnly && !id.applicationExecutionId,
      onReadyForFinalization:
        submission || id.applicationExecutionId
          ? async (page) => {
              if (requiresCompanion) {
                await awaitSupervisedController(deps, applicationId, supervised.sessionId);
              }
              let finalContract = submission;
              if (id.applicationExecutionId) {
                const finalObservation = await observation.collectObservation(page);
                assertApprovedSurface(
                  finalObservation,
                  questions,
                  id.materials,
                  restorationContract.items.map((item) => item.externalId),
                );
                const retention = registry.capability(adapter, "materialRetentionVerification");
                if (!retention.verifyPreparedFileIdentity) {
                  throw new Error("Provider cannot verify exact final document identities");
                }
                for (const document of uploadedDocuments) {
                  if (
                    !(await retention.verifyPreparedFileIdentity(
                      page,
                      document.externalId,
                      document,
                    ))
                  ) {
                    throw terminalError(
                      "APPROVED_PLAN_STALE",
                      "A final document attachment differs from the approved file",
                    );
                  }
                }
                const identity = await observation.inspectIdentity(page);
                if (!identity.externalFormKey || !sameDestination(identity.normalizedFormUrl)) {
                  throw new FormCompatibilityError(
                    formDiagnostic("FORM_DESTINATION_CHANGED", "FINAL_FORM_VALIDATION"),
                  );
                }
                const finalQuestions = finalObservation.questions.map((question) => ({
                  ...question,
                  active: true,
                  fingerprint:
                    questions.find((old) => old.externalQuestionId === question.externalQuestionId)
                      ?.fingerprint ??
                    createHash("sha256").update(JSON.stringify(question)).digest("hex"),
                }));
                const values = await captureCurrentAnswers(page, finalQuestions, new Map());
                finalContract = await deps.client.applicationExecutionFinalContract(
                  applicationId,
                  id.applicationExecutionId,
                  {
                    destinationUrl: restorationContract.normalizedFormUrl,
                    formExternalKey: identity.externalFormKey,
                    answers: values.map((v) => ({
                      externalId: v.externalFieldId,
                      valueJson: v.valueJson,
                    })),
                  },
                );
              }
              if (!finalContract) {
                throw new Error("Final submission permission is unavailable");
              }
              const capability = registry.capability(adapter, "submission");
              const state = await capability.inspectSubmissionControl(
                page,
                finalContract.providerActionIdentity,
              );
              if (state !== "READY") {
                await deps.client.recordSubmissionResult(finalContract, {
                  status: "SUBMISSION_REFUSED_BEFORE_INTERACTION",
                  interactionAttempted: false,
                  safeMessage: `Submission control was ${state.toLowerCase()}`,
                });
                throw new Error("Exact provider submission control was not ready");
              }
              await deps.client.beginSubmissionInteraction(finalContract);
              const attempt = enforceSubmissionParticipation(
                await capability.finalizeOnce(
                  page,
                  finalContract.providerActionIdentity,
                  finalContract.expectedForms,
                ),
                finalContract.expectedForms,
              );
              const result = await deps.client.recordSubmissionResult(finalContract, {
                status: attempt.interactionAttempted
                  ? "SUBMISSION_INTERACTION_COMPLETED_PENDING_VERIFICATION"
                  : "SUBMISSION_REFUSED_BEFORE_INTERACTION",
                interactionAttempted: attempt.interactionAttempted,
                safeMessage: attempt.safeMessage,
              });
              if (attempt.interactionAttempted) {
                await deps.client.recordSubmissionVerification(applicationId, result.resultId, {
                  verificationKey: createHash("sha256")
                    .update(
                      `${finalContract.authorizationId}:${result.resultId}:${attempt.outcome}`,
                    )
                    .digest("hex"),
                  outcome: attempt.outcome,
                  providerSubmissionReferenceHash: attempt.providerSubmissionReferenceHash,
                  confirmationStatePresent: attempt.confirmationStatePresent,
                  observedAt: new Date().toISOString(),
                });
              }

              if (id.applicationExecutionId) {
                await deps.client.applicationExecutionAction(
                  applicationId,
                  id.applicationExecutionId,
                  "reconcile",
                );
              }
            }
          : undefined,
      onState: async (state) => {
        stdout.write(`CareerOS supervised state: ${state}\n`);
        if (state === "FAILED") {
          return;
        }
        const waiting = [
          "WAITING_FOR_HUMAN_PROVIDER_INPUT",
          "HUMAN_FINALIZATION_READY",
          "WAITING_FOR_HUMAN_CHALLENGE",
          "READY_FOR_HUMAN_FINAL_REVIEW",
        ].includes(state);
        const lifecycleState = waiting
          ? "WAITING_FOR_HUMAN"
          : state === "CANCELLED"
            ? "CANCELLED"
            : "ACTIVE";
        await deps.client.setSupervisedBrowserSessionState(supervised.sessionId, lifecycleState);
      },
    });
    if (humanProviderBoundary) {
      await deps.client.recordHumanProviderInputContinuation(
        applicationId,
        humanProviderBoundary.boundaryId,
        "SUCCEEDED",
        null,
        null,
      );
    }
    await deps.client.setSupervisedBrowserSessionState(supervised.sessionId, "ENDED");
    return {
      ...outcome,
      supervisedBrowserSessionId: supervised.sessionId,
      textRestorationAuthorizationId: restoration.id,
      uploadAuthorizationIds,
    };
  } catch (error) {
    const diagnostic = terminalDiagnostic(error);
    const browserRetained =
      !!providerPage &&
      !providerPage.isClosed() &&
      !!providerPage.context().browser()?.isConnected();
    await deps.client
      .terminateSupervisedBrowserSession(
        supervised.sessionId,
        diagnostic.classification,
        diagnostic.message,
        diagnostic.classification === "EXPLICIT_CANCELLATION" ? "CANCELLED" : "FAILED",
      )
      .catch(() => undefined);
    if (humanFinalizationBoundary && !browserRetained) {
      await deps.client
        .recordHumanFinalizationBrowserLost(applicationId, humanFinalizationBoundary.boundaryId)
        .catch(() => undefined);
    }
    if (humanProviderBoundary) {
      await deps.client
        .recordHumanProviderInputContinuation(
          applicationId,
          humanProviderBoundary.boundaryId,
          browserRetained ? "FAILED_BROWSER_RETAINED" : "FAILED_BROWSER_LOST",
          diagnostic.classification,
          finalReviewTask ? "FINAL_APPLICATION_REVIEW" : challengeTask ? "HUMAN_CHALLENGE" : null,
        )
        .catch(() => undefined);
    }
    if (finalReviewTask) {
      await deps.client
        .reportHumanInterventionLifecycleLost(applicationId, finalReviewTask.id)
        .catch(() => undefined);
    }
    if (challengeTask) {
      const task = await challengeTask.catch(() => undefined);
      if (task) {
        await deps.client
          .reportHumanInterventionLifecycleLost(applicationId, task.id)
          .catch(() => undefined);
      }
    }
    throw error;
  } finally {
    preparedObserverAbort.abort();
  }
}

/** The existing preparation engine, retained at the attachment permission boundary. */
export async function runApprovedAnswerContinuation(
  app: number,
  sessionId: string,
  identity: import("./worker.js").ExecutionIdentity,
  deps: WorkerDependencies,
) {
  const session = await deps.client.getSupervisedBrowserSession(sessionId);
  if (
    session.applicationId !== app ||
    session.preparationSessionId !== identity.sessionId ||
    !session.active ||
    session.state !== "INITIALIZED"
  ) {
    throw new Error("Current answer continuation does not own this browser");
  }
  try {
    // Readiness precedes consumption; a deferred applicant cannot outlive a consumed grant.
    await deps.client.requireSupervisedController(app, sessionId);
    await awaitSupervisedController(deps, app, sessionId);
    await runApplication(
      app,
      {
        ...deps,
        launchBrowser: async () => {
          const browser = await launchEmployerBrowser(deps, { applicationId: app, sessionId });
          await deps.client.setSupervisedBrowserSessionState(sessionId, "ACTIVE");
          return browser;
        },
        onApprovedFieldsPrepared: async (page, contract) => {
          const registry = new AtsAdapterRegistry(deps.createAdapters?.() ?? deps.adapters ?? []),
            adapter = registry.resolve(new URL(contract.normalizedFormUrl));
          const observation = registry.capability(adapter, "observation"),
            questions = await deps.client.getSnapshotQuestions(app, contract.snapshotId);
          const verify = async () => {
            const current = await observation.inspectIdentity(page);
            const same =
              adapter.capabilities?.readOnlyObservation?.equivalentDestination(
                current.normalizedFormUrl,
                contract.normalizedFormUrl,
              ) ?? current.normalizedFormUrl === contract.normalizedFormUrl;
            if (!same) {
              throw new Error("Employer identity changed");
            }
            assertApprovedProviderSurface(
              await observation.collectObservation(page),
              questions,
              contract.materials,
              contract.fields.map((f) => f.externalId),
            );
            const state = await registry
              .capability(adapter, "requiredStateVerification")
              .inspectRequiredState(
                page,
                contract.fields.map((f) => f.externalId),
                contract.intentionallyUnmappedOptionalIds,
              );
            if (
              contract.fields.some(
                (f) => !state.controls.some((c) => c.externalId === f.externalId && c.satisfied),
              )
            ) {
              throw new Error("Required answers changed during applicant assistance");
            }
          };
          await verify();
          await deps.client.setSupervisedBrowserSessionState(sessionId, "WAITING_FOR_HUMAN");
          const task = await deps.client.queueRetainedBrowserFinalReview(
            app,
            contract.sessionId,
            sessionId,
            undefined,
            "Your supported approved answers are filled. Check existing résumé and cover-letter attachments before any new upload. Optional survey answers remain saved; complete only those you choose to provide. Return Control rechecks the current form. Upload and submission still require separate permission.",
            "CAREEROS_ATTACHMENT_CHECK",
          );
          await deps.client.markHumanInterventionReturnChannelReady(app, task.id);
          for (;;) {
            await deps.client.setSupervisedBrowserSessionState(sessionId, "WAITING_FOR_HUMAN");
            const command = await waitForCareerOsCommand(deps, sessionId, () => page);
            if (command === "CANCEL") {
              break;
            }
            await verify();
          }
        },
      },
      { ...identity, fieldsOnly: true },
    );
    await deps.client.setSupervisedBrowserSessionState(sessionId, "CANCELLED");
  } catch (error) {
    await deps.client
      .terminateSupervisedBrowserSession(
        sessionId,
        "ANSWER_CONTINUATION_STOPPED",
        "Approved-answer continuation stopped; no upload or submission was authorized",
        "FAILED",
      )
      .catch(() => undefined);
    throw error;
  }
}

/** UI readiness is independent of execution authority and worker heartbeat. Never launch twice. */
export async function awaitSupervisedController(
  deps: WorkerDependencies,
  app: number,
  sessionId: string,
  beforeLaunch = false,
  pollMs = 500,
): Promise<void> {
  return awaitOwnedController(
    {
      require: () => deps.client.requireSupervisedController(app, sessionId),
      session: () => deps.client.getSupervisedBrowserSession(sessionId),
      gate: () => deps.client.getSupervisedController(app, sessionId),
      claim: () => deps.client.claimSupervisedControllerLaunch(app, sessionId),
      heartbeat: () => deps.client.heartbeatSupervisedBrowserSession(sessionId),
    },
    beforeLaunch,
    pollMs,
  );
}

export async function waitForCareerOsCommand(
  deps: WorkerDependencies,
  sessionId: string,
  page: () => Page | undefined,
  options: { pollMs?: number; controlLossMs?: number; maximumWaitMs?: number } = {},
): Promise<"CONTINUE" | "CANCEL"> {
  const pollMs = options.pollMs ?? 500,
    controlLossMs = options.controlLossMs ?? 5 * 60_000;
  const startedAt = Date.now();
  let unavailableSince: number | null = null;
  for (;;) {
    if (options.maximumWaitMs !== undefined && Date.now() - startedAt >= options.maximumWaitMs) {
      throw terminalError("INSPECTION_ASSISTANCE_EXPIRED", "Inspection assistance expired");
    }
    const active = page();
    if (!active) {
      throw terminalError("PAGE_UNEXPECTEDLY_CLOSED", "Prepared provider page is unavailable");
    }
    if (active.isClosed()) {
      throw terminalError(
        "PAGE_UNEXPECTEDLY_CLOSED",
        "Prepared provider page closed during human wait",
      );
    }
    if (!active.context().browser()?.isConnected()) {
      throw terminalError(
        "BROWSER_UNEXPECTEDLY_CLOSED",
        "Supervised browser disconnected during human wait",
      );
    }
    try {
      const session = await deps.client.getSupervisedBrowserSession(sessionId);
      unavailableSince = null;
      if (
        session.state === "CANCELLED" ||
        session.state === "ENDED" ||
        session.state === "FAILED"
      ) {
        return "CANCEL";
      }
      if (session.command === "FOCUS") {
        await active.bringToFront();
        await deps.client.acknowledgeSupervisedBrowserCommand(sessionId, session.commandVersion);
      } else if (session.command === "HAND_BACK") {
        await deps.client.setSupervisedBrowserSessionState(sessionId, "REVALIDATING");
        await deps.client.acknowledgeSupervisedBrowserCommand(sessionId, session.commandVersion);
        return "CONTINUE";
      } else if (session.command === "CANCEL") {
        await deps.client.acknowledgeSupervisedBrowserCommand(sessionId, session.commandVersion);
        return "CANCEL";
      } else {
        await deps.client.heartbeatSupervisedBrowserSession(sessionId);
      }
    } catch (error) {
      unavailableSince ??= Date.now();
      if (Date.now() - unavailableSince >= controlLossMs) {
        throw terminalError(
          "COMMAND_CHANNEL_LOST",
          "CareerOS command channel remained unavailable during human wait",
          error,
        );
      }
    }
    await new Promise((resolve) => setTimeout(resolve, pollMs));
  }
}

function terminalError(classification: string, message: string, cause?: unknown) {
  return Object.assign(new Error(message, { cause }), {
    terminalClassification: classification,
    ...(classification === "APPROVED_PLAN_STALE"
      ? { safeScopeMessage: message.slice(0, 500) }
      : {}),
  });
}
function terminalDiagnostic(error: unknown): { classification: string; message: string } {
  if (
    error &&
    typeof error === "object" &&
    "terminalClassification" in error &&
    typeof error.terminalClassification === "string"
  ) {
    return {
      classification: error.terminalClassification,
      message: error instanceof Error ? error.message : "Supervised lifecycle failed",
    };
  }
  if (error instanceof RecoveryStageFailure) {
    return {
      classification: "RECOVERY_STAGE_FAILED",
      message: `Recovery failed at ${error.stage}`,
    };
  }
  return {
    classification: "UNHANDLED_WORKER_EXCEPTION",
    message: "Supervised worker ended after an unhandled error",
  };
}

export function assertApprovedSurface(
  observed: FormObservation,
  approvedQuestions: readonly ObservedQuestionRecord[],
  approvedMaterials: readonly { externalId: string; materialType?: string | null }[],
  restoredExternalIds?: readonly string[],
): void {
  try {
    assertApprovedProviderSurface(
      observed,
      approvedQuestions,
      approvedMaterials,
      restoredExternalIds,
    );
  } catch (error) {
    throw error instanceof FormCompatibilityError
      ? error
      : terminalError("APPROVED_PLAN_STALE", "Approved provider surface changed", error);
  }
}

/** Applicant-owned entry into the same browser engine. No automated mutation contract is loaded. */
export async function runApplicantLedCompletion(
  app: number,
  sessionId: string,
  deps: WorkerDependencies,
  pollMs = 500,
) {
  const contract = await deps.client.getApplicantLedContract(app, sessionId);
  if (
    contract.applicationId !== app ||
    contract.sessionId !== sessionId ||
    !contract.applicantOwned ||
    contract.automatedMutationAuthorized
  ) {
    throw new Error("Applicant-led scope is invalid");
  }
  const adapters = deps.createAdapters?.() ?? deps.adapters ?? [],
    registry = new AtsAdapterRegistry(adapters),
    adapter = registry.resolve(new URL(contract.normalizedFormUrl)),
    observation = registry.capability(adapter, "observation");
  let boundary: { boundaryId: number; taskId: number } | undefined;
  const abort = new AbortController();
  let passive: Promise<void> | undefined;
  try {
    await runContinuousSupervisedApplicationSession({
      normalizedFormUrl: contract.normalizedFormUrl,
      adapters,
      requiredExternalIds: [],
      optionalExternalIds: [],
      launchHeadedBrowser: async () => {
        const fresh = await deps.client.getApplicantLedContract(app, sessionId);
        if (fresh.scopeHash !== contract.scopeHash) {
          throw new Error("Saved preparation changed");
        }
        return launchEmployerBrowser(deps, { applicationId: app, sessionId, pollMs });
      },
      executeTextRestoration: async () => {
        throw new Error("Applicant-led mode prohibits automated restoration");
      },
      executeSingleFileUpload: async () => {
        throw new Error("Applicant-led mode prohibits automated upload");
      },
      waitForContinue: async () => "CANCEL",
      validateCurrentSurface: async (page) => {
        const identity = await observation.inspectIdentity(page);
        if (
          identity.externalFormKey !== contract.formExternalKey ||
          !(
            adapter.capabilities?.readOnlyObservation?.equivalentDestination(
              identity.normalizedFormUrl,
              contract.normalizedFormUrl,
            ) ?? identity.normalizedFormUrl === contract.normalizedFormUrl
          )
        ) {
          throw new Error("Applicant-led employer identity changed");
        }
      },
      onProviderPageReady: async () => {
        await deps.client.setSupervisedBrowserSessionState(sessionId, "ACTIVE");
      },
      onHumanFinalizationReady: async (page) => {
        await deps.client.setSupervisedBrowserSessionState(sessionId, "WAITING_FOR_HUMAN");
        boundary = await deps.client.createHumanFinalizationBoundary(app, {
          ...contract,
          supervisedBrowserSessionId: sessionId,
          provider: adapter.provider,
          preparedAnswerCount: 0,
          materialAttached: false,
          humanOwnedActions: [
            "APPLICANT_LED",
            "REQUIRED_QUESTIONS",
            "OPTIONAL_SURVEYS",
            "RESUME",
            "COVER_LETTER",
            "FINAL_REVIEW",
            "SUBMIT",
          ],
        });
        const observe = adapter.capabilities?.submission?.observeManualSubmission;
        if (observe) {
          passive = observe(page, abort.signal)
            .then(async (result) => {
              const state = await deps.client.getHumanFinalization(app);
              if (!state?.finalSubmissionConsent) {
                return;
              }
              await deps.client.recordManualObservation(
                app,
                boundary!.boundaryId,
                result.outcome === "REJECTED"
                  ? "REJECTED"
                  : result.confirmationStatePresent
                    ? result.outcome
                    : "INDETERMINATE",
                result.providerSubmissionReferenceHash,
              );
            })
            .catch(() => {
              /* No unverified confirmation is promoted. Native browser and user reporting remain available. */
            });
        }
      },
      applicantLedCompletion: async (page) => {
        for (;;) {
          const action = await waitForCareerOsCommand(deps, sessionId, () => page, { pollMs });
          if (action === "CANCEL") {
            break;
          }
          // A handback can recheck identity, but this entry never delegates automated mutation.
          const identity = await observation.inspectIdentity(page);
          if (identity.externalFormKey !== contract.formExternalKey) {
            throw new Error("Employer identity changed during manual review");
          }
          await deps.client.setSupervisedBrowserSessionState(sessionId, "WAITING_FOR_HUMAN");
        }
      },
      onState: async () => {},
    });
    await deps.client.setSupervisedBrowserSessionState(sessionId, "CANCELLED");
  } catch (error) {
    await deps.client
      .terminateSupervisedBrowserSession(
        sessionId,
        "APPLICANT_LED_BROWSER_STOPPED",
        "Applicant-controlled browser stopped",
        "FAILED",
      )
      .catch(() => undefined);
    if (boundary) {
      await deps.client
        .recordHumanFinalizationBrowserLost(app, boundary.boundaryId)
        .catch(() => undefined);
    }
    throw error;
  } finally {
    abort.abort();
    if (boundary) {
      await deps.client
        .recordHumanFinalizationBrowserLost(app, boundary.boundaryId)
        .catch(() => undefined);
    }
    void passive;
  }
}
