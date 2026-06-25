import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { BrowserRouter, Route, Routes } from "react-router-dom";
import { CaseFileDetailPage } from "../case-files/CaseFileDetailPage";
import { CaseFilesHomePage } from "../case-files/CaseFilesHomePage";
import { NewCaseFilePage } from "../case-files/NewCaseFilePage";

const queryClient = new QueryClient();

export function App() {
  return (
    <QueryClientProvider client={queryClient}>
      <BrowserRouter>
        <div className="app-frame">
          <header className="topbar">
            <div className="brand">
              <img className="brand-logo" src="/logo.png" alt="MC Fintech" />
              <span>Notificaciones</span>
            </div>
            <div className="user-menu">
              <span className="avatar">A</span>
              <span>admin</span>
              <button type="button" className="logout-button">
                Cerrar sesión
              </button>
            </div>
          </header>
          <Routes>
            <Route path="/" element={<CaseFilesHomePage />} />
            <Route path="/expedientes/nuevo" element={<NewCaseFilePage />} />
            <Route path="/expedientes/:caseFileId" element={<CaseFileDetailPage />} />
          </Routes>
        </div>
      </BrowserRouter>
    </QueryClientProvider>
  );
}
