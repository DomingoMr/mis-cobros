import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { User, UserManagerSettings } from "oidc-client-ts";
import { apiFetch, setApiAccessToken } from "../api/http";
import { authenticationConfiguration, type AuthConfiguration } from "./config";
import { AuthenticationRuntime } from "./runtime";

const oidc = vi.hoisted(() => ({
  settings: null as UserManagerSettings | null,
  loaded: null as ((user: User) => void) | null,
  expired: null as (() => void) | null,
  signedOut: null as (() => void) | null,
  getUser: vi.fn(), removeUser: vi.fn(), signinRedirect: vi.fn(), signinRedirectCallback: vi.fn(),
  signoutRedirect: vi.fn(), signoutRedirectCallback: vi.fn(),
}));
vi.mock("oidc-client-ts", async (original) => ({
  ...await original<typeof import("oidc-client-ts")>(),
  UserManager: class {
    constructor(settings: UserManagerSettings) { oidc.settings = settings; }
    events = {
      addUserLoaded(callback: (user: User) => void) { oidc.loaded = callback; return () => { oidc.loaded = null; }; },
      addAccessTokenExpired(callback: () => void) { oidc.expired = callback; return () => { oidc.expired = null; }; },
      addUserSignedOut(callback: () => void) { oidc.signedOut = callback; return () => { oidc.signedOut = null; }; },
    };
    getUser = oidc.getUser;
    removeUser = oidc.removeUser;
    signinRedirect = oidc.signinRedirect;
    signinRedirectCallback = oidc.signinRedirectCallback;
    signoutRedirect = oidc.signoutRedirect;
    signoutRedirectCallback = oidc.signoutRedirectCallback;
  },
}));

const configuration: AuthConfiguration = {
  mode: "oidc", origin: window.location.origin, authority: "https://identity.example.invalid", clientId: "notifications-ui",
  scope: "openid profile notifications:read notifications:write",
};
const detach: Array<() => void> = [];
const fetchMock = vi.fn<typeof fetch>();
function context(organizationId = "org-a") {
  return { subject: "operator", organizationId, scopes: ["notifications:read", "notifications:write"], mode: "jwt", manualNotificationsEnabled: false };
}
function user(token = "access-token-a") {
  return { access_token: token, token_type: "Bearer", expired: false, id_token: "id-token-must-not-authorize-api", state: undefined } as unknown as User;
}
function runtime() {
  const instance = new AuthenticationRuntime(configuration);
  detach.push(instance.attach());
  return instance;
}
function deferred<T>() {
  let resolve!: (value: T) => void;
  const promise = new Promise<T>((complete) => { resolve = complete; });
  return { promise, resolve };
}
async function settle() { await new Promise((resolve) => setTimeout(resolve, 0)); }

beforeEach(() => {
  vi.clearAllMocks();
  oidc.settings = null;
  oidc.getUser.mockResolvedValue(null);
  oidc.removeUser.mockResolvedValue(undefined);
  oidc.signinRedirect.mockResolvedValue(undefined);
  oidc.signoutRedirect.mockResolvedValue(undefined);
  fetchMock.mockReset().mockResolvedValue(Response.json(context()));
  vi.stubGlobal("fetch", fetchMock);
  setApiAccessToken();
  localStorage.clear(); sessionStorage.clear();
  window.history.replaceState({}, "", "/");
});
afterEach(() => {
  detach.splice(0).forEach((cleanup) => cleanup());
  setApiAccessToken();
  vi.unstubAllGlobals();
});

describe("secure authentication configuration", () => {
  it("defaults to OIDC and never falls back to demo when configuration is absent", () => {
    expect(authenticationConfiguration({}, "https://notificaciones.example.invalid").mode).toBe("invalid");
    expect(authenticationConfiguration({ VITE_AUTH_MODE: "demo" }, "https://notificaciones.example.invalid").mode).toBe("invalid");
    expect(authenticationConfiguration({ VITE_AUTH_MODE: "demo" }, "http://127.0.0.1:5173").mode).toBe("demo");
  });
  it("rejects insecure or credential-bearing issuer URLs", () => {
    for (const issuer of ["http://identity.example.invalid", "https://user:password@identity.example.invalid", "javascript:alert(1)"]) {
      expect(authenticationConfiguration({ VITE_OIDC_AUTHORITY: issuer, VITE_OIDC_CLIENT_ID: "ui" }, "https://ui.example.invalid").mode).toBe("invalid");
    }
  });
  it("uses code with PKCE and keeps the user/token store out of browser storage", async () => {
    const instance = runtime();
    await instance.initialize();
    expect(oidc.settings?.response_type).toBe("code");
    expect(oidc.settings?.disablePKCE).not.toBe(true);
    expect(oidc.settings?.automaticSilentRenew).toBe(false);
    expect(oidc.settings?.redirect_uri).toBe(window.location.origin + "/auth/callback");
    await oidc.settings!.userStore!.set("probe", "access-token-a");
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);
    await oidc.settings!.stateStore!.set("probe", "transient-pkce-state");
    expect(sessionStorage.getItem("mcfintech.pkce.probe")).toBe("transient-pkce-state");
    expect(instance.getSnapshot().phase).toBe("signedOut");
    expect(fetchMock).not.toHaveBeenCalled();
  });
});

