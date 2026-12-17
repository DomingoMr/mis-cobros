import { useEffect, useState } from "react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { BrowserRouter, Navigate, Route, Routes } from "react-router-dom";
import { ApiError } from "../api/http";
import { AccessContext } from "../auth/AccessContext";
import { AuthProvider } from "../auth/AuthProvider";
import { useAuthentication } from "../auth/context";
import type { SecurityIdentity } from "../auth/runtime";
import { CaseFileDetailPage } from "../case-files/CaseFileDetailPage";
import { CaseFilesHomePage } from "../case-files/CaseFilesHomePage";
import { NewCaseFilePage } from "../case-files/NewCaseFilePage";

export function App() {
  return <AuthProvider><AccessBoundary /></AuthProvider>;
}

function Brand() {
  return <div className="brand"><img className="brand-logo" src="/logo.png" alt="MC Fintech" /><span>Notificaciones</span></div>;
}

function AccessBoundary() {
  const { runtime, state } = useAuthentication();
  if (state.phase === "authenticated" && state.identity?.scopes.includes("notifications:read")) {
    return <SessionApplication key={`${state.revision}:${state.identity.organizationId}`} identity={state.identity} />;
  }
  const insufficientScope = state.phase === "authenticated";
  const loading = state.phase === "loading";
  const canLogin = runtime.configuration.mode !== "invalid";
  const forbidden = state.phase === "forbidden" || insufficientScope;
  return (
    <div className="app-frame">
      <header className="topbar"><Brand /></header>
      <main className="access-page">
        <section className="access-card" aria-labelledby="access-title">
          <h1 id="access-title">{loading ? "Comprobando acceso" : forbidden ? "Acceso restringido" : "Acceso a Notificaciones"}</h1>
          <p role={state.phase === "error" || forbidden ? "alert" : undefined}>
            {loading ? "Un momento, estamos comprobando tu sesión." : insufficientScope
              ? "Tu cuenta no tiene permiso para consultar expedientes."
              : state.message ?? "Inicia sesión con tu cuenta de organización."}
          </p>
          {!loading && forbidden && state.identity?.scopes.includes("notifications:read") ? (
            <button type="button" className="primary-button" onClick={() => runtime.goHome()}>Volver al inicio</button>
          ) : null}
          {!loading && !forbidden && canLogin ? (
            <button type="button" className="primary-button" onClick={() => { void runtime.login(); }}>
              {runtime.configuration.mode === "demo" ? "Abrir demo local" : "Iniciar sesión"}
            </button>
          ) : null}
          {!loading && forbidden ? (
            <button type="button" className="secondary-button" onClick={() => { void runtime.logout(); }}>Cerrar sesión</button>
          ) : null}
        </section>
      </main>
    </div>
  );
}

function SessionApplication({ identity }: { identity: SecurityIdentity }) {
  const { runtime } = useAuthentication();
  const canWrite = identity.scopes.includes("notifications:write");
  const [queryClient] = useState(() => new QueryClient({ defaultOptions: {
    queries: { retry: (count, error) => !(error instanceof ApiError && [401, 403].includes(error.status)) && count < 2 },
    mutations: { retry: false },
  } }));
  useEffect(() => () => {
    void queryClient.cancelQueries();
    queryClient.clear();
  }, [queryClient]);
  return (
    <AccessContext.Provider value={{ canRead: true, canWrite, manualNotificationsEnabled: identity.manualNotificationsEnabled }}>
      <QueryClientProvider client={queryClient}>
        <BrowserRouter>
          <div className="app-frame">
            <header className="topbar">
              <Brand />
              <div className="user-menu">
                <span className="avatar" aria-hidden="true">{identity.mode === "demo" ? "D" : identity.subject.slice(0, 1).toUpperCase()}</span>
                <span className="session-identity">
                  <strong>{identity.mode === "demo" ? "Demo local" : identity.subject}</strong>
                  <small>{identity.organizationId}</small>
                </span>
                <button type="button" className="logout-button" onClick={() => { void runtime.logout(); }}>Cerrar sesión</button>
              </div>
            </header>
            <Routes>
              <Route path="/" element={<CaseFilesHomePage />} />
              <Route path="/expedientes/nuevo" element={canWrite ? <NewCaseFilePage /> : <Navigate to="/" replace />} />
              <Route path="/expedientes/:caseFileId" element={<CaseFileDetailPage />} />
              <Route path="*" element={<Navigate to="/" replace />} />
            </Routes>
          </div>
        </BrowserRouter>
      </QueryClientProvider>
    </AccessContext.Provider>
  );
}
