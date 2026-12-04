export interface ApiErrorResponse {
  status?: number;
  error?: string;
  message?: string;
  path?: string;
  timestamp?: string;
}

async function getErrorMessage(response: Response): Promise<string> {
  try {
    const body = (await response.json()) as ApiErrorResponse;

    return body.message ?? "The request could not be completed.";
  } catch {
    return "The request could not be completed.";
  }
}

export async function apiRequest<T>(input: RequestInfo | URL, init?: RequestInit): Promise<T> {
  const response = await fetch(input, init);

  if (!response.ok) {
    throw new Error(await getErrorMessage(response));
  }

  if (response.status === 204) {
    return undefined as T;
  }
  if (typeof response.text !== "function") {
    return response.json() as Promise<T>;
  }
  const body = await response.text();
  if (!body.trim()) {
    return null as T;
  }
  return JSON.parse(body) as T;
}

export interface ApiDownload {
  blob: Blob;
  filename: string | null;
}

export async function apiDownload(
  input: RequestInfo | URL,
  init?: RequestInit,
): Promise<ApiDownload> {
  const response = await fetch(input, init);

  if (!response.ok) {
    if (response.status === 401 || response.status === 403) {
      throw new Error(
        "Your session may have expired or you may not have access. Sign in again and retry the download.",
      );
    }
    if (response.status === 404) {
      throw new Error("CareerOS couldn't find this document. It may no longer be available.");
    }
    throw new Error(
      "CareerOS couldn't download the document. Try again; if this continues, contact support.",
    );
  }

  const disposition = response.headers.get("Content-Disposition");
  let filename = disposition?.match(/filename="?([^";]+)"?/i)?.[1] ?? null;
  const encoded = disposition?.match(/filename\*=UTF-8''([^;]+)/i)?.[1];
  if (encoded) {
    try {
      filename = decodeURIComponent(encoded);
    } catch {
      /* Fall back to ordinary attachment filename. */
    }
  }

  return {
    blob: await response.blob(),
    filename,
  };
}
