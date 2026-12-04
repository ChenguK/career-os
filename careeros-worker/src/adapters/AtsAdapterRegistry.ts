import type { AtsAdapter, AtsCapabilities } from "./AtsAdapter.js";

export type CapabilityName = keyof AtsCapabilities;

export class AtsAdapterRegistry {
  constructor(private readonly adapters: readonly AtsAdapter[]) {}

  resolve(url: URL): AtsAdapter {
    const adapter = this.find(url);
    if (!adapter) {
      throw new Error("No supported ATS adapter found for application URL");
    }
    return adapter;
  }

  find(url: URL): AtsAdapter | undefined {
    return this.adapters.find((candidate) => candidate.canHandle(url));
  }

  capability<K extends CapabilityName>(
    adapter: AtsAdapter,
    name: K,
  ): NonNullable<AtsCapabilities[K]> {
    const declared = adapter.capabilities?.[name];
    if (declared) {
      return declared as NonNullable<AtsCapabilities[K]>;
    }
    const legacy = legacyCapability(adapter, name);
    if (legacy) {
      return legacy as NonNullable<AtsCapabilities[K]>;
    }
    const profile = adapter.standardsCompatibility?.[name];
    if (profile) {
      const sources = this.adapters.filter(
        (candidate) =>
          candidate.standardsCapabilityProvider === profile && candidate.capabilities?.[name],
      );
      if (sources.length !== 1) {
        throw new Error(`Selected ATS adapter has no unique ${profile} implementation for ${name}`);
      }
      return composeCapability(adapter, name, sources[0]!.capabilities![name]) as NonNullable<
        AtsCapabilities[K]
      >;
    }
    throw new Error(`Selected ATS adapter does not support ${name}`);
  }
}

function composeCapability(adapter: AtsAdapter, name: CapabilityName, source: unknown): unknown {
  const opener = adapter.capabilities?.observation?.openApplicationForm;
  if (!opener) {
    throw new Error(`Selected ATS adapter cannot preserve its form boundary for composed ${name}`);
  }
  if (name === "fieldPreparation") {
    const native = source as NonNullable<AtsCapabilities["fieldPreparation"]>;
    return {
      openApplicationForm: opener.bind(adapter.capabilities!.observation),
      prepareFields: native.prepareFields.bind(native),
    };
  }
  if (name === "singleFileUpload") {
    const native = source as NonNullable<AtsCapabilities["singleFileUpload"]>;
    return {
      openApplicationForm: opener.bind(adapter.capabilities!.observation),
      inspectFileControl: native.inspectFileControl.bind(native),
      prepareSingleFile: native.prepareSingleFile.bind(native),
    };
  }
  if (name === "requiredStateVerification") {
    const native = source as NonNullable<AtsCapabilities["requiredStateVerification"]>;
    return { inspectRequiredState: native.inspectRequiredState.bind(native) };
  }
  throw new Error(`Selected ATS adapter declared unsupported standards composition for ${name}`);
}

function legacyCapability(adapter: AtsAdapter, name: CapabilityName): unknown {
  if (
    name === "observation" &&
    adapter.openApplicationForm &&
    adapter.inspectIdentity &&
    adapter.collectObservation
  ) {
    return adapter;
  }
  if (name === "fieldPreparation" && adapter.openApplicationForm && adapter.prepareFields) {
    return adapter;
  }
  if (
    name === "singleFileUpload" &&
    "inspectResumeUploadControl" in adapter &&
    "prepareResumeUpload" in adapter
  ) {
    const legacy = adapter as import("./AtsAdapter.js").ResumeUploadAdapter;
    return {
      openApplicationForm: legacy.openApplicationForm!.bind(legacy),
      inspectFileControl: legacy.inspectResumeUploadControl.bind(legacy),
      prepareSingleFile: async (
        page: Parameters<typeof legacy.prepareResumeUpload>[0],
        externalId: string,
        payload: Parameters<typeof legacy.prepareResumeUpload>[2],
      ) => {
        if (legacy.prepareResumeUploadWithDiagnostic) {
          return legacy.prepareResumeUploadWithDiagnostic(page, externalId, payload);
        }
        const result = await legacy.prepareResumeUpload(page, externalId, payload);
        return { result, diagnostic: indeterminateDiagnostic() };
      },
    };
  }
  return undefined;
}

function indeterminateDiagnostic(): import("../domain.js").ResumeUploadDiagnostic {
  return {
    outcome: "PROVIDER_STATE_INDETERMINATE",
    network: [],
    widget: {
      candidateCount: 0,
      enabled: false,
      attachmentPresent: false,
      removeControlPresent: false,
      replaceControlPresent: false,
      statusRolePresent: false,
      progressPresent: false,
      errorState: false,
      successState: false,
      additionalActionPresent: false,
    },
    timedOut: false,
    observationDurationMs: 0,
    pendingRequestCount: 0,
  };
}
