import { afterEach, describe, expect, it, vi } from "vitest";
import { apiRequest } from "./apiClient";

describe("apiRequest", () => {
  afterEach(() => vi.unstubAllGlobals());
  it("treats an empty successful response as a nullable result", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(new Response(null, { status: 200 })));
    await expect(apiRequest<null>("/empty")).resolves.toBeNull();
  });
  it("still parses successful JSON responses", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(new Response('{"ok":true}', { status: 200 })));
    await expect(apiRequest<{ok:boolean}>("/json")).resolves.toEqual({ok:true});
  });
});
