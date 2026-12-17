import { InMemoryWebStorage, UserManager, WebStorageStateStore, type User } from "oidc-client-ts";
import { apiFetch, readJson, setApiAccessToken, subscribeAuthorizationFailures } from "../api/http";
import type { AuthConfiguration } from "./config";

export type SecurityIdentity = {
  subject: string;
  organizationId: string;
  scopes: string[];
  mode: "demo" | "jwt";
  manualNotificationsEnabled: boolean;
};

export type AuthState = {
  phase: "loading" | "authenticated" | "signedOut" | "forbidden" | "error";
  identity: SecurityIdentity | null;
  revision: number;
  message?: string;
};

function identityFrom(value: unknown, mode: "demo" | "jwt"): SecurityIdentity {
  const context = value as Partial<SecurityIdentity> | null;
  if (!context || typeof context.subject !== "string" || !context.subject
    || typeof context.organizationId !== "string" || !context.organizationId
    || context.mode !== mode || !Array.isArray(context.scopes)
    || !context.scopes.every((scope) => typeof scope === "string")) {
    throw new Error("Invalid authenticated context");
  }
  return { subject: context.subject, organizationId: context.organizationId, scopes: context.scopes,
    mode, manualNotificationsEnabled: context.manualNotificationsEnabled === true };
}

function returnPath(value: unknown) {
  if (typeof value !== "string" || !value.startsWith("/") || value.startsWith("//")) return "/";
  try {
    const url = new URL(value, window.location.origin);
    return url.origin === window.location.origin ? url.pathname + url.search : "/";
  } catch {
    return "/";
  }
}

/** Access tokens remain in memory. Only the transient PKCE request state survives the redirect. */
export class AuthenticationRuntime {
  readonly manager: UserManager | null;
  private state: AuthState = { phase: "loading", identity: null, revision: 0 };
  private readonly listeners = new Set<() => void>();
  private pendingInitialization: Promise<void> | null = null;
  private pendingUser: { token: string; promise: Promise<void> } | null = null;
  private token: string | undefined;
  private operation = 0;

  constructor(readonly configuration: AuthConfiguration) {
    this.manager = configuration.mode === "oidc" ? new UserManager({
      authority: configuration.authority,
      client_id: configuration.clientId,
      redirect_uri: configuration.origin + "/auth/callback",
      post_logout_redirect_uri: configuration.origin + "/auth/logout",
      response_type: "code",
      scope: configuration.scope,
      resource: configuration.resource,
      automaticSilentRenew: false,
      monitorSession: false,
      loadUserInfo: false,
      fetchRequestCredentials: "omit",
      userStore: new WebStorageStateStore({ store: new InMemoryWebStorage() }),
      stateStore: new WebStorageStateStore({ store: window.sessionStorage, prefix: "mcfintech.pkce." }),
    }) : null;
    if (configuration.mode === "invalid") this.state = { ...this.state, phase: "error", message: configuration.message };
  }

  getSnapshot = () => this.state;
  subscribe = (listener: () => void) => {
    this.listeners.add(listener);
    return () => { this.listeners.delete(listener); };
  };

  attach() {
    const unsubscribe = subscribeAuthorizationFailures((status) => {
      if (status === 401) this.expire();
      else this.update({ ...this.state, phase: "forbidden", revision: this.state.revision + 1,
        message: "No tienes permisos para acceder a este recurso." });
    });
    const loaded = this.manager?.events.addUserLoaded((user) => { void this.acceptUser(user); });
    const expired = this.manager?.events.addAccessTokenExpired(() => this.expire());
    const signedOut = this.manager?.events.addUserSignedOut(() => this.expire());
    return () => { unsubscribe(); loaded?.(); expired?.(); signedOut?.(); };
  }

  initialize() {
    if (!this.pendingInitialization) this.pendingInitialization = this.initializeOnce();
    return this.pendingInitialization;
  }

