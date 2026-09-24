export interface ApiErrorResponse {
  status?: number;
  error?: string;
  message?: string;
  path?: string;
  timestamp?: string;
}

async function getErrorMessage(
  response: Response,
): Promise<string> {
  try {
    const body =
      (await response.json()) as ApiErrorResponse;

    return body.message ?? "The request could not be completed.";
  } catch {
    return "The request could not be completed.";
  }
}

export async function apiRequest<T>(
  input: RequestInfo | URL,
  init?: RequestInit,
): Promise<T> {
  const response = await fetch(input, init);

  if (!response.ok) {
    throw new Error(await getErrorMessage(response));
  }

  if (response.status === 204) {
    return undefined as T;
  }
  if (typeof response.text !== "function") return response.json() as Promise<T>;
  const body = await response.text();
  if (!body.trim()) return null as T;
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
    throw new Error(await getErrorMessage(response));
  }

  const disposition = response.headers.get("Content-Disposition");
  const filename = disposition?.match(/filename="?([^";]+)"?/i)?.[1]
    ?? null;

  return {
    blob: await response.blob(),
    filename,
  };
}
