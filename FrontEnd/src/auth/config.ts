export type AuthConfiguration =
  | { mode: "demo"; origin: string }
  | { mode: "oidc"; origin: string; authority: string; clientId: string; scope: string; resource?: string }
  | { mode: "invalid"; message: string };

export function isLoopbackHostname(hostname: string) {
  return ["localhost", "127.0.0.1", "::1", "[::1]"].includes(hostname);
}

export function authenticationConfiguration(
  env: Record<string, string | boolean | undefined> = import.meta.env,
  origin = window.location.origin,
): AuthConfiguration {
  const mode = env.VITE_AUTH_MODE ?? "oidc";
  const browser = new URL(origin);
  if (mode === "demo") {
    return isLoopbackHostname(browser.hostname)
      ? { mode: "demo", origin }
      : { mode: "invalid", message: "La demo solo está disponible en este equipo." };
  }
  if (mode !== "oidc") return { mode: "invalid", message: "El modo de acceso no está configurado correctamente." };
  const authority = typeof env.VITE_OIDC_AUTHORITY === "string" ? env.VITE_OIDC_AUTHORITY.trim() : "";
  const clientId = typeof env.VITE_OIDC_CLIENT_ID === "string" ? env.VITE_OIDC_CLIENT_ID.trim() : "";
  if (!authority || !clientId) return { mode: "invalid", message: "El acceso de esta aplicación todavía no está configurado." };
  try {
    const issuer = new URL(authority);
    if (issuer.username || issuer.password || issuer.search || issuer.hash
      || (issuer.protocol !== "https:" && !(issuer.protocol === "http:" && isLoopbackHostname(issuer.hostname)))
      || (browser.protocol !== "https:" && !isLoopbackHostname(browser.hostname))) throw new Error("Invalid access configuration");
    return {
      mode: "oidc", origin, authority: issuer.href.replace(/\/$/, ""), clientId,
      scope: typeof env.VITE_OIDC_SCOPE === "string" ? env.VITE_OIDC_SCOPE : "openid profile notifications:read notifications:write",
      resource: typeof env.VITE_OIDC_RESOURCE === "string" ? env.VITE_OIDC_RESOURCE : undefined,
    };
  } catch {
    return { mode: "invalid", message: "El servicio de acceso debe utilizar una dirección HTTPS válida." };
  }
}