  private async initializeOnce() {
    if (this.configuration.mode === "invalid") return;
    if (this.configuration.mode === "demo") return this.verify(undefined, "demo");
    try {
      if (window.location.pathname === "/auth/logout") {
        await this.manager!.signoutRedirectCallback(window.location.href);
        window.history.replaceState({}, "", "/");
        this.expire("La sesión está cerrada.");
        return;
      }
      if (window.location.pathname === "/auth/callback") {
        const user = await this.manager!.signinRedirectCallback(window.location.href);
        const target = returnPath((user.state as { returnTo?: unknown } | undefined)?.returnTo);
        window.history.replaceState({}, "", target);
        await this.acceptUser(user);
        return;
      }
      const user = await this.manager!.getUser();
      if (user && !user.expired && user.access_token) await this.acceptUser(user);
      else this.expire();
    } catch {
      window.history.replaceState({}, "", "/");
      this.clear();
      this.update({ ...this.state, phase: "error", identity: null,
        message: "No se ha podido completar el acceso. Vuelve a iniciar sesión." });
    }
  }

  private acceptUser(user: User) {
    if (!user.access_token || user.expired || user.token_type?.toLowerCase() !== "bearer") {
      this.expire("La sesión ha caducado. Vuelve a iniciar sesión.");
      return Promise.resolve();
    }
    if (this.pendingUser?.token === user.access_token) return this.pendingUser.promise;
    if (this.token === user.access_token && this.state.phase === "authenticated") return Promise.resolve();
    const promise = this.verify(user.access_token, "jwt");
    this.pendingUser = { token: user.access_token, promise };
    void promise.finally(() => { if (this.pendingUser?.promise === promise) this.pendingUser = null; });
    return promise;
  }

  private async verify(token: string | undefined, mode: "demo" | "jwt") {
    const operation = ++this.operation;
    this.token = token;
    setApiAccessToken(token);
    this.update({ phase: "loading", identity: null, revision: this.state.revision + 1 });
    try {
      const response = await apiFetch("/api/v1/security/context");
      const identity = identityFrom(await readJson<unknown>(response, "No se ha podido verificar el acceso."), mode);
      if (operation !== this.operation) return;
      this.update({ ...this.state, phase: "authenticated", identity });
    } catch {
      if (operation !== this.operation) return;
      if (this.state.phase === "forbidden" || this.state.phase === "signedOut") return;
      this.clear();
      this.update({ ...this.state, phase: "error", identity: null,
        message: mode === "demo" ? "No se ha podido abrir la demo local." : "No se ha podido verificar tu acceso a la aplicación." });
    }
  }

  async login() {
    if (this.configuration.mode === "demo") return this.verify(undefined, "demo");
    if (!this.manager) return;
    this.clear();
    this.update({ ...this.state, phase: "loading", identity: null });
    try {
      await this.manager.signinRedirect({ state: { returnTo: returnPath(window.location.pathname + window.location.search) } });
    } catch {
      this.update({ ...this.state, phase: "error", message: "No se ha podido abrir el servicio de acceso." });
    }
  }

  async logout() {
    const previousUser = this.manager?.getUser().catch(() => null) ?? Promise.resolve(null);
    this.clear();
    this.update({ phase: "signedOut", identity: null, revision: this.state.revision + 1, message: "La sesión está cerrada." });
    if (!this.manager) return;
    const user = await previousUser;
    await this.manager.removeUser().catch(() => undefined);
    try {
      await this.manager.signoutRedirect({ id_token_hint: user?.id_token, state: { loggedOut: true } });
    } catch {
      this.update({ ...this.state, message: "La sesión se ha cerrado en este navegador. El servicio de acceso no ha confirmado el cierre global." });
    }
  }

  goHome() {
    if (!this.state.identity) return;
    window.history.replaceState({}, "", "/");
    this.update({ ...this.state, phase: "authenticated", revision: this.state.revision + 1, message: undefined });
  }

  private clear() {
    ++this.operation;
    this.pendingUser = null;
    this.token = undefined;
    setApiAccessToken(undefined);
  }

  private expire(message?: string) {
    this.clear();
    void this.manager?.removeUser().catch(() => undefined);
    this.update({ phase: "signedOut", identity: null, revision: this.state.revision + 1,
      message: message ?? "Inicia sesión para consultar tus expedientes." });
  }

  private update(state: AuthState) { this.state = state; this.listeners.forEach((listener) => listener()); }
}
