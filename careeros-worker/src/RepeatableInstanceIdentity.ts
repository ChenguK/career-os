export interface CompositeInstanceIdentityAttestation {
  adapterIdentity: string;
  adapterVersion: string;
  providerNamespace: string;
  externalGroupId: string;
  /** Anchored provider-specific expression with named `instance` and `field` captures. */
  childIdentityPattern: string;
  requiredFieldKeys: readonly string[];
}
export interface CompositeInstanceEvidence {
  externalGroupId: string;
  instanceIdentity: string;
  providerInstanceKey: string;
  childExternalIds: string[];
  fieldKeys: string[];
  provenance: "PROVIDER_DERIVED_COMPOSITE";
}

const POSITIONAL = /(?:^|[[_.:-])(0|[1-9][0-9]*)(?:$|[\]_.:-])/;
const SAFE = /^[A-Za-z0-9][A-Za-z0-9_.:-]{0,199}$/;

export function deriveCompositeInstanceIdentity(
  attestation: CompositeInstanceIdentityAttestation,
  childExternalIds: readonly string[],
  existingInstanceIdentities: ReadonlySet<string> = new Set(),
): CompositeInstanceEvidence {
  if (
    !attestation.adapterIdentity.trim() ||
    !attestation.adapterVersion.trim() ||
    !SAFE.test(attestation.providerNamespace) ||
    !SAFE.test(attestation.externalGroupId) ||
    !attestation.childIdentityPattern.startsWith("^") ||
    !attestation.childIdentityPattern.endsWith("$") ||
    !attestation.requiredFieldKeys.length
  ) {
    throw new Error("COMPOSITE_INSTANCE_ATTESTATION_INVALID");
  }
  let pattern: RegExp;
  try {
    pattern = new RegExp(attestation.childIdentityPattern);
  } catch {
    throw new Error("COMPOSITE_INSTANCE_ATTESTATION_INVALID");
  }
  const instances = new Set<string>(),
    fields = new Set<string>();
  for (const externalId of childExternalIds) {
    if (!externalId || externalId.length > 200) {
      throw new Error("COMPOSITE_CHILD_IDENTITY_INVALID");
    }
    const match = pattern.exec(externalId),
      instance = match?.groups?.instance,
      field = match?.groups?.field;
    if (
      !instance ||
      !field ||
      !SAFE.test(instance) ||
      !SAFE.test(field) ||
      POSITIONAL.test(instance) ||
      POSITIONAL.test(externalId)
    ) {
      throw new Error("COMPOSITE_CHILD_IDENTITY_POSITIONAL_OR_UNSTABLE");
    }
    instances.add(instance);
    if (fields.has(field)) {
      throw new Error("COMPOSITE_CHILD_FIELD_DUPLICATE");
    }
    fields.add(field);
  }
  if (instances.size !== 1) {
    throw new Error("COMPOSITE_INSTANCE_KEY_AMBIGUOUS");
  }
  const missing = attestation.requiredFieldKeys.filter((field) => !fields.has(field));
  if (missing.length) {
    throw new Error("COMPOSITE_INSTANCE_COMPONENT_MISSING");
  }
  const providerInstanceKey = [...instances][0]!;
  const identity = `${attestation.providerNamespace}:${attestation.externalGroupId}:${providerInstanceKey}`;
  if (existingInstanceIdentities.has(identity)) {
    throw new Error("COMPOSITE_INSTANCE_IDENTITY_COLLISION");
  }
  return {
    externalGroupId: attestation.externalGroupId,
    instanceIdentity: identity,
    providerInstanceKey,
    childExternalIds: [...childExternalIds].sort(),
    fieldKeys: [...fields].sort(),
    provenance: "PROVIDER_DERIVED_COMPOSITE",
  };
}