describe("authentication lifecycle", () => {
  it("validates callback access through the backend, uses access token and removes callback credentials from the URL", async () => {
    window.history.replaceState({}, "", "/auth/callback?code=temporary-code&state=state-id");
    const identityUser = { ...user(), state: { returnTo: "/expedientes/synthetic" } } as User;
    oidc.signinRedirectCallback.mockImplementation(async () => { oidc.loaded?.(identityUser); return identityUser; });
    const instance = runtime();
    await instance.initialize();
    expect(fetchMock).toHaveBeenCalledTimes(1);
    const request = fetchMock.mock.calls[0][1]!;
    expect(new Headers(request.headers).get("Authorization")).toBe("Bearer access-token-a");
    expect(window.location.pathname).toBe("/expedientes/synthetic");
    expect(window.location.search).toBe("");
    expect(instance.getSnapshot().identity?.organizationId).toBe("org-a");
    expect(localStorage.length).toBe(0);
    expect([...Array(sessionStorage.length)].map((_, index) => sessionStorage.getItem(sessionStorage.key(index)!)).join()).not.toContain("access-token-a");
  });
  it("does not accept an external return URL from callback state", async () => {
    window.history.replaceState({}, "", "/auth/callback?code=code&state=state");
    oidc.signinRedirectCallback.mockResolvedValue({ ...user(), state: { returnTo: "//attacker.example.invalid" } });
    const instance = runtime();
    await instance.initialize();
    expect(window.location.pathname).toBe("/");
  });
  it("clears the token and signs out immediately on a protected API 401", async () => {
    oidc.getUser.mockResolvedValue(user());
    const instance = runtime(); await instance.initialize();
    fetchMock.mockResolvedValueOnce(new Response(null, { status: 401 }));
    await expect(apiFetch("/api/v1/case-files")).rejects.toMatchObject({ status: 401 });
    expect(instance.getSnapshot().phase).toBe("signedOut");
    fetchMock.mockResolvedValueOnce(Response.json({}));
    await apiFetch("/api/v1/security/context");
    expect(new Headers(fetchMock.mock.lastCall![1]?.headers).has("Authorization")).toBe(false);
  });
  it("gates forbidden data without silently logging into a different identity", async () => {
    oidc.getUser.mockResolvedValue(user());
    const instance = runtime(); await instance.initialize();
    const revision = instance.getSnapshot().revision;
    fetchMock.mockResolvedValueOnce(new Response(null, { status: 403 }));
    await expect(apiFetch("/api/v1/case-files/another-org")).rejects.toMatchObject({ status: 403 });
    expect(instance.getSnapshot().phase).toBe("forbidden");
    expect(instance.getSnapshot().revision).toBeGreaterThan(revision);
    expect(oidc.signinRedirect).not.toHaveBeenCalled();
    instance.goHome();
    expect(instance.getSnapshot().phase).toBe("authenticated");
  });
  it("never applies a late identity response or 401 to a newer session", async () => {
    oidc.getUser.mockResolvedValue(user());
    const first = deferred<Response>();
    fetchMock.mockReturnValueOnce(first.promise).mockResolvedValueOnce(Response.json(context("org-b")));
    const instance = runtime();
    const initialization = instance.initialize();
    await settle();
    oidc.loaded?.(user("access-token-b"));
    await settle();
    expect(instance.getSnapshot().identity?.organizationId).toBe("org-b");
    first.resolve(new Response(null, { status: 401 }));
    await initialization;
    expect(instance.getSnapshot().identity?.organizationId).toBe("org-b");
    expect(instance.getSnapshot().phase).toBe("authenticated");
  });
  it("expires the session when the SDK reports access token expiry", async () => {
    oidc.getUser.mockResolvedValue(user());
    const instance = runtime(); await instance.initialize();
    oidc.expired?.();
    expect(instance.getSnapshot().phase).toBe("signedOut");
    expect(instance.getSnapshot().identity).toBeNull();
  });
  it("removes local access before awaiting logout and keeps it cleared if the IdP is unavailable", async () => {
    oidc.getUser.mockResolvedValue(user());
    const instance = runtime(); await instance.initialize();
    const previous = deferred<User>();
    oidc.getUser.mockReturnValueOnce(previous.promise);
    oidc.signoutRedirect.mockRejectedValueOnce(new Error("Identity service unavailable"));
    const logout = instance.logout();
    expect(instance.getSnapshot().phase).toBe("signedOut");
    expect(instance.getSnapshot().identity).toBeNull();
    previous.resolve(user());
    await logout;
    expect(oidc.signoutRedirect).toHaveBeenCalledWith(expect.objectContaining({ id_token_hint: "id-token-must-not-authorize-api" }));
    expect(instance.getSnapshot().phase).toBe("signedOut");
  });
  it("fails closed if the backend context disagrees with the configured auth mode", async () => {
    oidc.getUser.mockResolvedValue(user());
    fetchMock.mockResolvedValueOnce(Response.json({ ...context(), mode: "demo" }));
    const instance = runtime(); await instance.initialize();
    expect(instance.getSnapshot().phase).toBe("error");
    expect(instance.getSnapshot().identity).toBeNull();
  });
});
