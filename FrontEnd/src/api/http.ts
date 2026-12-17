export class ApiError extends Error {
  readonly status: number;

  constructor(status: number, message: string) {
    super(message);
    this.name = "ApiError";
    this.status = status;
  }
}

type AuthorizationFailure = 401 | 403;

let accessToken: string | undefined;
let sessionGeneration = 0;
const pendingRequests = new Set<AbortController>();
const authorizationListeners = new Set<(status: AuthorizationFailure) => void>();
const responseGenerations = new WeakMap<Response, number>();
const responseCleanups = new WeakMap<Response, () => void>();

/** Changing identity also invalidates requests started under the previous identity. */
export function setApiAccessToken(token?: string) {
  if (token && /\s/.test(token)) {
    throw new ApiError(0, "El token de acceso no tiene un formato válido.");
  }
  accessToken = token || undefined;
  sessionGeneration += 1;
  for (const controller of pendingRequests) controller.abort();
  pendingRequests.clear();
}

export function subscribeAuthorizationFailures(listener: (status: AuthorizationFailure) => void) {
  authorizationListeners.add(listener);
  return () => { authorizationListeners.delete(listener); };
}

function isLoopback(hostname: string) {
  return ["localhost", "127.0.0.1", "::1", "[::1]"].includes(hostname);
}

export function resolveApiOrigin(value: string, frontendHostname: string) {
  try {
    const url = new URL(value);
    if (
      (url.protocol !== "https:" && !(url.protocol === "http:" && isLoopback(url.hostname) && isLoopback(frontendHostname)))
      || url.username || url.password || url.search || url.hash
      || (url.pathname !== "" && url.pathname !== "/")
    ) {
      throw new Error("Invalid API origin");
    }
    return url.origin;
  } catch {
    throw new ApiError(0, "La dirección de la API no está configurada de forma segura.");
  }
}

function assertCurrentGeneration(generation: number) {
  if (generation !== sessionGeneration) {
    throw new DOMException("La sesión ha cambiado.", "AbortError");
  }
}

function assertCurrentResponse(response: Response) {
  const generation = responseGenerations.get(response);
  if (generation !== undefined) assertCurrentGeneration(generation);
}

/** All authenticated API calls share one origin and never forward bearer tokens on redirects. */
export async function apiFetch(path: string, init: RequestInit = {}): Promise<Response> {
  if (!path.startsWith("/") || path.startsWith("//") || path.includes("\\")) {
    throw new ApiError(0, "La ruta de la API no es válida.");
  }
  const origin = resolveApiOrigin(import.meta.env.VITE_API_BASE_URL ?? "http://localhost:8080", window.location.hostname);
  const url = new URL(path, origin);
  if (url.origin !== origin || url.username || url.password || url.hash) {
    throw new ApiError(0, "La ruta de la API no es válida.");
  }
  const generation = sessionGeneration;
  const controller = new AbortController();
  const abortFromCaller = () => controller.abort(init.signal?.reason);
  if (init.signal?.aborted) abortFromCaller();
  else init.signal?.addEventListener("abort", abortFromCaller, { once: true });
  const headers = new Headers(init.headers);
  headers.delete("Authorization");
  if (accessToken) headers.set("Authorization", `Bearer ${accessToken}`);
  pendingRequests.add(controller);
  const cleanup = () => {
    pendingRequests.delete(controller);
    init.signal?.removeEventListener("abort", abortFromCaller);
  };
  let handedOff = false;
  try {
    const response = await fetch(url.toString(), {
      ...init,
      headers,
      credentials: "omit",
      redirect: "error",
      cache: "no-store",
      referrerPolicy: "no-referrer",
      signal: controller.signal,
    });
    assertCurrentGeneration(generation);
    responseGenerations.set(response, generation);
    if (response.status === 401 || response.status === 403) {
      const status = response.status;
      if (status === 401) setApiAccessToken();
      for (const listener of authorizationListeners) listener(status);
      throw new ApiError(status, status === 401
        ? "La sesión ha caducado o no es válida. Vuelve a iniciar sesión."
        : "No tienes permisos para realizar esta operación.");
    }
    responseCleanups.set(response, cleanup);
    handedOff = true;
    return response;
  } finally {
    if (!handedOff) cleanup();
  }
}

async function ensureSuccess(response: Response, fallbackMessage: string) {
  assertCurrentResponse(response);
  if (response.ok) return;
  const problem: unknown = await response.json().catch(() => undefined);
  assertCurrentResponse(response);
  let detail = fallbackMessage;
  if (response.status < 500 && problem && typeof problem === "object" && "detail" in problem
    && typeof problem.detail === "string" && problem.detail.length <= 500) {
    detail = problem.detail;
  }
  if (accessToken) detail = detail.replaceAll(accessToken, "[redactado]");
  throw new ApiError(response.status, detail);
}

export async function readJson<T>(response: Response, fallbackMessage: string): Promise<T> {
  try {
    await ensureSuccess(response, fallbackMessage);
    let result: T;
    try {
      result = await response.json() as T;
    } catch {
      assertCurrentResponse(response);
      throw new ApiError(response.status, fallbackMessage);
    }
    assertCurrentResponse(response);
    return result;
  } finally {
    responseCleanups.get(response)?.();
    responseCleanups.delete(response);
  }
}

export async function readBlob(response: Response, fallbackMessage: string): Promise<Blob> {
  try {
    await ensureSuccess(response, fallbackMessage);
    const result = await response.blob();
    assertCurrentResponse(response);
    return result;
  } finally {
    responseCleanups.get(response)?.();
    responseCleanups.delete(response);
  }
}
