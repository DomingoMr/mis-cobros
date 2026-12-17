import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError, apiFetch, readBlob, readJson, resolveApiOrigin, setApiAccessToken, subscribeAuthorizationFailures } from "./http";

const fetchMock = vi.fn<typeof fetch>();

beforeEach(() => {
  vi.stubGlobal("fetch", fetchMock);
  vi.stubEnv("VITE_API_BASE_URL", "http://localhost:8080");
  fetchMock.mockReset();
  setApiAccessToken();
});

afterEach(() => {
  setApiAccessToken();
  vi.unstubAllEnvs();
  vi.unstubAllGlobals();
});

describe("API authentication transport", () => {
  it("does not send a hosted application's access token to the default local development API", () => {
    expect(() => resolveApiOrigin("http://localhost:8080", "app.example.com")).toThrow(ApiError);
    expect(resolveApiOrigin("http://localhost:8080", "localhost")).toBe("http://localhost:8080");
    expect(resolveApiOrigin("https://api.example.com", "localhost")).toBe("https://api.example.com");
    expect(fetchMock).not.toHaveBeenCalled();
  });
  it("attaches only the current access token and forbids cookies, caching and redirects", async () => {
    setApiAccessToken("access-token-one");
    fetchMock.mockResolvedValue(Response.json({ ok: true }));

    const response = await apiFetch("/api/v1/case-files", {
      headers: { Authorization: "Bearer stale-token", "Idempotency-Key": "request-one" },
      credentials: "include", redirect: "follow",
    });
    await readJson(response, "Request failed");

    const [url, options] = fetchMock.mock.calls[0];
    expect(url).toBe("http://localhost:8080/api/v1/case-files");
    expect(new Headers(options?.headers).get("Authorization")).toBe("Bearer access-token-one");
    expect(new Headers(options?.headers).get("Idempotency-Key")).toBe("request-one");
    expect(options).toMatchObject({ credentials: "omit", redirect: "error", cache: "no-store", referrerPolicy: "no-referrer" });
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);
  });

  it("does not inherit a caller-supplied Authorization header without an active session", async () => {
    fetchMock.mockResolvedValue(Response.json([]));
    const response = await apiFetch("/api/v1/case-files", { headers: { Authorization: "Bearer stale-token" } });
    await readJson(response, "Request failed");
    expect(new Headers(fetchMock.mock.calls[0][1]?.headers).has("Authorization")).toBe(false);
  });

  it.each([
    "http://api.example.com", "javascript:alert(1)", "data:text/html,test",
    "https://user:password@example.com", "https://api.example.com/?token=secret",
    "https://api.example.com/#fragment", "https://api.example.com/path",
  ])("rejects unsafe API configuration without making a request: %s", async (origin) => {
    vi.stubEnv("VITE_API_BASE_URL", origin);
    await expect(apiFetch("/api/v1/case-files")).rejects.toBeInstanceOf(ApiError);
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it.each(["//evil.example/api", "https://evil.example/api", "/\\evil.example/api", "/api#fragment"])(
    "cannot send a bearer token to an external or ambiguous path: %s", async (path) => {
      setApiAccessToken("sensitive-access-token");
      await expect(apiFetch(path)).rejects.toBeInstanceOf(ApiError);
      expect(fetchMock).not.toHaveBeenCalled();
    },
  );

  it("clears the session on 401 and never renders the server's authentication error body", async () => {
    setApiAccessToken("sensitive-access-token");
    const listener = vi.fn();
    const unsubscribe = subscribeAuthorizationFailures(listener);
    fetchMock.mockResolvedValueOnce(Response.json({ detail: "sensitive-access-token" }, { status: 401 }));

    await expect(apiFetch("/api/v1/case-files")).rejects.toMatchObject({ status: 401 });
    expect(listener).toHaveBeenCalledWith(401);
    unsubscribe();
    fetchMock.mockResolvedValueOnce(Response.json([]));
    await readJson(await apiFetch("/api/v1/case-files"), "Failed");
    expect(new Headers(fetchMock.mock.calls[1][1]?.headers).has("Authorization")).toBe(false);
  });

  it("reports a forbidden operation without silently discarding a valid token", async () => {
    setApiAccessToken("current-token");
    const listener = vi.fn();
    const unsubscribe = subscribeAuthorizationFailures(listener);
    fetchMock.mockResolvedValueOnce(new Response("<h1>private server error</h1>", { status: 403 }));

    await expect(apiFetch("/api/v1/case-files")).rejects.toMatchObject({ status: 403, message: "No tienes permisos para realizar esta operación." });
    expect(listener).toHaveBeenCalledWith(403);
    unsubscribe();
    fetchMock.mockResolvedValueOnce(Response.json([]));
    await readJson(await apiFetch("/api/v1/case-files"), "Failed");
    expect(new Headers(fetchMock.mock.calls[1][1]?.headers).get("Authorization")).toBe("Bearer current-token");
  });

  it("aborts an in-flight request and discards a late response from the previous identity", async () => {
    let resolveResponse!: (response: Response) => void;
    fetchMock.mockImplementationOnce(() => new Promise<Response>((resolve) => { resolveResponse = resolve; }));
    setApiAccessToken("organization-one-token");
    const request = apiFetch("/api/v1/case-files");
    const signal = fetchMock.mock.calls[0][1]?.signal;

    setApiAccessToken("organization-two-token");
    expect(signal?.aborted).toBe(true);
    resolveResponse(Response.json([{ id: "old-organization-case" }]));
    await expect(request).rejects.toMatchObject({ name: "AbortError" });
  });

  it("also discards a JSON body that finishes after logout", async () => {
    let resolveBody!: (body: unknown) => void;
    const response = Response.json({});
    vi.spyOn(response, "json").mockImplementation(() => new Promise((resolve) => { resolveBody = resolve; }));
    fetchMock.mockResolvedValueOnce(response);
    setApiAccessToken("old-access-token");
    const fetched = await apiFetch("/api/v1/case-files");
    const body = readJson(fetched, "Failed");
    await Promise.resolve();
    setApiAccessToken();
    resolveBody([{ id: "old-organization-case" }]);
    await expect(body).rejects.toMatchObject({ name: "AbortError" });
    expect(fetchMock.mock.calls[0][1]?.signal?.aborted).toBe(true);
  });

  it("propagates the caller's cancellation without leaking an abort listener", async () => {
    const caller = new AbortController();
    fetchMock.mockImplementationOnce((_url, options) => new Promise<Response>((_resolve, reject) => {
      options?.signal?.addEventListener("abort", () => reject(new DOMException("Cancelled", "AbortError")));
    }));
    const request = apiFetch("/api/v1/case-files", { signal: caller.signal });
    caller.abort();
    await expect(request).rejects.toMatchObject({ name: "AbortError" });
  });

  it("applies the same session guard to binary PDF downloads", async () => {
    let resolveBody!: (body: Blob) => void;
    const response = new Response("%PDF", { headers: { "Content-Type": "application/pdf" } });
    vi.spyOn(response, "blob").mockImplementation(() => new Promise((resolve) => { resolveBody = resolve; }));
    fetchMock.mockResolvedValueOnce(response);
    const fetched = await apiFetch("/api/v1/case-files/one/pdf");
    const body = readBlob(fetched, "Failed");
    await Promise.resolve();
    setApiAccessToken("different-user-token");
    resolveBody(new Blob(["%PDF-old-user"]));
    await expect(body).rejects.toMatchObject({ name: "AbortError" });
  });

  it("uses a safe fallback for HTML or internal server errors", async () => {
    fetchMock.mockResolvedValueOnce(new Response("<html>private stacktrace</html>", { status: 500 }));
    await expect(readJson(await apiFetch("/api/v1/case-files"), "No se pudo completar la solicitud."))
      .rejects.toMatchObject({ status: 500, message: "No se pudo completar la solicitud." });
  });
});
