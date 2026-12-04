import type { Page } from "playwright";
import type { CareerOsClient } from "./backend/CareerOsClient.js";
import type {
  ObservationCapability,
  StructuralDiscoveryCapability,
} from "./adapters/AtsAdapter.js";
import { discoverRepeatableGroup, StructuralDiscoveryError } from "./ProgressiveFormDiscovery.js";

export async function runProviderDiscovery(input: {
  applicationId: number;
  authorizationId: number;
  normalizedFormUrl: string;
  page: Page;
  client: CareerOsClient;
  observation: ObservationCapability & StructuralDiscoveryCapability;
}) {
  const authority = await input.client.getProviderDiscoveryAuthority(
    input.applicationId,
    input.authorizationId,
  );
  if (
    authority.status !== "AUTHORIZED" ||
    authority.applicationId !== input.applicationId ||
    authority.answerMutationAuthorized ||
    authority.materialAccessAuthorized ||
    authority.captchaAuthorized ||
    authority.authenticationChangeAuthorized ||
    authority.submissionAuthorized
  ) {
    throw new Error("DISCOVERY_AUTHORITY_INVALID");
  }
  const url = new URL(input.normalizedFormUrl);
  if (!["https:", "http:"].includes(url.protocol) || url.username || url.password) {
    throw new Error("DISCOVERY_NAVIGATION_INVALID");
  }
  await input.client.beginProviderDiscovery(input.applicationId, input.authorizationId);
  await input.observation.beforeObservationNavigation?.(input.page);
  await input.page.goto(url.toString());
  await input.observation.openApplicationForm(input.page);
  const identity = await input.observation.inspectIdentity(input.page);
  const authorizedFormExternalId =
    identity.externalFormKey ?? identity.externalRequisitionId ?? identity.normalizedFormUrl;
  const candidates = (
    await input.observation.structuralDiscoveryCandidates(input.page, authorizedFormExternalId)
  ).filter((candidate) => authority.authorizedGroupIds.includes(candidate.externalGroupId));
  if (candidates.length !== 1) {
    throw new Error("REPEATABLE_GROUP_ATTESTATION_AMBIGUOUS");
  }
  if (candidates[0]!.attestation?.authorizedFormExternalId !== authorizedFormExternalId) {
    throw new Error("REPEATABLE_GROUP_FORM_ATTESTATION_MISMATCH");
  }
  const form = input.page
    .locator('form:not([role="search"])')
    .filter({ has: input.page.locator("input,select,textarea") });
  if ((await form.count()) !== 1) {
    throw new Error("APPLICATION_FORM_AMBIGUOUS");
  }
  let evidence;
  try {
    evidence = await discoverRepeatableGroup(input.page, form, candidates[0]!, {
      authorizedGroupIds: authority.authorizedGroupIds,
      maximumStructuralInstantiations: authority.maximumStructuralInstantiations,
      answerMutationAuthorized: false,
      materialAccessAuthorized: false,
      captchaAuthorized: false,
      authenticationChangeAuthorized: false,
      submissionAuthorized: false,
    });
  } catch (error) {
    if (error instanceof StructuralDiscoveryError) {
      await input.client.failProviderDiscovery(
        input.applicationId,
        input.authorizationId,
        error.message,
        JSON.stringify(error.evidence),
        error.structuralMutationRetained,
      );
    }
    throw error;
  }
  const observation = await input.observation.collectObservation(input.page);
  return input.client.completeProviderDiscovery(
    input.applicationId,
    input.authorizationId,
    identity,
    observation,
    {
      structuralEvidenceJson: JSON.stringify(evidence),
      structuralMutationRetained: evidence.structuralMutationRetained,
      revertedAndVerified: evidence.revertedAndVerified,
      structuralInstantiationCount: 1,
    },
  );
}
