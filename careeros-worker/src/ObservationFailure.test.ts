import { expect, it } from "vitest";
import { failureEvidence, ObservationNavigationError, type ObservationProgress } from "./ObservationFailure.js";

it.each(["NAVIGATION_FAILED", "NAVIGATION_TIMEOUT", "BROWSER_DISCONNECTED", "DESTINATION_RESTRICTED"] as const)(
  "preserves the bounded %s diagnostic without the raw browser message",
  category => {
    const progress: ObservationProgress = {
      provider:"GENERIC_HTML", phase:"FORM_DISCOVERY", operation:"FORM_DISCOVERY",
      formDiscovered:false, collectionBegan:false, controlCount:null, normalizationBegan:false,
      persistenceBegan:false, persistenceCompleted:false, providerMutated:false, observedAt:"2026-11-17T23:00:00Z",
    };
    const error = new Error("https://fixture.example/secret-navigation-token");
    if (category === "NAVIGATION_TIMEOUT") error.name = "TimeoutError";
    const evidence = failureEvidence(new ObservationNavigationError(category,error),progress);
    expect(evidence).toMatchObject({category,phase:"FORM_DISCOVERY",providerMutated:false,exceptionType:error.name});
    expect(JSON.stringify(evidence)).not.toContain("secret-navigation-token");
  },
);
