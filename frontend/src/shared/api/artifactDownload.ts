import { apiDownload } from "./apiClient";

export interface DownloadTrace {
  phase: string;
  time: string;
  userActivationActive: boolean | null;
  bytes?: number;
  mime?: string;
}

/** Read existing bytes only; never generate, approve, select or upload an artifact. */
export async function downloadArtifact(
  url: string,
  mime: string,
  fallbackFilename: string,
  onTrace?: (trace: DownloadTrace) => void,
): Promise<string> {
  const trace = (phase: string, extra: Partial<DownloadTrace> = {}) =>
    onTrace?.({
      phase,
      time: new Date().toISOString(),
      userActivationActive: navigator.userActivation?.isActive ?? null,
      ...extra,
    });
  trace("API_REQUEST_STARTED");
  const controller = new AbortController(),
    timeout = window.setTimeout(() => controller.abort(), 30_000);
  let response;
  try {
    response = await apiDownload(url, {
      credentials: "same-origin",
      cache: "no-store",
      signal: controller.signal,
    });
  } catch (error) {
    if (
      error instanceof TypeError ||
      (error instanceof DOMException && error.name === "AbortError")
    ) {
      throw new Error(
        "CareerOS couldn't download the document. Check your connection and try again.",
        { cause: error },
      );
    }
    throw error;
  } finally {
    window.clearTimeout(timeout);
  }
  if (response.blob.type.split(";")[0] !== mime || !response.blob.size) {
    throw new Error("CareerOS received an unexpected response while retrieving this document.");
  }
  trace("BYTES_RECEIVED_AND_TYPE_VALIDATED", {
    bytes: response.blob.size,
    mime: response.blob.type,
  });
  const filename = Array.from(response.filename || fallbackFilename, (char) =>
    char === "/" || char === "\\" || char.charCodeAt(0) < 32 || char.charCodeAt(0) === 127
      ? "_"
      : char,
  ).join("");
  const objectUrl = URL.createObjectURL(response.blob),
    link = document.createElement("a");
  link.href = objectUrl;
  link.download = filename;
  document.body.appendChild(link);
  trace("OBJECT_URL_CREATED_AND_ANCHOR_ATTACHED");
  try {
    link.click();
    trace("ANCHOR_ACTIVATION_REQUESTED_NOT_BROWSER_CONFIRMED");
  } finally {
    link.remove();
    trace("ANCHOR_REMOVED");
    window.setTimeout(() => {
      URL.revokeObjectURL(objectUrl);
      trace("OBJECT_URL_RELEASED_AFTER_30_SECONDS");
    }, 30_000);
  }
  return filename;
}
