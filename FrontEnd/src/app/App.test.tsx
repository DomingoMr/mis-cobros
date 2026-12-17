import "@testing-library/jest-dom/vitest";
import { act, cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { apiFetch, setApiAccessToken } from "../api/http";
import { App } from "./App";

const fetchMock = vi.fn<typeof fetch>();
let organization = "org-a";
let scopes = ["notifications:read", "notifications:write"];
function securityContext() {
  return { subject: "demo-operator", organizationId: organization, scopes, mode: "demo", manualNotificationsEnabled: true };
}
function caseFile() {
  return { id: organization, caseNumber: "SYNTHETIC-1", subject: `Private ${organization}`, procedureType: "Synthetic",
    recipientName: "Example", responseDeadline: "2027-01-01", status: "ACTIVE", blockchainStatus: "CONFIRMED",
    createdAt: "2026-12-17T00:00:00Z", completedNotifications: 0, pendingNotifications: 0 };
}

describe("App authenticated boundaries", () => {
  beforeEach(() => {
    organization = "org-a";
    scopes = ["notifications:read", "notifications:write"];
    window.history.replaceState({}, "", "/");
    vi.stubEnv("VITE_AUTH_MODE", "demo");
    fetchMock.mockReset().mockImplementation(async (input) => {
      const url = String(input);
      if (url.endsWith("/api/v1/security/context")) return Response.json(securityContext());
      if (url.endsWith("/api/v1/case-files")) return Response.json([caseFile()]);
      return new Response(null, { status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);
  });
  afterEach(() => {
    cleanup(); setApiAccessToken(); vi.unstubAllGlobals(); vi.unstubAllEnvs();
  });
  it("only renders protected routes after the backend has verified the access context", async () => {
    render(<App />);
    expect(screen.getByRole("heading", { name: /Comprobando acceso/i })).toBeInTheDocument();
    expect(screen.queryByRole("heading", { name: /Expedientes y notificaciones/i })).not.toBeInTheDocument();
    expect(await screen.findByRole("heading", { name: /Expedientes y notificaciones/i })).toBeInTheDocument();
    expect(await screen.findByText("Private org-a")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: /Nuevo expediente/i })).toBeInTheDocument();
    expect(screen.queryByText(/^admin$/)).not.toBeInTheDocument();
  });
  it("clears the old organization cache on logout and does not display it in a new session", async () => {
    const user = userEvent.setup();
    render(<App />);
    await screen.findByText("Private org-a");
    await user.click(screen.getByRole("button", { name: /Cerrar sesión/i }));
    expect(screen.queryByText("Private org-a")).not.toBeInTheDocument();
    organization = "org-b";
    await user.click(screen.getByRole("button", { name: /Abrir demo local/i }));
    expect(screen.queryByText("Private org-a")).not.toBeInTheDocument();
    expect(await screen.findByText("Private org-b")).toBeInTheDocument();
  });
  it("removes previously displayed data when a protected API returns 401", async () => {
    render(<App />); await screen.findByText("Private org-a");
    fetchMock.mockResolvedValueOnce(new Response(null, { status: 401 }));
    await act(async () => { await apiFetch("/api/v1/case-files/expired").catch(() => undefined); });
    expect(screen.queryByText("Private org-a")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: /Abrir demo local/i })).toBeInTheDocument();
  });
  it("shows a permissions boundary and clears visible data on 403", async () => {
    render(<App />); await screen.findByText("Private org-a");
    fetchMock.mockResolvedValueOnce(new Response(null, { status: 403 }));
    await act(async () => { await apiFetch("/api/v1/case-files/forbidden").catch(() => undefined); });
    expect(screen.queryByText("Private org-a")).not.toBeInTheDocument();
    expect(screen.getByRole("heading", { name: /Acceso restringido/i })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /Volver al inicio/i })).toBeInTheDocument();
  });
  it("hides creation and blocks the creation route for read-only access", async () => {
    scopes = ["notifications:read"];
    window.history.replaceState({}, "", "/expedientes/nuevo");
    render(<App />);
    await screen.findByRole("heading", { name: /Expedientes y notificaciones/i });
    expect(screen.queryByRole("link", { name: /Nuevo expediente/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("heading", { name: /Crear expediente notificable/i })).not.toBeInTheDocument();
    await waitFor(() => expect(window.location.pathname).toBe("/"));
  });
  it("does not render a protected application when the access context lacks read permission", async () => {
    scopes = ["notifications:write"];
    render(<App />);
    expect(await screen.findByRole("heading", { name: /Acceso restringido/i })).toBeInTheDocument();
    expect(fetchMock.mock.calls.filter(([url]) => String(url).endsWith("/api/v1/case-files"))).toHaveLength(0);
  });
  it("fails closed in an unconfigured production auth mode instead of entering demo", async () => {
    vi.stubEnv("VITE_AUTH_MODE", "oidc");
    vi.stubEnv("VITE_OIDC_AUTHORITY", ""); vi.stubEnv("VITE_OIDC_CLIENT_ID", "");
    render(<App />);
    expect(screen.getByText(/todavía no está configurado/i)).toBeInTheDocument();
    expect(fetchMock).not.toHaveBeenCalled();
    expect(screen.queryByRole("button", { name: /Abrir demo local/i })).not.toBeInTheDocument();
  });
});
