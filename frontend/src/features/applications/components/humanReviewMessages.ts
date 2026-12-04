export function unresolvedHandbackMessage(reason?: string | null): string {
  if (reason === "CHALLENGE") {
    return "The provider still requires human verification. Complete the challenge in the open application, then hand it back to CareerOS.";
  }
  if (reason === "REQUIRED_FIELD") {
    return "CareerOS found a required application field that is not yet satisfied.";
  }
  if (reason === "PENDING_PROVIDER_STATE") {
    return "The provider is still processing the application state. Human Review remains open.";
  }
  return "CareerOS rechecked the application, but the provider is not ready yet. Review the open application for any remaining validation message, challenge, or required action.";
}
